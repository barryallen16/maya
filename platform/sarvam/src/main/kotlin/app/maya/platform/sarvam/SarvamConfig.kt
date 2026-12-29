package app.maya.platform.sarvam

/** Wiring for one Sarvam endpoint. The key is read per call so onboarding can change it without a rebuild. */
data class SarvamConfig(
    val baseUrl: String,
    val apiKey: () -> String?,
    val model: String = "sarvam-105b-conversations",
    val connectTimeoutMs: Int = 3_000,
    val readTimeoutMs: Int = 12_000,
    val maxRetries: Int = 2,
) {
    init {
        require(baseUrl.isNotBlank()) { "baseUrl must not be blank" }
        require(connectTimeoutMs > 0) { "connectTimeoutMs must be positive" }
        require(readTimeoutMs > 0) { "readTimeoutMs must be positive" }
        require(maxRetries >= 0) { "maxRetries must not be negative" }
    }
}
