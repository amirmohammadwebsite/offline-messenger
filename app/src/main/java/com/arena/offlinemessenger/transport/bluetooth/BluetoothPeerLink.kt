package com.arena.offlinemessenger.transport.bluetooth

import android.bluetooth.BluetoothSocket
import android.util.Log
import com.arena.offlinemessenger.domain.model.TransportType
import com.arena.offlinemessenger.transport.api.FrameCodec
import com.arena.offlinemessenger.transport.api.PeerLink
import com.arena.offlinemessenger.transport.api.WireFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class BluetoothPeerLink(
    private val socket: BluetoothSocket,
    override val remoteEndpoint: String,
    @Volatile override var peerId: String? = null
) : PeerLink {
    override val linkId: String = UUID.randomUUID().toString()
    override val transportType: TransportType = TransportType.BLUETOOTH
    private val closed = AtomicBoolean(false)
    private val output = BufferedOutputStream(socket.outputStream)
    val input = BufferedInputStream(socket.inputStream)

    override val isConnected: Boolean
        get() = !closed.get() && socket.isConnected

    override suspend fun send(frame: WireFrame): Boolean = withContext(Dispatchers.IO) {
        try {
            FrameCodec.writeFrame(output, frame)
            true
        } catch (e: Exception) {
            Log.w(TAG, "BT send failed: ${e.message}")
            close()
            false
        }
    }

    fun readFrame(): WireFrame? = FrameCodec.readFrame(input)

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    companion object {
        private const val TAG = "BtPeerLink"
    }
}
