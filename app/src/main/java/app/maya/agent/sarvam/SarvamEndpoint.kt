package app.maya.agent.sarvam

import app.maya.agent.BuildConfig

object SarvamEndpoint {
    const val DEFAULT_BASE_URL = "https://api.sarvam.ai"

    const val MOCK_KEY = "sarvam-mock"

    private val MOCK_ORIGIN = Regex("^https?://10\\.0\\.2\\.2(?::\\d{1,5})?$")

    @Volatile
    var baseUrl: String = DEFAULT_BASE_URL
        private set

    val isMock: Boolean get() = baseUrl != DEFAULT_BASE_URL

    fun configure(override: String?, allowed: Boolean = BuildConfig.DEBUG): String {
        baseUrl = if (allowed) normalize(override) ?: DEFAULT_BASE_URL else DEFAULT_BASE_URL
        return baseUrl
    }

    fun normalize(raw: String?): String? {
        val origin = raw?.trim()?.trimEnd('/') ?: return null
        return origin.takeIf { MOCK_ORIGIN.matches(it) }
    }

    fun realtimeSttUrl(base: String = baseUrl): String {
        val socketBase = when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> base
        }
        return "$socketBase/speech-to-text-realtime/ws"
    }

    fun keyFor(savedKey: String): String = if (isMock) MOCK_KEY else savedKey
}
