package com.arena.offlinemessenger.transport.lan

import android.util.Log
import com.arena.offlinemessenger.domain.model.TransportType
import com.arena.offlinemessenger.transport.api.FrameCodec
import com.arena.offlinemessenger.transport.api.PeerLink
import com.arena.offlinemessenger.transport.api.WireFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class TcpPeerLink(
    private val socket: Socket,
    override val transportType: TransportType = TransportType.WIFI_LAN,
    override val remoteEndpoint: String = socket.remoteSocketAddress?.toString() ?: "unknown",
    @Volatile override var peerId: String? = null
) : PeerLink {

    override val linkId: String = UUID.randomUUID().toString()
    private val closed = AtomicBoolean(false)
    private val output = BufferedOutputStream(socket.getOutputStream())
    val input = BufferedInputStream(socket.getInputStream())

    override val isConnected: Boolean
        get() = !closed.get() && socket.isConnected && !socket.isClosed

    override suspend fun send(frame: WireFrame): Boolean = withContext(Dispatchers.IO) {
        try {
            FrameCodec.writeFrame(output, frame)
            true
        } catch (e: Exception) {
            Log.w(TAG, "send failed to $remoteEndpoint: ${e.message}")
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
        private const val TAG = "TcpPeerLink"
    }
}
