package app.maya.screen.state

/**
 * Neutral screen-side state marker: [allOf] must all match, if [anyOf] is non-empty at least one
 * alternative set must match entirely, and none of [noneOf] may match. Base design §5.2.
 */
data class StateSpec(
    val id: String,
    val allOf: List<String> = emptyList(),
    val anyOf: List<List<String>> = emptyList(),
    val noneOf: List<String> = emptyList(),
    val fixtures: List<String> = emptyList(),
)
