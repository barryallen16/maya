package app.maya.understand.eot

/**
 * Per-user end-of-turn tunables. Base design §6.2 line 461.
 *
 * `COMPLETE` [0.6, 1.0] s, `UNSURE` [1.0, 2.0] s, `UNFINISHED` [2.2, 3.0] s; ending early is worse
 * than late, so every wait is validated on construction and an out-of-range value is rejected with
 * an [IllegalArgumentException]. [shortAnswer] selects the confirm-window profile (COMPLETE after
 * 0.3 s inside a 4 s window) instead of the normal COMPLETE wait. `vadSilenceMs` (300 ms) ends
 * speech; `capMs` (15 s) is the hard cap that speaks `LISTEN_CAP`.
 */
data class EotTunables(
    val completeMs: Int = DEFAULT_COMPLETE_MS,
    val unsureMs: Int = DEFAULT_UNSURE_MS,
    val unfinishedMs: Int = DEFAULT_UNFINISHED_MS,
    val shortAnswerCompleteMs: Int = DEFAULT_SHORT_ANSWER_COMPLETE_MS,
    val shortAnswerWindowMs: Int = DEFAULT_SHORT_ANSWER_WINDOW_MS,
    val vadSilenceMs: Int = DEFAULT_VAD_SILENCE_MS,
    val capMs: Int = DEFAULT_CAP_MS,
    val shortAnswer: Boolean = false,
) {
    init {
        if (!shortAnswer) {
            require(completeMs in COMPLETE_RANGE_MS) {
                "completeMs must be in $COMPLETE_RANGE_MS (COMPLETE [0.6, 1.0] s), was $completeMs"
            }
        } else {
            require(completeMs == shortAnswerCompleteMs) {
                "short-answer completeMs must equal shortAnswerCompleteMs ($shortAnswerCompleteMs), was $completeMs"
            }
        }
        require(unsureMs in UNSURE_RANGE_MS) {
            "unsureMs must be in $UNSURE_RANGE_MS (UNSURE [1.0, 2.0] s), was $unsureMs"
        }
        require(unfinishedMs in UNFINISHED_RANGE_MS) {
            "unfinishedMs must be in $UNFINISHED_RANGE_MS (UNFINISHED [2.2, 3.0] s), was $unfinishedMs"
        }
        require(shortAnswerCompleteMs in SHORT_ANSWER_COMPLETE_RANGE_MS) {
            "shortAnswerCompleteMs must be in $SHORT_ANSWER_COMPLETE_RANGE_MS, was $shortAnswerCompleteMs"
        }
        require(shortAnswerWindowMs in SHORT_ANSWER_WINDOW_RANGE_MS) {
            "shortAnswerWindowMs must be in $SHORT_ANSWER_WINDOW_RANGE_MS, was $shortAnswerWindowMs"
        }
        require(vadSilenceMs > 0) { "vadSilenceMs must be positive, was $vadSilenceMs" }
        require(capMs > 0) { "capMs must be positive, was $capMs" }
    }

    /** The confirm-window profile: COMPLETE after [shortAnswerCompleteMs] (0.3 s), 4 s window. */
    fun shortAnswer(): EotTunables = EotTunables(
        completeMs = shortAnswerCompleteMs,
        unsureMs = unsureMs,
        unfinishedMs = unfinishedMs,
        shortAnswerCompleteMs = shortAnswerCompleteMs,
        shortAnswerWindowMs = shortAnswerWindowMs,
        vadSilenceMs = vadSilenceMs,
        capMs = capMs,
        shortAnswer = true,
    )

    companion object {
        /** Default COMPLETE wait. Base design §6.2 line 461. */
        const val DEFAULT_COMPLETE_MS: Int = 600

        /** Default UNSURE wait. Base design §6.2 line 461. */
        const val DEFAULT_UNSURE_MS: Int = 1_000

        /** Default UNFINISHED wait. Base design §6.2 line 461. */
        const val DEFAULT_UNFINISHED_MS: Int = 2_200

        /** Short-answer profile: COMPLETE after 0.3 s. Base design §6.2 line 461. */
        const val DEFAULT_SHORT_ANSWER_COMPLETE_MS: Int = 300

        /** Short-answer profile: 4 s confirm window. Base design §6.2 line 461. */
        const val DEFAULT_SHORT_ANSWER_WINDOW_MS: Int = 4_000

        /** VAD silence that ends a speech segment. Base design §6.2 line 461. */
        const val DEFAULT_VAD_SILENCE_MS: Int = 300

        /** Hard listen cap; speaks `LISTEN_CAP`. Base design §6.2 line 461. */
        const val DEFAULT_CAP_MS: Int = 15_000

        /** Inclusive COMPLETE range: [0.6, 1.0] s. */
        val COMPLETE_RANGE_MS: IntRange = 600..1_000

        /** Inclusive UNSURE range: [1.0, 2.0] s. */
        val UNSURE_RANGE_MS: IntRange = 1_000..2_000

        /** Inclusive UNFINISHED range: [2.2, 3.0] s. */
        val UNFINISHED_RANGE_MS: IntRange = 2_200..3_000

        /** Inclusive short-answer COMPLETE range around 0.3 s. */
        val SHORT_ANSWER_COMPLETE_RANGE_MS: IntRange = 200..400

        /** Inclusive short-answer window range around 4 s. */
        val SHORT_ANSWER_WINDOW_RANGE_MS: IntRange = 3_000..5_000

        /** Default tunables from the design text. */
        val DEFAULT: EotTunables = EotTunables()
    }
}
