package app.maya.screen.state

data class StateSpec(
    val id: String,
    val allOf: List<String> = emptyList(),
    val anyOf: List<List<String>> = emptyList(),
    val noneOf: List<String> = emptyList(),
    val fixtures: List<String> = emptyList(),
)
