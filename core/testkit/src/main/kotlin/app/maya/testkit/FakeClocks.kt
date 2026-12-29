package app.maya.testkit

import app.maya.contracts.CancelToken
import app.maya.contracts.Clock
import java.util.concurrent.CancellationException

class FakeClock(startMs: Long = 0L) : Clock {
    private val startMs: Long = startMs
    var currentMs: Long = startMs
        private set

    override fun nowMs(): Long = currentMs

    override fun elapsedMs(): Long = currentMs - startMs

    fun advance(ms: Long) {
        require(ms >= 0) { "advance must be non-negative" }
        currentMs += ms
    }
}

class FakeCancelToken(cancelled: Boolean = false) : CancelToken {
    override var isCancelled: Boolean = cancelled
        private set

    fun cancel() {
        isCancelled = true
    }

    override fun throwIfCancelled() {
        if (isCancelled) throw CancellationException("turn cancelled")
    }
}
