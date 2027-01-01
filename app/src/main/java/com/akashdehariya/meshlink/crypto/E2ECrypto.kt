package com.akashdehariya.meshlink.crypto

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure JDK ECDH P-256 + AES-256-GCM End-to-End Encryption.
 * Works offline on Android 7.0+ (uses java.util.Base64 fallback? Use custom helper for minSdk 24).
 */
class E2ECrypto {
    private val keyPair: KeyPair
    private val sharedCache = ConcurrentHashMap<String, SecretKeySpec>()
    private val random = SecureRandom()

    val publicKeyBase64: String

    init {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), random)
        keyPair = kpg.generateKeyPair()
        publicKeyBase64 = encodeB64(keyPair.public.encoded)
    }

    private fun deriveSharedKey(peerPubBase64: String): SecretKeySpec? {
        sharedCache[peerPubBase64]?.let { return it }
        return try {
            val pubBytes = decodeB64(peerPubBase64)
            val kf = KeyFactory.getInstance("EC")
            val peerKey = kf.generatePublic(X509EncodedKeySpec(pubBytes))
            val ka = KeyAgreement.getInstance("ECDH")
            ka.init(keyPair.private)
            ka.doPhase(peerKey, true)
            val secret = ka.generateSecret()
            // SHA-256 digest of ECDH shared secret for AES-256 key
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest(secret)
            SecretKeySpec(hash, "AES").also { sharedCache[peerPubBase64] = it }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Encrypts plaintext for a recipient with their X.509 EC public key (Base64).
     * Returns pair (ivBase64, cipherBase64) or null if key derivation fails.
     */
    fun encrypt(plaintext: String, peerPubBase64: String): Pair<String, String>? {
        val key = deriveSharedKey(peerPubBase64) ?: return null
        return try {
            val iv = ByteArray(12)
            random.nextBytes(iv)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            encodeB64(iv) to encodeB64(encrypted)
        } catch (_: Exception) {
            null
        }
    }

    fun decrypt(ivBase64: String, cipherBase64: String, peerPubBase64: String): String? {
        val key = deriveSharedKey(peerPubBase64) ?: return null
        return try {
            val iv = decodeB64(ivBase64)
            val ct = decodeB64(cipherBase64)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private val ENCODE_TABLE = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray()

        // Pure Kotlin Base64 so unit tests & minSdk 24 work without android.util.Base64
        fun encodeB64(data: ByteArray): String {
            val out = StringBuilder((data.size + 2) / 3 * 4)
            var i = 0
            while (i < data.size) {
                val b0 = data[i].toInt() and 0xFF
                val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else 0
                val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else 0
                out.append(ENCODE_TABLE[b0 ushr 2])
                out.append(ENCODE_TABLE[((b0 and 0x03) shl 4) or (b1 ushr 4)])
                out.append(if (i + 1 < data.size) ENCODE_TABLE[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
                out.append(if (i + 2 < data.size) ENCODE_TABLE[b2 and 0x3F] else '=')
                i += 3
            }
            return out.toString()
        }

        fun decodeB64(str: String): ByteArray {
            val clean = str.filter { it != '\n' && it != '\r' && it != ' ' }
            if (clean.isEmpty()) return ByteArray(0)
            val pad = clean.takeLastWhile { it == '=' }.length
            val outLen = clean.length * 3 / 4 - pad
            val out = ByteArray(outLen)
            var outIdx = 0
            var i = 0
            while (i < clean.length) {
                val c0 = b64Val(clean[i])
                val c1 = b64Val(clean[i + 1])
                val c2 = if (clean[i + 2] == '=') 0 else b64Val(clean[i + 2])
                val c3 = if (clean[i + 3] == '=') 0 else b64Val(clean[i + 3])
                val triplet = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
                if (outIdx < outLen) out[outIdx++] = ((triplet ushr 16) and 0xFF).toByte()
                if (outIdx < outLen) out[outIdx++] = ((triplet ushr 8) and 0xFF).toByte()
                if (outIdx < outLen) out[outIdx++] = (triplet and 0xFF).toByte()
                i += 4
            }
            return out
        }

        private fun b64Val(c: Char): Int = when (c) {
            in 'A'..'Z' -> c - 'A'
            in 'a'..'z' -> c - 'a' + 26
            in '0'..'9' -> c - '0' + 52
            '+' -> 62
            '/' -> 63
            else -> 0
        }
    }
}
