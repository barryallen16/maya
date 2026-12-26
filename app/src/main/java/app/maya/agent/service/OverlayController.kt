package app.maya.agent.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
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

enum class MascotMood(val drawableRes: Int, val borderlessRes: Int) {
    IDLE(R.drawable.maya_mascot, R.drawable.maya_mascot_noborder),
    LISTENING(R.drawable.maya_listening, R.drawable.maya_listening_noborder),
    THINKING(R.drawable.maya_thinking, R.drawable.maya_thinking_noborder),
    CONFIRM(R.drawable.maya_confirm, R.drawable.maya_confirm_noborder),
    DONE(R.drawable.maya_done, R.drawable.maya_done_noborder),
    ERROR(R.drawable.maya_error, R.drawable.maya_error_noborder),
    CONFUSED(R.drawable.maya_confused, R.drawable.maya_confused_noborder),
    GUARD(R.drawable.maya_guard, R.drawable.maya_guard_noborder),
    PUFF(R.drawable.maya_puff, R.drawable.maya_puff_noborder),
    REST(R.drawable.maya_rest, R.drawable.maya_rest_noborder),
    DEADPAN(R.drawable.maya_deadpan, R.drawable.maya_deadpan_noborder),
    WINK(R.drawable.maya_wink, R.drawable.maya_wink_noborder);

    fun res(borderless: Boolean): Int = if (borderless) borderlessRes else drawableRes
}

enum class ConfirmChoice {
    ALLOW,
    CANCEL,
    REPLY,
}

class OverlayController(private val service: AccessibilityService) {
    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val easeOut = PathInterpolator(0.23f, 1f, 0.32f, 1f)
    private class PendingConfirm(
        val latch: CountDownLatch = CountDownLatch(1),
        @Volatile var choice: ConfirmChoice = ConfirmChoice.CANCEL,
    )

    private var mascotView: ImageView? = null
    private var confirmView: View? = null
    private var traceView: LinearLayout? = null
    private var traceText: TextView? = null
    private var hideTraceRunnable: Runnable? = null
    private var resetMoodRunnable: Runnable? = null
    private var restMoodRunnable: Runnable? = null
    private var currentMood: MascotMood = MascotMood.IDLE
    private var borderless: Boolean = false

    @Volatile
    private var pendingConfirm: PendingConfirm? = null

    private val lastCancelRequested = AtomicBoolean(false)

    @Volatile
    private var destroyed: Boolean = false

    fun setBorderless(enabled: Boolean) {
        if (destroyed) return
        mainHandler.post {
            if (destroyed) return@post
            borderless = enabled
            mascotView?.setImageResource(currentMood.res(borderless))
        }
    }

    fun showModelTrace(text: String, autoHideMs: Long = 6_000L) {
        if (destroyed || text.isBlank()) return
        mainHandler.post {
            if (destroyed) return@post
            hideTraceRunnable?.let { mainHandler.removeCallbacks(it) }
            hideTraceRunnable = null
            if (traceView == null) {
                val dot = View(service).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(service.getColor(R.color.maya_cream_btn))
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(6), dp(6)).apply {
                        marginEnd = dp(8)
                    }
                }
                val label = TextView(service).apply {
                    textSize = 11f
                    letterSpacing = 0.02f
                    typeface = service.resources.getFont(R.font.space_grotesk_medium)
                    setTextColor(service.getColor(R.color.maya_cream))
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.START
                }
                val pill = LinearLayout(service).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    elevation = dp(6).toFloat()
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    background = GradientDrawable().apply {
                        setColor((service.getColor(R.color.maya_surface) and 0x00FFFFFF) or 0xEB000000.toInt())
                        cornerRadius = dp(999).toFloat()
                        setStroke(dp(1), service.getColor(R.color.maya_divider))
                    }
                    addView(dot)
                    addView(label)
                }
                val maxWidth = (service.resources.displayMetrics.widthPixels - dp(32)).coerceAtLeast(dp(160))
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = dp(44)
                }
                label.maxWidth = maxWidth - dp(38)
                runCatching {
                    windowManager.addView(pill, params)
                    traceView = pill
                    traceText = label
                }
            }
            traceText?.text = text
            traceView?.visibility = View.VISIBLE
            if (autoHideMs > 0L) {
                val r = Runnable {
                    removeTraceView()
                    hideTraceRunnable = null
                }
                hideTraceRunnable = r
                mainHandler.postDelayed(r, autoHideMs)
            }
        }
    }

    fun clearModelTrace() {
        if (destroyed) return
        mainHandler.post {
            hideTraceRunnable?.let { mainHandler.removeCallbacks(it) }
            hideTraceRunnable = null
            removeTraceView()
        }
    }

    private fun scheduleRest() {
        restMoodRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (currentMood == MascotMood.IDLE) {
                currentMood = MascotMood.REST
                mascotView?.setImageResource(MascotMood.REST.res(borderless))
            }
            restMoodRunnable = null
        }
        restMoodRunnable = r
        mainHandler.postDelayed(r, IDLE_TO_REST_MS)
    }

    fun setMood(mood: MascotMood, autoResetMs: Long = 0L) {
        if (destroyed) return
        mainHandler.post {
            if (destroyed) return@post
            resetMoodRunnable?.let { mainHandler.removeCallbacks(it) }
            resetMoodRunnable = null
            restMoodRunnable?.let { mainHandler.removeCallbacks(it) }
            restMoodRunnable = null
            currentMood = mood
            mascotView?.setImageResource(mood.res(borderless))
            if (autoResetMs > 0L) {
                val r = Runnable {
                    currentMood = MascotMood.IDLE
                    mascotView?.setImageResource(MascotMood.IDLE.res(borderless))
                    resetMoodRunnable = null
                    scheduleRest()
                }
                resetMoodRunnable = r
                mainHandler.postDelayed(r, autoResetMs)
            } else if (mood == MascotMood.IDLE) {
                scheduleRest()
            }
        }
    }

    fun showMascot(initialBorderless: Boolean = false, onClick: () -> Unit) {
        if (destroyed) return
        mainHandler.post {
            if (destroyed) return@post
            borderless = initialBorderless
            if (mascotView != null) {
                mascotView?.setImageResource(currentMood.res(borderless))
                return@post
            }
            val sizePx = dp(56)
            val view = ImageView(service).apply {
                setImageResource(currentMood.res(borderless))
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
        if (!startConfirmPrompt(message, message, isStopped = isStopped)) return false
        return awaitConfirmPrompt(isStopped, timeoutMs)
    }

    fun startConfirmPrompt(
        message: String,
        spokenAnnouncement: String = message,
        allowLabel: String = "Allow",
        showAllowButton: Boolean = true,
        showReplyButton: Boolean = false,
        isStopped: () -> Boolean,
    ): Boolean {
        if (destroyed || isStopped()) return false
        val pending = PendingConfirm()
        lastCancelRequested.set(false)
        pendingConfirm = pending

        mainHandler.post {
            if (destroyed || isStopped() || pendingConfirm !== pending || pending.latch.count == 0L) {
                pending.choice = ConfirmChoice.CANCEL
                pending.latch.countDown()
                return@post
            }
            removeConfirmView()
            currentMood = MascotMood.CONFIRM
            mascotView?.setImageResource(MascotMood.CONFIRM.res(borderless))
            val cardBg = GradientDrawable().apply {
                setColor(service.getColor(R.color.maya_surface))
                cornerRadius = dp(28).toFloat()
            }
            val card = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                background = cardBg
                setPadding(dp(20), dp(18), dp(20), dp(18))
                elevation = dp(10).toFloat()
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                contentDescription = spokenAnnouncement
            }
            val title = TextView(service).apply {
                text = message
                typeface = service.resources.getFont(R.font.dm_sans_medium)
                setTextColor(service.getColor(R.color.maya_cream))
                textSize = 15f
                setLineSpacing(dp(2).toFloat(), 1f)
            }
            val row = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(16), 0, 0)
            }
            val cancelBtn = Button(service).apply {
                text = "Cancel"
                isAllCaps = false
                stateListAnimator = null
                typeface = service.resources.getFont(R.font.space_grotesk_medium)
                setTextColor(service.getColor(R.color.maya_cream))
                background = GradientDrawable().apply {
                    setColor(service.getColor(R.color.maya_surface_hi))
                    cornerRadius = dp(24).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(48),
                ).apply {
                    marginEnd = dp(10)
                }
                setPadding(dp(20), 0, dp(20), 0)
                setOnClickListener {
                    lastCancelRequested.set(true)
                    pending.choice = ConfirmChoice.CANCEL
                    pending.latch.countDown()
                }
            }
            val replyBtn = if (showReplyButton) {
                Button(service).apply {
                    text = "Reply"
                    isAllCaps = false
                    stateListAnimator = null
                    typeface = service.resources.getFont(R.font.space_grotesk_medium)
                    setTextColor(service.getColor(R.color.maya_cream))
                    background = GradientDrawable().apply {
                        setColor(service.getColor(R.color.maya_primary_container))
                        cornerRadius = dp(24).toFloat()
                        setStroke(dp(1), service.getColor(R.color.maya_divider))
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        dp(48),
                    ).apply {
                        if (showAllowButton) marginEnd = dp(10)
                    }
                    setPadding(dp(20), 0, dp(20), 0)
                    setOnClickListener {
                        pending.choice = ConfirmChoice.REPLY
                        pending.latch.countDown()
                    }
                }
            } else {
                null
            }
            val allowBtn = if (showAllowButton) {
                Button(service).apply {
                    text = allowLabel
                    isAllCaps = false
                    stateListAnimator = null
                    typeface = service.resources.getFont(R.font.space_grotesk_medium)
                    setTextColor(service.getColor(R.color.maya_ink))
                    background = GradientDrawable().apply {
                        setColor(service.getColor(R.color.maya_cream_btn))
                        cornerRadius = dp(24).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        dp(48),
                    )
                    setPadding(dp(24), 0, dp(24), 0)
                    setOnClickListener {
                        pending.choice = ConfirmChoice.ALLOW
                        pending.latch.countDown()
                    }
                }
            } else {
                null
            }
            row.addView(cancelBtn)
            if (replyBtn != null) row.addView(replyBtn)
            if (allowBtn != null) row.addView(allowBtn)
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
                y = dp(32)
            }
            runCatching {
                windowManager.addView(card, params)
                confirmView = card
                card.announceForAccessibility(spokenAnnouncement)
            }.onFailure {
                pending.choice = ConfirmChoice.CANCEL
                pending.latch.countDown()
            }
        }
        return true
    }

    fun isConfirmPending(): Boolean {
        return pendingConfirm?.let { it.latch.count > 0L } ?: false
    }

    fun wasCancelPressed(): Boolean = lastCancelRequested.get()

    fun finishConfirmPrompt(accepted: Boolean) {
        finishConfirmChoice(if (accepted) ConfirmChoice.ALLOW else ConfirmChoice.CANCEL)
    }

    fun finishConfirmChoice(choice: ConfirmChoice) {
        if (choice == ConfirmChoice.CANCEL) lastCancelRequested.set(true)
        pendingConfirm?.let { pending ->
            pending.choice = choice
            pending.latch.countDown()
        }
    }

    fun awaitConfirmPrompt(
        isStopped: () -> Boolean,
        timeoutMs: Long = 30_000L,
    ): Boolean = awaitConfirmChoice(isStopped, timeoutMs) == ConfirmChoice.ALLOW

    fun awaitConfirmChoice(
        isStopped: () -> Boolean,
        timeoutMs: Long = 30_000L,
    ): ConfirmChoice {
        val pending = pendingConfirm ?: return ConfirmChoice.CANCEL
        val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(0L)
        return try {
            if (pending.latch.count == 0L) {
                return pending.choice
            }
            while (System.currentTimeMillis() < deadline) {
                if (isStopped()) {
                    pending.choice = ConfirmChoice.CANCEL
                    return ConfirmChoice.CANCEL
                }
                if (pending.latch.await(200L, TimeUnit.MILLISECONDS)) {
                    return pending.choice
                }
            }
            ConfirmChoice.CANCEL
        } finally {
            if (pendingConfirm === pending) pendingConfirm = null
            mainHandler.post {
                removeConfirmView()
                if (!destroyed && !isStopped()) {
                    currentMood = MascotMood.THINKING
                    mascotView?.setImageResource(MascotMood.THINKING.res(borderless))
                }
            }
        }
    }

    fun cancelConfirm() {
        finishConfirmPrompt(false)
        mainHandler.post { removeConfirmView() }
    }

    fun destroy() {
        destroyed = true
        cancelConfirm()
        mainHandler.post {
            resetMoodRunnable?.let { mainHandler.removeCallbacks(it) }
            resetMoodRunnable = null
            restMoodRunnable?.let { mainHandler.removeCallbacks(it) }
            restMoodRunnable = null
            hideTraceRunnable?.let { mainHandler.removeCallbacks(it) }
            hideTraceRunnable = null
            removeTraceView()
            mascotView?.let { view ->
                runCatching { windowManager.removeView(view) }
                mascotView = null
            }
        }
    }

    private fun removeTraceView() {
        traceView?.let { view ->
            runCatching { windowManager.removeView(view) }
            traceView = null
            traceText = null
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

    companion object {
        private const val IDLE_TO_REST_MS = 20_000L
    }
}
