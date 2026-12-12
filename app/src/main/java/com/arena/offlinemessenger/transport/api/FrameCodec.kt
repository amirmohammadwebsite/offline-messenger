package com.arena.offlinemessenger.transport.api

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * کدک قاب‌بندی طول‌دار:
 * [4 bytes big-endian length][payload bytes]
 *
 * این فرمت برای TCP و Bluetooth RFCOMM (stream) مناسب است.
 */
object FrameCodec {

    fun writeFrame(output: OutputStream, frame: WireFrame) {
        val json = ProtocolJson.json.encodeToString(WireFrame.serializer(), frame)
        val bytes = json.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_FRAME_BYTES) { "Frame too large: ${bytes.size}" }
        val dos = DataOutputStream(output)
        synchronized(output) {
            dos.writeInt(bytes.size)
            dos.write(bytes)
            dos.flush()
        }
    }

    /**
     * خواندن یک فریم. در صورت EOF یا قطع ارتباط null برمی‌گرداند.
     * @throws IllegalArgumentException اگر اندازه فریم نامعتبر باشد.
     */
    fun readFrame(input: InputStream): WireFrame? {
        val dis = DataInputStream(input)
        val length = try {
            dis.readInt()
        } catch (_: EOFException) {
            return null
        } catch (_: Exception) {
            return null
        }
        if (length <= 0 || length > MAX_FRAME_BYTES) {
            throw IllegalArgumentException("Invalid frame length: $length")
        }
        val bytes = ByteArray(length)
        dis.readFully(bytes)
        val json = bytes.toString(Charsets.UTF_8)
        return ProtocolJson.json.decodeFromString(WireFrame.serializer(), json)
    }

    fun encodePayload(payload: Any, serializer: kotlinx.serialization.KSerializer<Any?>): String {
        @Suppress("UNCHECKED_CAST")
        return ProtocolJson.json.encodeToString(serializer as kotlinx.serialization.KSerializer<Any>, payload)
    }

    inline fun <reified T> encode(payload: T): String {
        return ProtocolJson.json.encodeToString(kotlinx.serialization.serializer(), payload)
    }

    inline fun <reified T> decode(payload: String): T {
        return ProtocolJson.json.decodeFromString(kotlinx.serialization.serializer(), payload)
    }
}
