package app.maya.platform.noui

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import app.maya.contracts.DeviceEnv
import app.maya.contracts.ExecutorId
import app.maya.contracts.FailReason
import app.maya.contracts.IntentId
import app.maya.contracts.LineSpec
import app.maya.contracts.Preflight
import app.maya.contracts.RefuseReason
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Slot
import app.maya.contracts.TurnCtx
import app.maya.contracts.Value
import app.maya.orchestrator.router.NoUiExecutor
import app.maya.orchestrator.router.NoUiResult

class MediaExecutor(private val context: Context) : NoUiExecutor {
    override val id: ExecutorId = ExecutorId(MEDIA_ID)

    override fun preflight(ri: ResolvedIntent, env: DeviceEnv): Preflight =
        if (ri.intent == IntentId.TORCH && torchCameraId() == null) {
            Preflight.Blocked(RefuseReason.NOT_A_CAPABILITY, null)
        } else {
            Preflight.Ok
        }

    override fun execute(ri: ResolvedIntent, ctx: TurnCtx): NoUiResult {
        if (ri.intent != IntentId.TORCH) return unsupported(ri.intent)
        val on = torchOn(ri) ?: return failed(FailReason.PRECONDITION, "the torch direction was not named")
        val cameraId = torchCameraId() ?: return failed(FailReason.TARGET_NOT_FOUND, "no flash was found")
        return try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            manager.setTorchMode(cameraId, on)
            verified(NoUiEvidence.TORCH, LineSpec(if (on) NoUiLines.TORCH_ON else NoUiLines.TORCH_OFF))
        } catch (e: Exception) {
            failed(FailReason.EXCEPTION, "the torch did not switch")
        }
    }

    private fun torchCameraId(): String? {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
        return try {
            val flashable = manager.cameraIdList.filter { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            flashable.firstOrNull { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK
            } ?: flashable.firstOrNull()
        } catch (e: Exception) {
            null
        }
    }
}

internal const val MEDIA_ID = "noui.media"

internal fun torchOn(ri: ResolvedIntent): Boolean? = when (val v = ri.args[Slot.DIRECTION]?.value) {
    is Value.Flag -> v.b
    is Value.Text -> when (v.s.lowercase()) {
        "on", "eettu", "ethu", "start" -> true
        "off", "band", "nirutthu", "stop" -> false
        else -> null
    }
    else -> null
}
