package com.arena.offlinemessenger.transport

import android.content.Context
import android.os.Build
import android.util.Log
import com.arena.offlinemessenger.core.crypto.CryptoManager
import com.arena.offlinemessenger.core.util.Ids
import com.arena.offlinemessenger.core.util.TimeUtils
import com.arena.offlinemessenger.data.repository.ChatRepository
import com.arena.offlinemessenger.data.repository.FileRepository
import com.arena.offlinemessenger.data.repository.PeerRepository
import com.arena.offlinemessenger.data.repository.SettingsRepository
import com.arena.offlinemessenger.domain.model.ChatMessage
import com.arena.offlinemessenger.domain.model.ConnectionState
import com.arena.offlinemessenger.domain.model.FileTransferStatus
import com.arena.offlinemessenger.domain.model.MessageStatus
import com.arena.offlinemessenger.domain.model.NearbyDevice
import com.arena.offlinemessenger.domain.model.TransportType
import com.arena.offlinemessenger.transport.api.ChatPayload
import com.arena.offlinemessenger.transport.api.DeliveryAckPayload
import com.arena.offlinemessenger.transport.api.FileAcceptPayload
import com.arena.offlinemessenger.transport.api.FileCancelPayload
import com.arena.offlinemessenger.transport.api.FileChunkAckPayload
import com.arena.offlinemessenger.transport.api.FileChunkPayload
import com.arena.offlinemessenger.transport.api.FileCompletePayload
import com.arena.offlinemessenger.transport.api.FileOfferPayload
import com.arena.offlinemessenger.transport.api.FileRejectPayload
import com.arena.offlinemessenger.transport.api.FrameCodec
import com.arena.offlinemessenger.transport.api.FrameType
import com.arena.offlinemessenger.transport.api.HelloAckPayload
import com.arena.offlinemessenger.transport.api.HelloPayload
import com.arena.offlinemessenger.transport.api.IncomingFrame
import com.arena.offlinemessenger.transport.api.LinkEvent
import com.arena.offlinemessenger.transport.api.PeerLink
import com.arena.offlinemessenger.transport.api.WireFrame
import com.arena.offlinemessenger.transport.bluetooth.BluetoothTransport
import com.arena.offlinemessenger.transport.lan.LanTransport
import com.arena.offlinemessenger.transport.mesh.MeshRouter
import com.arena.offlinemessenger.transport.wifidirect.WifiDirectTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * مدیر مرکزی اتصال‌ها.
 * وظایف: راه‌اندازی ترنسپورت‌ها، هندشیک، مسیریابی، ارسال/دریافت پیام و فایل.
 */
class ConnectionManager(
    private val context: Context,
    private val cryptoManager: CryptoManager,
    private val chatRepository: ChatRepository,
    private val peerRepository: PeerRepository,
    private val fileRepository: FileRepository,
    private val settingsRepository: SettingsRepository
) {
    companion object {
        private const val TAG = "ConnectionManager"
        const val FILE_CHUNK_SIZE = 64 * 1024
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val lanTransport = LanTransport(context, scope)
    val bluetoothTransport = BluetoothTransport(context, scope)
    val wifiDirectTransport = WifiDirectTransport(context, scope)
    val meshRouter = MeshRouter(chatRepository)

    private val linksByPeer = ConcurrentHashMap<String, PeerLink>() // peerId -> active link
    private val pendingApproval = ConcurrentHashMap<String, PendingApproval>() // linkId -> pending

    private val _discoveredDevices = MutableStateFlow<List<NearbyDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<NearbyDevice>> = _discoveredDevices.asStateFlow()

    private val _connectionEvents = MutableSharedFlow<ConnectionEvent>(extraBufferCapacity = 64)
    val connectionEvents: SharedFlow<ConnectionEvent> = _connectionEvents

    private val _activePeerIds = MutableStateFlow<Set<String>>(emptySet())
    val activePeerIds: StateFlow<Set<String>> = _activePeerIds.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val sendMutex = Mutex()
    private var collectorJobs = mutableListOf<Job>()

    data class PendingApproval(
        val link: PeerLink,
        val hello: HelloPayload,
        val receivedAt: Long = System.currentTimeMillis()
    )

    sealed class ConnectionEvent {
        data class ApprovalNeeded(val linkId: String, val deviceId: String, val displayName: String, val fingerprint: String) : ConnectionEvent()
        data class PeerConnected(val deviceId: String, val displayName: String, val transport: TransportType) : ConnectionEvent()
        data class PeerDisconnected(val deviceId: String, val displayName: String?) : ConnectionEvent()
        data class Error(val message: String) : ConnectionEvent()
        data class Info(val message: String) : ConnectionEvent()
        data class IncomingChat(val peerId: String, val messageId: String) : ConnectionEvent()
    }

    fun start() {
        if (_isRunning.value) return
        val identity = cryptoManager.getIdentity() ?: cryptoManager.ensureIdentity(defaultDeviceName())
        _isRunning.value = true

        lanTransport.start(identity.deviceId, identity.displayName)
        lanTransport.startDiscovery()

        bluetoothTransport.start()

        wifiDirectTransport.initialize()

        startCollectors()
        startDiscoveryRefresher()
    }

    fun stop() {
        _isRunning.value = false
        collectorJobs.forEach { it.cancel() }
        collectorJobs.clear()
        lanTransport.stop()
        bluetoothTransport.stop()
        wifiDirectTransport.shutdown()
        linksByPeer.clear()
        pendingApproval.clear()
        _activePeerIds.value = emptySet()
        _discoveredDevices.value = emptyList()
    }

    fun startLanDiscovery() = lanTransport.startDiscovery()
    fun stopLanDiscovery() = lanTransport.stopDiscovery()
    fun startBluetoothDiscovery() = bluetoothTransport.startDiscovery()
    fun stopBluetoothDiscovery() = bluetoothTransport.stopDiscovery()
    fun startWifiDirectDiscovery() = wifiDirectTransport.discoverPeers()

    suspend fun connectLanEndpoint(host: String, port: Int) {
        val link = lanTransport.connectTo(host, port, TransportType.WIFI_LAN)
        if (link != null) {
            sendHello(link)
        } else {
            _connectionEvents.emit(ConnectionEvent.Error("اتصال به $host:$port ناموفق بود"))
        }
    }

    suspend fun connectDiscoveredLan(serviceName: String) {
        val link = lanTransport.connectToDiscovered(serviceName)
        if (link != null) sendHello(link)
        else _connectionEvents.emit(ConnectionEvent.Error("اتصال به دستگاه انتخاب‌شده ناموفق بود"))
    }

    suspend fun connectBluetooth(address: String) {
        val link = bluetoothTransport.connectTo(address)
        if (link != null) sendHello(link)
        else _connectionEvents.emit(ConnectionEvent.Error("اتصال بلوتوث ناموفق بود"))
    }

    fun connectWifiDirect(deviceAddress: String) = wifiDirectTransport.connect(deviceAddress)
    fun disconnectWifiDirect() = wifiDirectTransport.disconnect()

    private fun startCollectors() {
        collectorJobs += scope.launch { lanTransport.incoming.collect { handleIncoming(it) } }
        collectorJobs += scope.launch { bluetoothTransport.incoming.collect { handleIncoming(it) } }
        collectorJobs += scope.launch { wifiDirectTransport.incoming.collect { handleIncoming(it) } }

        collectorJobs += scope.launch { lanTransport.events.collect { handleLinkEvent(it) } }
        collectorJobs += scope.launch { bluetoothTransport.events.collect { handleLinkEvent(it) } }
        collectorJobs += scope.launch { wifiDirectTransport.events.collect { handleLinkEvent(it) } }
    }

    private fun startDiscoveryRefresher() {
        collectorJobs += scope.launch {
            while (true) {
                refreshDiscoveredDevices()
                delay(2000)
            }
        }
    }

    private suspend fun refreshDiscoveredDevices() {
        val list = mutableListOf<NearbyDevice>()
        val identity = cryptoManager.getIdentity()
        val myId = identity?.deviceId

        // LAN discovered
        lanTransport.discoveredEndpoints.value.values.forEach { ep ->
            val peerId = ep.deviceId ?: ep.serviceName
            if (peerId == myId) return@forEach
            val connected = linksByPeer.containsKey(peerId)
            list += NearbyDevice(
                deviceId = peerId,
                displayName = ep.displayName ?: ep.serviceName,
                transportType = TransportType.WIFI_LAN,
                endpoint = "${ep.host}:${ep.port}",
                lastSeen = ep.lastSeen,
                connectionState = if (connected) ConnectionState.CONNECTED else ConnectionState.DISCOVERED,
                isTrusted = peerRepository.isTrusted(peerId)
            )
        }

        // Bluetooth discovered
        bluetoothTransport.discoveredDevices.value.values.forEach { d ->
            val id = "bt:${d.address}"
            val connected = linksByPeer.values.any { it.transportType == TransportType.BLUETOOTH && it.remoteEndpoint == d.address }
            list += NearbyDevice(
                deviceId = id,
                displayName = d.name ?: d.address,
                transportType = TransportType.BLUETOOTH,
                endpoint = d.address,
                lastSeen = d.lastSeen,
                connectionState = if (connected) ConnectionState.CONNECTED else ConnectionState.DISCOVERED,
                isTrusted = false,
                note = if (d.bonded) "جفت‌شده" else null
            )
        }

        // Wi-Fi Direct peers
        wifiDirectTransport.peers.value.forEach { p ->
            val id = "p2p:${p.deviceAddress}"
            list += NearbyDevice(
                deviceId = id,
                displayName = p.deviceName,
                transportType = TransportType.WIFI_DIRECT,
                endpoint = p.deviceAddress,
                lastSeen = TimeUtils.now(),
                connectionState = when (p.status) {
                    android.net.wifi.p2p.WifiP2pDevice.CONNECTED -> ConnectionState.CONNECTED
                    android.net.wifi.p2p.WifiP2pDevice.INVITED -> ConnectionState.CONNECTING
                    else -> ConnectionState.DISCOVERED
                },
                isTrusted = false
            )
        }

        // Also show currently connected peers not in discovery
        linksByPeer.forEach { (peerId, link) ->
            if (list.none { it.deviceId == peerId }) {
                val peer = peerRepository.getPeer(peerId)
                list += NearbyDevice(
                    deviceId = peerId,
                    displayName = peer?.displayName ?: peerId.take(8),
                    transportType = link.transportType,
                    endpoint = link.remoteEndpoint,
                    lastSeen = TimeUtils.now(),
                    connectionState = ConnectionState.CONNECTED,
                    isTrusted = peer?.isTrusted == true
                )
            }
        }

        _discoveredDevices.value = list.sortedWith(compareBy({ it.connectionState != ConnectionState.CONNECTED }, { it.displayName }))
    }

    private suspend fun handleLinkEvent(event: LinkEvent) {
        when (event.type) {
            LinkEvent.Type.CONNECTED -> {
                Log.i(TAG, "link connected: ${event.link.remoteEndpoint} (${event.link.transportType})")
                // برای لینک‌های خروجی، ما HELLO را بعد از connectTo ارسال می‌کنیم.
                // برای لینک‌های ورودی، منتظر HELLO طرف مقابل می‌مانیم اما یک HELLO هم می‌فرستیم.
                // تاخیر کوچک برای جلوگیری از race
                delay(100)
                sendHello(event.link)
            }
            LinkEvent.Type.DISCONNECTED -> {
                val peerId = event.link.peerId
                if (peerId != null) {
                    linksByPeer.remove(peerId, event.link)
                    meshRouter.removeLink(event.link.linkId)
                    refreshActivePeers()
                    val peer = peerRepository.getPeer(peerId)
                    _connectionEvents.emit(ConnectionEvent.PeerDisconnected(peerId, peer?.displayName))
                }
                pendingApproval.remove(event.link.linkId)
            }
            LinkEvent.Type.ERROR -> {
                _connectionEvents.emit(ConnectionEvent.Error(event.message ?: "خطای اتصال"))
            }
        }
    }

    private suspend fun sendHello(link: PeerLink) {
        val identity = cryptoManager.getIdentity() ?: return
        val payload = HelloPayload(
            deviceId = identity.deviceId,
            displayName = identity.displayName,
            publicKeyBase64 = identity.publicKeyBase64,
            fingerprint = identity.fingerprint
        )
        val frame = WireFrame(
            type = FrameType.HELLO,
            messageId = Ids.newId(),
            senderId = identity.deviceId,
            senderName = identity.displayName,
            destinationId = "link",
            ttl = 0,
            payload = FrameCodec.encode(payload)
        )
        link.send(frame)
    }

    private suspend fun handleIncoming(incoming: IncomingFrame) {
        val frame = incoming.frame
        val link = incoming.link

        // Link-local frames
        when (frame.type) {
            FrameType.HELLO -> { handleHello(incoming); return }
            FrameType.HELLO_ACK -> { handleHelloAck(incoming); return }
            FrameType.HELLO_REJECT -> { handleHelloReject(incoming); return }
            FrameType.PING -> { handlePing(incoming); return }
            FrameType.PONG -> return
            else -> {}
        }

        // Mesh routing decision
        val localId = cryptoManager.getIdentity()?.deviceId ?: return
        when (val decision = meshRouter.decide(incoming, localId)) {
            is MeshRouter.RouteDecision.DropDuplicate,
            is MeshRouter.RouteDecision.DropExpired -> return
            is MeshRouter.RouteDecision.DropLocal -> return
            is MeshRouter.RouteDecision.Forward -> {
                forwardFrame(decision.frame, decision.excludeLinkId)
                // اگر مقصد ما هم بود (broadcast آینده) اینجا نمی‌افتد؛ الان فقط مقصد دقیق داریم.
                return
            }
            is MeshRouter.RouteDecision.DeliverLocal -> {
                deliverLocal(decision.frame, decision.link)
            }
        }
    }

    private suspend fun handleHello(incoming: IncomingFrame) {
        val frame = incoming.frame
        val link = incoming.link
        val payload = runCatching { FrameCodec.decode<HelloPayload>(frame.payload ?: return) }.getOrElse {
            Log.w(TAG, "bad hello payload: ${it.message}")
            return
        }

        val localId = cryptoManager.getIdentity()?.deviceId ?: return
        if (payload.deviceId == localId) return

        // ثبت/به‌روزرسانی peer
        peerRepository.upsertPeer(
            deviceId = payload.deviceId,
            displayName = payload.displayName,
            publicKeyBase64 = payload.publicKeyBase64,
            fingerprint = payload.fingerprint,
            transport = link.transportType,
            endpoint = link.remoteEndpoint,
            trusted = null
        )

        val existingPeer = peerRepository.getPeer(payload.deviceId)
        val isTrusted = existingPeer?.isTrusted == true
        val autoAcceptTrusted = settingsRepository.autoAcceptTrustedFlow.first()

        if (isTrusted && autoAcceptTrusted) {
            acceptPeer(link, payload)
        } else if (isTrusted) {
            acceptPeer(link, payload)
        } else {
            // نیاز به تأیید کاربر
            pendingApproval[link.linkId] = PendingApproval(link, payload)
            _connectionEvents.emit(
                ConnectionEvent.ApprovalNeeded(
                    linkId = link.linkId,
                    deviceId = payload.deviceId,
                    displayName = payload.displayName,
                    fingerprint = payload.fingerprint
                )
            )
            // همزمان HELLO خودمان را هم فرستاده‌ایم؛ طرف مقابل هم ممکن است منتظر باشد.
        }
    }

    private suspend fun acceptPeer(link: PeerLink, hello: HelloPayload) {
        val identity = cryptoManager.getIdentity() ?: return
        // پاک کردن درخواست تأیید معلق برای این لینک/peer
        pendingApproval.remove(link.linkId)
        pendingApproval.entries.removeIf { it.value.hello.deviceId == hello.deviceId }

        // اگر لینک قدیمی‌تری برای این peer داریم، لینک جدید را جایگزین می‌کنیم
        val old = linksByPeer.put(hello.deviceId, link)
        if (old != null && old.linkId != link.linkId) {
            // لینک قدیمی را می‌بندیم (اتصال جدیدتر اولویت دارد)
            try { old.close() } catch (_: Exception) {}
        }
        when (link) {
            is com.arena.offlinemessenger.transport.lan.TcpPeerLink -> link.peerId = hello.deviceId
            is com.arena.offlinemessenger.transport.bluetooth.BluetoothPeerLink -> link.peerId = hello.deviceId
        }
        meshRouter.updateRoute(hello.deviceId, link.linkId)
        refreshActivePeers()

        // ارسال ACK
        val ack = HelloAckPayload(
            accepted = true,
            deviceId = identity.deviceId,
            displayName = identity.displayName,
            publicKeyBase64 = identity.publicKeyBase64,
            fingerprint = identity.fingerprint
        )
        val frame = WireFrame(
            type = FrameType.HELLO_ACK,
            messageId = Ids.newId(),
            senderId = identity.deviceId,
            senderName = identity.displayName,
            destinationId = hello.deviceId,
            ttl = 0,
            payload = FrameCodec.encode(ack)
        )
        link.send(frame)

        peerRepository.touchPeer(hello.deviceId, hello.displayName, link.transportType, link.remoteEndpoint)
        chatRepository.ensureConversation(hello.deviceId, hello.displayName)
        _connectionEvents.emit(ConnectionEvent.PeerConnected(hello.deviceId, hello.displayName, link.transportType))

        // ارسال پیام‌های pending
        flushPendingMessages(hello.deviceId)
    }

    suspend fun approvePending(linkId: String, trust: Boolean) {
        val pending = pendingApproval.remove(linkId) ?: return
        val hello = pending.hello
        if (trust) {
            peerRepository.setTrusted(hello.deviceId, true)
        }
        // حتی بدون اعتماد هم می‌توان این جلسه را قبول کرد؛ اما ذخیره اعتماد جداگانه است.
        // برای سادگی: اگر کاربر تأیید کرد، اعتماد هم ذخیره می‌شود.
        peerRepository.upsertPeer(
            deviceId = hello.deviceId,
            displayName = hello.displayName,
            publicKeyBase64 = hello.publicKeyBase64,
            fingerprint = hello.fingerprint,
            transport = pending.link.transportType,
            endpoint = pending.link.remoteEndpoint,
            trusted = true
        )
        acceptPeer(pending.link, hello)
    }

    suspend fun rejectPending(linkId: String) {
        val pending = pendingApproval.remove(linkId) ?: return
        val identity = cryptoManager.getIdentity() ?: return
        val ack = HelloAckPayload(
            accepted = false,
            deviceId = identity.deviceId,
            displayName = identity.displayName,
            publicKeyBase64 = identity.publicKeyBase64,
            fingerprint = identity.fingerprint,
            reason = "رد شد توسط کاربر"
        )
        val frame = WireFrame(
            type = FrameType.HELLO_REJECT,
            messageId = Ids.newId(),
            senderId = identity.deviceId,
            senderName = identity.displayName,
            destinationId = pending.hello.deviceId,
            ttl = 0,
            payload = FrameCodec.encode(ack)
        )
        pending.link.send(frame)
        try { pending.link.close() } catch (_: Exception) {}
    }

    private suspend fun handleHelloAck(incoming: IncomingFrame) {
        val frame = incoming.frame
        val link = incoming.link
        val payload = runCatching { FrameCodec.decode<HelloAckPayload>(frame.payload ?: return) }.getOrElse { return }
        if (!payload.accepted) {
            _connectionEvents.emit(ConnectionEvent.Error("دستگاه ${payload.displayName} اتصال را رد کرد"))
            try { link.close() } catch (_: Exception) {}
            return
        }

        // اگر برای این peer یک درخواست تأیید معلق داریم، پاکش کن (طرف مقابل خودش قبول کرده)
        pendingApproval.entries.removeIf { it.value.hello.deviceId == payload.deviceId }

        peerRepository.upsertPeer(
            deviceId = payload.deviceId,
            displayName = payload.displayName,
            publicKeyBase64 = payload.publicKeyBase64,
            fingerprint = payload.fingerprint,
            transport = link.transportType,
            endpoint = link.remoteEndpoint,
            trusted = null
        )

        val old = linksByPeer.put(payload.deviceId, link)
        if (old != null && old.linkId != link.linkId) {
            try { old.close() } catch (_: Exception) {}
        }
        when (link) {
            is com.arena.offlinemessenger.transport.lan.TcpPeerLink -> link.peerId = payload.deviceId
            is com.arena.offlinemessenger.transport.bluetooth.BluetoothPeerLink -> link.peerId = payload.deviceId
        }
        meshRouter.updateRoute(payload.deviceId, link.linkId)
        refreshActivePeers()
        chatRepository.ensureConversation(payload.deviceId, payload.displayName)
        _connectionEvents.emit(ConnectionEvent.PeerConnected(payload.deviceId, payload.displayName, link.transportType))
        flushPendingMessages(payload.deviceId)
    }

    private suspend fun handleHelloReject(incoming: IncomingFrame) {
        val frame = incoming.frame
        val payload = runCatching { FrameCodec.decode<HelloAckPayload>(frame.payload ?: return) }.getOrNull()
        _connectionEvents.emit(ConnectionEvent.Error("اتصال توسط ${payload?.displayName ?: "دستگاه"} رد شد"))
        try { incoming.link.close() } catch (_: Exception) {}
    }

    private suspend fun handlePing(incoming: IncomingFrame) {
        val identity = cryptoManager.getIdentity() ?: return
        val pong = WireFrame(
            type = FrameType.PONG,
            messageId = Ids.newId(),
            senderId = identity.deviceId,
            senderName = identity.displayName,
            destinationId = incoming.frame.senderId,
            ttl = 0
        )
        incoming.link.send(pong)
    }

    // -------------------- Delivery --------------------

    private suspend fun deliverLocal(frame: WireFrame, fromLink: PeerLink) {
        when (frame.type) {
            FrameType.CHAT -> handleChat(frame)
            FrameType.ACK_DELIVERED -> handleDeliveryAck(frame)
            FrameType.ACK_READ -> handleReadAck(frame)
            FrameType.FILE_OFFER -> handleFileOffer(frame)
            FrameType.FILE_ACCEPT -> handleFileAccept(frame)
            FrameType.FILE_REJECT -> handleFileReject(frame)
            FrameType.FILE_CHUNK -> handleFileChunk(frame)
            FrameType.FILE_CHUNK_ACK -> handleFileChunkAck(frame)
            FrameType.FILE_COMPLETE -> handleFileComplete(frame)
            FrameType.FILE_CANCEL -> handleFileCancel(frame)
            else -> Log.w(TAG, "unhandled frame type: ${frame.type}")
        }
    }

    private suspend fun forwardFrame(frame: WireFrame, excludeLinkId: String) {
        val targets = meshRouter.selectForwardTargets(
            destinationId = frame.destinationId,
            allLinks = allConnectedLinks(),
            excludeLinkId = excludeLinkId
        )
        if (targets.isEmpty()) {
            Log.d(TAG, "no forward targets for ${frame.destinationId}")
            return
        }
        targets.forEach { link ->
            scope.launch { link.send(frame) }
        }
    }

    private fun allConnectedLinks(): List<PeerLink> {
        return (lanTransport.getConnectedLinks() +
                bluetoothTransport.getConnectedLinks() +
                wifiDirectTransport.getConnectedLinks())
    }

    private fun refreshActivePeers() {
        _activePeerIds.value = linksByPeer.keys.toSet()
    }

    // -------------------- Chat --------------------

    private suspend fun handleChat(frame: WireFrame) {
        val payload = runCatching { FrameCodec.decode<ChatPayload>(frame.payload ?: return) }.getOrElse { return }
        val peer = peerRepository.getPeer(frame.senderId)
        val peerPublicKey = peer?.publicKeyBase64
        if (peerPublicKey == null) {
            Log.w(TAG, "chat from unknown peer ${frame.senderId}")
            return
        }

        val body = runCatching {
            cryptoManager.decrypt(
                cipherB64 = payload.bodyCipher,
                nonceB64 = payload.nonce,
                peerPublicKeyBase64 = peerPublicKey,
                aad = aad(frame.senderId, frame.destinationId, frame.messageId)
            )
        }.getOrElse {
            Log.w(TAG, "decrypt failed for ${frame.messageId}: ${it.message}")
            "[پیام رمزنگاری‌شده - کلید نامعتبر]"
        }

        val saved = chatRepository.saveIncomingMessage(
            messageId = frame.messageId,
            peerId = frame.senderId,
            peerName = frame.senderName ?: peer.displayName,
            senderId = frame.senderId,
            senderName = frame.senderName ?: peer.displayName,
            body = body,
            timestamp = frame.timestamp
        )
        if (saved) {
            sendDeliveryAck(frame.senderId, frame.messageId)
            _connectionEvents.emit(ConnectionEvent.IncomingChat(frame.senderId, frame.messageId))
        }
    }

    suspend fun sendChatMessage(peerId: String, peerName: String, body: String): ChatMessage? {
        val identity = cryptoManager.getIdentity() ?: return null
        val msg = chatRepository.createOutgoingMessage(
            peerId = peerId,
            peerName = peerName,
            senderId = identity.deviceId,
            senderName = identity.displayName,
            body = body
        )
        dispatchOutgoingChat(msg, peerId)
        return msg
    }

    private suspend fun dispatchOutgoingChat(msg: ChatMessage, destinationPeerId: String) {
        val peer = peerRepository.getPeer(destinationPeerId)
        val peerPublicKey = peer?.publicKeyBase64
        if (peerPublicKey == null) {
            // کلید عمومی هنوز نداریم (هنوز هندشیک نشده). پیام در صف می‌ماند.
            Log.w(TAG, "no public key for $destinationPeerId, keeping pending")
            return
        }
        val identity = cryptoManager.getIdentity() ?: return
        val encrypted = runCatching {
            cryptoManager.encrypt(
                plainText = msg.body,
                peerPublicKeyBase64 = peerPublicKey,
                aad = aad(identity.deviceId, destinationPeerId, msg.id)
            )
        }.getOrElse {
            Log.w(TAG, "encrypt failed: ${it.message}")
            // ممکن است مشکل موقت باشد؛ pending نگه می‌داریم
            return
        }

        val payload = ChatPayload(bodyCipher = encrypted.cipherB64, nonce = encrypted.nonceB64)
        val frame = WireFrame(
            type = FrameType.CHAT,
            messageId = msg.id,
            senderId = identity.deviceId,
            senderName = identity.displayName,
            destinationId = destinationPeerId,
            ttl = 6,
            timestamp = msg.timestamp,
            payload = FrameCodec.encode(payload)
        )

        val sent = sendToPeer(destinationPeerId, frame)
        if (sent) {
            chatRepository.updateMessageStatus(msg.id, MessageStatus.SENT)
        }
        // اگر ارسال نشد، در وضعیت PENDING می‌ماند و بعداً flush می‌شود.
    }

    private suspend fun sendDeliveryAck(toPeerId: String, originalMessageId: String) {
        val identity = cryptoManager.getIdentity() ?: return
        val payload = DeliveryAckPayload(originalMessageId = originalMessageId)
        val frame = WireFrame(
            type = FrameType.ACK_DELIVERED,
            messageId = Ids.newId(),
            senderId = identity.deviceId,
            senderName = identity.displayName,
            destinationId = toPeerId,
            ttl = 6,
            payload = FrameCodec.encode(payload)
        )
        sendToPeer(toPeerId, frame)
    }

    private suspend fun handleDeliveryAck(frame: WireFrame) {
        val payload = runCatching { FrameCodec.decode<DeliveryAckPayload>(frame.payload ?: return) }.getOrElse { return }
        chatRepository.updateMessageStatus(payload.originalMessageId, MessageStatus.DELIVERED)
    }


    suspend fun markReadAndNotify(peerId: String, messageIds: List<String>) {
        chatRepository.markConversationRead(peerId)
        val identity = cryptoManager.getIdentity() ?: return
        for (msgId in messageIds) {
            val payload = DeliveryAckPayload(originalMessageId = msgId)
            val frame = WireFrame(
                type = FrameType.ACK_READ,
                messageId = Ids.newId(),
                senderId = identity.deviceId,
                senderName = identity.displayName,
                destinationId = peerId,
                ttl = 6,
                payload = FrameCodec.encode(payload)
            )
            sendToPeer(peerId, frame)
        }
    }

    private suspend fun handleReadAck(frame: WireFrame) {
        val payload = runCatching { FrameCodec.decode<DeliveryAckPayload>(frame.payload ?: return) }.getOrElse { return }
        chatRepository.updateMessageStatus(payload.originalMessageId, MessageStatus.READ)
    }

    // -------------------- Send / routing helpers --------------------

    private suspend fun sendToPeer(peerId: String, frame: WireFrame): Boolean {
        val link = linksByPeer[peerId]
        if (link != null && link.isConnected) {
            val ok = link.send(frame)
            if (ok) return true
            linksByPeer.remove(peerId, link)
            refreshActivePeers()
        }

        // تلاش از طریق مسیریابی مش (اگر لینک مستقیم نداریم)
        val routeLinkId = meshRouter.getRoute(peerId)
        if (routeLinkId != null) {
            val routed = allConnectedLinks().firstOrNull { it.linkId == routeLinkId && it.isConnected }
            if (routed != null) {
                val ok = routed.send(frame)
                if (ok) {
                    // مسیر غیرمستقیم بود؛ وضعیت SENT همچنان معنی دارد (به hop بعدی رسید)
                    return true
                }
            }
        }

        // flood به همه لینک‌ها برای پیام‌های end-to-end (اگر peer ناشناخته است)
        // فقط برای پیام‌های مهم و با TTL>0
        if (!meshRouter.isLinkLocal(frame.type) && frame.ttl > 0) {
            val targets = allConnectedLinks().filter { it.isConnected }
            if (targets.isNotEmpty()) {
                var any = false
                for (t in targets) {
                    if (t.send(frame.copy(ttl = frame.ttl - 1))) any = true
                }
                return any
            }
        }

        return false
    }

    private suspend fun flushPendingMessages(peerId: String) {
        val pending = chatRepository.getPendingOutgoingForPeer(peerId)
        for (msg in pending) {
            if (msg.isFile) continue // فایل‌ها با مکانیزم جدا
            dispatchOutgoingChat(msg, peerId)
            delay(50)
        }
    }

    suspend fun retryPendingForPeer(peerId: String) {
        flushPendingMessages(peerId)
    }

    // -------------------- File transfer --------------------

    suspend fun sendFile(peerId: String, peerName: String, uri: android.net.Uri): String? {
        val identity = cryptoManager.getIdentity() ?: return null
        val offer = fileRepository.createOutgoingOffer(peerId, peerName, uri)
        // ثبت پیام در چت
        chatRepository.createOutgoingMessage(
            peerId = peerId,
            peerName = peerName,
            senderId = identity.deviceId,
            senderName = identity.displayName,
            body = "فایل: ${offer.fileName}",
            isFile = true,
            fileTransferId = offer.id
        )

        val payload = FileOfferPayload(
            transferId = offer.id,
            fileName = offer.fileName,
            mimeType = offer.mimeType,
            sizeBytes = offer.sizeBytes,
            sha256 = offer.sha256 ?: ""
        )
        val frame = WireFrame(
            type = FrameType.FILE_OFFER,
            messageId = Ids.newId(),
            senderId = identity.deviceId,
            senderName = identity.displayName,
            destinationId = peerId,
            ttl = 3,
            payload = FrameCodec.encode(payload)
        )
        sendToPeer(peerId, frame)
        return offer.id
    }

    private suspend fun handleFileOffer(frame: WireFrame) {
        val payload = runCatching { FrameCodec.decode<FileOfferPayload>(frame.payload ?: return) }.getOrElse { return }
        val peer = peerRepository.getPeer(frame.senderId)
        val peerName = frame.senderName ?: peer?.displayName ?: frame.senderId.take(8)
        fileRepository.createIncomingOffer(
            transferId = payload.transferId,
            peerId = frame.senderId,
            peerName = peerName,
            fileName = payload.fileName,
            mimeType = payload.mimeType,
            sizeBytes = payload.sizeBytes,
            sha256 = payload.sha256
        )
        chatRepository.saveIncomingMessage(
            messageId = "file-offer-${payload.transferId}",
            peerId = frame.senderId,
            peerName = peerName,
            senderId = frame.senderId,
            senderName = peerName,
            body = "فایل دریافتی: ${payload.fileName}",
            timestamp = frame.timestamp,
            isFile = true,
            fileTransferId = payload.transferId
        )
        // فعلاً پذیرش خودکار (می‌توان UI تأیید اضافه کرد)
        acceptFile(payload.transferId, frame.senderId)
    }

    private suspend fun acceptFile(transferId: String, peerId: String) {
        val identity = cryptoManager.getIdentity() ?: return
        val transfer = fileRepository.getById(transferId) ?: return
        val resumeFrom = if (transfer.bytesTransferred > 0) ((transfer.bytesTransferred / FILE_CHUNK_SIZE).toInt()) else 0
        val payload = FileAcceptPayload(transferId = transferId, resumeFromChunk = resumeFrom)
        val frame = WireFrame(
            type = FrameType.FILE_ACCEPT,
            messageId = Ids.newId(),
            senderId = identity.deviceId,
            senderName = identity.displayName,
            destinationId = peerId,
            ttl = 3,
            payload = FrameCodec.encode(payload)
        )
        fileRepository.updateProgress(transferId, FileTransferStatus.IN_PROGRESS, transfer.bytesTransferred, transfer.lastChunkIndex)
        sendToPeer(peerId, frame)
    }

    private suspend fun handleFileAccept(frame: WireFrame) {
        val payload = runCatching { FrameCodec.decode<FileAcceptPayload>(frame.payload ?: return) }.getOrElse { return }
        val transfer = fileRepository.getById(payload.transferId) ?: return
        fileRepository.updateProgress(payload.transferId, FileTransferStatus.IN_PROGRESS, transfer.bytesTransferred, payload.resumeFromChunk - 1)
        scope.launch {
            sendFileChunks(frame.senderId, payload.transferId, payload.resumeFromChunk)
        }
    }

    private suspend fun sendFileChunks(peerId: String, transferId: String, startChunk: Int) {
        val identity = cryptoManager.getIdentity() ?: return
        val transfer = fileRepository.getById(transferId) ?: return
        val file = fileRepository.getLocalFile(transfer)
        if (!file.exists()) {
            fileRepository.markFailed(transferId, "فایل محلی پیدا نشد")
            return
        }
        val totalSize = file.length()
        var chunkIndex = startChunk
        var offset = startChunk.toLong() * FILE_CHUNK_SIZE

        while (offset < totalSize) {
            val current = fileRepository.getById(transferId) ?: return
            if (current.status == FileTransferStatus.CANCELED.name || current.status == FileTransferStatus.FAILED.name) return

            val toRead = minOf(FILE_CHUNK_SIZE.toLong(), totalSize - offset).toInt()
            val bytes = fileRepository.readChunk(current, offset, toRead)
            if (bytes.isEmpty()) break

            val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            val isLast = (offset + bytes.size) >= totalSize
            val payload = FileChunkPayload(
                transferId = transferId,
                chunkIndex = chunkIndex,
                offset = offset,
                dataBase64 = b64,
                isLast = isLast
            )
            val frame = WireFrame(
                type = FrameType.FILE_CHUNK,
                messageId = Ids.newId(),
                senderId = identity.deviceId,
                senderName = identity.displayName,
                destinationId = peerId,
                ttl = 3,
                payload = FrameCodec.encode(payload)
            )
            val ok = sendToPeer(peerId, frame)
            if (!ok) {
                fileRepository.updateProgress(transferId, FileTransferStatus.PENDING, offset, chunkIndex - 1)
                // تلاش مجدد بعداً وقتی اتصال برگشت
                return
            }
            offset += bytes.size
            fileRepository.updateProgress(transferId, FileTransferStatus.IN_PROGRESS, offset, chunkIndex)
            chunkIndex++
            // کنترل نرخ ساده برای بلوتوث/شبکه‌های کند
            delay(10)
        }

        // ارسال COMPLETE
        val completePayload = FileCompletePayload(transferId = transferId, sha256 = transfer.sha256 ?: "")
        val completeFrame = WireFrame(
            type = FrameType.FILE_COMPLETE,
            messageId = Ids.newId(),
            senderId = identity.deviceId,
            senderName = identity.displayName,
            destinationId = peerId,
            ttl = 3,
            payload = FrameCodec.encode(completePayload)
        )
        sendToPeer(peerId, completeFrame)
    }

    private suspend fun handleFileChunk(frame: WireFrame) {
        val payload = runCatching { FrameCodec.decode<FileChunkPayload>(frame.payload ?: return) }.getOrElse { return }
        val transfer = fileRepository.getById(payload.transferId) ?: return
        if (transfer.status == FileTransferStatus.CANCELED.name) return

        val bytes = try {
            android.util.Base64.decode(payload.dataBase64, android.util.Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.w(TAG, "bad chunk base64: ${e.message}")
            return
        }
        fileRepository.writeChunk(transfer, payload.offset, bytes)
        val newBytes = payload.offset + bytes.size
        fileRepository.updateProgress(
            payload.transferId,
            FileTransferStatus.IN_PROGRESS,
            newBytes,
            payload.chunkIndex
        )

        // ACK هر چند چانک یکبار (برای کاهش overhead)
        if (payload.isLast || payload.chunkIndex % 10 == 0) {
            val identity = cryptoManager.getIdentity() ?: return
            val ack = FileChunkAckPayload(transferId = payload.transferId, nextChunkIndex = payload.chunkIndex + 1)
            val ackFrame = WireFrame(
                type = FrameType.FILE_CHUNK_ACK,
                messageId = Ids.newId(),
                senderId = identity.deviceId,
                senderName = identity.displayName,
                destinationId = frame.senderId,
                ttl = 3,
                payload = FrameCodec.encode(ack)
            )
            sendToPeer(frame.senderId, ackFrame)
        }
    }

    private suspend fun handleFileChunkAck(frame: WireFrame) {
        // می‌توان برای UI سرعت/پیشرفت دقیق‌تر استفاده کرد؛ در این MVP پیشرفت سمت فرستنده با write loop به‌روز می‌شود.
    }

    private suspend fun handleFileComplete(frame: WireFrame) {
        val payload = runCatching { FrameCodec.decode<FileCompletePayload>(frame.payload ?: return) }.getOrElse { return }
        val transfer = fileRepository.getById(payload.transferId) ?: return
        val ok = fileRepository.verifySha256(transfer)
        if (ok) {
            fileRepository.markCompleted(payload.transferId)
        } else {
            fileRepository.markFailed(payload.transferId, "خطای یکپارچگی فایل (SHA-256)")
        }
    }

    private suspend fun handleFileReject(frame: WireFrame) {
        val payload = runCatching { FrameCodec.decode<FileRejectPayload>(frame.payload ?: return) }.getOrElse { return }
        fileRepository.markFailed(payload.transferId, payload.reason ?: "رد شد")
    }

    private suspend fun handleFileCancel(frame: WireFrame) {
        val payload = runCatching { FrameCodec.decode<FileCancelPayload>(frame.payload ?: return) }.getOrElse { return }
        fileRepository.markCanceled(payload.transferId)
    }

    suspend fun cancelFileTransfer(transferId: String, peerId: String) {
        val identity = cryptoManager.getIdentity() ?: return
        fileRepository.markCanceled(transferId)
        val payload = FileCancelPayload(transferId = transferId, reason = "لغو توسط کاربر")
        val frame = WireFrame(
            type = FrameType.FILE_CANCEL,
            messageId = Ids.newId(),
            senderId = identity.deviceId,
            senderName = identity.displayName,
            destinationId = peerId,
            ttl = 3,
            payload = FrameCodec.encode(payload)
        )
        sendToPeer(peerId, frame)
    }

    // -------------------- Utilities --------------------

    private fun aad(senderId: String, destinationId: String, messageId: String): String {
        return "$senderId|$destinationId|$messageId"
    }

    private fun defaultDeviceName(): String {
        val model = Build.MODEL ?: "Android"
        return "کاربر ${model.take(16)}"
    }

    fun getLocalIdentity(): CryptoManager.Identity? = cryptoManager.getIdentity()

    fun getPendingApprovals(): List<PendingApproval> = pendingApproval.values.toList()

    suspend fun flushAllPending() {
        val pending = chatRepository.getAllPendingOutgoing()
        val grouped = pending.groupBy { it.conversationPeerId }
        for ((peerId, _) in grouped) {
            flushPendingMessages(peerId)
        }
    }
}
