package com.arena.offlinemessenger.transport.wifidirect

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.NetworkInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pDeviceList
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import android.util.Log
import com.arena.offlinemessenger.domain.model.TransportType
import com.arena.offlinemessenger.transport.api.IncomingFrame
import com.arena.offlinemessenger.transport.api.LinkEvent
import com.arena.offlinemessenger.transport.lan.TcpPeerLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * ترنسپورت Wi-Fi Direct (P2P).
 *
 * جریان:
 * 1) discoverPeers() دستگاه‌های اطراف را پیدا می‌کند.
 * 2) connect(deviceAddress) اتصال را شروع می‌کند (ممکن است دیالوگ سیستم نمایش داده شود).
 * 3) پس از تشکیل گروه، GO سرور TCP روی پورت ثابت باز می‌کند و کلاینت وصل می‌شود.
 * 4) سپس فریم‌های همان پروتکل WireFrame روی TCP ردوبدل می‌شوند.
 *
 * محدودیت‌ها:
 * - در برخی دستگاه‌ها هم‌زمانی با وای‌فای عادی محدود است.
 * - نیاز به مجوز NEARBY_WIFI_DEVICES (اندروید 13+) یا LOCATION (قدیمی‌تر).
 * - کیفیت پشتیبانی بین برندها متفاوت است.
 */
class WifiDirectTransport(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    companion object {
        private const val TAG = "WifiDirectTransport"
        private const val GO_PORT = 8988
    }

    private val manager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null
    private var receiver: BroadcastReceiver? = null
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val links = ConcurrentHashMap<String, TcpPeerLink>()

    private val _incoming = MutableSharedFlow<IncomingFrame>(extraBufferCapacity = 256)
    val incoming: SharedFlow<IncomingFrame> = _incoming

    private val _events = MutableSharedFlow<LinkEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<LinkEvent> = _events

    private val _peers = MutableStateFlow<List<WifiP2pDeviceInfo>>(emptyList())
    val peers: StateFlow<List<WifiP2pDeviceInfo>> = _peers

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering

    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled

    private val _connectionInfo = MutableStateFlow<String?>(null)
    val connectionInfo: StateFlow<String?> = _connectionInfo

    data class WifiP2pDeviceInfo(
        val deviceAddress: String,
        val deviceName: String,
        val status: Int,
        val primaryDeviceType: String?
    )

    fun isSupported(): Boolean = manager != null

    fun initialize() {
        val m = manager ?: return
        if (channel != null) return
        channel = m.initialize(context, Looper.getMainLooper()) {
            Log.w(TAG, "Wi-Fi Direct channel disconnected")
            channel = null
        }
        registerReceiver()
    }

    fun shutdown() {
        stopDiscovery()
        unregisterReceiver()
        stopServer()
        links.values.forEach { it.close() }
        links.clear()
        try {
            channel?.also { ch -> manager?.removeGroup(ch, null) }
        } catch (_: Exception) {}
        channel = null
    }

    @SuppressLint("MissingPermission")
    fun discoverPeers() {
        val m = manager ?: return
        val ch = channel ?: return
        initialize()
        try {
            m.discoverPeers(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    Log.i(TAG, "Wi-Fi Direct discovery started")
                    _isDiscovering.value = true
                }

                override fun onFailure(reason: Int) {
                    Log.w(TAG, "Wi-Fi Direct discovery failed: $reason")
                    _isDiscovering.value = false
                }
            })
        } catch (e: SecurityException) {
            Log.w(TAG, "discoverPeers permission denied: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        val m = manager ?: return
        val ch = channel ?: return
        try {
            m.stopPeerDiscovery(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { _isDiscovering.value = false }
                override fun onFailure(reason: Int) { _isDiscovering.value = false }
            })
        } catch (_: Exception) {
            _isDiscovering.value = false
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(deviceAddress: String) {
        val m = manager ?: return
        val ch = channel ?: return
        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
            // groupOwnerIntent: 0 یعنی ترجیح می‌دهیم کلاینت باشیم (انعطاف‌پذیرتر)
            groupOwnerIntent = 0
        }
        try {
            m.connect(ch, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    Log.i(TAG, "Wi-Fi Direct connect initiated to $deviceAddress")
                }
                override fun onFailure(reason: Int) {
                    Log.w(TAG, "Wi-Fi Direct connect failed: $reason")
                    scope.launch { _events.emit(LinkEvent(LinkEvent.Type.ERROR, DummyLink("wifi-direct", deviceAddress), "اتصال Wi-Fi Direct ناموفق بود (code=$reason)")) }
                }
            })
        } catch (e: SecurityException) {
            Log.w(TAG, "connect permission denied: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        val m = manager ?: return
        val ch = channel ?: return
        try {
            m.removeGroup(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { Log.i(TAG, "Wi-Fi Direct group removed") }
                override fun onFailure(reason: Int) { Log.w(TAG, "removeGroup failed: $reason") }
            })
        } catch (_: Exception) {}
        stopServer()
        links.values.forEach { it.close() }
        links.clear()
    }

    fun getConnectedLinks(): List<TcpPeerLink> = links.values.filter { it.isConnected }.toList()

    @SuppressLint("MissingPermission")
    private fun requestPeers() {
        val m = manager ?: return
        val ch = channel ?: return
        try {
            m.requestPeers(ch) { list: WifiP2pDeviceList? ->
                val devices = list?.deviceList?.map {
                    WifiP2pDeviceInfo(
                        deviceAddress = it.deviceAddress,
                        deviceName = it.deviceName ?: "Unknown",
                        status = it.status,
                        primaryDeviceType = it.primaryDeviceType
                    )
                } ?: emptyList()
                _peers.value = devices
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "requestPeers permission denied: ${e.message}")
        }
    }

    private fun onConnectionInfoAvailable(info: WifiP2pInfo) {
        _connectionInfo.value = "groupFormed=${info.groupFormed} isOwner=${info.isGroupOwner} go=${info.groupOwnerAddress?.hostAddress}"
        if (!info.groupFormed) return
        if (info.isGroupOwner) {
            startGroupOwnerServer()
        } else {
            val host = info.groupOwnerAddress?.hostAddress ?: return
            scope.launch {
                // کمی صبر تا سرور GO آماده شود
                delay(800)
                connectToGroupOwner(host)
            }
        }
    }

    private fun startGroupOwnerServer() {
        if (serverSocket != null) return
        scope.launch(Dispatchers.IO) {
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress("0.0.0.0", GO_PORT))
                serverSocket = ss
                Log.i(TAG, "Wi-Fi Direct GO server started on $GO_PORT")
                acceptJob = scope.launch {
                    while (isActive) {
                        try {
                            val socket = ss.accept()
                            socket.tcpNoDelay = true
                            val link = TcpPeerLink(socket, TransportType.WIFI_DIRECT, socket.remoteSocketAddress?.toString() ?: "p2p-client")
                            registerAndRead(link)
                        } catch (e: Exception) {
                            if (isActive) Log.w(TAG, "P2P accept error: ${e.message}")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "GO server failed: ${e.message}")
            }
        }
    }

    private suspend fun connectToGroupOwner(host: String) {
        withContext(Dispatchers.IO) {
            try {
                val socket = Socket()
                socket.connect(InetSocketAddress(host, GO_PORT), 5000)
                socket.tcpNoDelay = true
                val link = TcpPeerLink(socket, TransportType.WIFI_DIRECT, "$host:$GO_PORT")
                registerAndRead(link)
            } catch (e: Exception) {
                Log.w(TAG, "connectToGroupOwner failed: ${e.message}")
                _events.emit(LinkEvent(LinkEvent.Type.ERROR, DummyLink("wifi-direct", "$host:$GO_PORT"), "اتصال به Group Owner ناموفق بود"))
            }
        }
    }

    private fun registerAndRead(link: TcpPeerLink) {
        links[link.linkId] = link
        scope.launch {
            _events.emit(LinkEvent(LinkEvent.Type.CONNECTED, link))
            try {
                while (isActive && link.isConnected) {
                    val frame = withContext(Dispatchers.IO) { link.readFrame() } ?: break
                    if (link.peerId == null) link.peerId = frame.senderId
                    _incoming.emit(IncomingFrame(frame, link))
                }
            } catch (e: Exception) {
                Log.w(TAG, "P2P read loop ended: ${e.message}")
            } finally {
                links.remove(link.linkId)
                link.close()
                _events.emit(LinkEvent(LinkEvent.Type.DISCONNECTED, link))
            }
        }
    }

    private fun stopServer() {
        acceptJob?.cancel()
        acceptJob = null
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
    }

    private fun registerReceiver() {
        if (receiver != null) return
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                        val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                        _isEnabled.value = state == WifiP2pManager.WIFI_P2P_STATE_ENABLED
                    }
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                        requestPeers()
                    }
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                        val networkInfo: NetworkInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
                        }
                        if (networkInfo?.isConnected == true) {
                            val m = manager ?: return
                            val ch = channel ?: return
                            @Suppress("DEPRECATION")
                            m.requestConnectionInfo(ch) { info -> onConnectionInfoAvailable(info) }
                        } else {
                            _connectionInfo.value = null
                        }
                    }
                    WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> {
                        // می‌توان نام دستگاه خود را به‌روز کرد
                    }
                }
            }
        }
        receiver = r
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(r, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(r, filter)
        }
    }

    private fun unregisterReceiver() {
        val r = receiver ?: return
        receiver = null
        try { context.unregisterReceiver(r) } catch (_: Exception) {}
    }
}

/**
 * لینک ساختگی فقط برای گزارش خطا در رویدادها.
 */
private class DummyLink(
    override val linkId: String,
    override val remoteEndpoint: String
) : com.arena.offlinemessenger.transport.api.PeerLink {
    override val peerId: String? = null
    override val transportType: TransportType = TransportType.WIFI_DIRECT
    override val isConnected: Boolean = false
    override suspend fun send(frame: com.arena.offlinemessenger.transport.api.WireFrame): Boolean = false
    override fun close() {}
}
