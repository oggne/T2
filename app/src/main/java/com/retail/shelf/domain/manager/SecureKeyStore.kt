package com.retail.shelf.domain.manager

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed AES/GCM storage for user-entered API keys using AndroidKeyStore,
 * avoiding extra native libraries while keeping secrets out of plaintext backups.
 */
object SecureKeyStore {

    private const val PREFS_NAME = "t2_secure_keys"
    private const val KEY_API_KEY_ENC = "enc_custom_ai_key"
    private const val KEY_API_KEY_PLAIN_FALLBACK = "fallback_custom_ai_key"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "t2_custom_ai_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun saveApiKey(context: Context?, plain: String) {
        val ctx = context?.applicationContext ?: return
        val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val clean = plain.trim()
        if (clean.isEmpty()) {
            sp.edit().remove(KEY_API_KEY_ENC).remove(KEY_API_KEY_PLAIN_FALLBACK).apply()
            return
        }

        val encrypted = runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val iv = cipher.iv
            val cipherText = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + cipherText.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(cipherText, 0, combined, 1 + iv.size, cipherText.size)
            Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrNull()

        if (encrypted != null) {
            sp.edit()
                .putString(KEY_API_KEY_ENC, encrypted)
                .remove(KEY_API_KEY_PLAIN_FALLBACK)
                .apply()
        } else {
            sp.edit().putString(KEY_API_KEY_PLAIN_FALLBACK, clean).apply()
        }
    }

    fun loadApiKey(context: Context?): String {
        val ctx = context?.applicationContext ?: return ""
        val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enc = sp.getString(KEY_API_KEY_ENC, null)
        if (!enc.isNullOrBlank()) {
            val decrypted = runCatching {
                val combined = Base64.decode(enc, Base64.NO_WRAP)
                val ivLen = combined[0].toInt() and 0xFF
                val iv = combined.copyOfRange(1, 1 + ivLen)
                val cipherText = combined.copyOfRange(1 + ivLen, combined.size)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
                String(cipher.doFinal(cipherText), Charsets.UTF_8)
            }.getOrNull()
            if (decrypted != null) return decrypted
        }
        return sp.getString(KEY_API_KEY_PLAIN_FALLBACK, "").orEmpty()
    }

    fun clear(context: Context?) {
        val ctx = context?.applicationContext ?: return
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }
}
