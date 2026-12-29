package app.maya.agent.sarvam

import app.maya.agent.voice.AudioIO
import app.maya.agent.voice.PcmStreamAssembler
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.UnknownHostException
import java.util.Base64
import java.util.concurrent.TimeUnit

class SarvamException(val statusCode: Int, message: String) : IOException(message)

enum class VoiceValidationResult {
    OK,
    INVALID_FORMAT,
    UNAUTHORIZED,
    INACCESSIBLE,
    NETWORK_ERROR,
}

data class PrismDecision(
    val answers: Map<String, JSONObject>,
) {
    fun probabilityYes(question: String): Double? {
        val answer = answers[question] ?: return null
        if (answer.has("noul")) {
            val value = answer.optDouble("noul", Double.NaN)
            return if (value.isFinite()) value else null
        }
        if (answer.has("probabilities")) {
            val probs = answer.optJSONObject("probabilities") ?: return null
            val key = when {
                probs.has("yes") -> "yes"
                probs.has("true") -> "true"
                else -> return null
            }
            val value = probs.optDouble(key, Double.NaN)
            return if (value.isFinite()) value else null
        }
        if (answer.has("score")) {
            val value = answer.optDouble("score", Double.NaN)
            return if (value.isFinite()) value else null
        }
        return null
    }
}

class SarvamClient(
    private val apiKey: String,
    private val baseUrl: String = SarvamEndpoint.baseUrl,
    internal val http: OkHttpClient = sharedHttpClient,
    private val isCancelled: () -> Boolean = { false },
    private val onChatMeta: ((String) -> Unit)? = null,
) {
    @Volatile
    private var activeCall: Call? = null

    @Volatile
    var lastLanguageCode: String? = null
        private set

    fun cancel() {
        activeCall?.cancel()
    }
    fun transcribe(
        audioBytes: ByteArray,
        fileName: String = "command.wav",
        mode: String = "codemix",
        languageCode: String? = null,
        keyterms: List<String> = emptyList(),
    ): String {
        fun buildRequest(terms: List<String>): Request {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", fileName, audioBytes.toRequestBody("audio/wav".toMediaType()))
                .addFormDataPart("model", MODEL_SAARAS)
                .addFormDataPart("mode", mode)
                .apply {
                    if (!languageCode.isNullOrBlank()) addFormDataPart("language_code", languageCode)
                    if (terms.isNotEmpty()) {
                        val arr = JSONArray()
                        terms.take(50).forEach { term ->
                            val clean = term.trim().take(64)
                            if (clean.isNotEmpty()) arr.put(clean)
                        }
                        if (arr.length() > 0) addFormDataPart("keyterms", arr.toString())
                    }
                }
                .build()
            return baseRequest("$baseUrl/speech-to-text").post(body).build()
        }

        val json = try {
            executeJson(buildRequest(keyterms))
        } catch (e: SarvamException) {
            if (e.statusCode == 400 && keyterms.isNotEmpty()) {
                executeJson(buildRequest(emptyList()))
            } else {
                throw e
            }
        }
        lastLanguageCode = json.optString("language_code").trim().takeIf { it.isNotEmpty() && it != "null" }
        return json.optString("transcript").trim()
    }

    fun synthesize(
        text: String,
        languageCode: String = DEFAULT_TTS_LANGUAGE,
        speaker: String? = DEFAULT_SPEAKER,
        pace: Double = 1.0,
    ): ByteArray {
        val payload = JSONObject()
            .put("text", text)
            .put("target_language_code", languageCode)
            .put("model", MODEL_BULBUL)
            .put("pace", pace.coerceIn(0.5, 2.0))
            .put("speech_sample_rate", 24000)
            .apply {
                if (!speaker.isNullOrBlank()) put("speaker", speaker)
            }

        val request = baseRequest("$baseUrl/text-to-speech")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        val json = executeJson(request)
        val audioBase64 = json.optJSONArray("audios")?.optString(0).orEmpty()
        if (audioBase64.isEmpty()) throw SarvamException(502, "missing audio payload")
        return Base64.getDecoder().decode(audioBase64)
    }

    fun synthesizeClone(
        text: String,
        languageCode: String = DEFAULT_TTS_LANGUAGE,
        voiceId: String,
    ): ByteArray {
        val normalizedLang = normalizeCloneLanguage(languageCode)
            ?: throw SarvamException(400, "unsupported clone language")
        val chunks = chunkTextForClone(text)
        if (chunks.isEmpty()) throw SarvamException(400, "empty clone text")
        if (chunks.size == 1) {
            return synthesizeCloneChunk(chunks[0], normalizedLang, voiceId)
        }
        val audioChunks = chunks.map { chunk ->
            synthesizeCloneChunk(chunk, normalizedLang, voiceId)
        }
        return concatenateWavChunks(audioChunks)
    }

    private fun synthesizeCloneChunk(
        text: String,
        languageCode: String,
        voiceId: String,
    ): ByteArray {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("voice_id", voiceId)
            .addFormDataPart("text", text)
            .addFormDataPart("language_code", languageCode)
            .build()
        val request = baseRequest("$baseUrl/voices/clone")
            .post(body)
            .build()
        val json = executeJson(request)
        val audioBase64 = json.optString("audio_b64").ifBlank {
            json.optJSONObject("data")?.optString("audio_b64").orEmpty()
        }.ifBlank {
            json.optJSONArray("audios")?.optString(0).orEmpty()
        }
        if (audioBase64.isEmpty()) throw SarvamException(502, "missing cloned audio payload")
        return Base64.getDecoder().decode(audioBase64)
    }

    fun validateVoiceId(
        voiceId: String,
        languageCode: String = DEFAULT_TTS_LANGUAGE,
    ): VoiceValidationResult {
        val trimmed = voiceId.trim()
        if (trimmed.isEmpty()) return VoiceValidationResult.INVALID_FORMAT
        val normalizedLang = normalizeCloneLanguage(languageCode) ?: DEFAULT_TTS_LANGUAGE
        return try {
            synthesizeCloneChunk("OK", normalizedLang, trimmed)
            VoiceValidationResult.OK
        } catch (e: SarvamException) {
            when (e.statusCode) {
                401 -> VoiceValidationResult.UNAUTHORIZED
                400, 403, 404 -> VoiceValidationResult.INACCESSIBLE
                429, in 500..599 -> VoiceValidationResult.NETWORK_ERROR
                else -> VoiceValidationResult.INACCESSIBLE
            }
        } catch (_: IOException) {
            VoiceValidationResult.NETWORK_ERROR
        }
    }

    fun translate(
        input: String,
        sourceLanguageCode: String = "auto",
        targetLanguageCode: String = "en-IN",
        mode: String? = null,
    ): String {
        val payload = JSONObject()
            .put("input", input)
            .put("source_language_code", sourceLanguageCode)
            .put("target_language_code", targetLanguageCode)
            .put("model", MODEL_MAYURA)
            .apply { if (!mode.isNullOrBlank()) put("mode", mode) }

        val request = baseRequest("$baseUrl/translate")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        val json = executeJson(request)
        return json.optString("translated_text").trim()
    }

    fun chat(
        systemPrompt: String,
        userPrompt: String,
        model: String = MODEL_105B,
        temperature: Double = 0.1,
        maxTokens: Int? = null,
        disableReasoning: Boolean = false,
        jsonMode: Boolean = false,
    ): String {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", systemPrompt))
            .put(JSONObject().put("role", "user").put("content", userPrompt))
        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("temperature", temperature)
            .apply {
                if (maxTokens != null) put("max_tokens", maxTokens)
                if (disableReasoning) put("reasoning_effort", "none")
                if (jsonMode) put("response_format", JSONObject().put("type", "json_object"))
            }

        return try {
            callChat(payload)
        } catch (e: SarvamException) {
            if (jsonMode && e.statusCode == 400) {
                payload.remove("response_format")
                callChat(payload)
            } else {
                throw e
            }
        }
    }

    fun chatWithScreenshot(
        systemPrompt: String,
        userPrompt: String,
        imageBytes: ByteArray,
        model: String = MODEL_VISION,
    ): String {
        val isJpeg = imageBytes.size >= 2 &&
            imageBytes[0] == 0xFF.toByte() &&
            imageBytes[1] == 0xD8.toByte()
        val mime = if (isJpeg) "image/jpeg" else "image/png"
        val encoded = Base64.getEncoder().encodeToString(imageBytes)
        val userContent = JSONArray()
            .put(JSONObject().put("type", "text").put("text", userPrompt))
            .put(
                JSONObject()
                    .put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:$mime;base64,$encoded")),
            )
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", systemPrompt))
            .put(JSONObject().put("role", "user").put("content", userContent))
        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("reasoning_effort", "none")

        return callChat(payload)
    }

    fun decide(state: JSONObject, questions: JSONObject): PrismDecision {
        val payload = JSONObject()
            .put("model", MODEL_PRISM)
            .put("state", state)
            .put("questions", questions)

        val request = baseRequest("$baseUrl/v2/systemone")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        val json = executeJson(request)
        val rawAnswers = json.optJSONObject("decisions") ?: json.optJSONObject("answers") ?: JSONObject()
        val map = LinkedHashMap<String, JSONObject>()
        val keys = rawAnswers.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            map[key] = rawAnswers.optJSONObject(key) ?: JSONObject()
        }
        return PrismDecision(map)
    }

    private fun callChat(payload: JSONObject): String {
        val request = baseRequest("$baseUrl/v2/chat/completions")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        val json = executeJson(request)
        val choice = json.optJSONArray("choices")?.optJSONObject(0)
        val finish = choice?.optString("finish_reason").orEmpty()
        val message = choice?.optJSONObject("message")
        val contentNull = message == null || message.isNull("content")
        val hasReasoning = message != null && !message.isNull("reasoning_content") &&
            message.optString("reasoning_content").isNotEmpty()
        val outTok = json.optJSONObject("usage")?.optInt("completion_tokens", -1) ?: -1
        onChatMeta?.invoke("chat_meta finish=$finish outTok=$outTok hasReason=$hasReasoning contentNull=$contentNull")
        if (finish == "length") throw SarvamException(502, "truncated reply")
        if (contentNull) return ""
        return message!!.optString("content").trim()
    }

    private fun baseRequest(url: String): Request.Builder {
        return Request.Builder()
            .url(url)
            .header("api-subscription-key", apiKey)
    }

    private fun executeJson(request: Request): JSONObject {
        var attempt = 0
        var delayMs = 400L
        while (true) {
            if (isCancelled()) throw SarvamException(499, "cancelled")
            attempt++
            val call = http.newCall(request)
            activeCall = call
            try {
                call.execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        return if (raw.isBlank()) JSONObject() else JSONObject(raw)
                    }
                    val retryable = response.code == 429 || response.code in 500..599
                    if (retryable && attempt < MAX_ATTEMPTS && !isCancelled()) {
                        val waitMs = if (response.code == 429) {
                            response.header("Retry-After")?.toLongOrNull()?.times(1000L)?.coerceIn(400L, 10_000L) ?: delayMs
                        } else {
                            delayMs
                        }
                        sleepInterruptible(waitMs)
                        delayMs *= 2
                        return@use
                    }
                    throw SarvamException(response.code, "sarvam api error ${response.code}: $raw")
                }
            } catch (e: IOException) {
                if (e is SarvamException) throw e
                if (isCancelled() || call.isCanceled()) throw SarvamException(499, "cancelled")
                if (e is UnknownHostException) throw e
                if (attempt >= MAX_ATTEMPTS) throw e
                sleepInterruptible(delayMs)
                delayMs *= 2
            } finally {
                if (activeCall === call) activeCall = null
            }
        }
    }

    private fun sleepInterruptible(ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (isCancelled()) throw SarvamException(499, "cancelled")
            Thread.sleep(minOf(50L, end - System.currentTimeMillis()).coerceAtLeast(1L))
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = SarvamEndpoint.DEFAULT_BASE_URL
        const val MODEL_SAARAS = "saaras:v4"
        const val MODEL_BULBUL = "bulbul:v4-flash"
        const val DEFAULT_TTS_LANGUAGE = "ta-IN"
        const val DEFAULT_SPEAKER = "gokul_ta_narration"
        const val MODEL_MAYURA = "mayura:v1"
        const val MODEL_105B = "sarvam-105b"
        const val MODEL_CONVERSATIONS = "sarvam-105b-conversations"
        const val MODEL_VISION = "qwen38-27b"
        const val MODEL_PRISM = "sarvam-prism"
        const val CLONE_MAX_CHARS = 1000
        const val CLONE_DEFAULT_SAMPLE_RATE = 22_050

        val CLONE_SUPPORTED_LANGUAGES: Set<String> = setOf(
            "as-IN", "bn-IN", "en-IN", "gu-IN", "hi-IN", "kn-IN",
            "ml-IN", "mr-IN", "od-IN", "pa-IN", "ta-IN", "te-IN",
        )

        private val CLONE_SUPPORTED_BY_LOWER: Map<String, String> =
            CLONE_SUPPORTED_LANGUAGES.associateBy { it.lowercase() }

        fun normalizeCloneLanguage(languageCode: String?): String? {
            val raw = languageCode?.trim()?.lowercase()?.replace('_', '-').orEmpty()
            if (raw.isEmpty()) return null
            val candidate = if (raw == "or-in") "od-in" else raw
            return CLONE_SUPPORTED_BY_LOWER[candidate]
        }

        fun isCloneLanguageSupported(languageCode: String?): Boolean =
            normalizeCloneLanguage(languageCode) != null

        fun chunkTextForClone(text: String, maxChars: Int = CLONE_MAX_CHARS): List<String> {
            val limit = maxChars.coerceAtLeast(1)
            var remaining = text.trim()
            if (remaining.isEmpty()) return emptyList()
            val chunks = ArrayList<String>()
            while (remaining.length > limit) {
                val window = remaining.substring(0, limit)
                val sentenceEnd = maxOf(
                    window.lastIndexOf('.'),
                    window.lastIndexOf('?'),
                    window.lastIndexOf('!'),
                    window.lastIndexOf('।'),
                    window.lastIndexOf('\n'),
                )
                val splitAt = when {
                    sentenceEnd >= limit / 2 -> sentenceEnd + 1
                    else -> {
                        val spaceEnd = window.lastIndexOf(' ')
                        if (spaceEnd > 0) spaceEnd else limit
                    }
                }
                val chunk = remaining.substring(0, splitAt).trim()
                if (chunk.isNotEmpty()) chunks.add(chunk)
                remaining = remaining.substring(splitAt).trimStart()
            }
            if (remaining.isNotEmpty()) chunks.add(remaining)
            return chunks
        }

        fun concatenateWavChunks(chunks: List<ByteArray>): ByteArray {
            if (chunks.isEmpty()) return ByteArray(0)
            if (chunks.size == 1) return chunks[0]
            val pcmOut = ByteArrayOutputStream()
            var detectedRate = CLONE_DEFAULT_SAMPLE_RATE
            var rateSet = false
            for (chunk in chunks) {
                val assembler = PcmStreamAssembler()
                val pcm = assembler.accept(chunk)
                val rate = assembler.sampleRate
                if (!rateSet && rate != null) {
                    detectedRate = rate
                    rateSet = true
                }
                pcmOut.write(pcm)
            }
            return AudioIO.wrapWav(pcmOut.toByteArray(), detectedRate, 1, 16)
        }

        private const val MAX_ATTEMPTS = 3
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        internal val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()
        }

        private const val PREWARM_MIN_INTERVAL_MS = 20_000L

        @Volatile
        private var lastPrewarmMs = 0L

        fun prewarm(baseUrl: String = SarvamEndpoint.baseUrl, http: OkHttpClient = sharedHttpClient, nowMs: Long = System.currentTimeMillis()): Boolean {
            if (!shouldPrewarm(lastPrewarmMs, nowMs)) return false
            lastPrewarmMs = nowMs
            val request = Request.Builder().url("$baseUrl/v2/models").get().build()
            http.newCall(request).enqueue(object : okhttp3.Callback {
                override fun onFailure(call: Call, e: IOException) = Unit
                override fun onResponse(call: Call, response: okhttp3.Response) {
                    response.close()
                }
            })
            return true
        }

        fun shouldPrewarm(lastPrewarmMs: Long, nowMs: Long): Boolean = nowMs - lastPrewarmMs >= PREWARM_MIN_INTERVAL_MS
    }
}
