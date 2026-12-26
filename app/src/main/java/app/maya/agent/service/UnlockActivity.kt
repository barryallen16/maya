package app.maya.agent.service

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class UnlockActivity : Activity() {
    private var signaled = false

    private fun finishWith(ok: Boolean) {
        if (!signaled) {
            signaled = true
            signal(ok)
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km == null || !km.isKeyguardLocked) {
            finishWith(true)
            return
        }
        if (km.isKeyguardSecure) {
            finishWith(false)
            return
        }
        km.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = finishWith(true)

                override fun onDismissError() = finishWith(false)

                override fun onDismissCancelled() = finishWith(false)
            },
        )
    }

    override fun onDestroy() {
        if (!signaled) {
            signaled = true
            signal(false)
        }
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var pendingLatch: CountDownLatch? = null
        private val pendingResult = AtomicBoolean(false)

        private fun signal(ok: Boolean) {
            pendingResult.set(ok)
            pendingLatch?.countDown()
        }

        @Suppress("DEPRECATION")
        fun requestUnlock(context: Context, timeoutMs: Long = 2_500L): Boolean {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            if (km != null && km.isKeyguardSecure && km.isKeyguardLocked) return false

            var wakeLock: PowerManager.WakeLock? = null
            if (pm != null && !pm.isInteractive) {
                runCatching {
                    wakeLock = pm.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                            PowerManager.ACQUIRE_CAUSES_WAKEUP or
                            PowerManager.ON_AFTER_RELEASE,
                        "maya:unlock",
                    ).apply { acquire(3_000L) }
                }
            }

            val latch = CountDownLatch(1)
            pendingResult.set(false)
            pendingLatch = latch
            return try {
                val intent = Intent(context, UnlockActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                context.startActivity(intent)
                latch.await(timeoutMs, TimeUnit.MILLISECONDS)
                val deadline = System.currentTimeMillis() + 600L
                while (System.currentTimeMillis() < deadline) {
                    val unlocked = km == null || !km.isKeyguardLocked
                    val awake = pm == null || pm.isInteractive
                    if (unlocked && awake) return true
                    Thread.sleep(50L)
                }
                pendingResult.get() && (km == null || !km.isKeyguardLocked)
            } catch (_: Exception) {
                false
            } finally {
                if (pendingLatch === latch) pendingLatch = null
                runCatching {
                    if (wakeLock?.isHeld == true) wakeLock?.release()
                }
            }
        }
    }
}
