package com.myrgic.stage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import com.myrgic.stage.core.BindingStore
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the way into the Stage, a connector link or the tokens of a sign-in,
 * encrypted with a key that stays in the Android Keystore. Bindings are not
 * credentials (each is good only with the credential that made it),
 * so they are kept as they are.
 */
class Vault(context: Context) {
    private val prefs = context.getSharedPreferences("stage", Context.MODE_PRIVATE)

    fun load(): String? {
        val stored = prefs.getString(LINK, null) ?: return null
        return try {
            val (iv, sealed) = stored.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            cipher.doFinal(sealed).decodeToString()
        } catch (_: GeneralSecurityException) {
            // The keystore key is gone (a restored or reset device): the owner has to sign in again.
            clear()
            null
        }
    }

    /** Stores the first credential after a sign-in or a connect, and drops what belonged to the one before. */
    fun start(credential: String) {
        clear()
        save(credential)
    }

    /** Replaces the credential. It is on disk when this returns, because a refresh token that was used cannot be used again. */
    fun save(credential: String) {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.doFinal(credential.encodeToByteArray())
        val stored = listOf(cipher.iv, sealed).joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }
        prefs.edit(commit = true) { putString(LINK, stored) }
    }

    fun clear() = prefs.edit { clear() }

    val bindings = object : BindingStore {
        override fun get(roomId: String) = prefs.getString("$BINDING$roomId", null)
        override fun put(roomId: String, binding: String) = prefs.edit { putString("$BINDING$roomId", binding) }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "stage-link"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val LINK = "link"
        const val BINDING = "binding."
    }
}
