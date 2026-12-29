package app.maya.platform.noui

import android.content.Context
import app.maya.contracts.ExecutorId
import app.maya.orchestrator.router.NoUiExecutor

class NoUiLegs(private val context: Context) {
    fun executors(): Map<ExecutorId, NoUiExecutor> = linkedMapOf(
        ExecutorId(APP_ID) to AppsExecutor(context),
        ExecutorId(CLOCK_ID) to ClockExecutor(context),
        ExecutorId(MEDIA_ID) to MediaExecutor(context),
        ExecutorId(SETTINGS_ID) to SettingsExecutor(context),
    )
}
