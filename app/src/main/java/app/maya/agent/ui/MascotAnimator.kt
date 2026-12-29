package app.maya.agent.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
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
    private val overshoot = OvershootInterpolator(1.28f)
    private val pending = mutableListOf<Runnable>()
    private val bitmapCache = HashMap<Int, Bitmap>()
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
                showFrame(animRes(R.drawable.maya_anim_blink_half, R.drawable.maya_anim_blink_half_noborder), 0)
                schedule(55L) { showFrame(mood.res(borderless), 0) }
            }
            MascotMood.EXCITED, MascotMood.DONE -> {
                showFrame(animRes(R.drawable.maya_anim_anticipate_squash, R.drawable.maya_anim_anticipate_squash_noborder), 0)
                if (!rm) {
                    view.animate().cancel()
                    view.animate().scaleX(1.05f).scaleY(0.93f).translationY(dp(1.5f)).setDuration(60L).setInterpolator(MayaTokens.EASE_OUT).start()
                }
                schedule(65L) {
                    showFrame(mood.res(borderless), 90)
                    if (!rm) {
                        view.animate().scaleX(1.07f).scaleY(1.07f).translationY(-dp(3f)).setDuration(130L).setInterpolator(overshoot).withEndAction {
                            view.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(170L).setInterpolator(MayaTokens.EASE_OUT).start()
                        }.start()
                    }
                    startMoodLoop(mood)
                }
            }
            MascotMood.CONFUSED, MascotMood.ERROR -> {
                showFrame(animRes(R.drawable.maya_anim_surprise_pop, R.drawable.maya_anim_surprise_pop_noborder), 0)
                if (!rm) {
                    view.animate().cancel()
                    view.animate().scaleX(1.04f).scaleY(1.05f).setDuration(65L).setInterpolator(MayaTokens.EASE_OUT).start()
                }
                schedule(70L) {
                    showFrame(mood.res(borderless), 95)
                    if (!rm) {
                        view.animate().scaleX(1f).scaleY(1f).setDuration(150L).setInterpolator(MayaTokens.EASE_OUT).start()
                        if (mood == MascotMood.ERROR) playShake(dp(3.5f))
                    }
                    startMoodLoop(mood)
                }
            }
            MascotMood.GUARD, MascotMood.PUFF -> {
                showFrame(animRes(R.drawable.maya_anim_anticipate_squash, R.drawable.maya_anim_anticipate_squash_noborder), 0)
                schedule(50L) {
                    showFrame(mood.res(borderless), 90)
                    if (!rm) playShake(dp(4f))
                    startMoodLoop(mood)
                }
            }
            MascotMood.THINKING, MascotMood.CURIOUS -> {
                showFrame(mood.res(borderless), 100)
                if (!rm) {
                    val tilt = if (mood == MascotMood.THINKING) -4.5f else 5.5f
                    view.animate().cancel()
                    view.animate().rotation(tilt).setDuration(160L).setInterpolator(MayaTokens.EASE_OUT).withEndAction {
                        view.animate().rotation(0f).setDuration(240L).setInterpolator(overshoot).start()
                    }.start()
                }
                startMoodLoop(mood)
            }
            MascotMood.IDLE -> {
                if (prev == MascotMood.BLINK) {
                    showFrame(animRes(R.drawable.maya_anim_blink_half, R.drawable.maya_anim_blink_half_noborder), 0)
                    schedule(55L) {
                        showFrame(mood.res(borderless), 0)
                        startMoodLoop(mood)
                    }
                } else {
                    showFrame(mood.res(borderless), 105)
                    startMoodLoop(mood)
                }
            }
            else -> {
                showFrame(mood.res(borderless), 105)
                startMoodLoop(mood)
            }
        }
    }

    fun setSpeaking(active: Boolean) {
        if (speaking == active) return
        speaking = active
        cancelSequence()
        if (!active) {
            view.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
            showFrame(currentMood.res(borderless), 90)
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
        preload(frames)
        speakIdx = 0
        val tick = object : Runnable {
            override fun run() {
                if (!speaking) return
                showFrame(frames[speakIdx % frames.size], 0)
                speakIdx += 1
                handler.postDelayed(this, 165L)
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
        preload(
            listOf(
                MascotMood.IDLE.res(borderless),
                MascotMood.BLINK.res(borderless),
                animRes(R.drawable.maya_anim_blink_half, R.drawable.maya_anim_blink_half_noborder),
                animRes(R.drawable.maya_anim_idle_look_l, R.drawable.maya_anim_idle_look_l_noborder),
                animRes(R.drawable.maya_anim_idle_look_r, R.drawable.maya_anim_idle_look_r_noborder),
                animRes(R.drawable.maya_anim_idle_smile_big, R.drawable.maya_anim_idle_smile_big_noborder),
                animRes(R.drawable.maya_anim_anticipate_squash, R.drawable.maya_anim_anticipate_squash_noborder),
                animRes(R.drawable.maya_anim_surprise_pop, R.drawable.maya_anim_surprise_pop_noborder),
            ),
        )
        startBreathe()
        if (!speaking) {
            startMoodLoop(currentMood)
        }
    }

    fun pop() {
        if (reducedMotion()) return
        view.animate().cancel()
        view.scaleX = 0.92f
        view.scaleY = 0.92f
        view.animate().scaleX(1f).scaleY(1f).setDuration(220L).setInterpolator(overshoot).start()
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
        breatheAnimator = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, 0f, -dp(2.5f), 0f).apply {
            duration = 3000L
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
                preload(frames)
                runFrameLoop(frames, 240L)
            }
            MascotMood.THINKING -> {
                val frames = listOf(
                    mood.res(borderless),
                    animRes(R.drawable.maya_anim_think_frame_2, R.drawable.maya_anim_think_frame_2_noborder),
                )
                preload(frames)
                runFrameLoop(frames, 660L)
            }
            MascotMood.SLEEPY -> {
                val frames = listOf(
                    mood.res(borderless),
                    animRes(R.drawable.maya_anim_sleepy_half_yawn, R.drawable.maya_anim_sleepy_half_yawn_noborder),
                )
                preload(frames)
                runFrameLoop(frames, 880L)
            }
            MascotMood.GUARD -> {
                val frames = listOf(
                    mood.res(borderless),
                    animRes(R.drawable.maya_anim_guard_warn, R.drawable.maya_anim_guard_warn_noborder),
                )
                preload(frames)
                runFrameLoop(frames, 540L)
            }
            MascotMood.ERROR -> {
                val frames = listOf(
                    mood.res(borderless),
                    animRes(R.drawable.maya_anim_error_sob_2, R.drawable.maya_anim_error_sob_2_noborder),
                )
                preload(frames)
                runFrameLoop(frames, 600L)
            }
            MascotMood.IDLE -> {
                if (!idleLifeActive) return
                val tick = object : Runnable {
                    override fun run() {
                        if (currentMood != MascotMood.IDLE || speaking || !idleLifeActive) return
                        if (idleLifePredicate()) {
                            when (loopIdx % 4) {
                                0 -> playQuickBlink()
                                1 -> playQuickGlance(animRes(R.drawable.maya_anim_idle_look_l, R.drawable.maya_anim_idle_look_l_noborder), 900L)
                                2 -> playQuickSmile()
                                else -> playQuickGlance(animRes(R.drawable.maya_anim_idle_look_r, R.drawable.maya_anim_idle_look_r_noborder), 900L)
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
                showFrame(frames[loopIdx % frames.size], 0)
                loopIdx += 1
                handler.postDelayed(this, periodMs)
            }
        }
        loopRunnable = tick
        handler.postDelayed(tick, periodMs)
    }

    private fun playQuickBlink() {
        val half = animRes(R.drawable.maya_anim_blink_half, R.drawable.maya_anim_blink_half_noborder)
        showFrame(half, 0)
        schedule(55L) { showFrame(MascotMood.BLINK.res(borderless), 0) }
        schedule(190L) { showFrame(half, 0) }
        schedule(245L) {
            if (currentMood == MascotMood.IDLE && !speaking) {
                showFrame(MascotMood.IDLE.res(borderless), 0)
            }
        }
    }

    private fun playQuickGlance(res: Int, holdMs: Long) {
        showFrame(res, 0)
        schedule(holdMs) {
            if (currentMood == MascotMood.IDLE && !speaking) {
                showFrame(MascotMood.IDLE.res(borderless), 0)
            }
        }
    }

    private fun playQuickSmile() {
        showFrame(animRes(R.drawable.maya_anim_idle_smile_big, R.drawable.maya_anim_idle_smile_big_noborder), 0)
        if (!reducedMotion()) {
            view.animate().scaleX(1.035f).scaleY(1.035f).setDuration(150L).withEndAction {
                view.animate().scaleX(1f).scaleY(1f).setDuration(190L).setInterpolator(overshoot).start()
            }.start()
        }
        schedule(1150L) {
            if (currentMood == MascotMood.IDLE && !speaking) {
                showFrame(MascotMood.IDLE.res(borderless), 0)
            }
        }
    }

    private fun playShake(amp: Float) {
        ObjectAnimator.ofFloat(view, View.TRANSLATION_X, 0f, -amp, amp, -amp * 0.5f, amp * 0.35f, 0f).apply {
            duration = 260L
            start()
        }
    }

    private fun preload(resIds: List<Int>) {
        resIds.forEach { loadBitmap(it) }
    }

    private fun loadBitmap(resId: Int): Bitmap? {
        bitmapCache[resId]?.let { return it }
        val bmp = BitmapFactory.decodeResource(context.resources, resId) ?: return null
        bitmapCache[resId] = bmp
        return bmp
    }

    private fun showFrame(resId: Int, crossfadeMs: Int) {
        if (currentRes == resId && view.drawable != null) return
        val prevRes = currentRes
        currentRes = resId
        val nextBmp = loadBitmap(resId) ?: return
        val nextDrawable = BitmapDrawable(context.resources, nextBmp)
        val prevBmp = if (prevRes != 0) bitmapCache[prevRes] else null
        if (crossfadeMs <= 0 || prevBmp == null || reducedMotion()) {
            view.setImageDrawable(nextDrawable)
            return
        }
        val td = TransitionDrawable(arrayOf(BitmapDrawable(context.resources, prevBmp), nextDrawable)).apply {
            isCrossFadeEnabled = true
        }
        view.setImageDrawable(td)
        td.startTransition(crossfadeMs)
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

    private fun dp(value: Float): Float = value * context.resources.displayMetrics.density
}
