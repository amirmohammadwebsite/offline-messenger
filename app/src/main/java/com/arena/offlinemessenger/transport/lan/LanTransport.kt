package com.arena.offlinemessenger.transport.lan

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.arena.offlinemessenger.domain.model.TransportType
import com.arena.offlinemessenger.transport.api.IncomingFrame
import com.arena.offlinemessenger.transport.api.LinkEvent
import com.arena.offlinemessenger.transport.api.WireFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * ترنسپورت TCP روی شبکه محلی (Wi-Fi مشترک یا هات‌اسپات).
 * کشف دستگاه‌ها با NSD انجام می‌شود.
 */
class LanTransport(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    companion object {
        private const val TAG = "LanTransport"
        const val SERVICE_TYPE = "_offlinemsg._tcp."
        const val SERVICE_NAME_PREFIX = "omsg_"
    }

    private val nsdManager: NsdManager by lazy {
        context.getSystemService(Context.NSD_SERVICE) as NsdManager
    }
    private val wifiManager: WifiManager by lazy {
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    }

    private var multicastLock: WifiManager.MulticastLock? = null
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var registeredServiceName: String? = null

    private val links = ConcurrentHashMap<String, TcpPeerLink>() // key = linkId
    private val endpointLinks = ConcurrentHashMap<String, String>() // endpoint -> linkId
    private val resolveMutex = Mutex()

    private val _incoming = MutableSharedFlow<IncomingFrame>(extraBufferCapacity = 256)
    val incoming: SharedFlow<IncomingFrame> = _incoming

    private val _events = MutableSharedFlow<LinkEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<LinkEvent> = _events

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering

    private val _localPort = MutableStateFlow(0)
    val localPort: StateFlow<Int> = _localPort

    private val _discoveredEndpoints = MutableStateFlow<Map<String, DiscoveredEndpoint>>(emptyMap())
    val discoveredEndpoints: StateFlow<Map<String, DiscoveredEndpoint>> = _discoveredEndpoints

    data class DiscoveredEndpoint(
        val host: String,
        val port: Int,
        val serviceName: String,
        val deviceId: String?,
        val displayName: String?,
        val lastSeen: Long = System.currentTimeMillis()
    )

    @Volatile
    private var localDeviceId: String = ""
    @Volatile
    private var localDisplayName: String = ""

    fun start(localDeviceId: String, localDisplayName: String) {
        this.localDeviceId = localDeviceId
        this.localDisplayName = localDisplayName
        if (_isRunning.value) return
        startServer()
        registerService()
        _isRunning.value = true
    }

    fun stop() {
        stopDiscovery()
        unregisterService()
        stopServer()
        links.values.forEach { it.close() }
        links.clear()
        endpointLinks.clear()
        _discoveredEndpoints.value = emptyMap()
        _isRunning.value = false
    }

    fun startDiscovery() {
        if (_isDiscovering.value) return
        acquireMulticastLock()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                Log.i(TAG, "NSD discovery started")
                _isDiscovering.value = true
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                val name = serviceInfo.serviceName ?: return
                if (name == registeredServiceName) return
                if (!name.startsWith(SERVICE_NAME_PREFIX)) return
                resolveService(serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                Log.i(TAG, "NSD service lost: ${serviceInfo.serviceName}")
                val name = serviceInfo.serviceName ?: return
                _discoveredEndpoints.value = _discoveredEndpoints.value - name
            }

            override fun onDiscoveryStopped(serviceType: String) {
                Log.i(TAG, "NSD discovery stopped")
                _isDiscovering.value = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "NSD start discovery failed: $errorCode")
                _isDiscovering.value = false
                try { nsdManager.stopServiceDiscovery(this) } catch (_: Exception) {}
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "NSD stop discovery failed: $errorCode")
                try { nsdManager.stopServiceDiscovery(this) } catch (_: Exception) {}
            }
        }
        discoveryListener = listener
        try {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.e(TAG, "discoverServices error: ${e.message}")
            _isDiscovering.value = false
        }
    }

    fun stopDiscovery() {
        val listener = discoveryListener ?: return
        discoveryListener = null
        try {
            nsdManager.stopServiceDiscovery(listener)
        } catch (_: Exception) {
        }
        releaseMulticastLock()
        _isDiscovering.value = false
    }

    fun getConnectedLinks(): List<TcpPeerLink> = links.values.filter { it.isConnected }.toList()

    fun getLinkByPeerId(peerId: String): TcpPeerLink? = links.values.firstOrNull { it.peerId == peerId && it.isConnected }

    suspend fun connectTo(host: String, port: Int, transportType: TransportType = TransportType.WIFI_LAN): TcpPeerLink? {
        val endpoint = "$host:$port"
        endpointLinks[endpoint]?.let { existingId ->
            links[existingId]?.let { if (it.isConnected) return it }
        }
        return withContext(Dispatchers.IO) {
            try {
                val socket = Socket()
                socket.connect(InetSocketAddress(host, port), 5000)
                socket.tcpNoDelay = true
                socket.keepAlive = true
                val link = TcpPeerLink(socket, transportType, endpoint)
                registerLink(link)
                startReadLoop(link)
                _events.emit(LinkEvent(LinkEvent.Type.CONNECTED, link))
                link
            } catch (e: Exception) {
                Log.w(TAG, "connectTo $endpoint failed: ${e.message}")
                null
            }
        }
    }

    suspend fun connectToDiscovered(serviceName: String): TcpPeerLink? {
        val ep = _discoveredEndpoints.value[serviceName] ?: return null
        return connectTo(ep.host, ep.port)
    }

    private fun startServer() {
        if (serverSocket != null) return
        try {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress("0.0.0.0", 0))
            serverSocket = ss
            _localPort.value = ss.localPort
            Log.i(TAG, "TCP server started on port ${ss.localPort}")
            acceptJob = scope.launch {
                while (isActive) {
                    try {
                        val socket = ss.accept()
                        socket.tcpNoDelay = true
                        socket.keepAlive = true
                        val link = TcpPeerLink(socket, TransportType.WIFI_LAN, socket.remoteSocketAddress?.toString() ?: "incoming")
                        registerLink(link)
                        startReadLoop(link)
                        _events.emit(LinkEvent(LinkEvent.Type.CONNECTED, link))
                    } catch (e: Exception) {
                        if (isActive) Log.w(TAG, "accept error: ${e.message}")
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "startServer failed: ${e.message}")
        }
    }

    private fun stopServer() {
        acceptJob?.cancel()
        acceptJob = null
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        _localPort.value = 0
    }

    private fun registerLink(link: TcpPeerLink) {
        links[link.linkId] = link
        endpointLinks[link.remoteEndpoint] = link.linkId
    }

    private fun removeLink(link: TcpPeerLink) {
        links.remove(link.linkId)
        endpointLinks.entries.removeIf { it.value == link.linkId }
    }

    private fun startReadLoop(link: TcpPeerLink) {
        scope.launch {
            try {
                while (isActive && link.isConnected) {
                    val frame = withContext(Dispatchers.IO) { link.readFrame() } ?: break
                    // peerId را بعد از hello ست می‌کنیم
                    if (link.peerId == null) link.peerId = frame.senderId
                    _incoming.emit(IncomingFrame(frame, link))
                }
            } catch (e: Exception) {
                Log.w(TAG, "read loop ended for ${link.remoteEndpoint}: ${e.message}")
            } finally {
                removeLink(link)
                link.close()
                _events.emit(LinkEvent(LinkEvent.Type.DISCONNECTED, link))
            }
        }
    }

    private fun registerService() {
        val port = _localPort.value
        if (port <= 0) return
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = SERVICE_NAME_PREFIX + localDeviceId.replace("-", "").take(12)
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttribute("v", "1")
            setAttribute("id", localDeviceId)
            setAttribute("name", sanitizeTxt(localDisplayName))
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                registeredServiceName = info.serviceName
                Log.i(TAG, "NSD registered: ${info.serviceName}")
            }
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD registration failed: $errorCode")
            }
            override fun onServiceUnregistered(arg0: NsdServiceInfo) {
                Log.i(TAG, "NSD unregistered")
            }
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD unregistration failed: $errorCode")
            }
        }
        registrationListener = listener
        try {
            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.e(TAG, "registerService error: ${e.message}")
        }
    }

    private fun unregisterService() {
        val listener = registrationListener ?: return
        registrationListener = null
        try { nsdManager.unregisterService(listener) } catch (_: Exception) {}
        registeredServiceName = null
    }

    private fun resolveService(serviceInfo: NsdServiceInfo) {
        // NSD resolve باید سریال شود (محدودیت Android). از callback + delay ساده استفاده می‌کنیم.
        scope.launch {
            resolveMutex.withLock {
                val ok = resolveServiceOnce(serviceInfo)
                if (!ok) {
                    delay(600)
                    resolveServiceOnce(serviceInfo)
                }
                // کمی فاصله برای جلوگیری از FAILURE_ALREADY_ACTIVE
                delay(300)
            }
        }
    }

    private suspend fun resolveServiceOnce(serviceInfo: NsdServiceInfo): Boolean {
        return kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            val listener = object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "resolve failed: $errorCode for ${info.serviceName}")
                    if (cont.isActive) cont.resume(false) {}
                }
                override fun onServiceResolved(info: NsdServiceInfo) {
                    val host = info.host?.hostAddress
                    val port = info.port
                    val name = info.serviceName ?: ""
                    val deviceId = info.attributes["id"]?.let { String(it, Charsets.UTF_8) }
                    val displayName = info.attributes["name"]?.let { String(it, Charsets.UTF_8) }
                    if (host != null && deviceId != localDeviceId) {
                        val ep = DiscoveredEndpoint(
                            host = host,
                            port = port,
                            serviceName = name,
                            deviceId = deviceId,
                            displayName = displayName
                        )
                        _discoveredEndpoints.value = _discoveredEndpoints.value + (name to ep)
                        Log.i(TAG, "resolved $name -> $host:$port ($displayName)")
                    }
                    if (cont.isActive) cont.resume(true) {}
                }
            }
            try {
                @Suppress("DEPRECATION")
                nsdManager.resolveService(serviceInfo, listener)
            } catch (e: Exception) {
                Log.w(TAG, "resolve exception: ${e.message}")
                if (cont.isActive) cont.resume(false) {}
            }
        }
    }

    private fun acquireMulticastLock() {
        if (multicastLock != null) return
        try {
            multicastLock = wifiManager.createMulticastLock("offline_messenger_mdns").apply {
                setReferenceCounted(true)
                acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "multicast lock failed: ${e.message}")
        }
    }

    private fun releaseMulticastLock() {
        try {
            multicastLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        multicastLock = null
    }

    private fun sanitizeTxt(value: String): String {
        // NSD TXT values should be short and simple
        return value.take(40).replace(Regex("[^\\p{L}\\p{N}_\\- .]"), "_")
    }

    fun shutdown() {
        stop()
        scope.cancel()
    }
}
