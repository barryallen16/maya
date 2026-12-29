package app.maya.platform.noui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import app.maya.contracts.DeviceEnv
import app.maya.contracts.ExecutorId
import app.maya.contracts.FailReason
import app.maya.contracts.IntentId
import app.maya.contracts.Preflight
import app.maya.contracts.RefuseReason
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Slot
import app.maya.contracts.TurnCtx
import app.maya.contracts.Value
import app.maya.orchestrator.router.NoUiExecutor
import app.maya.orchestrator.router.NoUiResult

class AppsExecutor(private val context: Context) : NoUiExecutor {
    override val id: ExecutorId = ExecutorId(APP_ID)

    override fun preflight(ri: ResolvedIntent, env: DeviceEnv): Preflight {
        val app = (ri.args[Slot.APP]?.value as? Value.App)?.ref
            ?: return Preflight.Blocked(RefuseReason.NOT_INSTALLED, null)
        if (!env.installed.isEnabled(app.pkg)) return Preflight.Blocked(RefuseReason.NOT_INSTALLED, null)
        return Preflight.Ok
    }

    override fun execute(ri: ResolvedIntent, ctx: TurnCtx): NoUiResult {
        if (ri.intent != IntentId.OPEN_APP) return unsupported(ri.intent)
        val app = (ri.args[Slot.APP]?.value as? Value.App)?.ref
            ?: return failed(FailReason.PRECONDITION, "the app was not named")
        val launch = launchIntentOrNull(context.packageManager, app.pkg)
            ?: return failed(FailReason.TARGET_NOT_FOUND, "the app is not installed")
        return try {
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            verified(NoUiEvidence.APP_LAUNCH, namedLine(NoUiLines.APP_OPENED, app.label))
        } catch (e: Exception) {
            failed(FailReason.EXCEPTION, "the app did not open")
        }
    }
}

internal const val APP_ID = "noui.apps"

internal fun launchIntentOrNull(pm: PackageManager, pkg: String): Intent? =
    if (pkg.isEmpty()) null else pm.getLaunchIntentForPackage(pkg)

