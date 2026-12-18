package com.plenara.app.data

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * App-lock PIN hashing (v0.11.1). The PIN itself is never stored; only
 * a salted PBKDF2-HMAC-SHA256 hash in the form
 * "pbkdf2:iterations:saltB64:hashB64" (Base64 NO_WRAP), kept in
 * [AppPreferences.appLockPinHash] and stripped from every export.
 *
 * Synchronous CPU work (~120k iterations): callers must run this off
 * the main thread (performance red line 5).
 */
object PinLock {

    private const val ITERATIONS = 120_000
    private const val MIN_ITERATIONS = 10_000
    private const val MAX_ITERATIONS = 600_000
    private const val SALT_BYTES = 16
    private const val HASH_BITS = 256
    private const val KDF = "PBKDF2WithHmacSHA256"

    /** Hashes [pin] with a fresh random salt. */
    fun hash(pin: String): String {
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val derived = derive(pin, salt, ITERATIONS)
        return "pbkdf2:$ITERATIONS:" +
            Base64.encodeToString(salt, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(derived, Base64.NO_WRAP)
    }

    /**
     * True when [pin] matches [stored]. Malformed stored values return
     * false; comparison is constant-time.
     */
    fun verify(pin: String, stored: String): Boolean {
        if (pin.isEmpty() || stored.isBlank()) return false
        return runCatching {
            val parts = stored.split(":")
            require(parts.size == 4 && parts[0] == "pbkdf2")
            val iterations = parts[1].toInt()
            require(iterations in MIN_ITERATIONS..MAX_ITERATIONS)
            val salt = Base64.decode(parts[2], Base64.NO_WRAP)
            val expected = Base64.decode(parts[3], Base64.NO_WRAP)
            require(salt.size in 8..64 && expected.isNotEmpty())
            val actual = derive(pin, salt, iterations)
            MessageDigest.isEqual(actual, expected)
        }.getOrDefault(false)
    }

    private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, HASH_BITS)
        try {
            return SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
