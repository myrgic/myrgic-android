package com.myrgic.stage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import com.myrgic.stage.core.BindingStore
import com.myrgic.stage.core.StageLink
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the connector link encrypted with a key that stays in the Android
 * Keystore. Bindings are not credentials (each is good only with the link),
 * so they are kept as they are.
 */
class LinkVault(context: Context) {
    private val prefs = context.getSharedPreferences("stage", Context.MODE_PRIVATE)

    fun load(): StageLink? {
        val stored = prefs.getString(LINK, null) ?: return null
        return try {
            val (iv, sealed) = stored.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            (StageLink.parse(cipher.doFinal(sealed).decodeToString()) as? StageLink.Parsed.Ok)?.link
        } catch (_: GeneralSecurityException) {
            // The keystore key is gone (a restored or reset device): the link has to be pasted again.
            clear()
            null
        }
    }

    fun save(link: StageLink) {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.doFinal(link.reveal().encodeToByteArray())
        val stored = listOf(cipher.iv, sealed).joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }
        prefs.edit {
            clear()
            putString(LINK, stored)
        }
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
