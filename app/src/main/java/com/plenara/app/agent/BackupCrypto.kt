package com.plenara.app.agent

import android.util.Base64
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

/**
 * Password-encrypted backup envelope (v0.11.1).
 *
 * Self-describing JSON so a backup file can be recognized and decrypted
 * on any install with only the password:
 * {"plenaraBackup":1,"encrypted":true,"kdf":"PBKDF2WithHmacSHA256",
 *  "iterations":120000,"salt":b64,"iv":b64,"data":b64}
 *
 * Key: PBKDF2-HMAC-SHA256, 256 bit, random 16-byte salt.
 * Cipher: AES/GCM/NoPadding, random 12-byte IV, 128-bit tag.
 * All Base64 is NO_WRAP. Synchronous CPU work: callers must run this
 * off the main thread (performance red line 5).
 */
object BackupCrypto {

    private const val ITERATIONS = 120_000
    private const val MIN_ITERATIONS = 10_000
    private const val MAX_ITERATIONS = 600_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val KDF = "PBKDF2WithHmacSHA256"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    /** True when [text] parses as a PLENARA encrypted-backup envelope. */
    fun isEncrypted(text: String): Boolean {
        val root = runCatching { JSONObject(text.trim()) }.getOrNull()
            ?: return false
        return root.optInt("plenaraBackup", 0) == 1 &&
            root.optBoolean("encrypted", false)
    }

    /** Encrypts [plain] under [password]; returns the envelope JSON. */
    fun encrypt(plain: String, password: String): String {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            deriveKey(password, salt, ITERATIONS),
            GCMParameterSpec(GCM_TAG_BITS, iv),
        )
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return JSONObject().apply {
            put("plenaraBackup", 1)
            put("encrypted", true)
            put("kdf", KDF)
            put("iterations", ITERATIONS)
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("data", Base64.encodeToString(data, Base64.NO_WRAP))
        }.toString()
    }

    /**
     * Decrypts an envelope produced by [encrypt]. Returns null on any
     * failure (wrong password, tampered or malformed envelope) and
     * never throws.
     */
    fun decrypt(envelope: String, password: String): String? =
        runCatching {
            val root = JSONObject(envelope.trim())
            require(root.optInt("plenaraBackup", 0) == 1)
            require(root.optBoolean("encrypted", false))
            require(root.optString("kdf", KDF) == KDF)
            val iterations = root.optInt("iterations", ITERATIONS)
            // Bound the work a hostile envelope can make us do.
            require(iterations in MIN_ITERATIONS..MAX_ITERATIONS)
            val salt = Base64.decode(root.getString("salt"), Base64.NO_WRAP)
            val iv = Base64.decode(root.getString("iv"), Base64.NO_WRAP)
            val data = Base64.decode(root.getString("data"), Base64.NO_WRAP)
            require(salt.size in 8..64)
            require(iv.size in 12..16)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                deriveKey(password, salt, iterations),
                GCMParameterSpec(GCM_TAG_BITS, iv),
            )
            String(cipher.doFinal(data), Charsets.UTF_8)
        }.getOrNull()

    private fun deriveKey(
        password: String,
        salt: ByteArray,
        iterations: Int,
    ): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        try {
            val encoded = SecretKeyFactory.getInstance(KDF)
                .generateSecret(spec).encoded
            return SecretKeySpec(encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
