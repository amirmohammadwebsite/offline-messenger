package com.arena.offlinemessenger.data.repository

import com.arena.offlinemessenger.data.db.ConversationEntity
import com.arena.offlinemessenger.data.db.FileTransferEntity
import com.arena.offlinemessenger.data.db.MessageEntity
import com.arena.offlinemessenger.data.db.PeerEntity
import com.arena.offlinemessenger.domain.model.ChatMessage
import com.arena.offlinemessenger.domain.model.Conversation
import com.arena.offlinemessenger.domain.model.FileTransfer
import com.arena.offlinemessenger.domain.model.FileTransferDirection
import com.arena.offlinemessenger.domain.model.FileTransferStatus
import com.arena.offlinemessenger.domain.model.MessageDirection
import com.arena.offlinemessenger.domain.model.MessageStatus
import com.arena.offlinemessenger.domain.model.TransportType
import com.arena.offlinemessenger.domain.model.TrustedDevice

fun PeerEntity.toTrustedDevice(): TrustedDevice = TrustedDevice(
    deviceId = deviceId,
    displayName = displayName,
    publicKeyBase64 = publicKeyBase64,
    fingerprint = fingerprint,
    trustedAt = createdAt,
    lastSeen = lastSeen,
    lastTransport = lastTransport?.let { runCatching { TransportType.valueOf(it) }.getOrNull() }
)

fun ConversationEntity.toDomain(isOnline: Boolean = false, lastSeen: Long? = null, transportType: TransportType? = null): Conversation =
    Conversation(
        peerId = peerId,
        peerName = peerName,
        lastMessagePreview = lastMessagePreview,
        lastMessageTime = lastMessageTime,
        unreadCount = unreadCount,
        isOnline = isOnline,
        lastSeen = lastSeen,
        transportType = transportType
    )

fun MessageEntity.toDomain(): ChatMessage = ChatMessage(
    id = id,
    conversationPeerId = conversationPeerId,
    senderId = senderId,
    senderName = senderName,
    body = body,
    timestamp = timestamp,
    direction = runCatching { MessageDirection.valueOf(direction) }.getOrDefault(MessageDirection.INCOMING),
    status = runCatching { MessageStatus.valueOf(status) }.getOrDefault(MessageStatus.PENDING),
    isFile = isFile,
    fileTransferId = fileTransferId
)

fun FileTransferEntity.toDomain(): FileTransfer = FileTransfer(
    id = id,
    peerId = peerId,
    peerName = peerName,
    fileName = fileName,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    localPath = localPath,
    direction = runCatching { FileTransferDirection.valueOf(direction) }.getOrDefault(FileTransferDirection.INCOMING),
    status = runCatching { FileTransferStatus.valueOf(status) }.getOrDefault(FileTransferStatus.PENDING),
    bytesTransferred = bytesTransferred,
    createdAt = createdAt,
    completedAt = completedAt,
    errorMessage = errorMessage
)
