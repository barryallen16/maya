package app.maya.agent.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.TransitionDrawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import app.maya.agent.R
import app.maya.agent.service.MascotMood

class MascotAnimator(
    private val context: Context,
    private val view: ImageView,
    private val reducedMotion: () -> Boolean,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val overshoot = OvershootInterpolator(1.35f)
    private val pending = mutableListOf<Runnable>()
    private var breatheAnimator: ObjectAnimator? = null
    private var loopRunnable: Runnable? = null
    private var currentMood: MascotMood = MascotMood.IDLE
    private var currentRes: Int = 0
    private var speaking = false
    private var speakIdx = 0
    private var loopIdx = 0
    private var idleLifeActive = false
    private var idleLifePredicate: () -> Boolean = { true }

    var borderless: Boolean = false

    fun currentMood(): MascotMood = currentMood

    fun setMood(mood: MascotMood, immediate: Boolean = false) {
        val prev = currentMood
        val changed = mood != prev
        currentMood = mood
        cancelSequence()
        if (speaking && mood != MascotMood.IDLE && mood != MascotMood.LISTENING) {
            speaking = false
        }
        if (immediate || currentRes == 0) {
            showFrame(mood.res(borderless), 0)
            startMoodLoop(mood)
            return
        }
        if (!changed && !speaking) {
            startMoodLoop(mood)
            return
        }
        val rm = reducedMotion()
        when (mood) {
            MascotMood.BLINK -> {
                showFrame(animRes(R.drawable.maya_anim_blink_half, R.drawable.maya_anim_blink_half_noborder), 50)
                schedule(55L) { showFrame(mood.res(borderless), 65) }
            }
            MascotMood.EXCITED, MascotMood.DONE -> {
                showFrame(animRes(R.drawable.maya_anim_anticipate_squash, R.drawable.maya_anim_anticipate_squash_noborder), 50)
                if (!rm) {
                    view.animate().cancel()
                    view.animate().scaleX(1.07f).scaleY(0.90f).translationY(dp(2)).setDuration(65L).setInterpolator(MayaTokens.EASE_OUT).start()
                }
                schedule(70L) {
                    showFrame(mood.res(borderless), 110)
                    if (!rm) {
                        view.animate().scaleX(1.11f).scaleY(1.11f).translationY(-dp(5)).setDuration(130L).setInterpolator(overshoot).withEndAction {
                            view.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(170L).setInterpolator(MayaTokens.EASE_OUT).start()
                        }.start()
                    }
                    startMoodLoop(mood)
                }
            }
            MascotMood.CONFUSED, MascotMood.ERROR -> {
                showFrame(animRes(R.drawable.maya_anim_surprise_pop, R.drawable.maya_anim_surprise_pop_noborder), 60)
                if (!rm) {
                    view.animate().cancel()
                    view.animate().scaleX(1.06f).scaleY(1.08f).setDuration(70L).setInterpolator(MayaTokens.EASE_OUT).start()
                }
                schedule(75L) {
                    showFrame(mood.res(borderless), 120)
                    if (!rm) {
                        view.animate().scaleX(1f).scaleY(1f).setDuration(150L).setInterpolator(MayaTokens.EASE_OUT).start()
                        if (mood == MascotMood.ERROR) playShake(dp(4))
                    }
                    startMoodLoop(mood)
                }
            }
            MascotMood.GUARD, MascotMood.PUFF -> {
                showFrame(animRes(R.drawable.maya_anim_anticipate_squash, R.drawable.maya_anim_anticipate_squash_noborder), 45)
                schedule(50L) {
                    showFrame(mood.res(borderless), 110)
                    if (!rm) playShake(dp(5))
                    startMoodLoop(mood)
                }
            }
            MascotMood.THINKING, MascotMood.CURIOUS -> {
                showFrame(mood.res(borderless), 130)
                if (!rm) {
                    val tilt = if (mood == MascotMood.THINKING) -5f else 6f
                    view.animate().cancel()
                    view.animate().rotation(tilt).setDuration(160L).setInterpolator(MayaTokens.EASE_OUT).withEndAction {
                        view.animate().rotation(0f).setDuration(260L).setInterpolator(overshoot).start()
                    }.start()
                }
                startMoodLoop(mood)
            }
            MascotMood.IDLE -> {
                if (prev == MascotMood.BLINK) {
                    showFrame(animRes(R.drawable.maya_anim_blink_half, R.drawable.maya_anim_blink_half_noborder), 50)
                    schedule(55L) {
                        showFrame(mood.res(borderless), 75)
                        startMoodLoop(mood)
                    }
                } else {
                    showFrame(mood.res(borderless), 140)
                    startMoodLoop(mood)
                }
            }
            else -> {
                showFrame(mood.res(borderless), 140)
                startMoodLoop(mood)
            }
        }
    }

    fun setSpeaking(active: Boolean) {
        if (speaking == active) return
        speaking = active
        cancelSequence()
        if (!active) {
            showFrame(currentMood.res(borderless), 110)
            startMoodLoop(currentMood)
            return
        }
        val frames = listOf(
            animRes(R.drawable.maya_anim_speak_closed, R.drawable.maya_anim_speak_closed_noborder),
            animRes(R.drawable.maya_anim_speak_mid, R.drawable.maya_anim_speak_mid_noborder),
            animRes(R.drawable.maya_anim_speak_wide, R.drawable.maya_anim_speak_wide_noborder),
            animRes(R.drawable.maya_anim_speak_oh, R.drawable.maya_anim_speak_oh_noborder),
            animRes(R.drawable.maya_anim_speak_mid, R.drawable.maya_anim_speak_mid_noborder),
        )
        speakIdx = 0
        val tick = object : Runnable {
            override fun run() {
                if (!speaking) return
                showFrame(frames[speakIdx % frames.size], 70)
                speakIdx += 1
                if (!reducedMotion() && speakIdx % 2 == 0) {
                    view.animate().scaleY(1.03f).scaleX(0.985f).setDuration(90L).withEndAction {
                        view.animate().scaleY(1f).scaleX(1f).setDuration(90L).start()
                    }.start()
                }
                handler.postDelayed(this, 135L)
            }
        }
        loopRunnable = tick
        handler.post(tick)
    }

    fun refreshBorder() {
        val next = currentMood.res(borderless)
        if (currentRes != next) {
            showFrame(next, 0)
        }
    }

    fun startIdleLife(isActive: () -> Boolean = { true }) {
        idleLifeActive = true
        idleLifePredicate = isActive
        startBreathe()
        if (!speaking) {
            startMoodLoop(currentMood)
        }
    }

    fun pop() {
        if (reducedMotion()) return
        view.animate().cancel()
        view.scaleX = 0.90f
        view.scaleY = 0.90f
        view.animate().scaleX(1f).scaleY(1f).setDuration(240L).setInterpolator(overshoot).start()
    }

    fun stop() {
        idleLifeActive = false
        speaking = false
        cancelSequence()
        breatheAnimator?.cancel()
        breatheAnimator = null
        view.animate().cancel()
        view.translationY = 0f
        view.translationX = 0f
        view.rotation = 0f
        view.scaleX = 1f
        view.scaleY = 1f
    }

    private fun startBreathe() {
        breatheAnimator?.cancel()
        breatheAnimator = null
        if (reducedMotion()) return
        breatheAnimator = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, 0f, -dp(3), 0f).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = MayaTokens.EASE_OUT
            start()
        }
    }

    private fun startMoodLoop(mood: MascotMood) {
        loopRunnable?.let { handler.removeCallbacks(it) }
        loopRunnable = null
        if (speaking) return
        loopIdx = 0
        when (mood) {
            MascotMood.LISTENING -> {
                val frames = listOf(
                    animRes(R.drawable.maya_anim_listen_pulse_1, R.drawable.maya_anim_listen_pulse_1_noborder),
                    animRes(R.drawable.maya_anim_listen_pulse_2, R.drawable.maya_anim_listen_pulse_2_noborder),
                    mood.res(borderless),
                )
                runFrameLoop(frames, 230L)
            }
            MascotMood.THINKING -> {
                val frames = listOf(
                    mood.res(borderless),
                    animRes(R.drawable.maya_anim_think_frame_2, R.drawable.maya_anim_think_frame_2_noborder),
                )
                runFrameLoop(frames, 620L)
            }
            MascotMood.SLEEPY -> {
                val frames = listOf(
                    mood.res(borderless),
                    animRes(R.drawable.maya_anim_sleepy_half_yawn, R.drawable.maya_anim_sleepy_half_yawn_noborder),
                )
                runFrameLoop(frames, 850L)
            }
            MascotMood.GUARD -> {
                val frames = listOf(
                    mood.res(borderless),
                    animRes(R.drawable.maya_anim_guard_warn, R.drawable.maya_anim_guard_warn_noborder),
                )
                runFrameLoop(frames, 520L)
            }
            MascotMood.ERROR -> {
                val frames = listOf(
                    mood.res(borderless),
                    animRes(R.drawable.maya_anim_error_sob_2, R.drawable.maya_anim_error_sob_2_noborder),
                )
                runFrameLoop(frames, 580L)
            }
            MascotMood.IDLE -> {
                if (!idleLifeActive) return
                val tick = object : Runnable {
                    override fun run() {
                        if (currentMood != MascotMood.IDLE || speaking || !idleLifeActive) return
                        if (idleLifePredicate()) {
                            when (loopIdx % 4) {
                                0 -> playQuickBlink()
                                1 -> playQuickGlance(animRes(R.drawable.maya_anim_idle_look_l, R.drawable.maya_anim_idle_look_l_noborder), 950L)
                                2 -> playQuickSmile()
                                else -> playQuickGlance(animRes(R.drawable.maya_anim_idle_look_r, R.drawable.maya_anim_idle_look_r_noborder), 950L)
                            }
                            loopIdx += 1
                        }
                        handler.postDelayed(this, 3400L)
                    }
                }
                loopRunnable = tick
                handler.postDelayed(tick, 2600L)
            }
            else -> Unit
        }
    }

    private fun runFrameLoop(frames: List<Int>, periodMs: Long) {
        val tick = object : Runnable {
            override fun run() {
                if (speaking) return
                showFrame(frames[loopIdx % frames.size], 95)
                loopIdx += 1
                handler.postDelayed(this, periodMs)
            }
        }
        loopRunnable = tick
        handler.postDelayed(tick, periodMs)
    }

    private fun playQuickBlink() {
        val half = animRes(R.drawable.maya_anim_blink_half, R.drawable.maya_anim_blink_half_noborder)
        showFrame(half, 45)
        schedule(55L) { showFrame(MascotMood.BLINK.res(borderless), 55) }
        schedule(175L) { showFrame(half, 45) }
        schedule(235L) {
            if (currentMood == MascotMood.IDLE && !speaking) {
                showFrame(MascotMood.IDLE.res(borderless), 65)
            }
        }
    }

    private fun playQuickGlance(res: Int, holdMs: Long) {
        showFrame(res, 110)
        schedule(holdMs) {
            if (currentMood == MascotMood.IDLE && !speaking) {
                showFrame(MascotMood.IDLE.res(borderless), 120)
            }
        }
    }

    private fun playQuickSmile() {
        showFrame(animRes(R.drawable.maya_anim_idle_smile_big, R.drawable.maya_anim_idle_smile_big_noborder), 120)
        if (!reducedMotion()) {
            view.animate().scaleX(1.04f).scaleY(1.04f).setDuration(160L).withEndAction {
                view.animate().scaleX(1f).scaleY(1f).setDuration(200L).setInterpolator(overshoot).start()
            }.start()
        }
        schedule(1200L) {
            if (currentMood == MascotMood.IDLE && !speaking) {
                showFrame(MascotMood.IDLE.res(borderless), 140)
            }
        }
    }

    private fun playShake(amp: Float) {
        ObjectAnimator.ofFloat(view, View.TRANSLATION_X, 0f, -amp, amp, -amp * 0.6f, amp * 0.4f, 0f).apply {
            duration = 280L
            start()
        }
    }

    private fun showFrame(resId: Int, crossfadeMs: Int) {
        if (currentRes == resId && view.drawable != null) return
        currentRes = resId
        val next = context.getDrawable(resId) ?: return
        val prev = extractCurrent(view.drawable)
        if (crossfadeMs <= 0 || prev == null || reducedMotion()) {
            view.setImageDrawable(next)
            return
        }
        val td = TransitionDrawable(arrayOf(prev, next)).apply {
            isCrossFadeEnabled = true
        }
        view.setImageDrawable(td)
        td.startTransition(crossfadeMs)
    }

    private fun extractCurrent(drawable: Drawable?): Drawable? {
        return if (drawable is TransitionDrawable && drawable.numberOfLayers > 1) {
            drawable.getDrawable(1)
        } else {
            drawable
        }
    }

    private fun animRes(bordered: Int, noborder: Int): Int = if (borderless) noborder else bordered

    private fun schedule(delayMs: Long, action: () -> Unit) {
        val r = object : Runnable {
            override fun run() {
                pending.remove(this)
                action()
            }
        }
        pending.add(r)
        handler.postDelayed(r, delayMs)
    }

    private fun cancelSequence() {
        loopRunnable?.let { handler.removeCallbacks(it) }
        loopRunnable = null
        pending.forEach { handler.removeCallbacks(it) }
        pending.clear()
    }

    private fun dp(value: Int): Float = MayaTokens.dp(context, value).toFloat()
}
