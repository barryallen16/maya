package app.maya.understand.eot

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
        const val DEFAULT_COMPLETE_MS: Int = 600

        const val DEFAULT_UNSURE_MS: Int = 1_000

        const val DEFAULT_UNFINISHED_MS: Int = 2_200

        const val DEFAULT_SHORT_ANSWER_COMPLETE_MS: Int = 300

        const val DEFAULT_SHORT_ANSWER_WINDOW_MS: Int = 4_000

        const val DEFAULT_VAD_SILENCE_MS: Int = 300

        const val DEFAULT_CAP_MS: Int = 15_000

        val COMPLETE_RANGE_MS: IntRange = 600..1_000

        val UNSURE_RANGE_MS: IntRange = 1_000..2_000

        val UNFINISHED_RANGE_MS: IntRange = 2_200..3_000

        val SHORT_ANSWER_COMPLETE_RANGE_MS: IntRange = 200..400

        val SHORT_ANSWER_WINDOW_RANGE_MS: IntRange = 3_000..5_000

        val DEFAULT: EotTunables = EotTunables()
    }
}
