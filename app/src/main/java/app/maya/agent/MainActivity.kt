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
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.graphics.text.LineBreaker
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.maya.agent.core.ReplyLanguages
import app.maya.agent.service.SecretStore
import app.maya.agent.service.MayaService
import app.maya.agent.service.MessageListener
import app.maya.agent.service.RawLog
import app.maya.agent.ui.MayaTokens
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
    private lateinit var contactsStateText: TextView
    private lateinit var messagesStateText: TextView
    private lateinit var statusText: TextView
    private lateinit var keyInput: EditText
    private lateinit var trustedInput: EditText
    private lateinit var taskInput: EditText
    private var userToggledSetup = false
    private var pendingWakeEnable = false
    private var wakeToggleBtn: Button? = null

    private val springBack = OvershootInterpolator(1.25f)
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
        val accent = getColor(R.color.maya_cream_btn)
        val pink = getColor(R.color.maya_pink)
        val muted = getColor(R.color.maya_muted)
        val ink = getColor(R.color.maya_ink)
        val focusBorder = getColor(R.color.maya_focus_border)
        val divider = getColor(R.color.maya_divider)

        applySystemBars(bg)

        val widthDp = resources.configuration.screenWidthDp
        val isExpanded = widthDp >= MayaTokens.BREAKPOINT_EXPANDED_DP
        val isMedium = widthDp >= MayaTokens.BREAKPOINT_MEDIUM_DP
        val outerMargin = when {
            isExpanded -> MayaTokens.SPACE_8
            isMedium -> MayaTokens.SPACE_6
            else -> MayaTokens.SPACE_4
        }
        val cardGap = if (isExpanded) MayaTokens.SPACE_6 else MayaTokens.SPACE_4
        val maxContainerWidth = when {
            isExpanded -> dp(MayaTokens.MAX_WIDTH_EXPANDED_DP)
            isMedium -> dp(MayaTokens.MAX_WIDTH_MEDIUM_DP)
            else -> ViewGroup.LayoutParams.MATCH_PARENT
        }

        val isReadyNow = SecretStore.hasApiKey(this) &&
            MayaService.instance != null &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val outerFrame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(outerMargin), dp(MayaTokens.SPACE_4), dp(outerMargin), dp(MayaTokens.SPACE_8))
        }
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime(),
            )
            outerFrame.setPadding(
                dp(outerMargin) + bars.left,
                dp(MayaTokens.SPACE_4) + bars.top,
                dp(outerMargin) + bars.right,
                dp(MayaTokens.SPACE_8) + bars.bottom,
            )
            insets
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                maxContainerWidth,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        val heroCard = tonalCard(surface, bottomMargin = cardGap)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val borderlessNow = prefs.getBoolean(KEY_MASCOT_BORDERLESS, false)
        val logoWrap = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(primaryContainer)
                cornerRadius = dp(MayaTokens.RADIUS_LG).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                dp(MayaTokens.LOGO_BOX_SIZE),
                dp(MayaTokens.LOGO_BOX_SIZE),
            ).apply {
                marginEnd = dp(MayaTokens.SPACE_4)
            }
        }
        val logo = ImageView(this).apply {
            setImageResource(if (borderlessNow) R.drawable.maya_mascot_noborder else R.drawable.maya_mascot)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Maya mascot"
            layoutParams = LinearLayout.LayoutParams(
                dp(MayaTokens.LOGO_IMG_SIZE),
                dp(MayaTokens.LOGO_IMG_SIZE),
            )
        }
        logoWrap.addView(logo)

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val title = TextView(this).apply {
            text = "Maya"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_DISPLAY)
            letterSpacing = 0.01f
            typeface = fontDisplay
            setTextColor(cream)
            setLineSpacing(0f, 1.1f)
            isAccessibilityHeading = true
        }
        val tagline = TextView(this).apply {
            text = "Voice agent for everyday tasks."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            typeface = fontBody
            setLineSpacing(0f, 1.25f)
            setTextColor(muted)
        }
        titleCol.addView(title)
        titleCol.addView(tagline)
        header.addView(logoWrap)
        header.addView(titleCol)

        readinessDot = View(this).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (isReadyNow) accent else pink)
            }
            layoutParams = LinearLayout.LayoutParams(
                dp(MayaTokens.DOT_SIZE),
                dp(MayaTokens.DOT_SIZE),
            ).apply {
                marginEnd = dp(MayaTokens.SPACE_2)
            }
        }
        readinessText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_LABEL)
            typeface = fontLabel
            setTextColor(cream)
            setLineSpacing(0f, 1.2f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        readinessPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(MayaTokens.MIN_TOUCH)
            setPadding(dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_2), dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_2))
            background = GradientDrawable().apply {
                setColor(if (isReadyNow) primaryContainer else pinkContainer)
                cornerRadius = dp(MayaTokens.RADIUS_PILL).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(MayaTokens.SPACE_4)
            }
            addView(readinessDot)
            addView(readinessText)
        }

        val languages = TextView(this).apply {
            text = "Speak Tamil, English, Hindi or another Indian language; Maya replies in the same language."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_CAPTION)
            typeface = fontBody
            setLineSpacing(0f, 1.25f)
            setTextColor(muted)
            setPadding(dp(MayaTokens.SPACE_1), dp(MayaTokens.SPACE_3), 0, 0)
        }

        heroCard.addView(header)
        heroCard.addView(readinessPill)
        heroCard.addView(languages)
        root.addView(heroCard)

        val setupCard = tonalCard(surface, bottomMargin = cardGap)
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
            topMargin = MayaTokens.SPACE_0,
            fullWidth = false,
            minWidthDp = 80,
            hapticKind = HapticFeedbackConstants.CLOCK_TICK,
        ) {
            userToggledSetup = true
            val show = setupDetails.visibility != View.VISIBLE
            setupDetails.visibility = if (show) View.VISIBLE else View.GONE
            setupToggleBtn.text = if (show) "Hide" else "Edit"
            setupToggleBtn.contentDescription = if (show) "Hide setup steps" else "Edit setup steps"
        }.apply {
            contentDescription = if (isReadyNow) "Edit setup steps" else "Hide setup steps"
        }
        setupTitleText = TextView(this@MainActivity).apply {
            text = if (isReadyNow) "Setup (3/3 ready)" else "Setup (3 steps)"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_HEADLINE)
            letterSpacing = 0.01f
            typeface = fontDisplay
            setTextColor(cream)
            setLineSpacing(0f, 1.2f)
            isAccessibilityHeading = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(MayaTokens.SPACE_2)
            }
        }
        val setupHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(setupTitleText)
            addView(setupToggleBtn)
        }

        keyStateText = stateChip(muted, surfaceHi)
        val keyLabelId = View.generateViewId()
        setupDetails.addView(labeledStateRow("1. Sarvam API key", keyStateText, cream, topMargin = MayaTokens.SPACE_4, labelId = keyLabelId))
        keyInput = styledInput(
            hintText = "Paste key from indus.sarvam.ai",
            initial = SecretStore.readApiKey(this),
            bgColor = surfaceHi,
            textColor = cream,
            hintColor = muted,
            idleStroke = divider,
            focusStroke = focusBorder,
            password = true,
            labelId = keyLabelId,
        )
        setupDetails.addView(keyInput)
        setupDetails.addView(
            styledPillButton(
                label = "Save key",
                bgColor = if (isReadyNow) surfaceHi else accent,
                textColor = if (isReadyNow) cream else ink,
                rippleColor = if (isReadyNow) cream else bg,
                topMargin = MayaTokens.SPACE_3,
                hapticKind = HapticFeedbackConstants.VIRTUAL_KEY,
            ) {
                val saved = SecretStore.saveApiKey(this@MainActivity, keyInput.text.toString())
                refreshStatus()
                val msg = if (saved) "Key saved securely on device" else "Could not save key securely"
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
            },
        )

        a11yStateText = stateChip(muted, surfaceHi)
        setupDetails.addView(labeledStateRow("2. Accessibility service", a11yStateText, cream, topMargin = MayaTokens.SPACE_6))
        setupDetails.addView(
            styledPillButton("Open Accessibility settings", surfaceHi, cream, rippleColor = cream, topMargin = MayaTokens.SPACE_1) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
        )

        micStateText = stateChip(muted, surfaceHi)
        setupDetails.addView(labeledStateRow("3. Microphone access", micStateText, cream, topMargin = MayaTokens.SPACE_6))
        setupDetails.addView(
            styledPillButton("Allow microphone", surfaceHi, cream, rippleColor = cream, topMargin = MayaTokens.SPACE_1) {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(SetupPermissions.MICROPHONE.toTypedArray(), REQ_MIC)
                } else {
                    Toast.makeText(this@MainActivity, "Microphone already allowed", Toast.LENGTH_SHORT).show()
                }
            },
        )
        setupCard.addView(setupHeader)
        setupCard.addView(setupDetails)

        val runCard = tonalCard(surface, bottomMargin = cardGap)
        val runHeading = sectionHeading("Try a task", cream)
        runCard.addView(runHeading)
        statusText = TextView(this).apply {
            text = "Tap the floating mascot to speak, or type below."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            typeface = fontBodyMedium
            setLineSpacing(0f, 1.3f)
            breakStrategy = LineBreaker.BREAK_STRATEGY_BALANCED
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(muted)
            setPadding(0, 0, 0, dp(MayaTokens.SPACE_3))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        taskInput = styledInput(
            hintText = "Example: set timer for 2 minutes",
            initial = "",
            bgColor = surfaceHi,
            textColor = cream,
            hintColor = muted,
            idleStroke = divider,
            focusStroke = focusBorder,
            password = false,
            contentDesc = "Task to run",
        )
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(MayaTokens.SPACE_3)
            }
        }
        val runButton = styledPillButton(
            label = "Run",
            bgColor = if (isReadyNow) accent else surfaceHi,
            textColor = if (isReadyNow) ink else cream,
            rippleColor = if (isReadyNow) bg else cream,
            topMargin = MayaTokens.SPACE_0,
            fullWidth = false,
            hapticKind = HapticFeedbackConstants.VIRTUAL_KEY,
        ) {
            val service = MayaService.instance
            if (service == null) {
                statusText.text = "Turn on Maya in Accessibility settings first."
                refreshStatus()
                return@styledPillButton
            }
            val goal = taskInput.text.toString().trim()
            if (goal.isEmpty()) {
                statusText.text = "Enter a task first."
                return@styledPillButton
            }
            statusText.text = "Running task..."
            val statusRef = WeakReference(statusText)
            val started = service.runTask(goal, onFinished = { result ->
                statusRef.get()?.text = "${result.status} (${result.steps} steps): ${result.summary}"
            })
            if (!started) {
                statusText.text = "Maya is already running."
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(MayaTokens.SPACE_2)
            }
        }
        val stopButton = styledPillButton(
            label = "Stop",
            bgColor = surfaceHi,
            textColor = pink,
            rippleColor = pink,
            topMargin = MayaTokens.SPACE_0,
            fullWidth = false,
            minWidthDp = 96,
            hapticKind = HapticFeedbackConstants.CLOCK_TICK,
        ) {
            MayaService.instance?.stopTask()
            statusText.text = "Stopped."
        }
        actionRow.addView(runButton)
        actionRow.addView(stopButton)
        runCard.addView(statusText)
        runCard.addView(taskInput)
        runCard.addView(actionRow)

        val prefsCard = tonalCard(surface, bottomMargin = cardGap)
        prefsCard.addView(sectionHeading("Controls", cream))

        val mascotRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(MayaTokens.SPACE_2), 0, dp(MayaTokens.SPACE_2))
        }
        val mascotLabel = TextView(this).apply {
            text = "Mascot white border"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            typeface = fontBodyMedium
            setLineSpacing(0f, 1.25f)
            setTextColor(cream)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(MayaTokens.SPACE_3)
            }
        }
        var borderToggle: Button? = null
        borderToggle = styledPillButton(
            label = if (borderlessNow) "Off" else "On",
            bgColor = if (borderlessNow) surfaceHi else primaryContainer,
            textColor = if (borderlessNow) muted else accent,
            rippleColor = accent,
            topMargin = MayaTokens.SPACE_0,
            fullWidth = false,
            minWidthDp = 88,
            hapticKind = HapticFeedbackConstants.CLOCK_TICK,
        ) {
            val nextBorderless = !prefs.getBoolean(KEY_MASCOT_BORDERLESS, false)
            prefs.edit().putBoolean(KEY_MASCOT_BORDERLESS, nextBorderless).apply()
            logo.setImageResource(if (nextBorderless) R.drawable.maya_mascot_noborder else R.drawable.maya_mascot)
            borderToggle?.let { btn ->
                applyToggleAppearance(btn, "Mascot white border", !nextBorderless, primaryContainer, accent, surfaceHi, muted)
            }
            MayaService.instance?.setMascotBorderless(nextBorderless)
        }
        applyToggleAppearance(borderToggle, "Mascot white border", !borderlessNow, primaryContainer, accent, surfaceHi, muted)
        mascotRow.addView(mascotLabel)
        mascotRow.addView(borderToggle)

        val wakeNow = prefs.getBoolean(KEY_WAKE_WORD, false)
        val wakeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(MayaTokens.SPACE_2), 0, 0)
        }
        val wakeLabelCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(MayaTokens.SPACE_3)
            }
        }
        val wakeLabel = TextView(this).apply {
            text = "Hey Maya wake word"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            typeface = fontBodyMedium
            setLineSpacing(0f, 1.25f)
            setTextColor(cream)
        }
        val wakeHint = TextView(this).apply {
            text = "Runs on device using the phone mic."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_CAPTION)
            typeface = fontBody
            setLineSpacing(0f, 1.25f)
            setTextColor(muted)
            setPadding(0, dp(MayaTokens.SPACE_1), 0, 0)
        }
        wakeLabelCol.addView(wakeLabel)
        wakeLabelCol.addView(wakeHint)

        wakeToggleBtn = styledPillButton(
            label = if (wakeNow) "On" else "Off",
            bgColor = if (wakeNow) primaryContainer else surfaceHi,
            textColor = if (wakeNow) accent else muted,
            rippleColor = accent,
            topMargin = MayaTokens.SPACE_0,
            fullWidth = false,
            minWidthDp = 88,
            hapticKind = HapticFeedbackConstants.CLOCK_TICK,
        ) {
            val nextWake = !prefs.getBoolean(KEY_WAKE_WORD, false)
            if (nextWake && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                pendingWakeEnable = true
                requestPermissions(SetupPermissions.MICROPHONE.toTypedArray(), REQ_MIC)
                return@styledPillButton
            }
            pendingWakeEnable = false
            prefs.edit().putBoolean(KEY_WAKE_WORD, nextWake).apply()
            wakeToggleBtn?.let { btn ->
                applyToggleAppearance(btn, "Hey Maya wake word", nextWake, primaryContainer, accent, surfaceHi, muted)
            }
            MayaService.instance?.setWakeWordEnabled(nextWake)
        }
        wakeToggleBtn?.let {
            applyToggleAppearance(it, "Hey Maya wake word", wakeNow, primaryContainer, accent, surfaceHi, muted)
        }
        wakeRow.addView(wakeLabelCol)
        wakeRow.addView(wakeToggleBtn)

        prefsCard.addView(mascotRow)
        prefsCard.addView(wakeRow)

        val trustedCard = tonalCard(surface, bottomMargin = cardGap)
        trustedCard.addView(sectionHeading("Trusted WhatsApp contacts", cream))
        val trustedHelp = TextView(this).apply {
            text = "Maya reads each WhatsApp message aloud and asks you to say send or cancel (or tap below). Silence never sends. Saved names also help voice recognition."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            typeface = fontBody
            setLineSpacing(0f, 1.35f)
            setTextColor(muted)
            setPadding(0, 0, 0, dp(MayaTokens.SPACE_3))
        }
        trustedInput = styledInput(
            hintText = "Names separated by commas",
            initial = prefs.getString(KEY_TRUSTED_CONTACTS, "").orEmpty(),
            bgColor = surfaceHi,
            textColor = cream,
            hintColor = muted,
            idleStroke = divider,
            focusStroke = focusBorder,
            password = false,
            contentDesc = "Trusted WhatsApp contacts",
        )
        trustedCard.addView(trustedHelp)
        trustedCard.addView(trustedInput)
        trustedCard.addView(
            styledPillButton("Save contacts", surfaceHi, cream, rippleColor = cream, topMargin = MayaTokens.SPACE_3) {
                prefs.edit().putString(KEY_TRUSTED_CONTACTS, trustedInput.text.toString().trim()).apply()
                Toast.makeText(this@MainActivity, "Trusted contacts saved", Toast.LENGTH_SHORT).show()
            },
        )
        contactsStateText = stateChip(accent, primaryContainer)
        trustedCard.addView(labeledStateRow("Phonebook matching (on-device)", contactsStateText, cream, topMargin = MayaTokens.SPACE_4))
        trustedCard.addView(
            styledPillButton("Allow contacts & calls", surfaceHi, cream, rippleColor = cream, topMargin = MayaTokens.SPACE_1) {
                val missing = SetupPermissions.missing(SetupPermissions.CONTACTS_AND_CALLS) {
                    checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
                }
                if (missing.isNotEmpty()) {
                    requestPermissions(missing.toTypedArray(), REQ_CONTACTS)
                } else {
                    Toast.makeText(this@MainActivity, "Contacts and calls already allowed", Toast.LENGTH_SHORT).show()
                }
            },
        )
        // Notification access is a system switch, not a runtime prompt, so the button opens Maya's
        // own row in that settings screen; a caregiver can turn it on before it is first needed.
        messagesStateText = stateChip(muted, surfaceHi)
        trustedCard.addView(labeledStateRow("Read and reply to messages", messagesStateText, cream, topMargin = MayaTokens.SPACE_4))
        trustedCard.addView(
            styledPillButton("Allow message access", surfaceHi, cream, rippleColor = cream, topMargin = MayaTokens.SPACE_1) {
                if (MessageListener.isGranted(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Message access already allowed", Toast.LENGTH_SHORT).show()
                } else {
                    MessageListener.openAccessSettings(this@MainActivity)
                }
            },
        )
        // Reminders are spoken aloud by the accessibility service; the notification needs this permission.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            trustedCard.addView(
                styledPillButton("Allow reminder notifications", surfaceHi, cream, rippleColor = cream, topMargin = MayaTokens.SPACE_1) {
                    val missing = SetupPermissions.missing(SetupPermissions.NOTIFICATIONS) {
                        checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
                    }
                    if (missing.isEmpty()) {
                        Toast.makeText(this@MainActivity, "Reminder notifications already allowed", Toast.LENGTH_SHORT).show()
                    } else {
                        requestPermissions(missing.toTypedArray(), REQ_NOTIFICATIONS)
                    }
                },
            )
        }
        // Exact reminder times are a settings page, not a dialog; without them reminders go to the clock app.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            trustedCard.addView(
                styledPillButton("Allow exact reminder times", surfaceHi, cream, rippleColor = cream, topMargin = MayaTokens.SPACE_1) {
                    val alarms = getSystemService(android.app.AlarmManager::class.java)
                    if (alarms?.canScheduleExactAlarms() == true) {
                        Toast.makeText(this@MainActivity, "Exact reminder times already allowed", Toast.LENGTH_SHORT).show()
                    } else {
                        runCatching {
                            startActivity(
                                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:$packageName")),
                            )
                        }
                    }
                },
            )
        }

        val extraSensitiveCard = tonalCard(surface, bottomMargin = cardGap)
        extraSensitiveCard.addView(sectionHeading("Extra sensitive apps", cream))
        val extraSensitiveHelp = TextView(this).apply {
            text = "Apps Maya must never read or tap. Use exact package names separated by commas."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            typeface = fontBody
            setLineSpacing(0f, 1.35f)
            setTextColor(muted)
            setPadding(0, 0, 0, dp(MayaTokens.SPACE_3))
        }
        val extraSensitiveInput = styledInput(
            hintText = "com.example.app, com.example.bank",
            initial = prefs.getString(KEY_EXTRA_SENSITIVE_APPS, "").orEmpty(),
            bgColor = surfaceHi,
            textColor = cream,
            hintColor = muted,
            idleStroke = divider,
            focusStroke = focusBorder,
            password = false,
            contentDesc = "Extra sensitive app package names",
        )
        extraSensitiveCard.addView(extraSensitiveHelp)
        extraSensitiveCard.addView(extraSensitiveInput)
        extraSensitiveCard.addView(
            styledPillButton("Save extra sensitive apps", surfaceHi, cream, rippleColor = cream, topMargin = MayaTokens.SPACE_3) {
                prefs.edit().putString(KEY_EXTRA_SENSITIVE_APPS, extraSensitiveInput.text.toString().trim()).apply()
                Toast.makeText(this@MainActivity, "Extra sensitive apps saved", Toast.LENGTH_SHORT).show()
            },
        )

        val languageCard = tonalCard(surface, bottomMargin = cardGap)
        languageCard.addView(sectionHeading("Reply language", cream))
        val languageHelp = TextView(this).apply {
            text = "Maya answers in the language you speak. Pin one language here if you prefer."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            typeface = fontBody
            setLineSpacing(0f, 1.35f)
            setTextColor(muted)
            setPadding(0, 0, 0, dp(MayaTokens.SPACE_3))
        }
        languageCard.addView(languageHelp)
        fun languageLabel(pref: String): String =
            ReplyLanguages.pinned(pref)?.let { "${it.englishName} (${it.nativeName})" } ?: "Auto: the language you speak"
        lateinit var languageButton: Button
        languageButton = styledPillButton(
            "Reply language: " + languageLabel(prefs.getString(KEY_REPLY_LANGUAGE, ReplyLanguages.AUTO).orEmpty()),
            surfaceHi,
            cream,
            rippleColor = cream,
            topMargin = MayaTokens.SPACE_0,
        ) {
            val options = listOf(ReplyLanguages.AUTO) + ReplyLanguages.ALL.map { it.code }
            val current = prefs.getString(KEY_REPLY_LANGUAGE, ReplyLanguages.AUTO).orEmpty()
            val checked = options.indexOfFirst { it.equals(current, ignoreCase = true) }.coerceAtLeast(0)
            android.app.AlertDialog.Builder(this@MainActivity)
                .setTitle("Reply language")
                .setSingleChoiceItems(options.map { languageLabel(it) }.toTypedArray(), checked) { dialog, which ->
                    prefs.edit().putString(KEY_REPLY_LANGUAGE, options[which]).apply()
                    languageButton.text = "Reply language: " + languageLabel(options[which])
                    dialog.dismiss()
                }
                .setNegativeButton("Close", null)
                .show()
        }
        languageCard.addView(languageButton)

        val logsCard = tonalCard(surface, bottomMargin = cardGap)
        logsCard.addView(sectionHeading("Logs", cream))
        val logsHelp = TextView(this).apply {
            text = "Maya keeps a diagnostic log on this phone for troubleshooting."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            typeface = fontBody
            setLineSpacing(0f, 1.35f)
            setTextColor(muted)
            setPadding(0, 0, 0, dp(MayaTokens.SPACE_3))
        }
        logsCard.addView(logsHelp)
        logsCard.addView(
            styledPillButton("Clear logs", surfaceHi, cream, rippleColor = cream, topMargin = MayaTokens.SPACE_0) {
                RawLog.clear(this@MainActivity)
                Toast.makeText(this@MainActivity, "Logs cleared", Toast.LENGTH_SHORT).show()
            },
        )

        val orderedCards = if (isReadyNow) {
            listOf(runCard, prefsCard, languageCard, trustedCard, extraSensitiveCard, logsCard, setupCard)
        } else {
            listOf(setupCard, runCard, prefsCard, languageCard, trustedCard, extraSensitiveCard, logsCard)
        }
        if (isExpanded) {
            val leftCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(cardGap / 2)
                }
            }
            val rightCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(cardGap / 2)
                }
            }
            orderedCards.forEachIndexed { idx, card ->
                if (idx % 2 == 0) leftCol.addView(card) else rightCol.addView(card)
            }
            val gridRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(leftCol)
                addView(rightCol)
            }
            root.addView(gridRow)
        } else {
            orderedCards.forEach { root.addView(it) }
        }

        val footer = TextView(this).apply {
            text = "Sarvam AI only. Volume Down stops Maya immediately."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_CAPTION)
            typeface = fontBody
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.25f)
            setTextColor(muted)
            setPadding(0, dp(MayaTokens.SPACE_2), 0, 0)
        }
        root.addView(footer)

        outerFrame.addView(root)
        scroll.addView(outerFrame)
        setContentView(scroll)
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) {
            if (pendingWakeEnable && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_WAKE_WORD, true).apply()
                wakeToggleBtn?.let { btn ->
                    applyToggleAppearance(
                        btn,
                        "Hey Maya wake word",
                        true,
                        getColor(R.color.maya_primary_container),
                        getColor(R.color.maya_cream_btn),
                        getColor(R.color.maya_surface_hi),
                        getColor(R.color.maya_muted),
                    )
                }
                MayaService.instance?.setWakeWordEnabled(true)
            }
            pendingWakeEnable = false
            refreshStatus()
        } else if (requestCode == REQ_CONTACTS) {
            refreshStatus()
        }
    }

    private fun refreshStatus() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hasKey = SecretStore.hasApiKey(this)
        val hasA11y = MayaService.instance != null
        val hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasContacts = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val hasMessages = MessageListener.isGranted(this)

        val accent = getColor(R.color.maya_cream_btn)
        val pink = getColor(R.color.maya_pink)
        val primaryContainer = getColor(R.color.maya_primary_container)
        val pinkContainer = getColor(R.color.maya_pink_container)

        updateChip(keyStateText, if (hasKey) "Saved" else "Needed", hasKey, accent, pink, primaryContainer, pinkContainer)
        updateChip(a11yStateText, if (hasA11y) "On" else "Off", hasA11y, accent, pink, primaryContainer, pinkContainer)
        updateChip(micStateText, if (hasMic) "Allowed" else "Needed", hasMic, accent, pink, primaryContainer, pinkContainer)
        updateChip(contactsStateText, if (hasContacts) "On-device" else "Optional", hasContacts, accent, mutedColor(), primaryContainer, getColor(R.color.maya_surface_hi))
        updateChip(messagesStateText, if (hasMessages) "On" else "Optional", hasMessages, accent, mutedColor(), primaryContainer, getColor(R.color.maya_surface_hi))

        val allReady = hasKey && hasA11y && hasMic
        setupTitleText.text = if (allReady) "Setup (3/3 ready)" else "Setup (3 steps)"
        if (!userToggledSetup && allReady) {
            setupDetailsView.visibility = View.GONE
            setupToggleBtn.text = "Edit"
            setupToggleBtn.contentDescription = "Edit setup steps"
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
            if (allReady) accent else pink,
        )
    }

    @Suppress("DEPRECATION")
    private fun applySystemBars(color: Int) {
        window.statusBarColor = color
        window.navigationBarColor = color
        window.decorView.windowInsetsController?.setSystemBarsAppearance(
            0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
    }

    private fun tonalCard(bgColor: Int, bottomMargin: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                dp(MayaTokens.SPACE_5),
                dp(MayaTokens.SPACE_4),
                dp(MayaTokens.SPACE_5),
                dp(MayaTokens.SPACE_4),
            )
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(MayaTokens.RADIUS_LG).toFloat()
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_HEADLINE)
            letterSpacing = 0.01f
            typeface = fontDisplay
            setTextColor(textColor)
            setLineSpacing(0f, 1.2f)
            isAccessibilityHeading = true
            setPadding(0, 0, 0, dp(MayaTokens.SPACE_2))
        }
    }

    private fun stateChip(color: Int, bgColor: Int): TextView {
        return TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_CAPTION)
            letterSpacing = 0.03f
            typeface = fontLabel
            setTextColor(color)
            setPadding(dp(MayaTokens.SPACE_3), dp(MayaTokens.SPACE_1), dp(MayaTokens.SPACE_3), dp(MayaTokens.SPACE_1))
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(MayaTokens.RADIUS_PILL).toFloat()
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
        settingLabel: String,
        active: Boolean,
        activeBg: Int,
        activeFg: Int,
        idleBg: Int,
        idleFg: Int,
    ) {
        val state = if (active) "On" else "Off"
        button.text = state
        button.contentDescription = "$settingLabel, $state"
        button.stateDescription = state
        button.setTextColor(if (active) activeFg else idleFg)
        val ripple = button.background as? RippleDrawable
        val shape = ripple?.getDrawable(0) as? GradientDrawable
        shape?.setColor(if (active) activeBg else idleBg)
    }

    private fun labeledStateRow(
        label: String,
        badge: TextView,
        textColor: Int,
        topMargin: Int = MayaTokens.SPACE_0,
        labelId: Int = View.NO_ID,
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                this.topMargin = dp(topMargin)
                bottomMargin = dp(MayaTokens.SPACE_2)
            }
            addView(
                TextView(this@MainActivity).apply {
                    if (labelId != View.NO_ID) id = labelId
                    text = label
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
                    typeface = fontBodyMedium
                    setLineSpacing(0f, 1.25f)
                    setTextColor(textColor)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(MayaTokens.SPACE_2)
                    }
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
        idleStroke: Int,
        focusStroke: Int,
        password: Boolean,
        labelId: Int = View.NO_ID,
        contentDesc: String? = null,
    ): EditText {
        val bgShape = GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = dp(MayaTokens.RADIUS_MD).toFloat()
            setStroke(dp(1), idleStroke)
        }
        return EditText(this).apply {
            hint = hintText
            setText(initial)
            setTextColor(textColor)
            setHintTextColor(hintColor)
            typeface = fontBody
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            isSingleLine = true
            minHeight = dp(MayaTokens.MIN_TOUCH)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            if (labelId != View.NO_ID) labelFor = labelId
            if (contentDesc != null) contentDescription = contentDesc
            setPadding(dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_3), dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_3))
            background = bgShape
            setOnFocusChangeListener { _, hasFocus ->
                bgShape.setStroke(dp(if (hasFocus) 2 else 1), if (hasFocus) focusStroke else idleStroke)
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
        fullWidth: Boolean = true,
        minWidthDp: Int = 0,
        hapticKind: Int = HapticFeedbackConstants.VIRTUAL_KEY,
        onClick: () -> Unit,
    ): Button {
        val restRadius = dp(MayaTokens.RADIUS_PILL).toFloat()
        val pressedRadius = dp(MayaTokens.RADIUS_SM).toFloat()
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_LABEL)
            stateListAnimator = null
            typeface = fontLabel
            letterSpacing = 0.01f
            setTextColor(textColor)
            minHeight = dp(MayaTokens.MIN_TOUCH)
            minimumHeight = dp(MayaTokens.MIN_TOUCH)
            if (minWidthDp > 0) {
                minWidth = dp(minWidthDp)
                minimumWidth = dp(minWidthDp)
            }
            setPadding(dp(MayaTokens.SPACE_5), dp(MayaTokens.SPACE_2), dp(MayaTokens.SPACE_5), dp(MayaTokens.SPACE_2))
            background = ripple
            layoutParams = LinearLayout.LayoutParams(
                if (fullWidth) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                this.topMargin = dp(topMargin)
            }
            setOnTouchListener { v, event ->
                if (!reducedMotion()) {
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(MayaTokens.DURATION_PRESS_MS).setInterpolator(MayaTokens.EASE_OUT).start()
                            ValueAnimator.ofFloat(shape.cornerRadius, pressedRadius).apply {
                                duration = MayaTokens.DURATION_PRESS_MS
                                interpolator = MayaTokens.EASE_OUT
                                addUpdateListener { shape.cornerRadius = it.animatedValue as Float }
                                start()
                            }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            v.animate().scaleX(1f).scaleY(1f).setDuration(MayaTokens.DURATION_RELEASE_MS).setInterpolator(springBack).start()
                            ValueAnimator.ofFloat(shape.cornerRadius, restRadius).apply {
                                duration = MayaTokens.DURATION_RELEASE_MS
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

    private fun dp(value: Int): Int = MayaTokens.dp(this, value)

    private fun mutedColor(): Int = getColor(R.color.maya_muted)

    companion object {
        private const val REQ_MIC = 1001
        private const val REQ_CONTACTS = 1002
        private const val REQ_NOTIFICATIONS = 1003
        const val PREFS_NAME = "maya_prefs"
        const val KEY_API = "sarvam_api_key"
        const val KEY_TRUSTED_CONTACTS = "trusted_contacts"
        const val KEY_MASCOT_BORDERLESS = "mascot_borderless"
        const val KEY_WAKE_WORD = "wake_word_enabled"
        const val KEY_EXTRA_SENSITIVE_APPS = "extra_sensitive_apps"
        /** "auto" (the language the user speaks) or a pinned language code such as "hi-IN". */
        const val KEY_REPLY_LANGUAGE = "reply_language"
    }
}
