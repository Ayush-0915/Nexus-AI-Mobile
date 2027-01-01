package com.nexusai.mobile.core

import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 100% wire-compatible with Nexus AI PC (`src/NexusAI.Service/Connect/Phone.cs` -> Box)
 * and `cloud/app/box.js`:
 * - HKDF-SHA256 with 32 zero-byte salt and info `"nexus/v1/" + label`
 * - AES-256-GCM with 12-byte random IV, 128-bit auth tag, and UTF-8 AAD (`about`)
 * - Base64url without padding
 */
class PcSyncCrypto(masterBase64Url: String) {
    private val masterBytes = decodeB64Url(masterBase64Url)
    private val aesKey = SecretKeySpec(hkdfSha256(masterBytes, "box"), "AES")
    val phoneToken: String = encodeB64Url(hkdfSha256(masterBytes, "phone"))
    val pcToken: String = encodeB64Url(hkdfSha256(masterBytes, "pc"))

    fun seal(about: String, plainJson: String): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, aesKey, GCMParameterSpec(128, iv))
        cipher.updateAAD(about.toByteArray(StandardCharsets.UTF_8))
        val sealed = cipher.doFinal(plainJson.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(iv.size + sealed.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(sealed, 0, combined, iv.size, sealed.size)
        return encodeB64Url(combined)
    }

    fun open(about: String, boxBase64Url: String): String {
        val combined = decodeB64Url(boxBase64Url)
        require(combined.size >= 28) { "Encrypted payload is too short." }
        val iv = combined.copyOfRange(0, 12)
        val ciphertextAndTag = combined.copyOfRange(12, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(128, iv))
        cipher.updateAAD(about.toByteArray(StandardCharsets.UTF_8))
        val plain = cipher.doFinal(ciphertextAndTag)
        return String(plain, StandardCharsets.UTF_8)
    }

    companion object {
        fun parsePairingLink(raw: String): Pair<String, String>? {
            val trimmed = raw.trim()
            val idx = trimmed.indexOf("#k=")
            if (idx <= 0) return null
            val url = trimmed.substring(0, idx).trimEnd('/')
            val key = trimmed.substring(idx + 3).trim()
            if (!url.startsWith("https://") && !url.startsWith("http://localhost") && !url.startsWith("http://127.0.0.1")) {
                return null
            }
            if (!key.matches(Regex("[A-Za-z0-9_-]{43}"))) return null
            return url to key
        }

        fun encodeB64Url(bytes: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        fun decodeB64Url(str: String): ByteArray =
            Base64.getUrlDecoder().decode(str)

        private fun hkdfSha256(ikm: ByteArray, label: String): ByteArray {
            val salt = ByteArray(32) // matches PC Box & WebCrypto box.js
            val info = ("nexus/v1/$label").toByteArray(StandardCharsets.UTF_8)
            val prk = hmacSha256(salt, ikm)
            val expandInput = ByteArray(info.size + 1)
            System.arraycopy(info, 0, expandInput, 0, info.size)
            expandInput[info.size] = 0x01
            return hmacSha256(prk, expandInput)
        }

        private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            return mac.doFinal(data)
        }
    }
}
