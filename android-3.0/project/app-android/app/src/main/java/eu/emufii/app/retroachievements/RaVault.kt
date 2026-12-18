package eu.emufii.app.retroachievements

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The player's RetroAchievements name and Web API key. The key is theirs and opens their account to anyone holding
 * it: it is sealed with an AndroidKeyStore AES key that never leaves the device.
 */
internal class RaVault(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var user: String
        get() = prefs.getString(KEY_USER, "").orEmpty()
        set(value) = prefs.edit { putString(KEY_USER, value.trim()) }

    var apiKey: String
        get() = prefs.getString(KEY_SEALED, null)?.let(::open).orEmpty()
        set(value) = prefs.edit {
            val clean = value.trim()
            if (clean.isEmpty()) remove(KEY_SEALED) else putString(KEY_SEALED, seal(clean))
        }

    fun clear() = prefs.edit { clear() }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }
    }

    private fun seal(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    // A restored or wiped keystore cannot open what it did not seal: the key reads as absent, to be typed again.
    private fun open(stored: String): String? = runCatching {
        val (iv, body) = stored.split(':', limit = 2)
        val cipher = Cipher.getInstance(TRANSFORM).apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        }
        String(cipher.doFinal(Base64.decode(body, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    private companion object {
        const val PREFS = "retroachievements"
        const val KEY_USER = "user"
        const val KEY_SEALED = "api_key_sealed"
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "emufii_retroachievements"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
