package com.arena.offlinemessenger.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PeerDao {
    @Query("SELECT * FROM peers ORDER BY lastSeen DESC, displayName ASC")
    fun observeAll(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE isTrusted = 1 ORDER BY displayName ASC")
    fun observeTrusted(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE deviceId = :deviceId LIMIT 1")
    suspend fun getById(deviceId: String): PeerEntity?

    @Query("SELECT * FROM peers WHERE deviceId = :deviceId LIMIT 1")
    fun observeById(deviceId: String): Flow<PeerEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(peer: PeerEntity)

    @Query("UPDATE peers SET isTrusted = :trusted WHERE deviceId = :deviceId")
    suspend fun setTrusted(deviceId: String, trusted: Boolean)

    @Query("UPDATE peers SET lastSeen = :lastSeen, lastTransport = :transport, lastEndpoint = :endpoint, displayName = :displayName WHERE deviceId = :deviceId")
    suspend fun updateLastSeen(deviceId: String, lastSeen: Long, transport: String?, endpoint: String?, displayName: String)

    @Query("DELETE FROM peers WHERE deviceId = :deviceId")
    suspend fun delete(deviceId: String)

    @Query("DELETE FROM peers")
    suspend fun deleteAll()
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY CASE WHEN lastMessageTime IS NULL THEN 0 ELSE 1 END DESC, lastMessageTime DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE peerId = :peerId LIMIT 1")
    suspend fun getByPeerId(peerId: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE peerId = :peerId LIMIT 1")
    fun observeByPeerId(peerId: String): Flow<ConversationEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ConversationEntity)

    @Query("UPDATE conversations SET unreadCount = 0 WHERE peerId = :peerId")
    suspend fun clearUnread(peerId: String)

    @Query("UPDATE conversations SET unreadCount = unreadCount + 1 WHERE peerId = :peerId")
    suspend fun incrementUnread(peerId: String)

    @Query("DELETE FROM conversations WHERE peerId = :peerId")
    suspend fun delete(peerId: String)

    @Query("DELETE FROM conversations")
    suspend fun deleteAll()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationPeerId = :peerId ORDER BY timestamp ASC")
    fun observeByConversation(peerId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfNew(message: MessageEntity): Long

    @Update
    suspend fun update(message: MessageEntity)

    @Query("UPDATE messages SET status = :status WHERE id = :messageId")
    suspend fun updateStatus(messageId: String, status: String)

    @Query("UPDATE messages SET status = :status WHERE id = :messageId AND status != 'READ'")
    suspend fun updateStatusIfNotRead(messageId: String, status: String)

    @Query("SELECT * FROM messages WHERE conversationPeerId = :peerId AND direction = 'OUTGOING' AND status = 'PENDING' ORDER BY timestamp ASC")
    suspend fun getPendingOutgoingForPeer(peerId: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE direction = 'OUTGOING' AND status = 'PENDING' ORDER BY timestamp ASC")
    suspend fun getAllPendingOutgoing(): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationPeerId = :peerId AND (body LIKE '%' || :query || '%' OR senderName LIKE '%' || :query || '%') ORDER BY timestamp DESC")
    fun searchInConversation(peerId: String, query: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE body LIKE '%' || :query || '%' ORDER BY timestamp DESC LIMIT 200")
    fun searchAll(query: String): Flow<List<MessageEntity>>

    @Query("DELETE FROM messages WHERE id = :messageId")
    suspend fun deleteById(messageId: String)

    @Query("DELETE FROM messages WHERE conversationPeerId = :peerId")
    suspend fun deleteByConversation(peerId: String)

    @Query("DELETE FROM messages")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM messages WHERE conversationPeerId = :peerId")
    suspend fun countInConversation(peerId: String): Int
}

@Dao
interface FileTransferDao {
    @Query("SELECT * FROM file_transfers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): FileTransferEntity?

    @Query("SELECT * FROM file_transfers WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<FileTransferEntity?>

    @Query("SELECT * FROM file_transfers WHERE peerId = :peerId ORDER BY createdAt DESC")
    fun observeByPeer(peerId: String): Flow<List<FileTransferEntity>>

    @Query("SELECT * FROM file_transfers ORDER BY createdAt DESC LIMIT 100")
    fun observeRecent(): Flow<List<FileTransferEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FileTransferEntity)

    @Query("UPDATE file_transfers SET status = :status, bytesTransferred = :bytes, lastChunkIndex = :lastChunk, completedAt = :completedAt, errorMessage = :error WHERE id = :id")
    suspend fun updateProgress(id: String, status: String, bytes: Long, lastChunk: Int, completedAt: Long?, error: String?)

    @Query("UPDATE file_transfers SET status = :status, errorMessage = :error, completedAt = :completedAt WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, error: String?, completedAt: Long?)

    @Query("DELETE FROM file_transfers")
    suspend fun deleteAll()
}

@Dao
interface SeenMessageDao {
    @Query("SELECT EXISTS(SELECT 1 FROM seen_message_ids WHERE messageId = :messageId)")
    suspend fun exists(messageId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: SeenMessageEntity): Long

    @Query("DELETE FROM seen_message_ids WHERE seenAt < :olderThan")
    suspend fun prune(olderThan: Long)

    @Query("DELETE FROM seen_message_ids")
    suspend fun deleteAll()
}
