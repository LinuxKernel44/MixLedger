package io.github.linuxkernel44.mixledger.data.secure

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Minimal string key-value storage. The app depends on this, so tests can swap in memory. */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
}

/** Non-persistent store for tests and demo mode. */
class MemoryStore : KeyValueStore {
    private val map = HashMap<String, String>()

    @Synchronized override fun getString(key: String): String? = map[key]

    @Synchronized override fun putString(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }
}

/**
 * Session secrets (cookies, CSRF token, server URL) encrypted with an AES-256-GCM key that lives in the Android
 * Keystore and never leaves it. Each value is bound to its own entry name as associated data, so ciphertexts cannot be
 * swapped between entries. If a value cannot be decrypted (key lost after a restore, tampering) it is dropped and
 * reads as absent, which sends the user back to sign in rather than crashing.
 */
class SecureStore(context: Context, fileName: String = "mixledger_secure") : KeyValueStore {
    private val prefs = context.applicationContext.getSharedPreferences(fileName, Context.MODE_PRIVATE)

    @Synchronized
    override fun getString(key: String): String? {
        val stored = prefs.getString(key, null) ?: return null
        return runCatching { decrypt(key, stored) }.getOrElse {
            prefs.edit().remove(key).apply()
            null
        }
    }

    @Synchronized
    override fun putString(key: String, value: String?) {
        if (value == null) prefs.edit().remove(key).apply()
        else prefs.edit().putString(key, encrypt(key, value)).apply()
    }

    private fun encrypt(entry: String, plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD(entry.toByteArray())
        val iv = cipher.iv
        val body = cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(iv + body, Base64.NO_WRAP)
    }

    private fun decrypt(entry: String, stored: String): String {
        val raw = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, raw, 0, IV_BYTES))
        cipher.updateAAD(entry.toByteArray())
        return String(cipher.doFinal(raw, IV_BYTES, raw.size - IV_BYTES))
    }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "mixledger_session_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
