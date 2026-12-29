package app.maya.probe

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.io.File

/**
 * Explicit-component receiver for probe captures and status. Hand-written JSON only; node text
 * never appears in results, and nothing is logged (BR-§5.1).
 */
class CaptureReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_CAPTURE = "app.maya.probe.CAPTURE"
        const val ACTION_STATUS = "app.maya.probe.STATUS"
        const val EXTRA_NAME = "name"
    }

    override fun onReceive(ctx: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            ACTION_CAPTURE -> handleCapture(ctx, intent.getStringExtra(EXTRA_NAME))
            ACTION_STATUS -> handleStatus(ctx)
        }
    }

    private fun handleCapture(ctx: Context, rawName: String?) {
        val name = ProbeFiles.safeName(rawName)
        val service = ProbeAccessibilityService.instance
        if (service == null) {
            ProbeFiles.writeResult(ctx, "capture_" + name, "{\"ok\":false,\"error\":\"SERVICE_NOT_CONNECTED\"}")
            return
        }
        try {
            val seq = service.nextSnapshotSeq()
            val snapshot = service.capture(seq)
            val json = DumpJson.encode(snapshot)
            val file: File = ProbeFiles.dumpFile(ctx, name)
            ProbeFiles.writeTextAtomic(file, json)
            val result = buildResult(
                "capture_" + name,
                ok = true,
                path = file.absolutePath,
                nodeCount = snapshot.nodes.size,
                windowCount = snapshot.windows.size,
                seq = snapshot.seq,
                eventSeq = snapshot.eventSeq,
                capturedAtMs = snapshot.capturedAtMs,
                masked = snapshot.masked,
            )
            ProbeFiles.writeResult(ctx, "capture_" + name, result)
        } catch (e: RuntimeException) {
            ProbeFiles.writeResult(
                ctx,
                "capture_" + name,
                "{\"ok\":false,\"error\":\"CAPTURE_FAILED\"}",
            )
        }
    }

    private fun handleStatus(ctx: Context) {
        val json = buildStatus(ctx)
        ProbeFiles.writeResult(ctx, "status", json)
    }

    private fun buildStatus(ctx: Context): String = buildString {
        append("{\"ok\":true")
        append(",\"a11yConnected\":").append(ProbeAccessibilityService.instance != null)
        append(",\"sdkInt\":").append(android.os.Build.VERSION.SDK_INT)
        append(",\"dumpDir\":").append(quote(ProbeFiles.dumpsDir(ctx).absolutePath))
        append(",\"resultDir\":").append(quote(ProbeFiles.resultsDir(ctx).absolutePath))
        append('}')
    }

    private fun buildResult(
        name: String,
        ok: Boolean,
        path: String,
        nodeCount: Int,
        windowCount: Int,
        seq: Long,
        eventSeq: Long,
        capturedAtMs: Long,
        masked: Boolean,
    ): String = buildString {
        append("{\"ok\":").append(ok)
        append(",\"path\":").append(quote(path))
        append(",\"nodeCount\":").append(nodeCount)
        append(",\"windowCount\":").append(windowCount)
        append(",\"seq\":").append(seq)
        append(",\"eventSeq\":").append(eventSeq)
        append(",\"capturedAtMs\":").append(capturedAtMs)
        append(",\"masked\":").append(masked)
        append('}')
    }

    private fun quote(value: String): String = buildString {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch < ' ') append("\\u").append(ch.code.toString(16).padStart(4, '0')) else append(ch)
            }
        }
        append('"')
    }
}
