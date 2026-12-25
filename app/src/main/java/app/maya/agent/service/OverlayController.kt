package app.maya.agent.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.maya.agent.R
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

enum class MascotMood(val drawableRes: Int) {
    IDLE(R.drawable.maya_mascot),
    LISTENING(R.drawable.maya_listening),
    THINKING(R.drawable.maya_thinking),
    CONFIRM(R.drawable.maya_confirm),
    DONE(R.drawable.maya_done),
    ERROR(R.drawable.maya_error),
}

class OverlayController(private val service: AccessibilityService) {
    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val easeOut = PathInterpolator(0.23f, 1f, 0.32f, 1f)
    private class PendingConfirm(
        val latch: CountDownLatch = CountDownLatch(1),
        val decision: AtomicBoolean = AtomicBoolean(false),
    )

    private var mascotView: ImageView? = null
    private var confirmView: View? = null
    private var resetMoodRunnable: Runnable? = null

    @Volatile
    private var pendingConfirm: PendingConfirm? = null

    fun setMood(mood: MascotMood, autoResetMs: Long = 0L) {
        mainHandler.post {
            resetMoodRunnable?.let { mainHandler.removeCallbacks(it) }
            resetMoodRunnable = null
            mascotView?.setImageResource(mood.drawableRes)
            if (autoResetMs > 0L) {
                val r = Runnable {
                    mascotView?.setImageResource(MascotMood.IDLE.drawableRes)
                    resetMoodRunnable = null
                }
                resetMoodRunnable = r
                mainHandler.postDelayed(r, autoResetMs)
            }
        }
    }

    fun showMascot(onClick: () -> Unit) {
        mainHandler.post {
            if (mascotView != null) return@post
            val sizePx = dp(56)
            val view = ImageView(service).apply {
                setImageResource(R.drawable.maya_mascot)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "Maya"
            }
            val params = WindowManager.LayoutParams(
                sizePx,
                sizePx,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(12)
                y = dp(180)
            }
            val touchSlop = ViewConfiguration.get(service).scaledTouchSlop
            var downX = 0f
            var downY = 0f
            var startX = 0
            var startY = 0
            var dragged = false

            view.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX
                        downY = event.rawY
                        startX = params.x
                        startY = params.y
                        dragged = false
                        if (!reducedMotion()) {
                            view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(110L).setInterpolator(easeOut).start()
                        }
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - downX
                        val dy = event.rawY - downY
                        if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                            dragged = true
                        }
                        if (dragged) {
                            params.x = (startX - dx.toInt()).coerceAtLeast(0)
                            params.y = (startY + dy.toInt()).coerceAtLeast(0)
                            runCatching { windowManager.updateViewLayout(view, params) }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (!reducedMotion()) {
                            view.animate().scaleX(1f).scaleY(1f).setDuration(140L).setInterpolator(easeOut).start()
                        }
                        if (event.actionMasked == MotionEvent.ACTION_UP && !dragged) onClick()
                        true
                    }
                    else -> false
                }
            }
            runCatching {
                windowManager.addView(view, params)
                mascotView = view
            }
        }
    }

    fun showConfirmPrompt(
        message: String,
        isStopped: () -> Boolean,
        timeoutMs: Long = 30_000L,
    ): Boolean {
        if (isStopped()) return false
        val pending = PendingConfirm()
        pendingConfirm = pending

        mainHandler.post {
            removeConfirmView()
            mascotView?.setImageResource(MascotMood.CONFIRM.drawableRes)
            val cardBg = GradientDrawable().apply {
                setColor(service.getColor(R.color.maya_bg))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), service.getColor(R.color.maya_surface_hi))
            }
            val card = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                background = cardBg
                setPadding(dp(16), dp(14), dp(16), dp(14))
                elevation = dp(8).toFloat()
            }
            val title = TextView(service).apply {
                text = message
                setTextColor(service.getColor(R.color.maya_cream))
                textSize = 15f
            }
            val row = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(12), 0, 0)
            }
            val cancelBtn = Button(service).apply {
                text = "Cancel"
                isAllCaps = false
                stateListAnimator = null
                setTextColor(service.getColor(R.color.maya_cream))
                background = GradientDrawable().apply {
                    setColor(service.getColor(R.color.maya_surface_hi))
                    cornerRadius = dp(10).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(44),
                ).apply {
                    marginEnd = dp(8)
                }
                setOnClickListener {
                    pending.decision.set(false)
                    pending.latch.countDown()
                }
            }
            val allowBtn = Button(service).apply {
                text = "Allow"
                isAllCaps = false
                stateListAnimator = null
                setTextColor(service.getColor(R.color.maya_ink))
                background = GradientDrawable().apply {
                    setColor(service.getColor(R.color.maya_cream_btn))
                    cornerRadius = dp(10).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(44),
                )
                setOnClickListener {
                    pending.decision.set(true)
                    pending.latch.countDown()
                }
            }
            row.addView(cancelBtn)
            row.addView(allowBtn)
            card.addView(title)
            card.addView(row)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = dp(48)
            }
            runCatching {
                windowManager.addView(card, params)
                confirmView = card
            }.onFailure {
                pending.decision.set(false)
                pending.latch.countDown()
            }
        }

        val deadline = System.currentTimeMillis() + timeoutMs
        return try {
            while (System.currentTimeMillis() < deadline) {
                if (isStopped()) {
                    pending.decision.set(false)
                    return false
                }
                if (pending.latch.await(200L, TimeUnit.MILLISECONDS)) {
                    return pending.decision.get()
                }
            }
            false
        } finally {
            if (pendingConfirm === pending) pendingConfirm = null
            mainHandler.post {
                removeConfirmView()
                mascotView?.setImageResource(MascotMood.THINKING.drawableRes)
            }
        }
    }

    fun cancelConfirm() {
        pendingConfirm?.let { pending ->
            pending.decision.set(false)
            pending.latch.countDown()
        }
        mainHandler.post { removeConfirmView() }
    }

    fun destroy() {
        cancelConfirm()
        mainHandler.post {
            resetMoodRunnable?.let { mainHandler.removeCallbacks(it) }
            resetMoodRunnable = null
            mascotView?.let { view ->
                runCatching { windowManager.removeView(view) }
                mascotView = null
            }
        }
    }

    private fun removeConfirmView() {
        confirmView?.let { view ->
            runCatching { windowManager.removeView(view) }
            confirmView = null
        }
    }

    private fun reducedMotion(): Boolean {
        return Settings.Global.getFloat(service.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }

    private fun dp(value: Int): Int {
        return (value * service.resources.displayMetrics.density).toInt()
    }
}
