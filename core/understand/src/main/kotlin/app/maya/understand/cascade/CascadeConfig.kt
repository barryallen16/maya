package app.maya.understand.cascade

data class CascadeConfig(
    val maxLabellerAttempts: Int = 1,
    val eotEnabled: Boolean = false,
    val routerConfidence: Float = ROUTER_CONFIDENCE,
    val labellerConfidence: Float = LABELLER_CONFIDENCE,
) {
    init {
        require(maxLabellerAttempts == 1) { "cascade caps labeller at one attempt per utterance" }
    }

    companion object {
        const val ROUTER_CONFIDENCE: Float = 0.8f

        const val LABELLER_CONFIDENCE: Float = 0.6f
    }
}
