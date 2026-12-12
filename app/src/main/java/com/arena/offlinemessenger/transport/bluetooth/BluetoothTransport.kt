package com.arena.offlinemessenger.transport.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import com.arena.offlinemessenger.transport.api.IncomingFrame
import com.arena.offlinemessenger.transport.api.LinkEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * ترنسپورت بلوتوث کلاسیک (RFCOMM).
 *
 * محدودیت‌ها:
 * - نیاز به مجوزهای BLUETOOTH_* و در برخی نسخه‌ها LOCATION.
 * - جفت‌سازی سیستم‌عامل ممکن است لازم باشد.
 * - پهنای باند کمتر از وای‌فای است.
 */
class BluetoothTransport(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    companion object {
        private const val TAG = "BluetoothTransport"
        // UUID ثابت سرویس (باید در هر دو طرف یکسان باشد)
        val SERVICE_UUID: UUID = UUID.fromString("7f6d1a60-8f7a-4e4a-9a2f-2d6d2a1b0c01")
        const val SERVICE_NAME = "OfflineMessenger"
    }

    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private var serverSocket: BluetoothServerSocket? = null
    private var acceptJob: Job? = null
    private var receiverRegistered = false

    private val links = ConcurrentHashMap<String, BluetoothPeerLink>()

    private val _incoming = MutableSharedFlow<IncomingFrame>(extraBufferCapacity = 256)
    val incoming: SharedFlow<IncomingFrame> = _incoming

    private val _events = MutableSharedFlow<LinkEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<LinkEvent> = _events

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering

    private val _discoveredDevices = MutableStateFlow<Map<String, BtDeviceInfo>>(emptyMap())
    val discoveredDevices: StateFlow<Map<String, BtDeviceInfo>> = _discoveredDevices

    data class BtDeviceInfo(
        val address: String,
        val name: String?,
        val bonded: Boolean,
        val lastSeen: Long = System.currentTimeMillis()
    )

    fun isSupported(): Boolean = adapter != null
    fun isEnabled(): Boolean = adapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun start() {
        if (!isSupported() || !isEnabled()) {
            Log.w(TAG, "Bluetooth not available/enabled")
            return
        }
        if (_isRunning.value) return
        startServer()
        registerReceiver()
        refreshBondedDevices()
        _isRunning.value = true
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        stopDiscovery()
        unregisterReceiver()
        stopServer()
        links.values.forEach { it.close() }
        links.clear()
        _isRunning.value = false
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery() {
        val a = adapter ?: return
        if (!a.isEnabled) return
        try {
            if (a.isDiscovering) a.cancelDiscovery()
            refreshBondedDevices()
            val started = a.startDiscovery()
            _isDiscovering.value = started
            Log.i(TAG, "BT discovery started=$started")
        } catch (e: SecurityException) {
            Log.w(TAG, "startDiscovery permission denied: ${e.message}")
        } catch (e: Exception) {
            Log.w(TAG, "startDiscovery error: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        try {
            if (adapter?.isDiscovering == true) adapter?.cancelDiscovery()
        } catch (_: Exception) {}
        _isDiscovering.value = false
    }

    @SuppressLint("MissingPermission")
    suspend fun connectTo(address: String): BluetoothPeerLink? = withContext(Dispatchers.IO) {
        val a = adapter ?: return@withContext null
        try {
            if (a.isDiscovering) a.cancelDiscovery()
            val device = a.getRemoteDevice(address)
            connectToDevice(device)
        } catch (e: SecurityException) {
            Log.w(TAG, "connectTo permission denied: ${e.message}")
            null
        } catch (e: Exception) {
            Log.w(TAG, "connectTo $address failed: ${e.message}")
            null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun connectToDevice(device: BluetoothDevice): BluetoothPeerLink? {
        // ابتدا سوکت امن، سپس در صورت شکست سوکت ناامن (برای سازگاری بیشتر)
        val socket = try {
            device.createRfcommSocketToServiceRecord(SERVICE_UUID)
        } catch (e: Exception) {
            Log.w(TAG, "createRfcomm failed: ${e.message}")
            try {
                device.createInsecureRfcommSocketToServiceRecord(SERVICE_UUID)
            } catch (e2: Exception) {
                Log.w(TAG, "createInsecureRfcomm failed: ${e2.message}")
                null
            }
        } ?: return null

        return try {
            socket.connect()
            val link = BluetoothPeerLink(socket, device.address)
            links[link.linkId] = link
            startReadLoop(link)
            _events.emit(LinkEvent(LinkEvent.Type.CONNECTED, link))
            Log.i(TAG, "Connected to ${device.address}")
            link
        } catch (e: Exception) {
            Log.w(TAG, "socket.connect failed: ${e.message}")
            try { socket.close() } catch (_: Exception) {}
            // تلاش fallback با reflection (برخی گوشی‌های قدیمی)
            tryFallbackConnect(device)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun tryFallbackConnect(device: BluetoothDevice): BluetoothPeerLink? {
        return try {
            val method = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
            val socket = method.invoke(device, 1) as android.bluetooth.BluetoothSocket
            socket.connect()
            val link = BluetoothPeerLink(socket, device.address)
            links[link.linkId] = link
            startReadLoop(link)
            _events.emit(LinkEvent(LinkEvent.Type.CONNECTED, link))
            Log.i(TAG, "Fallback connected to ${device.address}")
            link
        } catch (e: Exception) {
            Log.w(TAG, "fallback connect failed: ${e.message}")
            null
        }
    }

    fun getConnectedLinks(): List<BluetoothPeerLink> = links.values.filter { it.isConnected }.toList()
    fun getLinkByPeerId(peerId: String): BluetoothPeerLink? = links.values.firstOrNull { it.peerId == peerId && it.isConnected }

    @SuppressLint("MissingPermission")
    private fun startServer() {
        val a = adapter ?: return
        try {
            val server = try {
                a.listenUsingRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID)
            } catch (e: Exception) {
                Log.w(TAG, "secure listen failed, trying insecure: ${e.message}")
                a.listenUsingInsecureRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID)
            }
            serverSocket = server
            acceptJob = scope.launch {
                while (isActive) {
                    try {
                        val socket = server.accept() ?: break
                        val link = BluetoothPeerLink(socket, socket.remoteDevice?.address ?: "bt-unknown")
                        links[link.linkId] = link
                        startReadLoop(link)
                        _events.emit(LinkEvent(LinkEvent.Type.CONNECTED, link))
                    } catch (e: Exception) {
                        if (isActive) Log.w(TAG, "BT accept error: ${e.message}")
                        break
                    }
                }
            }
            Log.i(TAG, "BT server started")
        } catch (e: SecurityException) {
            Log.w(TAG, "BT server permission denied: ${e.message}")
        } catch (e: Exception) {
            Log.w(TAG, "BT server start failed: ${e.message}")
        }
    }

    private fun stopServer() {
        acceptJob?.cancel()
        acceptJob = null
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
    }

    private fun startReadLoop(link: BluetoothPeerLink) {
        scope.launch {
            try {
                while (isActive && link.isConnected) {
                    val frame = withContext(Dispatchers.IO) { link.readFrame() } ?: break
                    if (link.peerId == null) link.peerId = frame.senderId
                    _incoming.emit(IncomingFrame(frame, link))
                }
            } catch (e: Exception) {
                Log.w(TAG, "BT read loop ended: ${e.message}")
            } finally {
                links.remove(link.linkId)
                link.close()
                _events.emit(LinkEvent(LinkEvent.Type.DISCONNECTED, link))
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun refreshBondedDevices() {
        try {
            val bonded = adapter?.bondedDevices ?: return
            val map = _discoveredDevices.value.toMutableMap()
            for (d in bonded) {
                map[d.address] = BtDeviceInfo(address = d.address, name = d.name, bonded = true)
            }
            _discoveredDevices.value = map
        } catch (e: SecurityException) {
            Log.w(TAG, "bonded devices permission denied: ${e.message}")
        }
    }

    private val receiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    device?.let {
                        val info = BtDeviceInfo(
                            address = it.address,
                            name = try { it.name } catch (_: SecurityException) { null },
                            bonded = try { it.bondState == BluetoothDevice.BOND_BONDED } catch (_: SecurityException) { false }
                        )
                        _discoveredDevices.value = _discoveredDevices.value + (it.address to info)
                    }
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    _isDiscovering.value = false
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_OFF) {
                        _isDiscovering.value = false
                    }
                }
            }
        }
    }

    private fun registerReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        receiverRegistered = true
    }

    private fun unregisterReceiver() {
        if (!receiverRegistered) return
        try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
        receiverRegistered = false
    }
}
