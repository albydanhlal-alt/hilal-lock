package com.hilal.applocknative

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class SecureStore(context: Context) {
    private val preferences = context.getSharedPreferences("hilal_secure_settings", Context.MODE_PRIVATE)
    private val alias = "hilal_preferences_key"

    fun get(key: String, default: String = ""): String {
        val saved = preferences.getString(key, null) ?: return default
        return try {
            val packed = Base64.decode(saved, Base64.NO_WRAP)
            require(packed.size > GCM_IV_LENGTH) { "Invalid encrypted preference" }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_LENGTH, packed, 0, GCM_IV_LENGTH))
            String(cipher.doFinal(packed, GCM_IV_LENGTH, packed.size - GCM_IV_LENGTH), Charsets.UTF_8)
        } catch (error: Exception) {
            throw IllegalStateException("تعذّرت قراءة الإعداد المحمي: $key", error)
        }
    }

    fun put(key: String, value: String) {
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val encrypted = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            preferences.edit().putString(key, Base64.encodeToString(encrypted, Base64.NO_WRAP)).apply()
        } catch (error: Exception) {
            throw IllegalStateException("تعذّر حفظ الإعداد المحمي: $key", error)
        }
    }

    fun getSet(key: String): Set<String> = get(key).split('\n').filter(String::isNotBlank).toSet()

    fun putSet(key: String, values: Set<String>) = put(key, values.sorted().joinToString("\n"))

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val GCM_IV_LENGTH = 12
        const val GCM_TAG_LENGTH = 128
    }
}
