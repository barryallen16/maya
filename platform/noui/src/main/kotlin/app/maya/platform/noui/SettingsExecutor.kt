package app.maya.platform.noui

import android.content.Context
import android.content.Intent
import app.maya.contracts.DeviceEnv
import app.maya.contracts.ExecutorId
import app.maya.contracts.FailReason
import app.maya.contracts.IntentId
import app.maya.contracts.Preflight
import app.maya.contracts.RefuseReason
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.TurnCtx
import app.maya.orchestrator.router.NoUiExecutor
import app.maya.orchestrator.router.NoUiResult

/**
 * `noui.settings` leg for base design §5.6, B4: `SETTINGS_PAGE` opens one closed
 * [app.maya.contracts.SettingsPage] through its `android.settings.*` action, pinned to the
 * settings package. The intent must resolve before it is started; otherwise the leg fails honestly.
 */
class SettingsExecutor(private val context: Context) : NoUiExecutor {
    override val id: ExecutorId = ExecutorId(SETTINGS_ID)

    override fun preflight(ri: ResolvedIntent, env: DeviceEnv): Preflight {
        val page = settingsPageOf(ri) ?: return Preflight.Blocked(RefuseReason.NOT_A_CAPABILITY, null)
        return if (resolves(settingsIntent(page))) Preflight.Ok
        else Preflight.Blocked(RefuseReason.NOT_A_CAPABILITY, null)
    }

    override fun execute(ri: ResolvedIntent, ctx: TurnCtx): NoUiResult {
        if (ri.intent != IntentId.SETTINGS_PAGE) return unsupported(ri.intent)
        val page = settingsPageOf(ri) ?: return failed(FailReason.PRECONDITION, "the settings page was not named")
        val intent = settingsIntent(page)
        if (!resolves(intent)) return failed(FailReason.TARGET_NOT_FOUND, "no settings page answered")
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            verified(NoUiEvidence.SETTINGS_PAGE, namedLine(NoUiLines.SETTINGS_OPENED, SettingsPages.label(page)))
        } catch (e: Exception) {
            failed(FailReason.EXCEPTION, "the settings page did not open")
        }
    }

    private fun resolves(intent: Intent): Boolean =
        context.packageManager.resolveActivity(intent, 0) != null
}

/** `noui.settings` rule id named by `policy/capabilities.json`. */
internal const val SETTINGS_ID = "noui.settings"

/** The settings page intent for [page], pinned to the settings package. Base design §5.7. */
internal fun settingsIntent(page: app.maya.contracts.SettingsPage): Intent =
    Intent(SettingsPages.action(page)).setPackage(SettingsPages.SETTINGS_PACKAGE)
