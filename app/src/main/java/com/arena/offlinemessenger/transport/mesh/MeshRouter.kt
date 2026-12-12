package com.arena.offlinemessenger.transport.mesh

import android.util.Log
import com.arena.offlinemessenger.data.repository.ChatRepository
import com.arena.offlinemessenger.transport.api.FrameType
import com.arena.offlinemessenger.transport.api.IncomingFrame
import com.arena.offlinemessenger.transport.api.PeerLink
import com.arena.offlinemessenger.transport.api.WireFrame
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * روتر مش ساده (Store-and-forward / flood routing with dedup).
 *
 * - پیام‌های link-local (HELLO/PING/...) فقط برای همین لینک هستند.
 * - پیام‌های end-to-end (CHAT/ACK/FILE_*) اگر مقصد این دستگاه باشد تحویل می‌شوند،
 *   وگرنه با TTL-1 به لینک‌های دیگر forward می‌شوند.
 * - dedup با messageId انجام می‌شود (در حافظه + DB).
 * - از حلقه با TTL و seen-cache جلوگیری می‌شود.
 *
 * محدودیت: این روتر برای مش‌های کوچک محلی طراحی شده و routing جدول کامل ندارد.
 */
class MeshRouter(
    private val chatRepository: ChatRepository
) {
    companion object {
        private const val TAG = "MeshRouter"
        private const val SEEN_CACHE_MAX = 5000
    }

    private val routeTable = ConcurrentHashMap<String, String>() // peerId -> linkId
    private val seenCache = LinkedHashSet<String>()
    private val seenMutex = Mutex()

    fun updateRoute(peerId: String, linkId: String) {
        if (peerId.isBlank()) return
        routeTable[peerId] = linkId
    }

    fun removeLink(linkId: String) {
        routeTable.entries.removeIf { it.value == linkId }
    }

    fun getRoute(peerId: String): String? = routeTable[peerId]

    suspend fun isDuplicate(messageId: String): Boolean {
        seenMutex.withLock {
            if (seenCache.contains(messageId)) return true
        }
        // بررسی DB برای بقای بعد از ریستارت
        return chatRepository.isSeenMessage(messageId)
    }

    suspend fun markSeen(messageId: String, sourcePeerId: String? = null) {
        seenMutex.withLock {
            seenCache.add(messageId)
            if (seenCache.size > SEEN_CACHE_MAX) {
                val iter = seenCache.iterator()
                repeat(SEEN_CACHE_MAX / 4) {
                    if (iter.hasNext()) {
                        iter.next()
                        iter.remove()
                    }
                }
            }
        }
        chatRepository.markSeen(messageId, sourcePeerId)
    }

    fun isLinkLocal(type: FrameType): Boolean {
        return when (type) {
            FrameType.HELLO, FrameType.HELLO_ACK, FrameType.HELLO_REJECT,
            FrameType.PING, FrameType.PONG -> true
            else -> false
        }
    }

    /**
     * تصمیم مسیریابی برای یک فریم ورودی.
     */
    sealed class RouteDecision {
        data class DeliverLocal(val frame: WireFrame, val link: PeerLink) : RouteDecision()
        data class Forward(val frame: WireFrame, val excludeLinkId: String) : RouteDecision()
        data object DropDuplicate : RouteDecision()
        data object DropLocal : RouteDecision() // link-local frame handled elsewhere
        data object DropExpired : RouteDecision()
    }

    suspend fun decide(incoming: IncomingFrame, localDeviceId: String): RouteDecision {
        val frame = incoming.frame
        val link = incoming.link

        // یادگیری مسیر فرستنده
        updateRoute(frame.senderId, link.linkId)

        if (isLinkLocal(frame.type)) {
            return RouteDecision.DropLocal
        }

        // dedup
        if (isDuplicate(frame.messageId)) {
            Log.d(TAG, "duplicate drop ${frame.messageId}")
            return RouteDecision.DropDuplicate
        }
        markSeen(frame.messageId, frame.senderId)

        // مقصد این دستگاه است؟
        if (frame.destinationId == localDeviceId) {
            return RouteDecision.DeliverLocal(frame, link)
        }

        // forward
        if (frame.ttl <= 0) {
            Log.d(TAG, "ttl expired ${frame.messageId}")
            return RouteDecision.DropExpired
        }

        val forwarded = frame.copy(ttl = frame.ttl - 1)
        return RouteDecision.Forward(forwarded, excludeLinkId = link.linkId)
    }

    /**
     * انتخاب لینک‌های مقصد برای forward.
     * اگر مسیر مستقیم به مقصد داریم، فقط همان لینک. وگرنه flood به همه لینک‌های دیگر.
     */
    fun selectForwardTargets(
        destinationId: String,
        allLinks: List<PeerLink>,
        excludeLinkId: String
    ): List<PeerLink> {
        val candidates = allLinks.filter { it.isConnected && it.linkId != excludeLinkId }
        val routeLinkId = routeTable[destinationId]
        if (routeLinkId != null) {
            val direct = candidates.firstOrNull { it.linkId == routeLinkId }
            if (direct != null) return listOf(direct)
        }
        // flood کنترل‌شده: به همه لینک‌های متصل (به‌جز مبدا)
        return candidates
    }
}
