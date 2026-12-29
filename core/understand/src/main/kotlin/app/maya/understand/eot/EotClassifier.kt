package app.maya.understand.eot

fun interface EotClassifier {
    fun completeProbability(text: String): Float

    companion object {
        val Unwired: EotClassifier = EotClassifier { 0f }

        fun of(weights: (String) -> Float): EotClassifier = EotClassifier { text -> weights(text).coerceIn(0f, 1f) }
    }
}

fun interface UnfinishedDetector {
    fun looksUnfinished(text: String): Boolean

    companion object {
        val Unwired: UnfinishedDetector = UnfinishedDetector { false }

        fun of(weights: (String) -> Boolean): UnfinishedDetector = UnfinishedDetector { text -> weights(text) }
    }
}
