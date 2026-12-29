package app.maya.agent.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.maya.agent.R
import app.maya.agent.ui.MascotAnimator
import app.maya.agent.ui.MayaTokens
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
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
    WINK(R.drawable.maya_wink, R.drawable.maya_wink_noborder),
    BLINK(R.drawable.maya_blink, R.drawable.maya_blink_noborder),
    EXCITED(R.drawable.maya_excited, R.drawable.maya_excited_noborder),
    CURIOUS(R.drawable.maya_curious, R.drawable.maya_curious_noborder),
    SLEEPY(R.drawable.maya_sleepy, R.drawable.maya_sleepy_noborder);

    fun res(borderless: Boolean): Int = if (borderless) borderlessRes else drawableRes
}

enum class ConfirmChoice {
    ALLOW,
    CANCEL,
    REPLY,
}

enum class MayaUiState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    CONFIRM,
    DONE,
    ERROR,
    STOPPED,
}

class OverlayController(private val service: AccessibilityService) {
    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private class PendingConfirm(
        val latch: CountDownLatch = CountDownLatch(1),
        @Volatile var choice: ConfirmChoice = ConfirmChoice.CANCEL,
    )

    @Volatile
    private var mascotView: ImageView? = null
    private var mascotHost: android.widget.FrameLayout? = null
    private var mascotAnimator: MascotAnimator? = null
    private var mascotParams: WindowManager.LayoutParams? = null

    @Volatile
    private var confirmView: View? = null

    @Volatile
    private var traceView: LinearLayout? = null

    @Volatile
    private var traceDot: View? = null

    @Volatile
    private var traceText: TextView? = null

    @Volatile
    private var traceCaption: TextView? = null

    @Volatile
    private var traceParams: WindowManager.LayoutParams? = null

    @Volatile
    private var currentUiState: MayaUiState = MayaUiState.IDLE

    @Volatile
    var onStatusPillTap: (() -> Unit)? = null

    private var hideTraceRunnable: Runnable? = null
    private var resetMoodRunnable: Runnable? = null
    private var restMoodRunnable: Runnable? = null
    private var currentMood: MascotMood = MascotMood.IDLE
    private var borderless: Boolean = false
    private var mascotOnLeft: Boolean = true

    @Volatile
    private var pendingConfirm: PendingConfirm? = null

    private val lastCancelRequested = AtomicBoolean(false)

    private val gestureHideCount = AtomicInteger(0)

    @Volatile
    private var destroyed: Boolean = false

    fun setOverlayHiddenForGesture(hidden: Boolean) {
        if (destroyed) return
        val shouldHide = if (hidden) {
            gestureHideCount.incrementAndGet() == 1
        } else {
            val left = gestureHideCount.decrementAndGet()
            if (left < 0) {
                gestureHideCount.set(0)
                false
            } else {
                left == 0
            }
        }
        if (!shouldHide && hidden) return
        if (!hidden && gestureHideCount.get() > 0) return
        val apply = {
            val vis = if (gestureHideCount.get() > 0) View.INVISIBLE else View.VISIBLE
            (mascotHost ?: mascotView)?.visibility = vis
            confirmView?.visibility = vis
            traceView?.visibility = vis
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            apply()
            return
        }
        if (!hidden) {
            mainHandler.post(apply)
            return
        }
        val latch = CountDownLatch(1)
        mainHandler.post {
            val anyPresent = mascotView != null || confirmView != null || traceView != null
            apply()
            if (!anyPresent) {
                latch.countDown()
                return@post
            }
            Choreographer.getInstance().postFrameCallback { latch.countDown() }
        }
        runCatching { latch.await(120L, TimeUnit.MILLISECONDS) }
    }

    fun setBorderless(enabled: Boolean) {
        if (destroyed) return
        mainHandler.post {
            if (destroyed) return@post
            borderless = enabled
            mascotAnimator?.let {
                it.borderless = enabled
                it.refreshBorder()
            } ?: mascotView?.setImageResource(currentMood.res(borderless))
        }
    }

    fun showStatus(
        state: MayaUiState,
        title: String,
        caption: String = "",
        autoHideMs: Long = 0L,
    ) {
        if (destroyed) return
        mainHandler.post {
            if (destroyed) return@post
            hideTraceRunnable?.let { mainHandler.removeCallbacks(it) }
            hideTraceRunnable = null
            currentUiState = state
            mascotAnimator?.setSpeaking(state == MayaUiState.SPEAKING)
            if (state == MayaUiState.IDLE || title.isBlank()) {
                removeTraceView()
                return@post
            }
            val metrics = windowManager.currentWindowMetrics
            val navInset = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout(),
            ).bottom
            val dotColor = service.getColor(
                when (state) {
                    MayaUiState.LISTENING, MayaUiState.DONE -> R.color.maya_cream_btn
                    MayaUiState.THINKING -> R.color.maya_focus_border
                    MayaUiState.SPEAKING, MayaUiState.CONFIRM -> R.color.maya_cream
                    MayaUiState.ERROR -> R.color.maya_pink
                    MayaUiState.STOPPED, MayaUiState.IDLE -> R.color.maya_muted
                },
            )
            val touchable = state == MayaUiState.LISTENING ||
                state == MayaUiState.THINKING ||
                state == MayaUiState.SPEAKING
            val flags = if (touchable) {
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            } else {
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            }
            if (traceView == null) {
                val dot = View(service).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(dotColor)
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        dp(MayaTokens.DOT_SIZE),
                        dp(MayaTokens.DOT_SIZE),
                    ).apply {
                        marginEnd = dp(MayaTokens.SPACE_2)
                    }
                }
                val titleView = TextView(service).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
                    typeface = service.resources.getFont(R.font.space_grotesk_medium)
                    setTextColor(service.getColor(R.color.maya_cream))
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                }
                val captionView = TextView(service).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_CAPTION)
                    typeface = service.resources.getFont(R.font.dm_sans_medium)
                    setTextColor(service.getColor(R.color.maya_muted))
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.START
                    visibility = View.GONE
                }
                val textCol = LinearLayout(service).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(titleView)
                    addView(captionView)
                }
                val pill = LinearLayout(service).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(
                        dp(MayaTokens.SPACE_4),
                        dp(MayaTokens.SPACE_2),
                        dp(MayaTokens.SPACE_4),
                        dp(MayaTokens.SPACE_2),
                    )
                    elevation = dp(MayaTokens.SPACE_3).toFloat()
                    background = GradientDrawable().apply {
                        setColor((service.getColor(R.color.maya_surface) and 0x00FFFFFF) or 0xF0000000.toInt())
                        cornerRadius = dp(MayaTokens.RADIUS_PILL).toFloat()
                        setStroke(dp(1), service.getColor(R.color.maya_focus_border))
                    }
                    addView(dot)
                    addView(textCol)
                    setOnClickListener {
                        if (currentUiState == MayaUiState.LISTENING ||
                            currentUiState == MayaUiState.THINKING ||
                            currentUiState == MayaUiState.SPEAKING
                        ) {
                            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            onStatusPillTap?.invoke()
                        }
                    }
                }
                val maxWidth = (metrics.bounds.width() - dp(MayaTokens.SPACE_8))
                    .coerceAtMost(dp(MayaTokens.MAX_WIDTH_OVERLAY_DP))
                    .coerceAtLeast(dp(180))
                titleView.maxWidth = maxWidth - dp(MayaTokens.SPACE_12)
                captionView.maxWidth = maxWidth - dp(MayaTokens.SPACE_12)
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    flags,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    y = navInset + dp(MayaTokens.SPACE_5)
                }
                runCatching {
                    windowManager.addView(pill, params)
                    traceView = pill
                    traceDot = dot
                    traceText = titleView
                    traceCaption = captionView
                    traceParams = params
                }
            } else {
                traceParams?.let { p ->
                    if (p.flags != flags) {
                        p.flags = flags
                        runCatching { windowManager.updateViewLayout(traceView, p) }
                    }
                }
                (traceDot?.background as? GradientDrawable)?.setColor(dotColor)
            }
            traceText?.text = title
            val cleanCaption = caption.trim()
            traceCaption?.text = cleanCaption
            traceCaption?.visibility = if (cleanCaption.isNotEmpty()) View.VISIBLE else View.GONE
            traceView?.visibility = if (gestureHideCount.get() > 0) View.INVISIBLE else View.VISIBLE
            if (autoHideMs > 0L) {
                val r = Runnable {
                    removeTraceView()
                    currentUiState = MayaUiState.IDLE
                    hideTraceRunnable = null
                }
                hideTraceRunnable = r
                mainHandler.postDelayed(r, autoHideMs)
            }
        }
    }

    fun showModelTrace(text: String, autoHideMs: Long = 6_000L) {
        if (destroyed || text.isBlank()) return
        if (currentUiState == MayaUiState.LISTENING || currentUiState == MayaUiState.SPEAKING) return
        if (currentUiState == MayaUiState.THINKING) {
            showStatus(MayaUiState.THINKING, traceText?.text?.toString().orEmpty().ifBlank { "Thinking..." }, text, autoHideMs = 0L)
            return
        }
        showStatus(MayaUiState.THINKING, text, "", autoHideMs = autoHideMs)
    }

    fun clearModelTrace() {
        if (destroyed) return
        mainHandler.post {
            hideTraceRunnable?.let { mainHandler.removeCallbacks(it) }
            hideTraceRunnable = null
            currentUiState = MayaUiState.IDLE
            removeTraceView()
        }
    }

    private fun scheduleRest() {
        restMoodRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (currentMood == MascotMood.IDLE) {
                currentMood = MascotMood.REST
                mascotAnimator?.setMood(MascotMood.REST) ?: mascotView?.setImageResource(MascotMood.REST.res(borderless))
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
            mascotAnimator?.setMood(mood) ?: mascotView?.setImageResource(mood.res(borderless))
            if (autoResetMs > 0L) {
                val r = Runnable {
                    currentMood = MascotMood.IDLE
                    mascotAnimator?.setMood(MascotMood.IDLE) ?: mascotView?.setImageResource(MascotMood.IDLE.res(borderless))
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

    fun setMascotSide(onLeft: Boolean) {
        if (destroyed) return
        mainHandler.post {
            if (destroyed) return@post
            mascotOnLeft = onLeft
            val host = mascotHost ?: return@post
            val p = mascotParams ?: return@post
            val padPx = dp(12)
            p.gravity = Gravity.TOP or if (onLeft) Gravity.START else Gravity.END
            p.x = (dp(MayaTokens.SPACE_4) - padPx).coerceAtLeast(0)
            runCatching { windowManager.updateViewLayout(host, p) }
        }
    }

    fun showMascot(initialBorderless: Boolean = false, initialOnLeft: Boolean = true, onClick: () -> Unit) {
        if (destroyed) return
        mainHandler.post {
            if (destroyed) return@post
            borderless = initialBorderless
            mascotOnLeft = initialOnLeft
            if (mascotView != null) {
                mascotAnimator?.let {
                    it.borderless = borderless
                    it.setMood(currentMood, immediate = true)
                } ?: mascotView?.setImageResource(currentMood.res(borderless))
                return@post
            }
            val sizePx = dp(MayaTokens.MASCOT_SIZE)
            val padPx = dp(12)
            val host = android.widget.FrameLayout(service).apply {
                clipChildren = false
                clipToPadding = false
            }
            val view = ImageView(service).apply {
                setImageResource(currentMood.res(borderless))
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "Maya assistant"
                layoutParams = android.widget.FrameLayout.LayoutParams(sizePx, sizePx, Gravity.CENTER)
            }
            host.addView(view)
            val metrics = windowManager.currentWindowMetrics
            val safeInsets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout(),
            )
            val params = WindowManager.LayoutParams(
                sizePx + padPx * 2,
                sizePx + padPx * 2,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or if (mascotOnLeft) Gravity.START else Gravity.END
                x = (dp(MayaTokens.SPACE_4) - padPx).coerceAtLeast(0)
                y = (safeInsets.top + dp(160) - padPx).coerceAtLeast(safeInsets.top)
            }
            mascotParams = params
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
                            view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(MayaTokens.DURATION_PRESS_MS).setInterpolator(MayaTokens.EASE_OUT).start()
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
                            val signedDx = if (mascotOnLeft) dx.toInt() else -dx.toInt()
                            params.x = (startX + signedDx).coerceAtLeast(0)
                            params.y = (startY + dy.toInt()).coerceAtLeast(safeInsets.top)
                            runCatching { windowManager.updateViewLayout(host, params) }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (!reducedMotion()) {
                            view.animate().scaleX(1f).scaleY(1f).setDuration(MayaTokens.DURATION_RELEASE_MS).setInterpolator(MayaTokens.EASE_OUT).start()
                        }
                        if (event.actionMasked == MotionEvent.ACTION_UP && !dragged) {
                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            onClick()
                        }
                        true
                    }
                    else -> false
                }
            }
            runCatching {
                windowManager.addView(host, params)
                mascotHost = host
                mascotView = view
                mascotAnimator = MascotAnimator(service, view) { reducedMotion() }.apply {
                    this.borderless = this@OverlayController.borderless
                    setMood(currentMood, immediate = true)
                    startIdleLife { currentUiState == MayaUiState.IDLE }
                }
            }
        }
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
            mascotAnimator?.setMood(MascotMood.CONFIRM) ?: mascotView?.setImageResource(MascotMood.CONFIRM.res(borderless))
            val metrics = windowManager.currentWindowMetrics
            val safeInsets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout(),
            )
            val cardBg = GradientDrawable().apply {
                setColor(service.getColor(R.color.maya_surface))
                cornerRadius = dp(MayaTokens.RADIUS_LG).toFloat()
                setStroke(dp(1), service.getColor(R.color.maya_focus_border))
            }
            val card = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                background = cardBg
                setPadding(
                    dp(MayaTokens.SPACE_5),
                    dp(MayaTokens.SPACE_4),
                    dp(MayaTokens.SPACE_5),
                    dp(MayaTokens.SPACE_4),
                )
                elevation = dp(MayaTokens.SPACE_3).toFloat()
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                contentDescription = spokenAnnouncement
            }
            val title = TextView(service).apply {
                text = message
                typeface = service.resources.getFont(R.font.dm_sans_medium)
                setTextColor(service.getColor(R.color.maya_cream))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_TITLE)
                setLineSpacing(0f, 1.3f)
            }
            val row = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(0, dp(MayaTokens.SPACE_4), 0, 0)
            }
            val cancelBtn = overlayButton(
                label = "Cancel",
                bgColor = service.getColor(R.color.maya_surface_hi),
                textColor = service.getColor(R.color.maya_cream),
                strokeColor = null,
                endMarginDp = if (showReplyButton || showAllowButton) MayaTokens.SPACE_2 else 0,
            ) {
                lastCancelRequested.set(true)
                pending.choice = ConfirmChoice.CANCEL
                pending.latch.countDown()
            }
            val replyBtn = if (showReplyButton) {
                overlayButton(
                    label = "Reply",
                    bgColor = service.getColor(R.color.maya_primary_container),
                    textColor = service.getColor(R.color.maya_cream),
                    strokeColor = service.getColor(R.color.maya_focus_border),
                    endMarginDp = if (showAllowButton) MayaTokens.SPACE_2 else 0,
                ) {
                    pending.choice = ConfirmChoice.REPLY
                    pending.latch.countDown()
                }
            } else {
                null
            }
            val allowBtn = if (showAllowButton) {
                overlayButton(
                    label = allowLabel,
                    bgColor = service.getColor(R.color.maya_cream_btn),
                    textColor = service.getColor(R.color.maya_ink),
                    strokeColor = null,
                    endMarginDp = 0,
                ) {
                    pending.choice = ConfirmChoice.ALLOW
                    pending.latch.countDown()
                }
            } else {
                null
            }
            row.addView(cancelBtn)
            if (replyBtn != null) row.addView(replyBtn)
            if (allowBtn != null) row.addView(allowBtn)
            card.addView(title)
            card.addView(row)

            val cardWidth = (metrics.bounds.width() - dp(MayaTokens.SPACE_8))
                .coerceAtMost(dp(MayaTokens.MAX_WIDTH_OVERLAY_DP))
                .coerceAtLeast(dp(240))
            val params = WindowManager.LayoutParams(
                cardWidth,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = safeInsets.bottom + dp(MayaTokens.SPACE_4)
            }
            runCatching {
                card.visibility = if (gestureHideCount.get() > 0) View.INVISIBLE else View.VISIBLE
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

    private fun overlayButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        strokeColor: Int?,
        endMarginDp: Int,
        onClick: () -> Unit,
    ): Button {
        val shape = GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = dp(MayaTokens.RADIUS_PILL).toFloat()
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }
        val ripple = RippleDrawable(
            ColorStateList.valueOf((textColor and 0x00FFFFFF) or 0x26000000),
            shape,
            shape,
        )
        return Button(service).apply {
            text = label
            isAllCaps = false
            stateListAnimator = null
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_LABEL)
            typeface = service.resources.getFont(R.font.space_grotesk_medium)
            setTextColor(textColor)
            background = ripple
            minHeight = dp(MayaTokens.MIN_TOUCH)
            minimumHeight = dp(MayaTokens.MIN_TOUCH)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(endMarginDp)
            }
            setPadding(
                dp(MayaTokens.SPACE_5),
                dp(MayaTokens.SPACE_2),
                dp(MayaTokens.SPACE_5),
                dp(MayaTokens.SPACE_2),
            )
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
        }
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
                    mascotAnimator?.setMood(MascotMood.THINKING) ?: mascotView?.setImageResource(MascotMood.THINKING.res(borderless))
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
            mascotAnimator?.stop()
            mascotAnimator = null
            (mascotHost ?: mascotView)?.let { view ->
                runCatching { windowManager.removeView(view) }
                mascotHost = null
                mascotView = null
            }
        }
    }

    private fun removeTraceView() {
        traceView?.let { view ->
            runCatching { windowManager.removeView(view) }
            traceView = null
            traceDot = null
            traceText = null
            traceCaption = null
            traceParams = null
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

    private fun dp(value: Int): Int = MayaTokens.dp(service, value)

    companion object {
        private const val IDLE_TO_REST_MS = 20_000L
    }
}
