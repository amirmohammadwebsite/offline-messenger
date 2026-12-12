package com.arena.offlinemessenger.transport.api

import com.arena.offlinemessenger.domain.model.TransportType

interface PeerLink {
    val linkId: String
    val peerId: String?
    val transportType: TransportType
    val remoteEndpoint: String
    val isConnected: Boolean
    suspend fun send(frame: WireFrame): Boolean
    fun close()
}

data class IncomingFrame(
    val frame: WireFrame,
    val link: PeerLink
)

data class LinkEvent(
    val type: Type,
    val link: PeerLink,
    val message: String? = null
) {
    enum class Type { CONNECTED, DISCONNECTED, ERROR }
}
