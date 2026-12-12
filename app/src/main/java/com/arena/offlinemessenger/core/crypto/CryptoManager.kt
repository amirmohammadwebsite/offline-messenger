package com.arena.offlinemessenger.core.crypto

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * مدیریت هویت دستگاه و رمزنگاری پیام‌ها.
 *
 * طرح:
 * - جفت‌کلید هویت: EC P-256 (secp256r1) در Android Keystore
 * - تبادل کلید: ECDH (static-static) + HKDF-SHA256
 * - رمزنگاری پیام: AES-256-GCM با nonce تصادفی 12 بایتی
 * - AAD: senderId|destinationId|messageId
 *
 * نکته: این طرح محرمانگی و یکپارچگی را فراهم می‌کند. برای محرمانگی پیشرو (PFS)
 * می‌توان در نسخه بعدی هندشیک Ephemeral (مثلاً Noise/X25519) اضافه کرد.
 */
class CryptoManager(private val context: Context) {

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "offline_messenger_identity_v1"
        private const val PREFS_NAME = "secure_identity"
        private const val PREF_DEVICE_ID = "device_id"
        private const val PREF_PUBLIC_KEY = "public_key_b64"
        private const val PREF_DISPLAY_NAME = "display_name"
        private const val PREF_FINGERPRINT = "fingerprint"
        private const val AES_GCM_TAG_BITS = 128
        private const val NONCE_BYTES = 12
        private const val HKDF_INFO = "offline-messenger-session-v1"
    }

    private val secureRandom = SecureRandom()

    private val prefs by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    data class Identity(
        val deviceId: String,
        val displayName: String,
        val publicKeyBase64: String,
        val fingerprint: String
    )

    fun ensureIdentity(defaultName: String): Identity {
        val existingId = prefs.getString(PREF_DEVICE_ID, null)
        val existingPub = prefs.getString(PREF_PUBLIC_KEY, null)
        val existingName = prefs.getString(PREF_DISPLAY_NAME, null)
        val existingFp = prefs.getString(PREF_FINGERPRINT, null)
        if (existingId != null && existingPub != null && existingName != null && existingFp != null && hasPrivateKey()) {
            return Identity(existingId, existingName, existingPub, existingFp)
        }
        return generateIdentity(defaultName)
    }

    fun getIdentity(): Identity? {
        val id = prefs.getString(PREF_DEVICE_ID, null) ?: return null
        val pub = prefs.getString(PREF_PUBLIC_KEY, null) ?: return null
        val name = prefs.getString(PREF_DISPLAY_NAME, null) ?: return null
        val fp = prefs.getString(PREF_FINGERPRINT, null) ?: return null
        return Identity(id, name, pub, fp)
    }

    fun updateDisplayName(name: String) {
        prefs.edit().putString(PREF_DISPLAY_NAME, name.trim()).apply()
    }

    fun getDisplayName(): String {
        return prefs.getString(PREF_DISPLAY_NAME, null) ?: "کاربر"
    }

    private fun generateIdentity(defaultName: String): Identity {
        val keyPair = generateEcKeyPair()
        val publicKeyB64 = encodePublicKey(keyPair.public)
        val fingerprint = fingerprint(keyPair.public.encoded)
        val deviceId = java.util.UUID.randomUUID().toString()
        prefs.edit()
            .putString(PREF_DEVICE_ID, deviceId)
            .putString(PREF_PUBLIC_KEY, publicKeyB64)
            .putString(PREF_DISPLAY_NAME, defaultName)
            .putString(PREF_FINGERPRINT, fingerprint)
            .apply()
        return Identity(deviceId, defaultName, publicKeyB64, fingerprint)
    }

    private fun hasPrivateKey(): Boolean {
        return try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            ks.containsAlias(KEY_ALIAS)
        } catch (_: Exception) {
            false
        }
    }

    private fun generateEcKeyPair(): java.security.KeyPair {
        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_AGREE_KEY
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384)
            .setUserAuthenticationRequired(false)
            .build()
        kpg.initialize(spec)
        return kpg.generateKeyPair()
    }

    private fun getPrivateKey(): PrivateKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return (ks.getEntry(KEY_ALIAS, null) as KeyStore.PrivateKeyEntry).privateKey
    }

    fun getPublicKeyBase64(): String {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val cert = ks.getCertificate(KEY_ALIAS) ?: throw IllegalStateException("Identity key not found")
        return encodePublicKey(cert.publicKey)
    }

    fun encodePublicKey(publicKey: PublicKey): String {
        return Base64.encodeToString(publicKey.encoded, Base64.NO_WRAP)
    }

    fun decodePublicKey(base64: String): PublicKey {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        val spec = X509EncodedKeySpec(bytes)
        return KeyFactory.getInstance("EC").generatePublic(spec)
    }

    fun fingerprint(publicKeyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyBytes)
        return digest.joinToString(":") { b -> "%02X".format(b) }
    }

    fun fingerprintFromBase64(publicKeyBase64: String): String {
        val bytes = Base64.decode(publicKeyBase64, Base64.NO_WRAP)
        return fingerprint(bytes)
    }

    /**
     * مشتق‌سازی کلید جلسه با ECDH + HKDF-SHA256.
     */
    fun deriveSessionKey(peerPublicKeyBase64: String): SecretKeySpec {
        val peerPub = decodePublicKey(peerPublicKeyBase64)
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(getPrivateKey())
        ka.doPhase(peerPub, true)
        val sharedSecret = ka.generateSecret()
        val keyBytes = hkdfSha256(sharedSecret, salt = null, info = HKDF_INFO.toByteArray(Charsets.UTF_8), outLen = 32)
        return SecretKeySpec(keyBytes, "AES")
    }

    data class EncryptedPayload(val nonceB64: String, val cipherB64: String)

    fun encrypt(plainText: String, peerPublicKeyBase64: String, aad: String): EncryptedPayload {
        val key = deriveSessionKey(peerPublicKeyBase64)
        val nonce = ByteArray(NONCE_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(AES_GCM_TAG_BITS, nonce))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return EncryptedPayload(
            nonceB64 = Base64.encodeToString(nonce, Base64.NO_WRAP),
            cipherB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
        )
    }

    fun decrypt(cipherB64: String, nonceB64: String, peerPublicKeyBase64: String, aad: String): String {
        val key = deriveSessionKey(peerPublicKeyBase64)
        val nonce = Base64.decode(nonceB64, Base64.NO_WRAP)
        val cipherBytes = Base64.decode(cipherB64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(AES_GCM_TAG_BITS, nonce))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val plain = cipher.doFinal(cipherBytes)
        return plain.toString(Charsets.UTF_8)
    }

    /**
     * HKDF-SHA256 (RFC 5869) - پیاده‌سازی با JCA استاندارد (Mac/HmacSHA256).
     * این یک ساختار استاندارد است، نه الگوریتم دست‌ساز رمزنگاری.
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

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
