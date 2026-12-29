package app.maya.probe

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.atomic.AtomicLong

class ProbeAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ProbeAccessibilityService? = null
    }

    private val eventSeq = AtomicLong(0)
    private val snapshotSeq = AtomicLong(0)
    @Volatile
    private var lastEventAtMs: Long = 0

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        eventSeq.incrementAndGet()
        lastEventAtMs = System.currentTimeMillis()
    }

    override fun onInterrupt() {
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun capture(seq: Long): ProbeSnapshot {
        val seqNumber = if (seq >= 0) seq else snapshotSeq.incrementAndGet()
        val windows = try {
            windows ?: emptyList()
        } catch (e: RuntimeException) {
            emptyList()
        }
        return CaptureMapper.map(
            windows = windows,
            seq = seqNumber,
            eventSeq = eventSeq.get(),
            capturedAtMs = System.currentTimeMillis(),
        )
    }

    fun nextSnapshotSeq(): Long = snapshotSeq.incrementAndGet()

    fun currentEventSeq(): Long = eventSeq.get()
}
