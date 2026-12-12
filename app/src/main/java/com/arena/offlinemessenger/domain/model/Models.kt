package com.arena.offlinemessenger.domain.model

import kotlinx.serialization.Serializable

/**
 * نوع اتصال فعال/کشف‌شده.
 */
enum class TransportType(val labelFa: String) {
    WIFI_LAN("وای‌فای محلی"),
    WIFI_DIRECT("وای‌فای دایرکت"),
    BLUETOOTH("بلوتوث"),
    HOTSPOT("هات‌اسپات"),
    UNKNOWN("نامشخص")
}

enum class ConnectionState {
    DISCOVERED,
    CONNECTING,
    AWAITING_APPROVAL,
    CONNECTED,
    DISCONNECTED,
    FAILED
}

enum class MessageStatus {
    PENDING,    // در صف ارسال
    SENT,       // ارسال شده به دستگاه مقصد (یا hop بعدی)
    DELIVERED,  // رسیدن به دستگاه مقصد تأیید شده
    READ,       // خوانده شده تأیید شده
    FAILED      // ارسال ناموفق (بعد از اتمام تلاش‌ها)
}

enum class MessageDirection {
    INCOMING,
    OUTGOING
}

enum class FileTransferStatus {
    PENDING,
    IN_PROGRESS,
    COMPLETED,
    FAILED,
    CANCELED
}

enum class FileTransferDirection {
    INCOMING,
    OUTGOING
}

/**
 * دستگاه مشاهده‌شده در اطراف.
 */
data class NearbyDevice(
    val deviceId: String,
    val displayName: String,
    val transportType: TransportType,
    val endpoint: String, // IP:port یا MAC/address
    val lastSeen: Long = System.currentTimeMillis(),
    val connectionState: ConnectionState = ConnectionState.DISCOVERED,
    val isTrusted: Boolean = false,
    val rssi: Int? = null,
    val note: String? = null
)

/**
 * دستگاه مورد اعتماد (ذخیره‌شده).
 */
data class TrustedDevice(
    val deviceId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val fingerprint: String,
    val trustedAt: Long,
    val lastSeen: Long?,
    val lastTransport: TransportType?
)

/**
 * گفت‌وگو (نمای لیست).
 */
data class Conversation(
    val peerId: String,
    val peerName: String,
    val lastMessagePreview: String?,
    val lastMessageTime: Long?,
    val unreadCount: Int = 0,
    val isOnline: Boolean = false,
    val lastSeen: Long? = null,
    val transportType: TransportType? = null
)

/**
 * پیام چت.
 */
data class ChatMessage(
    val id: String,
    val conversationPeerId: String,
    val senderId: String,
    val senderName: String,
    val body: String,
    val timestamp: Long,
    val direction: MessageDirection,
    val status: MessageStatus,
    val isFile: Boolean = false,
    val fileTransferId: String? = null
)

/**
 * انتقال فایل.
 */
data class FileTransfer(
    val id: String,
    val peerId: String,
    val peerName: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val localPath: String?,
    val direction: FileTransferDirection,
    val status: FileTransferStatus,
    val bytesTransferred: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val errorMessage: String? = null
) {
    val progress: Float
        get() = if (sizeBytes <= 0) 0f else (bytesTransferred.toFloat() / sizeBytes.toFloat()).coerceIn(0f, 1f)
}

/**
 * پروفایل محلی کاربر.
 */
data class LocalProfile(
    val deviceId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val fingerprint: String
)

/**
 * وضعیت کلی اتصال برای نمایش در UI.
 */
data class ConnectionSnapshot(
    val activeTransport: TransportType? = null,
    val isDiscovering: Boolean = false,
    val isServerRunning: Boolean = false,
    val connectedCount: Int = 0,
    val lastError: String? = null
)
