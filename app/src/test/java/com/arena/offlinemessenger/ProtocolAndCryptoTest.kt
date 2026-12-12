package com.arena.offlinemessenger

import com.arena.offlinemessenger.core.crypto.CryptoUtils
import com.arena.offlinemessenger.transport.api.ChatPayload
import com.arena.offlinemessenger.transport.api.FrameCodec
import com.arena.offlinemessenger.transport.api.FrameType
import com.arena.offlinemessenger.transport.api.HelloPayload
import com.arena.offlinemessenger.transport.api.WireFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolAndCryptoTest {

    @Test
    fun `wire frame json round trip`() {
        val frame = WireFrame(
            type = FrameType.CHAT,
            messageId = "msg-123",
            senderId = "sender-a",
            senderName = "Alice",
            destinationId = "dest-b",
            ttl = 5,
            timestamp = 1700000000000L,
            payload = """{"bodyCipher":"abc","nonce":"n1","contentType":"text/plain"}"""
        )
        val json = FrameCodec.encode(frame)
        val decoded = FrameCodec.decode<WireFrame>(json)
        assertEquals(frame.messageId, decoded.messageId)
        assertEquals(frame.type, decoded.type)
        assertEquals(frame.senderId, decoded.senderId)
        assertEquals(frame.destinationId, decoded.destinationId)
        assertEquals(frame.ttl, decoded.ttl)
    }

    @Test
    fun `hello payload round trip`() {
        val hello = HelloPayload(
            deviceId = "dev-1",
            displayName = "گوشی تست",
            publicKeyBase64 = "PUBKEY",
            fingerprint = "AA:BB"
        )
        val json = FrameCodec.encode(hello)
        val decoded = FrameCodec.decode<HelloPayload>(json)
        assertEquals(hello.deviceId, decoded.deviceId)
        assertEquals(hello.displayName, decoded.displayName)
        assertEquals(hello.publicKeyBase64, decoded.publicKeyBase64)
    }

    @Test
    fun `chat payload round trip`() {
        val payload = ChatPayload(bodyCipher = "cipher", nonce = "nonce")
        val json = FrameCodec.encode(payload)
        val decoded = FrameCodec.decode<ChatPayload>(json)
        assertEquals(payload.bodyCipher, decoded.bodyCipher)
        assertEquals(payload.nonce, decoded.nonce)
    }

    @Test
    fun `sha256 is deterministic`() {
        val a = CryptoUtils.sha256Hex("hello".toByteArray())
        val b = CryptoUtils.sha256Hex("hello".toByteArray())
        val c = CryptoUtils.sha256Hex("world".toByteArray())
        assertEquals(a, b)
        assertNotEquals(a, c)
        assertEquals(64, a.length)
    }

    @Test
    fun `hkdf produces expected length and different outputs for different info`() {
        val ikm = ByteArray(32) { 1 }
        val salt = ByteArray(32) { 2 }
        val out1 = CryptoUtils.hkdfSha256(ikm, salt, "info-a".toByteArray(), 32)
        val out2 = CryptoUtils.hkdfSha256(ikm, salt, "info-b".toByteArray(), 32)
        assertEquals(32, out1.size)
        assertEquals(32, out2.size)
        assertFalse(out1.contentEquals(out2))
    }

    @Test
    fun `fingerprint format`() {
        val bytes = ByteArray(32) { it.toByte() }
        val fp = CryptoUtils.fingerprint(bytes)
        assertTrue(fp.contains(":"))
        assertTrue(fp.startsWith("00:01:02"))
    }

    @Test
    fun `constantTimeEquals works`() {
        assertTrue(CryptoUtils.constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 3)))
        assertFalse(CryptoUtils.constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 4)))
        assertFalse(CryptoUtils.constantTimeEquals(byteArrayOf(1, 2), byteArrayOf(1, 2, 3)))
    }
}
