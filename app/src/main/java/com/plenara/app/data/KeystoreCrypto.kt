package com.plenara.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts the user's API key with an AES-256-GCM key that never leaves the
 * Android Keystore. Stored form: Base64(iv) + ":" + Base64(ciphertext).
 * Plaintext keys are never logged or persisted.
 *
 * v0.7.0 PERF: decrypt results are cached in memory (bounded, keyed by the
 * SHA-256 of the stored ciphertext form) and the Keystore [SecretKey]
 * handle is cached, so repeated settings/config resolution no longer pays
 * a Keystore IPC + AES-GCM round trip per prefs emission. The cache holds
 * at most [MAX_CACHED_KEYS] plaintexts for the process lifetime only; it is
 * never written to disk or logged.
 */
object KeystoreCrypto {
    private const val ALIAS = "plenara_api_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val MAX_CACHED_KEYS = 16

    @Volatile
    private var cachedSecretKey: SecretKey? = null

    /** Access-ordered LRU: SHA-256(stored) hex -> plaintext. Guarded by itself. */
    private val decryptCache =
        object : LinkedHashMap<String, String>(MAX_CACHED_KEYS, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, String>?,
            ): Boolean = size > MAX_CACHED_KEYS
        }

    private fun cacheKey(stored: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(stored.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }

    private fun cacheGet(stored: String): String? =
        synchronized(decryptCache) { decryptCache[cacheKey(stored)] }

    private fun cachePut(stored: String, plaintext: String) {
        synchronized(decryptCache) { decryptCache[cacheKey(stored)] = plaintext }
    }

    private fun secretKey(): SecretKey {
        cachedSecretKey?.let { return it }
        return synchronized(this) {
            cachedSecretKey?.let { return@synchronized it }
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val existing =
                (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            val key = existing ?: run {
                val generator =
                    KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                generator.init(
                    KeyGenParameterSpec.Builder(
                        ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
                generator.generateKey()
            }
            cachedSecretKey = key
            key
        }
    }

    fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val stored = Base64.encodeToString(iv, Base64.NO_WRAP) +
            ":" + Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        // Warm the cache: the just-saved key is usually read back at once.
        cachePut(stored, plaintext)
        return stored
    }

    /** Returns null if the value is malformed or cannot be decrypted. */
    fun decrypt(stored: String): String? {
        cacheGet(stored)?.let { return it }
        val plaintext = runCatching {
            val parts = stored.split(":", limit = 2)
            require(parts.size == 2)
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull() ?: return null
        cachePut(stored, plaintext)
        return plaintext
    }
}
