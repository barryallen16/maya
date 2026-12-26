package app.maya.agent

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.maya.agent.core.Phrases
import app.maya.agent.core.ReminderCommand
import app.maya.agent.service.MayaService
import app.maya.agent.service.RawLog
import app.maya.agent.service.ReminderScheduler
import java.lang.ref.WeakReference

class MainActivity : Activity() {
    private lateinit var readinessText: TextView
    private lateinit var readinessPill: LinearLayout
    private lateinit var readinessDot: View
    private lateinit var setupTitleText: TextView
    private lateinit var setupToggleBtn: Button
    private lateinit var setupDetailsView: LinearLayout
    private lateinit var keyStateText: TextView
    private lateinit var a11yStateText: TextView
    private lateinit var micStateText: TextView
    private lateinit var statusText: TextView
    private lateinit var keyInput: EditText
    private lateinit var trustedInput: EditText
    private lateinit var taskInput: EditText
    private var userToggledSetup = false
    private var pendingReminderGoal: String? = null

    private val easeOut = PathInterpolator(0.23f, 1f, 0.32f, 1f)
    private val springBack = OvershootInterpolator(1.35f)
    private lateinit var fontDisplay: Typeface
    private lateinit var fontLabel: Typeface
    private lateinit var fontBody: Typeface
    private lateinit var fontBodyMedium: Typeface

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        fontDisplay = resources.getFont(R.font.comico_regular)
        fontLabel = resources.getFont(R.font.space_grotesk_medium)
        fontBody = resources.getFont(R.font.dm_sans_regular)
        fontBodyMedium = resources.getFont(R.font.dm_sans_medium)

        val bg = getColor(R.color.maya_bg)
        val surface = getColor(R.color.maya_surface)
        val surfaceHi = getColor(R.color.maya_surface_hi)
        val primaryContainer = getColor(R.color.maya_primary_container)
        val pinkContainer = getColor(R.color.maya_pink_container)
        val cream = getColor(R.color.maya_cream)
        val electric = getColor(R.color.maya_cream_btn)
        val pink = getColor(R.color.maya_pink)
        val muted = getColor(R.color.maya_muted)
        val ink = getColor(R.color.maya_ink)

        applySystemBars(bg)

        val isReadyNow = prefs.getString(KEY_API, "").orEmpty().trim().isNotEmpty() &&
            MayaService.instance != null &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(36))
        }

        val heroCard = tonalCard(surface, radiusDp = 28, padH = 20, padV = 20, bottomMargin = 14)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val borderlessNow = prefs.getBoolean(KEY_MASCOT_BORDERLESS, false)
        val logoWrap = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(primaryContainer)
                cornerRadius = dp(24).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72)).apply {
                marginEnd = dp(16)
            }
        }
        val logo = ImageView(this).apply {
            setImageResource(if (borderlessNow) R.drawable.maya_mascot_noborder else R.drawable.maya_mascot)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Maya mascot"
            layoutParams = LinearLayout.LayoutParams(dp(60), dp(60))
        }
        logoWrap.addView(logo)

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val title = TextView(this).apply {
            text = "Maya"
            textSize = 36f
            letterSpacing = 0.01f
            typeface = fontDisplay
            setTextColor(cream)
        }
        val tagline = TextView(this).apply {
            text = "Voice agent for everyday tasks."
            textSize = 14f
            typeface = fontBody
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(muted)
        }
        titleCol.addView(title)
        titleCol.addView(tagline)
        header.addView(logoWrap)
        header.addView(titleCol)

        readinessDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (isReadyNow) electric else pink)
            }
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                marginEnd = dp(8)
            }
        }
        readinessText = TextView(this).apply {
            textSize = 13f
            typeface = fontLabel
            setTextColor(cream)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        readinessPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                setColor(if (isReadyNow) primaryContainer else pinkContainer)
                cornerRadius = dp(999).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(16)
            }
            addView(readinessDot)
            addView(readinessText)
        }

        val languages = TextView(this).apply {
            text = "English, Telugu, Hindi, Tamil, and mixed speech."
            textSize = 12f
            typeface = fontBody
            setTextColor(muted)
            setPadding(dp(4), dp(10), 0, 0)
        }

        heroCard.addView(header)
        heroCard.addView(readinessPill)
        heroCard.addView(languages)
        root.addView(heroCard)

        val setupCard = tonalCard(surface, radiusDp = 28, padH = 20, padV = 18, bottomMargin = 14)
        setupDetailsView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (isReadyNow) View.GONE else View.VISIBLE
        }
        val setupDetails = setupDetailsView
        setupToggleBtn = styledPillButton(
            label = if (isReadyNow) "Edit" else "Hide",
            bgColor = surfaceHi,
            textColor = cream,
            rippleColor = cream,
            topMargin = 0,
            heightDp = 48,
            hapticKind = HapticFeedbackConstants.CLOCK_TICK,
        ) {
            userToggledSetup = true
            val show = setupDetails.visibility != View.VISIBLE
            setupDetails.visibility = if (show) View.VISIBLE else View.GONE
            setupToggleBtn.text = if (show) "Hide" else "Edit"
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(48))
        }
        setupTitleText = TextView(this@MainActivity).apply {
            text = if (isReadyNow) "Setup (3/3 ready)" else "Setup (3 steps)"
            textSize = 20f
            letterSpacing = 0.01f
            typeface = fontDisplay
            setTextColor(cream)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val setupHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(setupTitleText)
            addView(setupToggleBtn)
        }

        keyStateText = stateChip(muted, surfaceHi)
        setupDetails.addView(labeledStateRow("1. Sarvam API key", keyStateText, cream, topMargin = 12))
        keyInput = styledInput(
            hintText = "Paste key from indus.sarvam.ai",
            initial = prefs.getString(KEY_API, "").orEmpty(),
            bgColor = surfaceHi,
            textColor = cream,
            hintColor = muted,
            password = true,
        )
        setupDetails.addView(keyInput)
        setupDetails.addView(
            styledPillButton(
                label = "Save key",
                bgColor = if (isReadyNow) surfaceHi else electric,
                textColor = if (isReadyNow) cream else ink,
                rippleColor = if (isReadyNow) cream else bg,
                topMargin = 10,
                hapticKind = HapticFeedbackConstants.VIRTUAL_KEY,
            ) {
                prefs.edit().putString(KEY_API, keyInput.text.toString().trim()).apply()
                refreshStatus()
                Toast.makeText(this@MainActivity, "Key saved on device", Toast.LENGTH_SHORT).show()
            },
        )

        a11yStateText = stateChip(muted, surfaceHi)
        setupDetails.addView(labeledStateRow("2. Accessibility service", a11yStateText, cream, topMargin = 18))
        setupDetails.addView(
            styledPillButton("Open Accessibility settings", surfaceHi, cream, rippleColor = cream, topMargin = 4) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
        )

        micStateText = stateChip(muted, surfaceHi)
        setupDetails.addView(labeledStateRow("3. Microphone access", micStateText, cream, topMargin = 18))
        setupDetails.addView(
            styledPillButton("Allow microphone", surfaceHi, cream, rippleColor = cream, topMargin = 4) {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
                } else {
                    Toast.makeText(this@MainActivity, "Microphone already allowed", Toast.LENGTH_SHORT).show()
                }
            },
        )
        setupCard.addView(setupHeader)
        setupCard.addView(setupDetails)

        val runCard = tonalCard(surface, radiusDp = 28, padH = 20, padV = 20, bottomMargin = 14)
        runCard.addView(sectionHeading("Try a task", cream))
        statusText = TextView(this).apply {
            text = "Tap the floating mascot to speak, or type below."
            textSize = 13f
            typeface = fontBodyMedium
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(muted)
            setPadding(0, 0, 0, dp(12))
        }
        taskInput = styledInput(
            hintText = "Example: set timer for 2 minutes",
            initial = "",
            bgColor = surfaceHi,
            textColor = cream,
            hintColor = muted,
            password = false,
        )
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(12)
            }
        }
        val runButton = styledPillButton(
            label = "Run",
            bgColor = if (isReadyNow) electric else surfaceHi,
            textColor = if (isReadyNow) ink else cream,
            rippleColor = if (isReadyNow) bg else cream,
            topMargin = 0,
            hapticKind = HapticFeedbackConstants.VIRTUAL_KEY,
        ) {
            val goal = taskInput.text.toString().trim()
            if (goal.isEmpty()) {
                statusText.text = "Enter a task first."
                return@styledPillButton
            }
            val reminder = ReminderCommand.parse(goal, System.currentTimeMillis())
            if (reminder != null) {
                ReminderScheduler.schedule(this@MainActivity, reminder.goal, reminder.triggerAtMillis)
                requestNotificationPermissionIfNeeded()
                val message = "Reminder set for ${ReminderCommand.clockTime(reminder.triggerAtMillis)}"
                statusText.text = message
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show()
                return@styledPillButton
            }
            val service = MayaService.instance
            if (service == null) {
                statusText.text = "Turn on Maya in Accessibility settings first."
                refreshStatus()
                return@styledPillButton
            }
            statusText.text = "Running task..."
            val statusRef = WeakReference(statusText)
            service.runTask(goal) { result ->
                statusRef.get()?.text = "${result.status} (${result.steps} steps): ${result.summary}"
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f).apply {
                marginEnd = dp(10)
            }
        }
        val stopButton = styledPillButton(
            label = "Stop",
            bgColor = surfaceHi,
            textColor = pink,
            rippleColor = pink,
            topMargin = 0,
            hapticKind = HapticFeedbackConstants.CLOCK_TICK,
        ) {
            MayaService.instance?.stopTask()
            statusText.text = "Stopped."
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(104), dp(52))
        }
        actionRow.addView(runButton)
        actionRow.addView(stopButton)
        runCard.addView(statusText)
        runCard.addView(taskInput)
        runCard.addView(actionRow)

        val prefsCard = tonalCard(surface, radiusDp = 28, padH = 20, padV = 18, bottomMargin = 14)
        prefsCard.addView(sectionHeading("Controls", cream))

        val mascotRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(6))
        }
        val mascotLabel = TextView(this).apply {
            text = "Mascot white border"
            textSize = 15f
            typeface = fontBodyMedium
            setTextColor(cream)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        var borderToggle: Button? = null
        borderToggle = styledPillButton(
            label = if (borderlessNow) "Off" else "On",
            bgColor = if (borderlessNow) surfaceHi else primaryContainer,
            textColor = if (borderlessNow) muted else electric,
            rippleColor = electric,
            topMargin = 0,
            heightDp = 48,
            hapticKind = HapticFeedbackConstants.CLOCK_TICK,
        ) {
            val nextBorderless = !prefs.getBoolean(KEY_MASCOT_BORDERLESS, false)
            prefs.edit().putBoolean(KEY_MASCOT_BORDERLESS, nextBorderless).apply()
            logo.setImageResource(if (nextBorderless) R.drawable.maya_mascot_noborder else R.drawable.maya_mascot)
            borderToggle?.let { btn ->
                applyToggleAppearance(btn, active = !nextBorderless, activeBg = primaryContainer, activeFg = electric, idleBg = surfaceHi, idleFg = muted)
            }
            MayaService.instance?.setMascotBorderless(nextBorderless)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(88), dp(48))
        }
        mascotRow.addView(mascotLabel)
        mascotRow.addView(borderToggle)

        val wakeNow = prefs.getBoolean(KEY_WAKE_WORD, false)
        val wakeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(2))
        }
        val wakeLabelCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12)
            }
        }
        val wakeLabel = TextView(this).apply {
            text = "Hey Maya wake word"
            textSize = 15f
            typeface = fontBodyMedium
            setTextColor(cream)
        }
        val wakeHint = TextView(this).apply {
            text = "Runs on device using the phone mic."
            textSize = 12f
            typeface = fontBody
            setTextColor(muted)
        }
        wakeLabelCol.addView(wakeLabel)
        wakeLabelCol.addView(wakeHint)

        var wakeToggle: Button? = null
        wakeToggle = styledPillButton(
            label = if (wakeNow) "On" else "Off",
            bgColor = if (wakeNow) primaryContainer else surfaceHi,
            textColor = if (wakeNow) electric else muted,
            rippleColor = electric,
            topMargin = 0,
            heightDp = 48,
            hapticKind = HapticFeedbackConstants.CLOCK_TICK,
        ) {
            val nextWake = !prefs.getBoolean(KEY_WAKE_WORD, false)
            if (nextWake && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
                return@styledPillButton
            }
            prefs.edit().putBoolean(KEY_WAKE_WORD, nextWake).apply()
            wakeToggle?.let { btn ->
                applyToggleAppearance(btn, active = nextWake, activeBg = primaryContainer, activeFg = electric, idleBg = surfaceHi, idleFg = muted)
            }
            MayaService.instance?.setWakeWordEnabled(nextWake)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(88), dp(48))
        }
        wakeRow.addView(wakeLabelCol)
        wakeRow.addView(wakeToggle)

        prefsCard.addView(mascotRow)
        prefsCard.addView(wakeRow)

        val trustedCard = tonalCard(surface, radiusDp = 28, padH = 20, padV = 18, bottomMargin = 14)
        trustedCard.addView(sectionHeading("Trusted WhatsApp contacts", cream))
        val trustedHelp = TextView(this).apply {
            text = "Maya speaks each message aloud before sending hands-free; say no to cancel. Payments and deletes always ask."
            textSize = 13f
            typeface = fontBody
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(muted)
            setPadding(0, 0, 0, dp(12))
        }
        trustedInput = styledInput(
            hintText = "Names separated by commas",
            initial = prefs.getString(KEY_TRUSTED_CONTACTS, "").orEmpty(),
            bgColor = surfaceHi,
            textColor = cream,
            hintColor = muted,
            password = false,
        )
        trustedCard.addView(trustedHelp)
        trustedCard.addView(trustedInput)
        trustedCard.addView(
            styledPillButton("Save contacts", surfaceHi, cream, rippleColor = cream, topMargin = 10) {
                prefs.edit().putString(KEY_TRUSTED_CONTACTS, trustedInput.text.toString().trim()).apply()
                Toast.makeText(this@MainActivity, "Trusted contacts saved", Toast.LENGTH_SHORT).show()
            },
        )

        val extraSensitiveCard = tonalCard(surface, radiusDp = 28, padH = 20, padV = 18, bottomMargin = 14)
        extraSensitiveCard.addView(sectionHeading("Extra sensitive apps", cream))
        val extraSensitiveHelp = TextView(this).apply {
            text = "Apps Maya must never read or tap. Use exact package names separated by commas."
            textSize = 13f
            typeface = fontBody
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(muted)
            setPadding(0, 0, 0, dp(12))
        }
        val extraSensitiveInput = styledInput(
            hintText = "com.example.app, com.example.bank",
            initial = prefs.getString(KEY_EXTRA_SENSITIVE_APPS, "").orEmpty(),
            bgColor = surfaceHi,
            textColor = cream,
            hintColor = muted,
            password = false,
        )
        extraSensitiveCard.addView(extraSensitiveHelp)
        extraSensitiveCard.addView(extraSensitiveInput)
        extraSensitiveCard.addView(
            styledPillButton("Save extra sensitive apps", surfaceHi, cream, rippleColor = cream, topMargin = 10) {
                prefs.edit().putString(KEY_EXTRA_SENSITIVE_APPS, extraSensitiveInput.text.toString().trim()).apply()
                Toast.makeText(this@MainActivity, "Extra sensitive apps saved", Toast.LENGTH_SHORT).show()
            },
        )

        val replyLanguageCard = tonalCard(surface, radiusDp = 28, padH = 20, padV = 18, bottomMargin = 14)
        replyLanguageCard.addView(sectionHeading("Reply language", cream))
        val replyLanguageHelp = TextView(this).apply {
            text = "Auto replies in the language you spoke. Pin one language to always reply in it."
            textSize = 13f
            typeface = fontBody
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(muted)
            setPadding(0, 0, 0, dp(8))
        }
        replyLanguageCard.addView(replyLanguageHelp)
        var selectedReplyLanguage = prefs.getString(KEY_REPLY_LANGUAGE, Phrases.AUTO).orEmpty().ifBlank { Phrases.AUTO }
        val replyButtons = mutableMapOf<String, Button>()
        val replyOptions = listOf(
            Phrases.AUTO to "Auto",
            Phrases.TAMIL to "Tamil",
            Phrases.HINDI to "Hindi",
            Phrases.TELUGU to "Telugu",
            Phrases.ENGLISH to "English",
        )
        fun refreshReplyButtons() {
            replyButtons.forEach { (code, btn) ->
                applyChoiceAppearance(
                    btn,
                    active = code == selectedReplyLanguage,
                    activeBg = primaryContainer,
                    activeFg = electric,
                    idleBg = surfaceHi,
                    idleFg = muted,
                )
            }
        }
        val replyRows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        replyOptions.forEach { (code, label) ->
            val btn = styledPillButton(
                label = label,
                bgColor = surfaceHi,
                textColor = muted,
                rippleColor = cream,
                topMargin = 6,
                heightDp = 44,
                hapticKind = HapticFeedbackConstants.CLOCK_TICK,
            ) {
                selectedReplyLanguage = code
                prefs.edit().putString(KEY_REPLY_LANGUAGE, code).apply()
                refreshReplyButtons()
            }
            replyButtons[code] = btn
            replyRows.addView(btn)
        }
        refreshReplyButtons()
        replyLanguageCard.addView(replyRows)

        val logsCard = tonalCard(surface, radiusDp = 28, padH = 20, padV = 18, bottomMargin = 14)
        logsCard.addView(sectionHeading("Logs", cream))
        logsCard.addView(
            styledPillButton("Clear logs", surfaceHi, cream, rippleColor = cream, topMargin = 10) {
                RawLog.clear(this@MainActivity)
                Toast.makeText(this@MainActivity, "Logs cleared", Toast.LENGTH_SHORT).show()
            },
        )

        if (isReadyNow) {
            root.addView(runCard)
            root.addView(prefsCard)
            root.addView(trustedCard)
            root.addView(extraSensitiveCard)
            root.addView(replyLanguageCard)
            root.addView(logsCard)
            root.addView(setupCard)
        } else {
            root.addView(setupCard)
            root.addView(runCard)
            root.addView(prefsCard)
            root.addView(trustedCard)
            root.addView(extraSensitiveCard)
            root.addView(replyLanguageCard)
            root.addView(logsCard)
        }

        val footer = TextView(this).apply {
            text = "Sarvam AI only. Volume Down stops Maya immediately."
            textSize = 12f
            typeface = fontBody
            gravity = Gravity.CENTER
            setTextColor(muted)
            setPadding(0, dp(6), 0, 0)
        }
        root.addView(footer)

        scroll.addView(root)
        setContentView(scroll)
        refreshStatus()
        handleReminderIntent(intent)
        requestNotificationPermissionIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        val pending = pendingReminderGoal
        if (pending != null && MayaService.instance != null) {
            runReminderGoal(pending)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleReminderIntent(intent)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) refreshStatus()
    }

    private fun handleReminderIntent(intent: Intent?) {
        val goal = intent?.getStringExtra(EXTRA_REMINDER_GOAL)?.trim().orEmpty()
        if (goal.isEmpty()) return
        intent?.removeExtra(EXTRA_REMINDER_GOAL)
        taskInput.setText(goal)
        runReminderGoal(goal)
    }

    private fun runReminderGoal(goal: String) {
        val service = MayaService.instance
        if (service == null) {
            pendingReminderGoal = goal
            statusText.text = "Turn on Maya in Accessibility settings first."
            refreshStatus()
            return
        }
        pendingReminderGoal = null
        statusText.text = "Running task..."
        val statusRef = WeakReference(statusText)
        service.runTask(goal) { result ->
            statusRef.get()?.text = "${result.status} (${result.steps} steps): ${result.summary}"
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
        }
    }

    private fun refreshStatus() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hasKey = prefs.getString(KEY_API, "").orEmpty().trim().isNotEmpty()
        val hasA11y = MayaService.instance != null
        val hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        val electric = getColor(R.color.maya_cream_btn)
        val pink = getColor(R.color.maya_pink)
        val primaryContainer = getColor(R.color.maya_primary_container)
        val pinkContainer = getColor(R.color.maya_pink_container)

        updateChip(keyStateText, if (hasKey) "Saved" else "Needed", hasKey, electric, pink, primaryContainer, pinkContainer)
        updateChip(a11yStateText, if (hasA11y) "On" else "Off", hasA11y, electric, pink, primaryContainer, pinkContainer)
        updateChip(micStateText, if (hasMic) "Allowed" else "Needed", hasMic, electric, pink, primaryContainer, pinkContainer)

        val allReady = hasKey && hasA11y && hasMic
        setupTitleText.text = if (allReady) "Setup (3/3 ready)" else "Setup (3 steps)"
        if (!userToggledSetup && allReady) {
            setupDetailsView.visibility = View.GONE
            setupToggleBtn.text = "Edit"
        }

        readinessText.text = when {
            !hasKey -> "Add your Sarvam API key to start"
            !hasA11y -> "Turn on Accessibility for Maya"
            !hasMic -> "Allow microphone access"
            else -> "Ready - tap mascot or say Hey Maya"
        }
        (readinessPill.background as? GradientDrawable)?.setColor(
            if (allReady) primaryContainer else pinkContainer,
        )
        (readinessDot.background as? GradientDrawable)?.setColor(
            if (allReady) electric else pink,
        )
    }

    @Suppress("DEPRECATION")
    private fun applySystemBars(color: Int) {
        window.statusBarColor = color
        window.navigationBarColor = color
    }

    private fun tonalCard(
        bgColor: Int,
        radiusDp: Int,
        padH: Int,
        padV: Int,
        bottomMargin: Int,
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(radiusDp).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                this.bottomMargin = dp(bottomMargin)
            }
        }
    }

    private fun sectionHeading(label: String, textColor: Int): TextView {
        return TextView(this).apply {
            text = label
            textSize = 20f
            letterSpacing = 0.01f
            typeface = fontDisplay
            setTextColor(textColor)
            setPadding(0, 0, 0, dp(4))
        }
    }

    private fun stateChip(color: Int, bgColor: Int): TextView {
        return TextView(this).apply {
            textSize = 11f
            letterSpacing = 0.04f
            typeface = fontLabel
            setTextColor(color)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(999).toFloat()
            }
        }
    }

    private fun updateChip(
        chip: TextView,
        label: String,
        ok: Boolean,
        okFg: Int,
        badFg: Int,
        okBg: Int,
        badBg: Int,
    ) {
        chip.text = label
        chip.setTextColor(if (ok) okFg else badFg)
        (chip.background as? GradientDrawable)?.setColor(if (ok) okBg else badBg)
    }

    private fun applyToggleAppearance(
        button: Button,
        active: Boolean,
        activeBg: Int,
        activeFg: Int,
        idleBg: Int,
        idleFg: Int,
    ) {
        button.text = if (active) "On" else "Off"
        button.setTextColor(if (active) activeFg else idleFg)
        val ripple = button.background as? RippleDrawable
        val shape = ripple?.getDrawable(0) as? GradientDrawable
        shape?.setColor(if (active) activeBg else idleBg)
    }

    private fun applyChoiceAppearance(
        button: Button,
        active: Boolean,
        activeBg: Int,
        activeFg: Int,
        idleBg: Int,
        idleFg: Int,
    ) {
        button.setTextColor(if (active) activeFg else idleFg)
        val ripple = button.background as? RippleDrawable
        val shape = ripple?.getDrawable(0) as? GradientDrawable
        shape?.setColor(if (active) activeBg else idleBg)
    }

    private fun labeledStateRow(
        label: String,
        badge: TextView,
        textColor: Int,
        topMargin: Int = 0,
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                this.topMargin = dp(topMargin)
                bottomMargin = dp(8)
            }
            addView(
                TextView(this@MainActivity).apply {
                    text = label
                    textSize = 14f
                    typeface = fontBodyMedium
                    setTextColor(textColor)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                },
            )
            addView(badge)
        }
    }

    private fun styledInput(
        hintText: String,
        initial: String,
        bgColor: Int,
        textColor: Int,
        hintColor: Int,
        password: Boolean,
    ): EditText {
        return EditText(this).apply {
            hint = hintText
            setText(initial)
            setTextColor(textColor)
            setHintTextColor(hintColor)
            typeface = fontBody
            textSize = 15f
            isSingleLine = true
            minHeight = dp(52)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(18).toFloat()
            }
            if (password) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun styledPillButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        rippleColor: Int,
        topMargin: Int,
        heightDp: Int = 50,
        hapticKind: Int = HapticFeedbackConstants.VIRTUAL_KEY,
        onClick: () -> Unit,
    ): Button {
        val restRadius = dp(heightDp / 2).toFloat()
        val pressedRadius = dp(14).toFloat()
        val shape = GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = restRadius
        }
        val ripple = RippleDrawable(
            ColorStateList.valueOf((rippleColor and 0x00FFFFFF) or 0x26000000),
            shape,
            shape,
        )
        return Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            stateListAnimator = null
            typeface = fontLabel
            letterSpacing = 0.01f
            setTextColor(textColor)
            background = ripple
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(heightDp),
            ).apply {
                this.topMargin = dp(topMargin)
            }
            setOnTouchListener { v, event ->
                if (!reducedMotion()) {
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90L).setInterpolator(easeOut).start()
                            ValueAnimator.ofFloat(shape.cornerRadius, pressedRadius).apply {
                                duration = 90L
                                interpolator = easeOut
                                addUpdateListener { shape.cornerRadius = it.animatedValue as Float }
                                start()
                            }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            v.animate().scaleX(1f).scaleY(1f).setDuration(220L).setInterpolator(springBack).start()
                            ValueAnimator.ofFloat(shape.cornerRadius, restRadius).apply {
                                duration = 220L
                                interpolator = springBack
                                addUpdateListener { shape.cornerRadius = it.animatedValue as Float }
                                start()
                            }
                        }
                    }
                }
                false
            }
            setOnClickListener {
                it.performHapticFeedback(hapticKind)
                onClick()
            }
        }
    }

    private fun reducedMotion(): Boolean {
        return Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val REQ_MIC = 1001
        private const val REQ_NOTIFICATIONS = 1002
        const val EXTRA_REMINDER_GOAL = "extra_reminder_goal"
        const val PREFS_NAME = "maya_prefs"
        const val KEY_API = "sarvam_api_key"
        const val KEY_TRUSTED_CONTACTS = "trusted_contacts"
        const val KEY_MASCOT_BORDERLESS = "mascot_borderless"
        const val KEY_WAKE_WORD = "wake_word_enabled"
        const val KEY_EXTRA_SENSITIVE_APPS = "extra_sensitive_apps"
        const val KEY_REPLY_LANGUAGE = "reply_language"
    }
}
