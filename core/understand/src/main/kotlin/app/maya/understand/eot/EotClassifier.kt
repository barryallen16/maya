package app.maya.understand.eot

/**
 * Tiny complete-probability classifier: `P(end of turn | text)`. Base design §6.2 line 461.
 *
 * `shortcut: EotClassifier weights and looksUnfinished are blocked:K0.8; defaults are wired when
 * the reference artifacts arrive`. Until the flat JVM weights land in
 * `core:understand/src/main/resources/eot/`, callers inject a function through
 * [EotClassifier.of]; [Unwired] answers 0.0 so every utterance falls to the UNFINISHED branch.
 */
fun interface EotClassifier {
    /** Probability of a complete turn in [0.0, 1.0]; values outside are clamped. */
    fun completeProbability(text: String): Float

    companion object {
        /** Blocked seam default: no classifier wired yet (blocked:K0.8). */
        val Unwired: EotClassifier = EotClassifier { 0f }

        /** Wires a reference classifier once its weights are available (blocked:K0.8). */
        fun of(weights: (String) -> Float): EotClassifier = EotClassifier { text -> weights(text).coerceIn(0f, 1f) }
    }
}

/**
 * `looksUnfinished` port: true when the text trails off. Base design §6.2 line 461.
 *
 * `shortcut: EotClassifier weights and looksUnfinished are blocked:K0.8; defaults are wired when
 * the reference artifacts arrive`. [Unwired] answers false; the classifier threshold still works.
 */
fun interface UnfinishedDetector {
    /** True when the utterance looks like the user is still speaking. */
    fun looksUnfinished(text: String): Boolean

    companion object {
        /** Blocked seam default: no detector wired yet (blocked:K0.8). */
        val Unwired: UnfinishedDetector = UnfinishedDetector { false }

        /** Wires the reference detector once it is ported (blocked:K0.8). */
        fun of(weights: (String) -> Boolean): UnfinishedDetector = UnfinishedDetector { text -> weights(text) }
    }
}
