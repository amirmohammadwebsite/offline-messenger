package com.arena.offlinemessenger.data.repository

import com.arena.offlinemessenger.core.util.TimeUtils
import com.arena.offlinemessenger.data.db.AppDatabase
import com.arena.offlinemessenger.data.db.PeerEntity
import com.arena.offlinemessenger.domain.model.TransportType
import com.arena.offlinemessenger.domain.model.TrustedDevice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class PeerRepository(private val db: AppDatabase) {
    private val peerDao = db.peerDao()

    fun observeTrustedDevices(): Flow<List<TrustedDevice>> =
        peerDao.observeTrusted().map { list -> list.map { it.toTrustedDevice() } }

    fun observeAllPeers(): Flow<List<PeerEntity>> = peerDao.observeAll()

    fun observeById(deviceId: String): kotlinx.coroutines.flow.Flow<PeerEntity?> = peerDao.observeById(deviceId)

    suspend fun getPeer(deviceId: String): PeerEntity? = peerDao.getById(deviceId)

    suspend fun isTrusted(deviceId: String): Boolean = peerDao.getById(deviceId)?.isTrusted == true

    suspend fun upsertPeer(
        deviceId: String,
        displayName: String,
        publicKeyBase64: String,
        fingerprint: String,
        transport: TransportType?,
        endpoint: String?,
        trusted: Boolean? = null
    ) {
        val existing = peerDao.getById(deviceId)
        val entity = PeerEntity(
            deviceId = deviceId,
            displayName = displayName,
            publicKeyBase64 = publicKeyBase64,
            fingerprint = fingerprint,
            isTrusted = trusted ?: existing?.isTrusted ?: false,
            lastSeen = TimeUtils.now(),
            lastTransport = transport?.name ?: existing?.lastTransport,
            lastEndpoint = endpoint ?: existing?.lastEndpoint,
            createdAt = existing?.createdAt ?: TimeUtils.now()
        )
        peerDao.upsert(entity)
    }

    suspend fun touchPeer(deviceId: String, displayName: String, transport: TransportType?, endpoint: String?) {
        val existing = peerDao.getById(deviceId)
        if (existing != null) {
            peerDao.updateLastSeen(deviceId, TimeUtils.now(), transport?.name, endpoint, displayName)
        }
    }

    suspend fun setTrusted(deviceId: String, trusted: Boolean) {
        peerDao.setTrusted(deviceId, trusted)
    }

    suspend fun deletePeer(deviceId: String) {
        peerDao.delete(deviceId)
    }

    suspend fun clearAll() {
        peerDao.deleteAll()
    }
}
