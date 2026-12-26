package app.maya.agent.core

object FollowUp {
    const val MAX_DEPTH = 1
    const val LISTEN_TIMEOUT_MS = 5_000L

    enum class Action { LISTEN, RUN, IDLE }

    fun shouldListen(status: String, followUpDepth: Int, stopped: Boolean): Boolean =
        !stopped && status == "done" && followUpDepth < MAX_DEPTH

    fun afterListen(transcript: String?, stopped: Boolean): Action =
        if (!stopped && transcript != null && AppMatcher.isUsableCommand(transcript)) Action.RUN else Action.IDLE
}
