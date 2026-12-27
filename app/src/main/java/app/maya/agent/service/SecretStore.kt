package app.maya.agent.service

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.maya.agent.MainActivity
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object SecretStore {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "maya_sarvam_api_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val KEY_API_ENC = "sarvam_api_key_enc"
    private val lock = Any()

    fun saveApiKey(context: Context, rawKey: String): Boolean = synchronized(lock) {
        val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(MainActivity.KEY_API).remove(KEY_API_ENC).apply()
            return@synchronized true
        }
        return@synchronized try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = Base64.getEncoder().encodeToString(cipher.iv)
            val ct = Base64.getEncoder().encodeToString(cipher.doFinal(trimmed.toByteArray(StandardCharsets.UTF_8)))
            prefs.edit()
                .putString(KEY_API_ENC, "$iv:$ct")
                .remove(MainActivity.KEY_API)
                .apply()
            true
        } catch (e: Exception) {
            RawLog.log("secret_store", "save_failed type=${e.javaClass.simpleName}")
            false
        }
    }

    fun readApiKey(context: Context): String = synchronized(lock) {
        val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val legacy = prefs.getString(MainActivity.KEY_API, "").orEmpty().trim()
        if (legacy.isNotEmpty()) {
            saveApiKey(context, legacy)
            return@synchronized legacy
        }
        val encoded = prefs.getString(KEY_API_ENC, "").orEmpty()
        if (encoded.isEmpty()) return@synchronized ""
        val parts = encoded.split(':', limit = 2)
        if (parts.size != 2) {
            prefs.edit().remove(KEY_API_ENC).apply()
            return@synchronized ""
        }
        return@synchronized try {
            val iv = Base64.getDecoder().decode(parts[0])
            val ct = Base64.getDecoder().decode(parts[1])
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getExistingKey() ?: return@synchronized "", GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), StandardCharsets.UTF_8).trim()
        } catch (e: Exception) {
            RawLog.log("secret_store", "read_failed type=${e.javaClass.simpleName}")
            prefs.edit().remove(KEY_API_ENC).apply()
            ""
        }
    }

    fun hasApiKey(context: Context): Boolean = readApiKey(context).isNotEmpty()

    private fun getExistingKey(): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return ks.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey {
        getExistingKey()?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }
}
