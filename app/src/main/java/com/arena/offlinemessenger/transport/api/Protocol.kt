package com.arena.offlinemessenger.transport.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * پروتکل سیمی ساده مبتنی بر JSON با قاب‌بندی طول‌دار (Length-prefixed).
 *
 * هر فریم: [4 bytes length][UTF-8 JSON bytes]
 *
 * اصل امنیتی: محتوای پیام خصوصی داخل فیلد ciphertext رمزنگاری می‌شود.
 * روتر مش فقط هدر مسیریابی را می‌خواند و نمی‌تواند بدنه را بخواند.
 */

const val PROTOCOL_VERSION: Int = 1
const val MAX_FRAME_BYTES: Int = 2 * 1024 * 1024 // 2MB برای فریم‌های کنترلی/چانک فایل
const val DEFAULT_TTL: Int = 6
const val MAX_TTL: Int = 10

@Serializable
enum class FrameType {
    @SerialName("hello") HELLO,
    @SerialName("hello_ack") HELLO_ACK,
    @SerialName("hello_reject") HELLO_REJECT,
    @SerialName("chat") CHAT,
    @SerialName("ack_delivered") ACK_DELIVERED,
    @SerialName("ack_read") ACK_READ,
    @SerialName("file_offer") FILE_OFFER,
    @SerialName("file_accept") FILE_ACCEPT,
    @SerialName("file_reject") FILE_REJECT,
    @SerialName("file_chunk") FILE_CHUNK,
    @SerialName("file_chunk_ack") FILE_CHUNK_ACK,
    @SerialName("file_complete") FILE_COMPLETE,
    @SerialName("file_cancel") FILE_CANCEL,
    @SerialName("ping") PING,
    @SerialName("pong") PONG
}

/**
 * قاب عمومی. برای مسیریابی مش، senderId/destinationId/messageId/ttl استفاده می‌شوند.
 * payload برای انواع مختلف متفاوت است.
 */
@Serializable
data class WireFrame(
    val version: Int = PROTOCOL_VERSION,
    val type: FrameType,
    val messageId: String,          // شناسه یکتا برای dedup
    val senderId: String,
    val senderName: String? = null,
    val destinationId: String,      // "broadcast" فقط برای discovery خاص؛ چت‌ها همیشه مقصد مشخص دارند
    val ttl: Int = DEFAULT_TTL,
    val timestamp: Long = System.currentTimeMillis(),
    val payload: String? = null     // JSON رشته‌ای بسته به نوع فریم
)

@Serializable
data class HelloPayload(
    val deviceId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val fingerprint: String,
    val protocolVersion: Int = PROTOCOL_VERSION,
    val capabilities: List<String> = listOf("chat", "file", "mesh")
)

@Serializable
data class HelloAckPayload(
    val accepted: Boolean,
    val deviceId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val fingerprint: String,
    val reason: String? = null
)

@Serializable
data class ChatPayload(
    val bodyCipher: String,         // Base64(ciphertext)
    val nonce: String,              // Base64(nonce)
    val contentType: String = "text/plain"
)

@Serializable
data class DeliveryAckPayload(
    val originalMessageId: String
)

@Serializable
data class FileOfferPayload(
    val transferId: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String              // hex برای اعتبارسنجی یکپارچگی
)

@Serializable
data class FileAcceptPayload(
    val transferId: String,
    val resumeFromChunk: Int = 0
)

@Serializable
data class FileRejectPayload(
    val transferId: String,
    val reason: String? = null
)

@Serializable
data class FileChunkPayload(
    val transferId: String,
    val chunkIndex: Int,
    val offset: Long,
    val dataBase64: String,
    val isLast: Boolean = false
)

@Serializable
data class FileChunkAckPayload(
    val transferId: String,
    val nextChunkIndex: Int
)

@Serializable
data class FileCompletePayload(
    val transferId: String,
    val sha256: String
)

@Serializable
data class FileCancelPayload(
    val transferId: String,
    val reason: String? = null
)

object ProtocolJson {
    val json = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
}
