package com.arena.offlinemessenger.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "peers")
data class PeerEntity(
    @PrimaryKey val deviceId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val fingerprint: String,
    val isTrusted: Boolean = false,
    val lastSeen: Long? = null,
    val lastTransport: String? = null,
    val lastEndpoint: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "conversations",
    indices = [Index(value = ["lastMessageTime"])]
)
data class ConversationEntity(
    @PrimaryKey val peerId: String,
    val peerName: String,
    val lastMessagePreview: String? = null,
    val lastMessageTime: Long? = null,
    val unreadCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["conversationPeerId", "timestamp"]),
        Index(value = ["status"]),
        Index(value = ["fileTransferId"])
    ]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationPeerId: String,
    val senderId: String,
    val senderName: String,
    val body: String,
    val timestamp: Long,
    val direction: String, // INCOMING / OUTGOING
    val status: String,    // PENDING / SENT / DELIVERED / READ / FAILED
    val isFile: Boolean = false,
    val fileTransferId: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "file_transfers",
    indices = [Index(value = ["peerId", "createdAt"])]
)
data class FileTransferEntity(
    @PrimaryKey val id: String,
    val peerId: String,
    val peerName: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val localPath: String?,
    val sha256: String?,
    val direction: String, // INCOMING / OUTGOING
    val status: String,    // PENDING / IN_PROGRESS / COMPLETED / FAILED / CANCELED
    val bytesTransferred: Long = 0,
    val lastChunkIndex: Int = -1,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val errorMessage: String? = null
)

@Entity(tableName = "seen_message_ids")
data class SeenMessageEntity(
    @PrimaryKey val messageId: String,
    val seenAt: Long = System.currentTimeMillis(),
    val sourcePeerId: String? = null
)
