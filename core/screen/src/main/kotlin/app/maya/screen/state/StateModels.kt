package app.maya.screen.state

/** Injected keyguard probe: the only authority for the `keyguard` system state. Base design §5.5. */
fun interface KeyguardState {
    fun isKeyguardLocked(): Boolean
}

/** One `system_states.json` row: state id and the action taken when it matches. Base design §5.5. */
data class SystemStateRow(
    val stateId: String,
    val markers: StateSpec,
    val action: String,
)

/** First matching system state row plus its action name from `system_states.json`. */
data class SystemStateMatch(
    val stateId: String,
    val action: String,
)
