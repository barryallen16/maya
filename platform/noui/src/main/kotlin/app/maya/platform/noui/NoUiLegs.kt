package app.maya.platform.noui

import android.content.Context
import app.maya.contracts.ExecutorId
import app.maya.orchestrator.router.NoUiExecutor

/**
 * Wiring of the implemented no-UI legs: `noui.apps`, `noui.clock`, `noui.media` and
 * `noui.settings`, matching the executor ids in `policy/capabilities.json`. Base design §5.6.
 */
class NoUiLegs(private val context: Context) {
    /** Every implemented leg keyed by its [ExecutorId]; an id with no leg is absent, never invented. */
    fun executors(): Map<ExecutorId, NoUiExecutor> = linkedMapOf(
        ExecutorId(APP_ID) to AppsExecutor(context),
        ExecutorId(CLOCK_ID) to ClockExecutor(context),
        ExecutorId(MEDIA_ID) to MediaExecutor(context),
        ExecutorId(SETTINGS_ID) to SettingsExecutor(context),
    )
}
