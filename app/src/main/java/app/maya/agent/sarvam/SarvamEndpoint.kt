package app.maya.agent.sarvam

import app.maya.agent.BuildConfig

/**
 * Where Sarvam requests go: the public API, unless a debug build was pointed at the local Sarvam
 * mock that end-to-end tests run on the host (`testing/sarvam-mock`). Only debug-only code calls
 * [configure], and it refuses outside debug builds, so release builds keep the public API, its
 * TLS and the saved key.
 */
object SarvamEndpoint {
    const val DEFAULT_BASE_URL = "https://api.sarvam.ai"

    /** Sent instead of the saved key while the mock is in use: the mock needs no key and never sees the real one. */
    const val MOCK_KEY = "sarvam-mock"

    /** The host machine's loopback as an emulator sees it; the only host an override may name. */
    private val MOCK_ORIGIN = Regex("^https?://10\\.0\\.2\\.2(?::\\d{1,5})?$")

    @Volatile
    var baseUrl: String = DEFAULT_BASE_URL
        private set

    val isMock: Boolean get() = baseUrl != DEFAULT_BASE_URL

    /**
     * Uses [override] for every client created from now on when it names the mock's origin
     * (`http://10.0.2.2:<port>`), and the public API otherwise. [allowed] is false outside debug
     * builds, where nothing can be overridden. Returns the base URL in use.
     */
    fun configure(override: String?, allowed: Boolean = BuildConfig.DEBUG): String {
        baseUrl = if (allowed) normalize(override) ?: DEFAULT_BASE_URL else DEFAULT_BASE_URL
        return baseUrl
    }

    /** [raw] as a mock origin without a trailing slash, or null when it is not one. */
    fun normalize(raw: String?): String? {
        val origin = raw?.trim()?.trimEnd('/') ?: return null
        return origin.takeIf { MOCK_ORIGIN.matches(it) }
    }

    /** The realtime speech-to-text socket of [base]: wss for https, ws for http. */
    fun realtimeSttUrl(base: String = baseUrl): String {
        val socketBase = when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> base
        }
        return "$socketBase/speech-to-text-realtime/ws"
    }

    /** The key to send: the saved one, or [MOCK_KEY] while the mock is in use. */
    fun keyFor(savedKey: String): String = if (isMock) MOCK_KEY else savedKey
}
