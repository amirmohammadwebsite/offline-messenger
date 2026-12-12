package com.arena.offlinemessenger.data.repository

import com.arena.offlinemessenger.core.util.Ids
import com.arena.offlinemessenger.core.util.TimeUtils
import com.arena.offlinemessenger.data.db.AppDatabase
import com.arena.offlinemessenger.data.db.ConversationEntity
import com.arena.offlinemessenger.data.db.MessageEntity
import com.arena.offlinemessenger.data.db.SeenMessageEntity
import com.arena.offlinemessenger.domain.model.ChatMessage
import com.arena.offlinemessenger.domain.model.Conversation
import com.arena.offlinemessenger.domain.model.MessageDirection
import com.arena.offlinemessenger.domain.model.MessageStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ChatRepository(private val db: AppDatabase) {

    private val messageDao = db.messageDao()
    private val conversationDao = db.conversationDao()
    private val seenDao = db.seenMessageDao()

    fun observeConversations(): Flow<List<Conversation>> =
        conversationDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeMessages(peerId: String): Flow<List<ChatMessage>> =
        messageDao.observeByConversation(peerId).map { list -> list.map { it.toDomain() } }

    fun searchMessages(peerId: String, query: String): Flow<List<ChatMessage>> =
        messageDao.searchInConversation(peerId, query).map { list -> list.map { it.toDomain() } }

    fun searchAllMessages(query: String): Flow<List<ChatMessage>> =
        messageDao.searchAll(query).map { list -> list.map { it.toDomain() } }

    suspend fun ensureConversation(peerId: String, peerName: String) {
        val existing = conversationDao.getByPeerId(peerId)
        if (existing == null) {
            conversationDao.upsert(
                ConversationEntity(
                    peerId = peerId,
                    peerName = peerName,
                    updatedAt = TimeUtils.now()
                )
            )
        } else if (existing.peerName != peerName) {
            conversationDao.upsert(existing.copy(peerName = peerName, updatedAt = TimeUtils.now()))
        }
    }

    suspend fun createOutgoingMessage(
        peerId: String,
        peerName: String,
        senderId: String,
        senderName: String,
        body: String,
        isFile: Boolean = false,
        fileTransferId: String? = null,
        messageId: String = Ids.newId()
    ): ChatMessage {
        val now = TimeUtils.now()
        ensureConversation(peerId, peerName)
        val entity = MessageEntity(
            id = messageId,
            conversationPeerId = peerId,
            senderId = senderId,
            senderName = senderName,
            body = body,
            timestamp = now,
            direction = MessageDirection.OUTGOING.name,
            status = MessageStatus.PENDING.name,
            isFile = isFile,
            fileTransferId = fileTransferId
        )
        messageDao.insertIfNew(entity)
        conversationDao.upsert(
            (conversationDao.getByPeerId(peerId) ?: ConversationEntity(peerId = peerId, peerName = peerName)).copy(
                peerName = peerName,
                lastMessagePreview = if (isFile) "📎 فایل" else body.take(80),
                lastMessageTime = now,
                updatedAt = now
            )
        )
        return entity.toDomain()
    }

    /**
     * ذخیره پیام دریافتی. اگر تکراری باشد false برمی‌گرداند.
     */
    suspend fun saveIncomingMessage(
        messageId: String,
        peerId: String,
        peerName: String,
        senderId: String,
        senderName: String,
        body: String,
        timestamp: Long,
        isFile: Boolean = false,
        fileTransferId: String? = null
    ): Boolean {
        // dedup
        val existing = messageDao.getById(messageId)
        if (existing != null) return false

        ensureConversation(peerId, peerName)
        val entity = MessageEntity(
            id = messageId,
            conversationPeerId = peerId,
            senderId = senderId,
            senderName = senderName,
            body = body,
            timestamp = timestamp,
            direction = MessageDirection.INCOMING.name,
            status = MessageStatus.DELIVERED.name, // دریافت شده توسط این دستگاه
            isFile = isFile,
            fileTransferId = fileTransferId
        )
        val rowId = messageDao.insertIfNew(entity)
        if (rowId == -1L) return false

        val conv = conversationDao.getByPeerId(peerId) ?: ConversationEntity(peerId = peerId, peerName = peerName)
        conversationDao.upsert(
            conv.copy(
                peerName = peerName,
                lastMessagePreview = if (isFile) "📎 فایل" else body.take(80),
                lastMessageTime = timestamp,
                unreadCount = conv.unreadCount + 1,
                updatedAt = TimeUtils.now()
            )
        )
        return true
    }

    suspend fun markConversationRead(peerId: String) {
        conversationDao.clearUnread(peerId)
    }

    suspend fun updateMessageStatus(messageId: String, status: MessageStatus) {
        if (status == MessageStatus.DELIVERED) {
            messageDao.updateStatusIfNotRead(messageId, status.name)
        } else {
            messageDao.updateStatus(messageId, status.name)
        }
    }

    suspend fun getMessage(messageId: String): ChatMessage? = messageDao.getById(messageId)?.toDomain()

    suspend fun getPendingOutgoingForPeer(peerId: String): List<ChatMessage> =
        messageDao.getPendingOutgoingForPeer(peerId).map { it.toDomain() }

    suspend fun getAllPendingOutgoing(): List<ChatMessage> =
        messageDao.getAllPendingOutgoing().map { it.toDomain() }

    suspend fun deleteMessage(messageId: String) {
        messageDao.deleteById(messageId)
    }

    suspend fun deleteConversation(peerId: String) {
        messageDao.deleteByConversation(peerId)
        conversationDao.delete(peerId)
    }

    suspend fun clearAll() {
        messageDao.deleteAll()
        conversationDao.deleteAll()
        seenDao.deleteAll()
    }

    // --- Mesh dedup ---

    suspend fun isSeenMessage(messageId: String): Boolean = seenDao.exists(messageId)

    suspend fun markSeen(messageId: String, sourcePeerId: String? = null) {
        seenDao.insert(SeenMessageEntity(messageId = messageId, seenAt = TimeUtils.now(), sourcePeerId = sourcePeerId))
    }

    suspend fun pruneSeen(olderThanMs: Long) {
        seenDao.prune(olderThanMs)
    }
}
