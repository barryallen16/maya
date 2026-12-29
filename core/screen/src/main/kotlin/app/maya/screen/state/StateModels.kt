package app.maya.screen.state

fun interface KeyguardState {
    fun isKeyguardLocked(): Boolean
}

data class SystemStateRow(
    val stateId: String,
    val markers: StateSpec,
    val action: String,
)

data class SystemStateMatch(
    val stateId: String,
    val action: String,
)
