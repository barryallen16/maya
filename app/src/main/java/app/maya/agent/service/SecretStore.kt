package app.maya.agent.service

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.maya.agent.BuildConfig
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
    private const val KEY_VOICE_ID_ENC = "custom_voice_id_enc"
    private val VOICE_ID_PATTERN = Regex("^[A-Za-z0-9][A-Za-z0-9_-]{2,127}$")
    private val lock = Any()

    fun isValidVoiceIdFormat(rawVoiceId: String): Boolean {
        val trimmed = rawVoiceId.trim()
        return trimmed.isEmpty() || VOICE_ID_PATTERN.matches(trimmed)
    }

    fun saveApiKey(context: Context, rawKey: String): Boolean = saveSecret(context, KEY_API_ENC, rawKey, MainActivity.KEY_API)

    fun readApiKey(context: Context): String =
        readSecret(context, KEY_API_ENC, MainActivity.KEY_API).ifEmpty { BuildConfig.DEBUG_SARVAM_API_KEY }

    fun hasApiKey(context: Context): Boolean = readApiKey(context).isNotEmpty()

    fun saveVoiceId(context: Context, rawVoiceId: String): Boolean {
        val trimmed = rawVoiceId.trim()
        if (!isValidVoiceIdFormat(trimmed)) return false
        val previous = readVoiceId(context)
        val saved = saveSecret(context, KEY_VOICE_ID_ENC, trimmed)
        if (saved && previous != trimmed) {
            val deleted = clearCueCache(context.cacheDir)
            RawLog.log("phrase_cache", "cleared=$deleted reason=voice_change")
        }
        return saved
    }

    fun readVoiceId(context: Context): String =
        readSecret(context, KEY_VOICE_ID_ENC).ifEmpty { BuildConfig.DEBUG_SARVAM_VOICE_ID }

    fun hasVoiceId(context: Context): Boolean = readVoiceId(context).isNotEmpty()

    private fun saveSecret(context: Context, encKey: String, rawValue: String, legacyKey: String? = null): Boolean = synchronized(lock) {
        val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().apply {
                if (legacyKey != null) remove(legacyKey)
                remove(encKey)
            }.apply()
            return@synchronized true
        }
        return@synchronized try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = Base64.getEncoder().encodeToString(cipher.iv)
            val ct = Base64.getEncoder().encodeToString(cipher.doFinal(trimmed.toByteArray(StandardCharsets.UTF_8)))
            prefs.edit()
                .putString(encKey, "$iv:$ct")
                .apply { if (legacyKey != null) remove(legacyKey) }
                .apply()
            true
        } catch (e: Exception) {
            RawLog.log("secret_store", "save_failed type=${e.javaClass.simpleName}")
            false
        }
    }

    private fun readSecret(context: Context, encKey: String, legacyKey: String? = null): String = synchronized(lock) {
        val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        if (legacyKey != null) {
            val legacy = prefs.getString(legacyKey, "").orEmpty().trim()
            if (legacy.isNotEmpty()) {
                saveSecret(context, encKey, legacy, legacyKey)
                return@synchronized legacy
            }
        }
        val encoded = prefs.getString(encKey, "").orEmpty()
        if (encoded.isEmpty()) return@synchronized ""
        val parts = encoded.split(':', limit = 2)
        if (parts.size != 2) {
            prefs.edit().remove(encKey).apply()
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
            prefs.edit().remove(encKey).apply()
            ""
        }
    }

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
