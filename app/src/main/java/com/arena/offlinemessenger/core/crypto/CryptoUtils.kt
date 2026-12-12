package com.arena.offlinemessenger.core.crypto

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * توابع خالص رمزنگاری (بدون وابستگی به Android) برای تست‌پذیری.
 * از primitiveهای استاندارد JCA استفاده می‌کند.
 */
object CryptoUtils {
    private val secureRandom = SecureRandom()

    fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    fun sha256Hex(bytes: ByteArray): String =
        sha256(bytes).joinToString("") { "%02x".format(it) }

    fun fingerprint(publicKeyBytes: ByteArray): String =
        sha256(publicKeyBytes).joinToString(":") { b -> "%02X".format(b) }

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also { secureRandom.nextBytes(it) }

    /**
     * HKDF-SHA256 مطابق RFC 5869 با استفاده از HmacSHA256 استاندارد.
     */
    fun hkdfSha256(ikm: ByteArray, salt: ByteArray?, info: ByteArray, outLen: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        val actualSalt = salt ?: ByteArray(32)
        mac.init(SecretKeySpec(actualSalt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)

        val result = ByteArray(outLen)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < outLen) {
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val toCopy = minOf(t.size, outLen - offset)
            System.arraycopy(t, 0, result, offset, toCopy)
            offset += toCopy
            counter++
        }
        return result
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var r = 0
        for (i in a.indices) r = r or (a[i].toInt() xor b[i].toInt())
        return r == 0
    }
}
