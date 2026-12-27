package app.maya.agent

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.text.LineBreaker
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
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
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.maya.agent.core.ReplyLanguages
import app.maya.agent.service.MascotMood
import app.maya.agent.service.MayaService
import app.maya.agent.service.MessageListener
import app.maya.agent.service.RawLog
import app.maya.agent.service.SecretStore
import app.maya.agent.ui.MayaTokens
import java.lang.ref.WeakReference
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : Activity() {
    private lateinit var fontDisplay: Typeface
    private lateinit var fontLabel: Typeface
    private lateinit var fontBody: Typeface
    private lateinit var fontBodyMedium: Typeface

    private var colorBg = 0
    private var colorSurface = 0
    private var colorSurfaceHi = 0
    private var colorPrimaryContainer = 0
    private var colorPinkContainer = 0
    private var colorCream = 0
    private var colorAccent = 0
    private var colorPink = 0
    private var colorMuted = 0
    private var colorInk = 0
    private var colorFocus = 0
    private var colorDivider = 0

    private lateinit var rootStack: FrameLayout
    private lateinit var homeView: LinearLayout
    private lateinit var settingsScroll: ScrollView

    private lateinit var mascotWrap: FrameLayout
    private lateinit var mascotImg: ImageView
    private lateinit var statePill: LinearLayout
    private lateinit var dotMatrix: DotMatrixLoaderView
    private lateinit var stateTitle: TextView
    private lateinit var stateSubtitle: TextView
    private lateinit var setupTimelineCard: LinearLayout
    private lateinit var setupSegRow: LinearLayout
    private lateinit var setupStepsHost: LinearLayout
    private lateinit var setupMetaText: TextView
    private lateinit var readySummaryRow: LinearLayout
    private lateinit var wakePillText: TextView
    private lateinit var langPillText: TextView
    private lateinit var safetyPillText: TextView
    private lateinit var taskResultText: TextView
    private lateinit var taskInput: EditText
    private lateinit var actionPill: Button

    private lateinit var keyInput: EditText
    private lateinit var trustedInput: EditText
    private lateinit var extraSensitiveInput: EditText
    private lateinit var settingsKeyChip: TextView
    private lateinit var settingsA11yChip: TextView
    private lateinit var settingsMicChip: TextView
    private lateinit var settingsContactsChip: TextView
    private lateinit var settingsMessagesChip: TextView
    private lateinit var settingsLangButton: Button
    private var settingsSummaryText: TextView? = null
    private var settingsA11yBtn: Button? = null
    private var settingsMicBtn: Button? = null
    private var settingsContactsBtn: Button? = null
    private var settingsContactsSub: TextView? = null
    private var settingsMessagesBtn: Button? = null
    private var settingsNotifChip: TextView? = null
    private var settingsNotifBtn: Button? = null
    private var settingsExactChip: TextView? = null
    private var settingsExactBtn: Button? = null
    private var settingsBatteryChip: TextView? = null
    private var settingsBatteryBtn: Button? = null
    private var chimeToggleBtn: Button? = null
    private var wakeToggleBtn: Button? = null
    private var borderToggleBtn: Button? = null
    private var localMemoryStore: app.maya.agent.memory.MayaMemoryStore? = null

    private fun memoryStoreForUi(): app.maya.agent.memory.MayaMemoryStore {
        MayaService.instance?.memoryStore?.let { return it }
        return localMemoryStore ?: app.maya.agent.memory.MayaMemoryStore.openAndroid(this).also { localMemoryStore = it }
    }

    private var showingSettings = false
    private var isTaskRunning = false
    private var pendingWakeEnable = false
    private var forceSetupOpen = false
    private var activeMood: MascotMood = MascotMood.IDLE
    private var idleCycleIdx = 0

    private val mainHandler = Handler(Looper.getMainLooper())
    private val springBack = OvershootInterpolator(1.22f)
    private var breatheAnimator: ObjectAnimator? = null
    private var idleExpressionRunnable: Runnable? = null
    private var moodResetRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RawLog.init(this)
        RawLog.log("ui", "main_create action=${intent?.action} flags=${intent?.flags} pkg=$callingPackage ref=$referrer")
        loadTheme()
        applySystemBars(colorBg)

        rootStack = FrameLayout(this).apply {
            setBackgroundColor(colorBg)
        }
        homeView = buildHomeScreen()
        settingsScroll = buildSettingsScreen().apply {
            visibility = View.GONE
        }
        rootStack.addView(homeView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        rootStack.addView(settingsScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        rootStack.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime(),
            )
            homeView.setPadding(
                dp(MayaTokens.SPACE_4) + bars.left,
                dp(MayaTokens.SPACE_3) + bars.top,
                dp(MayaTokens.SPACE_4) + bars.right,
                dp(MayaTokens.SPACE_4) + bars.bottom,
            )
            settingsScroll.setPadding(
                bars.left,
                bars.top,
                bars.right,
                bars.bottom,
            )
            insets
        }

        setContentView(rootStack)
        refreshStatus()
        startMascotLife()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        startMascotLife()
    }

    override fun onPause() {
        stopMascotLife()
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (showingSettings) {
            setSettingsVisible(false)
            return
        }
        super.onBackPressed()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) {
            val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (pendingWakeEnable && granted) {
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_WAKE_WORD, true).apply()
                MayaService.instance?.setWakeWordEnabled(true)
            }
            if (granted) {
                showTemporaryMood(MascotMood.DONE, 1800L)
            }
            pendingWakeEnable = false
            refreshStatus()
        } else if (requestCode == REQ_CONTACTS || requestCode == REQ_NOTIFICATIONS) {
            refreshStatus()
        }
    }

    private fun loadTheme() {
        fontDisplay = resources.getFont(R.font.comico_regular)
        fontLabel = resources.getFont(R.font.space_grotesk_medium)
        fontBody = resources.getFont(R.font.dm_sans_regular)
        fontBodyMedium = resources.getFont(R.font.dm_sans_medium)

        colorBg = getColor(R.color.maya_bg)
        colorSurface = getColor(R.color.maya_surface)
        colorSurfaceHi = getColor(R.color.maya_surface_hi)
        colorPrimaryContainer = getColor(R.color.maya_primary_container)
        colorPinkContainer = getColor(R.color.maya_pink_container)
        colorCream = getColor(R.color.maya_cream)
        colorAccent = getColor(R.color.maya_cream_btn)
        colorPink = getColor(R.color.maya_pink)
        colorMuted = getColor(R.color.maya_muted)
        colorInk = getColor(R.color.maya_ink)
        colorFocus = getColor(R.color.maya_focus_border)
        colorDivider = getColor(R.color.maya_divider)
    }

    private fun buildHomeScreen(): LinearLayout {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_3), dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_4))
        }

        val maxW = if (resources.configuration.screenWidthDp >= MayaTokens.BREAKPOINT_MEDIUM_DP) {
            dp(MayaTokens.MAX_WIDTH_MEDIUM_DP)
        } else {
            ViewGroup.LayoutParams.MATCH_PARENT
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val brand = TextView(this).apply {
            text = "Maya"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = fontDisplay
            setTextColor(colorCream)
            isAccessibilityHeading = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val gearBtn = ImageButton(this).apply {
            contentDescription = "Open settings"
            setImageDrawable(GearIconDrawable(colorCream))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = circleRipple(colorSurface, colorCream)
            layoutParams = LinearLayout.LayoutParams(dp(MayaTokens.MIN_TOUCH), dp(MayaTokens.MIN_TOUCH))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                setSettingsVisible(true)
            }
        }
        topBar.addView(brand)
        topBar.addView(gearBtn)
        container.addView(topBar)

        val middleScroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            layoutParams = LinearLayout.LayoutParams(maxW, 0, 1f)
        }
        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(MayaTokens.SPACE_4), 0, dp(MayaTokens.SPACE_4))
        }

        val borderless = prefs.getBoolean(KEY_MASCOT_BORDERLESS, false)
        mascotWrap = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(colorSurface)
                setStroke(dp(1), colorDivider)
            }
            layoutParams = LinearLayout.LayoutParams(dp(164), dp(164)).apply {
                topMargin = dp(MayaTokens.SPACE_2)
                bottomMargin = dp(MayaTokens.SPACE_4)
            }
            isClickable = true
            isFocusable = true
            contentDescription = "Maya mascot. Tap for a reaction."
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                val reactions = listOf(MascotMood.EXCITED, MascotMood.WINK, MascotMood.CURIOUS, MascotMood.PUFF, MascotMood.BLINK)
                val reaction = reactions[idleCycleIdx % reactions.size]
                idleCycleIdx += 1
                popMascot()
                showTemporaryMood(reaction, 1500L)
            }
        }
        mascotImg = ImageView(this).apply {
            setImageResource(MascotMood.IDLE.res(borderless))
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(dp(132), dp(132), Gravity.CENTER)
        }
        mascotWrap.addView(mascotImg)
        middle.addView(mascotWrap)

        dotMatrix = DotMatrixLoaderView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                marginEnd = dp(MayaTokens.SPACE_2)
            }
        }
        stateTitle = TextView(this).apply {
            text = "Ready"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_HEADLINE)
            typeface = fontLabel
            setTextColor(colorCream)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.15f)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        statePill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(colorSurface)
                cornerRadius = dp(MayaTokens.RADIUS_PILL).toFloat()
                setStroke(dp(1), colorDivider)
            }
            setPadding(dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_2), dp(MayaTokens.SPACE_5), dp(MayaTokens.SPACE_2))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(MayaTokens.SPACE_2)
            }
            addView(dotMatrix)
            addView(stateTitle)
        }
        stateSubtitle = TextView(this).apply {
            text = "Say Hey Maya or type a task below."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            typeface = fontBody
            setTextColor(colorMuted)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.3f)
            setPadding(dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_1), dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_5))
        }
        middle.addView(statePill)
        middle.addView(stateSubtitle)

        setupTimelineCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(colorSurface)
                cornerRadius = dp(MayaTokens.RADIUS_LG).toFloat()
                setStroke(dp(1), colorDivider)
            }
            setPadding(dp(MayaTokens.SPACE_5), dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_5), dp(MayaTokens.SPACE_4))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        setupMetaText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_CAPTION)
            typeface = fontLabel
            setTextColor(colorAccent)
            setPadding(0, 0, 0, dp(MayaTokens.SPACE_2))
        }
        setupSegRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)).apply {
                bottomMargin = dp(MayaTokens.SPACE_4)
            }
        }
        setupStepsHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        setupTimelineCard.addView(setupMetaText)
        setupTimelineCard.addView(setupSegRow)
        setupTimelineCard.addView(setupStepsHost)
        middle.addView(setupTimelineCard)

        readySummaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(MayaTokens.SPACE_1)
            }
        }
        wakePillText = compactStatusPill("Wake off")
        langPillText = compactStatusPill("Auto")
        safetyPillText = compactStatusPill("Pay blocked")
        readySummaryRow.addView(wakePillText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(MayaTokens.SPACE_2) })
        readySummaryRow.addView(langPillText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(MayaTokens.SPACE_2) })
        readySummaryRow.addView(safetyPillText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        middle.addView(readySummaryRow)

        taskResultText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            typeface = fontBodyMedium
            setTextColor(colorCream)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            breakStrategy = LineBreaker.BREAK_STRATEGY_BALANCED
            setPadding(dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_3), dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_3))
            background = GradientDrawable().apply {
                setColor(colorSurface)
                cornerRadius = dp(MayaTokens.RADIUS_MD).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(MayaTokens.SPACE_4)
            }
            visibility = View.GONE
        }
        middle.addView(taskResultText)

        middleScroll.addView(middle)
        container.addView(middleScroll)

        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(colorSurface)
                cornerRadius = dp(MayaTokens.RADIUS_PILL).toFloat()
                setStroke(dp(1), colorDivider)
            }
            setPadding(dp(MayaTokens.SPACE_2), dp(MayaTokens.SPACE_1), dp(MayaTokens.SPACE_1), dp(MayaTokens.SPACE_1))
            layoutParams = LinearLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(MayaTokens.SPACE_2)
            }
        }
        taskInput = EditText(this).apply {
            hint = "Ask Maya..."
            setTextColor(colorCream)
            setHintTextColor(colorMuted)
            typeface = fontBody
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            isSingleLine = true
            background = null
            minHeight = dp(MayaTokens.MIN_TOUCH)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            contentDescription = "Task to run"
            setPadding(dp(MayaTokens.SPACE_3), dp(MayaTokens.SPACE_2), dp(MayaTokens.SPACE_2), dp(MayaTokens.SPACE_2))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        actionPill = styledPillButton(
            label = "Run",
            bgColor = colorAccent,
            textColor = colorInk,
            rippleColor = colorBg,
            topMargin = 0,
            fullWidth = false,
            minWidthDp = 88,
        ) {
            onActionPillClick()
        }
        dock.addView(taskInput)
        dock.addView(actionPill)
        container.addView(dock)

        return container
    }

    private fun buildSettingsScreen(): ScrollView {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val scroll = ScrollView(this).apply {
            setBackgroundColor(colorBg)
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val frame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_3), dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_8))
        }
        val maxW = if (resources.configuration.screenWidthDp >= MayaTokens.BREAKPOINT_MEDIUM_DP) {
            dp(MayaTokens.MAX_WIDTH_MEDIUM_DP)
        } else {
            ViewGroup.LayoutParams.MATCH_PARENT
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(MayaTokens.SPACE_4)
            }
        }
        val backBtn = styledPillButton("Back", colorSurfaceHi, colorCream, colorCream, 0, fullWidth = false, minWidthDp = 76) {
            setSettingsVisible(false)
        }
        val title = TextView(this).apply {
            text = "Settings"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = fontDisplay
            setTextColor(colorCream)
            isAccessibilityHeading = true
            setPadding(dp(MayaTokens.SPACE_3), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(backBtn)
        header.addView(title)
        col.addView(header)

        val setupCard = tonalCard(colorSurface, MayaTokens.SPACE_4)
        settingsSummaryText = bodyText("Required: 0/3 active  ·  Optional: 0/0 active", colorAccent, true).apply {
            setPadding(dp(MayaTokens.SPACE_1), 0, dp(MayaTokens.SPACE_1), dp(MayaTokens.SPACE_3))
        }
        col.addView(settingsSummaryText)

        setupCard.addView(sectionHeading("Required setup", colorCream))
        settingsKeyChip = stateChip(colorMuted, colorSurfaceHi)
        val keyLabelId = View.generateViewId()
        setupCard.addView(labeledStateRow("Sarvam API key", settingsKeyChip, colorCream, MayaTokens.SPACE_2, keyLabelId))
        keyInput = styledInput("Paste key from indus.sarvam.ai", SecretStore.readApiKey(this), password = true, labelId = keyLabelId)
        setupCard.addView(keyInput)
        setupCard.addView(styledPillButton("Save key", colorAccent, colorInk, colorBg, MayaTokens.SPACE_3) {
            val saved = SecretStore.saveApiKey(this@MainActivity, keyInput.text.toString())
            refreshStatus()
            Toast.makeText(this@MainActivity, if (saved) "Key saved" else "Could not save key", Toast.LENGTH_SHORT).show()
        })
        settingsA11yChip = stateChip(colorMuted, colorSurfaceHi)
        setupCard.addView(labeledStateRow("Accessibility service", settingsA11yChip, colorCream, MayaTokens.SPACE_4))
        settingsA11yBtn = styledPillButton("Open Accessibility settings", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        setupCard.addView(settingsA11yBtn)
        settingsMicChip = stateChip(colorMuted, colorSurfaceHi)
        setupCard.addView(labeledStateRow("Microphone access", settingsMicChip, colorCream, MayaTokens.SPACE_4))
        settingsMicBtn = styledPillButton("Allow microphone", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(SetupPermissions.MICROPHONE.toTypedArray(), REQ_MIC)
            } else {
                Toast.makeText(this@MainActivity, "Microphone already allowed", Toast.LENGTH_SHORT).show()
            }
        }
        setupCard.addView(settingsMicBtn)
        col.addView(setupCard)

        val voiceCard = tonalCard(colorSurface, MayaTokens.SPACE_4)
        voiceCard.addView(sectionHeading("Voice and look", colorCream))
        val wakeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(MayaTokens.SPACE_2), 0, dp(MayaTokens.SPACE_2))
        }
        val wakeCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(MayaTokens.SPACE_3)
            }
        }
        wakeCol.addView(bodyText("Hey Maya wake word", colorCream, true))
        wakeCol.addView(captionText("Runs on device using the phone mic.", colorMuted))
        val wakeNow = prefs.getBoolean(KEY_WAKE_WORD, false)
        wakeToggleBtn = styledPillButton("Off", colorSurfaceHi, colorMuted, colorAccent, 0, fullWidth = false, minWidthDp = 80) {
            val next = !prefs.getBoolean(KEY_WAKE_WORD, false)
            if (next && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                pendingWakeEnable = true
                requestPermissions(SetupPermissions.MICROPHONE.toTypedArray(), REQ_MIC)
                return@styledPillButton
            }
            pendingWakeEnable = false
            prefs.edit().putBoolean(KEY_WAKE_WORD, next).apply()
            MayaService.instance?.setWakeWordEnabled(next)
            refreshStatus()
        }
        applyToggleAppearance(wakeToggleBtn!!, "Hey Maya wake word", wakeNow)
        wakeRow.addView(wakeCol)
        wakeRow.addView(wakeToggleBtn)
        voiceCard.addView(wakeRow)

        val chimeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(MayaTokens.SPACE_2), 0, dp(MayaTokens.SPACE_2))
        }
        val chimeCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(MayaTokens.SPACE_3)
            }
        }
        chimeCol.addView(bodyText("Fast wake chime", colorCream, true))
        chimeCol.addView(captionText("On: 120ms chime. Off: spoken cue.", colorMuted))
        val useVoiceCueNow = prefs.getBoolean(KEY_VOICE_WAKE_CUE, false)
        chimeToggleBtn = styledPillButton("On", colorPrimaryContainer, colorAccent, colorAccent, 0, fullWidth = false, minWidthDp = 80) {
            val nextVoiceCue = !prefs.getBoolean(KEY_VOICE_WAKE_CUE, false)
            prefs.edit().putBoolean(KEY_VOICE_WAKE_CUE, nextVoiceCue).apply()
            refreshStatus()
        }
        applyToggleAppearance(chimeToggleBtn!!, "Fast wake chime", !useVoiceCueNow)
        chimeRow.addView(chimeCol)
        chimeRow.addView(chimeToggleBtn)
        voiceCard.addView(chimeRow)

        val borderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(MayaTokens.SPACE_2), 0, dp(MayaTokens.SPACE_3))
        }
        borderRow.addView(bodyText("Mascot white border", colorCream, true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(MayaTokens.SPACE_3)
            }
        })
        val borderlessNow = prefs.getBoolean(KEY_MASCOT_BORDERLESS, false)
        borderToggleBtn = styledPillButton("Off", colorSurfaceHi, colorMuted, colorAccent, 0, fullWidth = false, minWidthDp = 80) {
            val nextBorderless = !prefs.getBoolean(KEY_MASCOT_BORDERLESS, false)
            prefs.edit().putBoolean(KEY_MASCOT_BORDERLESS, nextBorderless).apply()
            applyMascotDrawable()
            MayaService.instance?.setMascotBorderless(nextBorderless)
            refreshStatus()
        }
        applyToggleAppearance(borderToggleBtn!!, "Mascot white border", !borderlessNow)
        borderRow.addView(borderToggleBtn)
        voiceCard.addView(borderRow)

        settingsLangButton = styledPillButton(
            "Reply language: " + languageLabel(prefs.getString(KEY_REPLY_LANGUAGE, ReplyLanguages.AUTO).orEmpty()),
            colorSurfaceHi,
            colorCream,
            colorCream,
            MayaTokens.SPACE_1,
        ) {
            val options = listOf(ReplyLanguages.AUTO) + ReplyLanguages.ALL.map { it.code }
            val current = prefs.getString(KEY_REPLY_LANGUAGE, ReplyLanguages.AUTO).orEmpty()
            val checked = options.indexOfFirst { it.equals(current, ignoreCase = true) }.coerceAtLeast(0)
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Reply language")
                .setSingleChoiceItems(options.map { languageLabel(it) }.toTypedArray(), checked) { dialog, which ->
                    prefs.edit().putString(KEY_REPLY_LANGUAGE, options[which]).apply()
                    refreshStatus()
                    dialog.dismiss()
                }
                .setNegativeButton("Close", null)
                .show()
        }
        voiceCard.addView(settingsLangButton)
        col.addView(voiceCard)

        val safetyCard = tonalCard(colorSurface, MayaTokens.SPACE_4)
        safetyCard.addView(sectionHeading("Safety and contacts", colorCream))
        safetyCard.addView(captionText("Maya asks before sending WhatsApp messages. Silence never sends.", colorMuted))
        trustedInput = styledInput("Trusted contact names (comma separated)", prefs.getString(KEY_TRUSTED_CONTACTS, "").orEmpty(), password = false, contentDesc = "Trusted WhatsApp contacts").apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(MayaTokens.SPACE_2)
            }
        }
        safetyCard.addView(trustedInput)
        safetyCard.addView(styledPillButton("Save contacts", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_2) {
            prefs.edit().putString(KEY_TRUSTED_CONTACTS, trustedInput.text.toString().trim()).apply()
            Toast.makeText(this@MainActivity, "Trusted contacts saved", Toast.LENGTH_SHORT).show()
        })
        safetyCard.addView(captionText("Extra apps Maya must never read or tap (package names).", colorMuted).apply {
            setPadding(0, dp(MayaTokens.SPACE_4), 0, 0)
        })
        extraSensitiveInput = styledInput("com.example.app, com.example.bank", prefs.getString(KEY_EXTRA_SENSITIVE_APPS, "").orEmpty(), password = false, contentDesc = "Extra sensitive app package names").apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(MayaTokens.SPACE_2)
            }
        }
        safetyCard.addView(extraSensitiveInput)
        safetyCard.addView(styledPillButton("Save extra sensitive apps", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_2) {
            prefs.edit().putString(KEY_EXTRA_SENSITIVE_APPS, extraSensitiveInput.text.toString().trim()).apply()
            Toast.makeText(this@MainActivity, "Extra sensitive apps saved", Toast.LENGTH_SHORT).show()
        })
        col.addView(safetyCard)

        val permCard = tonalCard(colorSurface, MayaTokens.SPACE_4)
        permCard.addView(sectionHeading("Optional permissions", colorCream))
        settingsContactsChip = stateChip(colorMuted, colorSurfaceHi)
        permCard.addView(labeledStateRow("Contacts & calls", settingsContactsChip, colorCream, MayaTokens.SPACE_2))
        settingsContactsSub = captionText("Matches names, places calls, and answers by voice.", colorMuted)
        permCard.addView(settingsContactsSub)
        settingsContactsBtn = styledPillButton("Allow contacts & calls", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
            val missing = SetupPermissions.missing(SetupPermissions.CONTACTS_AND_CALLS) {
                checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
            }
            if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), REQ_CONTACTS)
            else Toast.makeText(this@MainActivity, "All 3 active", Toast.LENGTH_SHORT).show()
        }
        permCard.addView(settingsContactsBtn)

        settingsMessagesChip = stateChip(colorMuted, colorSurfaceHi)
        permCard.addView(labeledStateRow("Read & reply to messages", settingsMessagesChip, colorCream, MayaTokens.SPACE_4))
        settingsMessagesBtn = styledPillButton("Allow message access", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
            if (MessageListener.isGranted(this@MainActivity)) {
                Toast.makeText(this@MainActivity, "Already active", Toast.LENGTH_SHORT).show()
            } else {
                MessageListener.openAccessSettings(this@MainActivity)
            }
        }
        permCard.addView(settingsMessagesBtn)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            settingsNotifChip = stateChip(colorMuted, colorSurfaceHi)
            permCard.addView(labeledStateRow("Reminder notifications", settingsNotifChip!!, colorCream, MayaTokens.SPACE_4))
            settingsNotifBtn = styledPillButton("Allow reminder notifications", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
                val missing = SetupPermissions.missing(SetupPermissions.NOTIFICATIONS) {
                    checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
                }
                if (missing.isEmpty()) Toast.makeText(this@MainActivity, "Already active", Toast.LENGTH_SHORT).show()
                else requestPermissions(missing.toTypedArray(), REQ_NOTIFICATIONS)
            }
            permCard.addView(settingsNotifBtn)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            settingsExactChip = stateChip(colorMuted, colorSurfaceHi)
            permCard.addView(labeledStateRow("Exact reminder times", settingsExactChip!!, colorCream, MayaTokens.SPACE_4))
            settingsExactBtn = styledPillButton("Allow exact reminder times", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
                val alarms = getSystemService(android.app.AlarmManager::class.java)
                if (alarms?.canScheduleExactAlarms() == true) {
                    Toast.makeText(this@MainActivity, "Already active", Toast.LENGTH_SHORT).show()
                } else {
                    runCatching {
                        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                    }
                }
            }
            permCard.addView(settingsExactBtn)
        }
        settingsBatteryChip = stateChip(colorMuted, colorSurfaceHi)
        permCard.addView(labeledStateRow("Screen-off listening (Battery)", settingsBatteryChip!!, colorCream, MayaTokens.SPACE_4))
        settingsBatteryBtn = styledPillButton("Allow battery exemption", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
            val pm = getSystemService(android.os.PowerManager::class.java)
            if (pm?.isIgnoringBatteryOptimizations(packageName) == true) {
                Toast.makeText(this@MainActivity, "Already active", Toast.LENGTH_SHORT).show()
            } else {
                runCatching {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                }.onFailure {
                    runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                }
            }
        }
        permCard.addView(settingsBatteryBtn)
        col.addView(permCard)

        val memoryCard = tonalCard(colorSurface, MayaTokens.SPACE_4)
        memoryCard.addView(sectionHeading("Memory and trip context", colorCream))
        val homeLabelVal = runCatching { memoryStoreForUi().getFact("home_label")?.value.orEmpty() }.getOrDefault("")
        val homeInput = styledInput("Home location label (e.g. Anna Nagar)", homeLabelVal, password = false, contentDesc = "Home location label")
        memoryCard.addView(homeInput)
        val companionsVal = runCatching { memoryStoreForUi().getTripCompanions().joinToString(", ") }.getOrDefault("")
        val companionsInput = styledInput("Trip companions (e.g. Naga, Vikram, Akash)", companionsVal, password = false, contentDesc = "Trip companions").apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(MayaTokens.SPACE_2)
            }
        }
        memoryCard.addView(companionsInput)
        memoryCard.addView(styledPillButton("Save memory", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_2) {
            val store = memoryStoreForUi()
            val home = homeInput.text.toString().trim()
            if (home.isNotEmpty()) store.putFact("home_label", home, "profile")
            val friends = companionsInput.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (friends.isNotEmpty()) {
                store.clearContext(app.maya.agent.memory.MemoryLimits.DEFAULT_TRIP_CONTEXT_ID)
                store.setTripCompanions(friends)
            }
            Toast.makeText(this@MainActivity, "Memory saved", Toast.LENGTH_SHORT).show()
        })
        memoryCard.addView(styledPillButton("Clear memory", colorSurfaceHi, colorPink, colorPink, MayaTokens.SPACE_1) {
            memoryStoreForUi().clearAll()
            homeInput.setText("")
            companionsInput.setText("")
            Toast.makeText(this@MainActivity, "Memory cleared", Toast.LENGTH_SHORT).show()
        })
        col.addView(memoryCard)

        val logsCard = tonalCard(colorSurface, MayaTokens.SPACE_4)
        logsCard.addView(sectionHeading("Troubleshooting", colorCream))
        logsCard.addView(styledPillButton("Clear diagnostic logs", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
            RawLog.clear(this@MainActivity)
            Toast.makeText(this@MainActivity, "Logs cleared", Toast.LENGTH_SHORT).show()
        })
        col.addView(logsCard)

        col.addView(captionText("Sarvam AI only. Volume Down stops Maya immediately.", colorMuted).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(MayaTokens.SPACE_2), 0, 0)
        })

        frame.addView(col)
        scroll.addView(frame)
        return scroll
    }

    private fun setSettingsVisible(show: Boolean) {
        showingSettings = show
        homeView.visibility = if (show) View.GONE else View.VISIBLE
        settingsScroll.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) refreshStatus()
    }

    private fun onActionPillClick() {
        if (isTaskRunning) {
            MayaService.instance?.stopTask()
            isTaskRunning = false
            updateActionPill()
            dotMatrix.setMode(DotMatrixLoaderView.Mode.IDLE)
            stateTitle.text = "Stopped"
            stateSubtitle.text = "Volume Down also stops Maya anytime."
            showTemporaryMood(MascotMood.DEADPAN, 1500L)
            return
        }
        val service = MayaService.instance
        if (service == null) {
            stateTitle.text = "Accessibility off"
            stateSubtitle.text = "Finish step 2 above to run tasks."
            showTemporaryMood(MascotMood.CONFUSED, 1800L)
            refreshStatus()
            return
        }
        val goal = taskInput.text.toString().trim()
        if (goal.isEmpty()) {
            stateSubtitle.text = "Type a task first, or say Hey Maya."
            showTemporaryMood(MascotMood.PUFF, 1400L)
            return
        }
        isTaskRunning = true
        updateActionPill()
        stateTitle.text = "Working..."
        stateSubtitle.text = goal
        taskResultText.visibility = View.GONE
        setMood(MascotMood.THINKING)
        dotMatrix.setMode(DotMatrixLoaderView.Mode.THINKING)
        popMascot()

        val activityRef = WeakReference(this)
        val started = service.runTask(goal, onFinished = { result ->
            activityRef.get()?.runOnUiThread {
                val act = activityRef.get() ?: return@runOnUiThread
                act.isTaskRunning = false
                act.updateActionPill()
                act.taskResultText.text = "${result.status} (${result.steps} steps): ${result.summary}"
                act.taskResultText.visibility = View.VISIBLE
                act.stateTitle.text = if (result.status.equals("done", ignoreCase = true)) "Done" else result.status
                act.dotMatrix.setMode(if (result.status.equals("done", ignoreCase = true)) DotMatrixLoaderView.Mode.DONE else DotMatrixLoaderView.Mode.IDLE)
                act.stateSubtitle.text = "Tap the mascot or ask another task."
                act.showTemporaryMood(
                    if (result.status.equals("done", ignoreCase = true)) MascotMood.DONE else MascotMood.ERROR,
                    2200L,
                )
            }
        })
        if (!started) {
            isTaskRunning = false
            updateActionPill()
            stateTitle.text = "Busy"
            stateSubtitle.text = "Maya is already running a task."
            showTemporaryMood(MascotMood.LISTENING, 1600L)
        }
    }

    private fun updateActionPill() {
        if (isTaskRunning) {
            actionPill.text = "Stop"
            actionPill.setTextColor(colorPink)
            setPillColor(actionPill, colorPinkContainer)
        } else {
            actionPill.text = "Run"
            actionPill.setTextColor(colorInk)
            setPillColor(actionPill, colorAccent)
        }
    }

    private fun refreshStatus() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hasKey = SecretStore.hasApiKey(this)
        val hasA11y = MayaService.instance != null
        val hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val contactsStatus = SetupPermissions.contactsStatus {
            checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
        val hasMessages = MessageListener.isGranted(this)
        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val hasExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(android.app.AlarmManager::class.java)?.canScheduleExactAlarms() == true
        } else {
            true
        }
        val hasBattery = getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true
        val wakeOn = prefs.getBoolean(KEY_WAKE_WORD, false)
        val useVoiceCue = prefs.getBoolean(KEY_VOICE_WAKE_CUE, false)
        val borderless = prefs.getBoolean(KEY_MASCOT_BORDERLESS, false)
        val langPref = prefs.getString(KEY_REPLY_LANGUAGE, ReplyLanguages.AUTO).orEmpty()

        val doneCount = listOf(hasKey, hasA11y, hasMic).count { it }
        val allReady = doneCount == 3
        val optStates = buildList {
            add(contactsStatus.allGranted)
            add(hasMessages)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(hasNotif)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(hasExact)
            add(hasBattery)
        }
        settingsSummaryText?.text = SetupPermissions.statusSummary(doneCount, 3, optStates.count { it }, optStates.size)

        fun stylePermButton(btn: Button?, active: Boolean, activeLabel: String, missingLabel: String) {
            btn ?: return
            btn.text = if (active) activeLabel else missingLabel
            btn.setTextColor(if (active) colorMuted else colorInk)
            setPillColor(btn, if (active) colorSurfaceHi else colorAccent)
        }

        updateChip(settingsKeyChip, if (hasKey) "Active" else "Needed", hasKey, colorAccent, colorPink, colorPrimaryContainer, colorPinkContainer)
        updateChip(settingsA11yChip, if (hasA11y) "Active" else "Off", hasA11y, colorAccent, colorPink, colorPrimaryContainer, colorPinkContainer)
        updateChip(settingsMicChip, if (hasMic) "Active" else "Needed", hasMic, colorAccent, colorPink, colorPrimaryContainer, colorPinkContainer)
        stylePermButton(settingsA11yBtn, hasA11y, "Manage Accessibility", "Enable Accessibility")
        stylePermButton(settingsMicBtn, hasMic, "Microphone active", "Allow microphone")

        updateChip(
            settingsContactsChip,
            contactsStatus.label,
            contactsStatus.allGranted,
            colorAccent,
            if (contactsStatus.grantedCount > 0) colorCream else colorMuted,
            colorPrimaryContainer,
            colorSurfaceHi,
        )
        settingsContactsSub?.text = if (contactsStatus.missingLabels.isEmpty()) {
            "Contacts, phone calls, and voice answer are active."
        } else {
            "Missing: ${contactsStatus.missingLabels.joinToString(", ")}"
        }
        stylePermButton(
            settingsContactsBtn,
            contactsStatus.allGranted,
            "All 3 active",
            if (contactsStatus.grantedCount > 0) "Fix missing" else "Allow contacts & calls",
        )

        updateChip(settingsMessagesChip, if (hasMessages) "Active" else "Off", hasMessages, colorAccent, colorMuted, colorPrimaryContainer, colorSurfaceHi)
        stylePermButton(settingsMessagesBtn, hasMessages, "Message access active", "Allow message access")

        settingsNotifChip?.let { updateChip(it, if (hasNotif) "Active" else "Off", hasNotif, colorAccent, colorMuted, colorPrimaryContainer, colorSurfaceHi) }
        stylePermButton(settingsNotifBtn, hasNotif, "Notifications active", "Allow reminder notifications")

        settingsExactChip?.let { updateChip(it, if (hasExact) "Active" else "Off", hasExact, colorAccent, colorMuted, colorPrimaryContainer, colorSurfaceHi) }
        stylePermButton(settingsExactBtn, hasExact, "Exact alarms active", "Allow exact reminder times")

        settingsBatteryChip?.let { updateChip(it, if (hasBattery) "Active" else "Off", hasBattery, colorAccent, colorPink, colorPrimaryContainer, colorPinkContainer) }
        stylePermButton(settingsBatteryBtn, hasBattery, "Battery exemption active", "Allow battery exemption")

        wakeToggleBtn?.let { applyToggleAppearance(it, "Hey Maya wake word", wakeOn) }
        chimeToggleBtn?.let { applyToggleAppearance(it, "Fast wake chime", !useVoiceCue) }
        borderToggleBtn?.let { applyToggleAppearance(it, "Mascot white border", !borderless) }
        settingsLangButton.text = "Reply language: " + languageLabel(langPref)

        wakePillText.text = if (wakeOn) "Wake on" else "Wake off"
        langPillText.text = ReplyLanguages.pinned(langPref)?.englishName ?: "Auto lang"

        if (!isTaskRunning) {
            if (allReady) {
                stateTitle.text = "Ready"
                stateSubtitle.text = "Say Hey Maya or type a task below."
            } else {
                stateTitle.text = "Setup ($doneCount/3)"
                stateSubtitle.text = when {
                    !hasKey -> "Add your Sarvam key to wake Maya."
                    !hasA11y -> "Turn on Accessibility so Maya can act."
                    else -> "Allow microphone access for voice."
                }
            }
        }

        val showTimeline = !allReady || forceSetupOpen
        setupTimelineCard.visibility = if (showTimeline) View.VISIBLE else View.GONE
        readySummaryRow.visibility = if (allReady) View.VISIBLE else View.GONE
        if (showTimeline) {
            renderSetupTimeline(hasKey, hasA11y, hasMic)
        }
        applyMascotDrawable()
    }

    private fun renderSetupTimeline(hasKey: Boolean, hasA11y: Boolean, hasMic: Boolean) {
        val doneCount = listOf(hasKey, hasA11y, hasMic).count { it }
        setupMetaText.text = "Step ${minOf(doneCount + 1, 3)} of 3 - $doneCount complete"

        setupSegRow.removeAllViews()
        listOf(hasKey, hasA11y, hasMic).forEachIndexed { idx, done ->
            val seg = View(this).apply {
                background = GradientDrawable().apply {
                    setColor(if (done) colorAccent else colorSurfaceHi)
                    cornerRadius = dp(4).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(0, dp(4), 1f).apply {
                    if (idx < 2) marginEnd = dp(MayaTokens.SPACE_1)
                }
            }
            setupSegRow.addView(seg)
        }

        setupStepsHost.removeAllViews()
        val firstMissing = when {
            !hasKey -> 0
            !hasA11y -> 1
            !hasMic -> 2
            else -> -1
        }

        addTimelineStep(
            index = 0,
            title = "Sarvam API key",
            done = hasKey,
            statusLabel = if (hasKey) "Saved" else "Needed",
            isExpanded = firstMissing == 0,
            isLast = false,
        ) { host ->
            val inlineKey = styledInput("Paste key from indus.sarvam.ai", SecretStore.readApiKey(this), password = true, contentDesc = "Sarvam API key")
            host.addView(inlineKey)
            host.addView(styledPillButton("Save key", colorAccent, colorInk, colorBg, MayaTokens.SPACE_2) {
                val saved = SecretStore.saveApiKey(this@MainActivity, inlineKey.text.toString())
                if (saved) {
                    keyInput.setText(inlineKey.text.toString())
                    showTemporaryMood(MascotMood.WINK, 1400L)
                }
                refreshStatus()
                Toast.makeText(this@MainActivity, if (saved) "Key saved" else "Could not save key", Toast.LENGTH_SHORT).show()
            })
        }

        addTimelineStep(
            index = 1,
            title = "Accessibility service",
            done = hasA11y,
            statusLabel = if (hasA11y) "On" else "Needs you",
            isExpanded = firstMissing == 1,
            isLast = false,
        ) { host ->
            host.addView(captionText("Lets Maya read screens and tap controls safely.", colorMuted))
            host.addView(styledPillButton("Open Accessibility settings", colorAccent, colorInk, colorBg, MayaTokens.SPACE_2) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
        }

        addTimelineStep(
            index = 2,
            title = "Microphone access",
            done = hasMic,
            statusLabel = if (hasMic) "Allowed" else "Needs you",
            isExpanded = firstMissing == 2,
            isLast = true,
        ) { host ->
            host.addView(captionText("Needed for voice commands and Hey Maya.", colorMuted))
            host.addView(styledPillButton("Allow microphone", colorAccent, colorInk, colorBg, MayaTokens.SPACE_2) {
                requestPermissions(SetupPermissions.MICROPHONE.toTypedArray(), REQ_MIC)
            })
        }
    }

    private fun addTimelineStep(
        index: Int,
        title: String,
        done: Boolean,
        statusLabel: String,
        isExpanded: Boolean,
        isLast: Boolean,
        buildBody: (LinearLayout) -> Unit,
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(dp(24), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                marginEnd = dp(MayaTokens.SPACE_3)
            }
        }
        val node = TextView(this).apply {
            gravity = Gravity.CENTER
            text = if (done) "✓" else "${index + 1}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = fontLabel
            setTextColor(if (done) colorInk else if (isExpanded) colorInk else colorMuted)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (done || isExpanded) colorAccent else colorSurfaceHi)
                if (!done && !isExpanded) setStroke(dp(1), colorDivider)
            }
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
        }
        rail.addView(node)
        if (!isLast) {
            val line = View(this).apply {
                setBackgroundColor(if (done) colorAccent else colorDivider)
                layoutParams = LinearLayout.LayoutParams(dp(2), 0, 1f).apply {
                    topMargin = dp(2)
                    bottomMargin = dp(2)
                }
            }
            rail.addView(line)
        }
        row.addView(rail)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                bottomMargin = if (isLast) 0 else dp(MayaTokens.SPACE_3)
            }
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(24)
        }
        head.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            typeface = if (isExpanded) fontBodyMedium else fontBody
            setTextColor(if (done) colorMuted else colorCream)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = statusLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_CAPTION)
            typeface = fontLabel
            setTextColor(if (done) colorAccent else if (isExpanded) colorPink else colorMuted)
        })
        content.addView(head)

        if (isExpanded) {
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(MayaTokens.SPACE_2), 0, dp(MayaTokens.SPACE_1))
            }
            buildBody(body)
            content.addView(body)
        }
        row.addView(content)
        setupStepsHost.addView(row)
    }

    private fun startMascotLife() {
        stopMascotLife()
        if (reducedMotion()) {
            dotMatrix.setAnimated(false)
            return
        }
        dotMatrix.setAnimated(true)
        dotMatrix.setMode(if (isTaskRunning) DotMatrixLoaderView.Mode.THINKING else DotMatrixLoaderView.Mode.IDLE)
        breatheAnimator = ObjectAnimator.ofFloat(mascotImg, View.TRANSLATION_Y, 0f, -dp(4).toFloat(), 0f).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = MayaTokens.EASE_OUT
            start()
        }
        val cycle = object : Runnable {
            override fun run() {
                if (!isTaskRunning && !showingSettings) {
                    val moods = listOf(
                        MascotMood.BLINK,
                        MascotMood.IDLE,
                        MascotMood.CURIOUS,
                        MascotMood.IDLE,
                        MascotMood.WINK,
                        MascotMood.IDLE,
                        MascotMood.SLEEPY,
                        MascotMood.EXCITED,
                    )
                    idleCycleIdx = (idleCycleIdx + 1) % moods.size
                    val next = moods[idleCycleIdx]
                    setMood(next)
                    if (next != MascotMood.IDLE) {
                        val holdMs = if (next == MascotMood.BLINK) 260L else 1700L
                        mainHandler.postDelayed({
                            if (!isTaskRunning && activeMood == next) setMood(MascotMood.IDLE)
                        }, holdMs)
                    }
                }
                mainHandler.postDelayed(this, 3600L)
            }
        }
        idleExpressionRunnable = cycle
        mainHandler.postDelayed(cycle, 3200L)
    }

    private fun stopMascotLife() {
        dotMatrix.setAnimated(false)
        breatheAnimator?.cancel()
        breatheAnimator = null
        idleExpressionRunnable?.let { mainHandler.removeCallbacks(it) }
        idleExpressionRunnable = null
        moodResetRunnable?.let { mainHandler.removeCallbacks(it) }
        moodResetRunnable = null
    }

    private fun setMood(mood: MascotMood) {
        activeMood = mood
        applyMascotDrawable()
    }

    private fun showTemporaryMood(mood: MascotMood, durationMs: Long) {
        moodResetRunnable?.let { mainHandler.removeCallbacks(it) }
        setMood(mood)
        val reset = Runnable {
            if (!isTaskRunning) setMood(MascotMood.IDLE)
        }
        moodResetRunnable = reset
        mainHandler.postDelayed(reset, durationMs)
    }

    private fun applyMascotDrawable() {
        val borderless = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_MASCOT_BORDERLESS, false)
        mascotImg.setImageResource(activeMood.res(borderless))
    }

    private fun popMascot() {
        if (reducedMotion()) return
        mascotImg.scaleX = 0.9f
        mascotImg.scaleY = 0.9f
        mascotImg.animate().scaleX(1f).scaleY(1f).setDuration(240L).setInterpolator(springBack).start()
    }

    private fun compactStatusPill(label: String): TextView {
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_CAPTION)
            typeface = fontLabel
            setTextColor(colorMuted)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(MayaTokens.SPACE_2), dp(MayaTokens.SPACE_2), dp(MayaTokens.SPACE_2), dp(MayaTokens.SPACE_2))
            background = GradientDrawable().apply {
                setColor(colorSurface)
                cornerRadius = dp(MayaTokens.RADIUS_PILL).toFloat()
                setStroke(dp(1), colorDivider)
            }
        }
    }

    private fun languageLabel(pref: String): String =
        ReplyLanguages.pinned(pref)?.let { "${it.englishName} (${it.nativeName})" } ?: "Auto"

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
            setPadding(dp(MayaTokens.SPACE_5), dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_5), dp(MayaTokens.SPACE_4))
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(MayaTokens.RADIUS_LG).toFloat()
                setStroke(dp(1), colorDivider)
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                this.bottomMargin = dp(bottomMargin)
            }
        }
    }

    private fun sectionHeading(label: String, textColor: Int): TextView {
        return TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_HEADLINE)
            typeface = fontDisplay
            setTextColor(textColor)
            isAccessibilityHeading = true
            setPadding(0, 0, 0, dp(MayaTokens.SPACE_2))
        }
    }

    private fun bodyText(label: String, textColor: Int, medium: Boolean): TextView {
        return TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
            typeface = if (medium) fontBodyMedium else fontBody
            setTextColor(textColor)
            setLineSpacing(0f, 1.25f)
        }
    }

    private fun captionText(label: String, textColor: Int): TextView {
        return TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_CAPTION)
            typeface = fontBody
            setTextColor(textColor)
            setLineSpacing(0f, 1.25f)
        }
    }

    private fun stateChip(color: Int, bgColor: Int): TextView {
        return TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_CAPTION)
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

    private fun applyToggleAppearance(button: Button, settingLabel: String, active: Boolean) {
        val state = if (active) "On" else "Off"
        button.text = state
        button.contentDescription = "$settingLabel, $state"
        button.stateDescription = state
        button.setTextColor(if (active) colorAccent else colorMuted)
        setPillColor(button, if (active) colorPrimaryContainer else colorSurfaceHi)
    }

    private fun setPillColor(button: Button, color: Int) {
        val ripple = button.background as? RippleDrawable
        val shape = ripple?.getDrawable(0) as? GradientDrawable
        shape?.setColor(color)
    }

    private fun labeledStateRow(
        label: String,
        badge: TextView,
        textColor: Int,
        topMargin: Int = 0,
        labelId: Int = View.NO_ID,
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                this.topMargin = dp(topMargin)
                bottomMargin = dp(MayaTokens.SPACE_2)
            }
            addView(TextView(this@MainActivity).apply {
                if (labelId != View.NO_ID) id = labelId
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_BODY)
                typeface = fontBodyMedium
                setTextColor(textColor)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(MayaTokens.SPACE_2)
                }
            })
            addView(badge)
        }
    }

    private fun styledInput(
        hintText: String,
        initial: String,
        password: Boolean,
        labelId: Int = View.NO_ID,
        contentDesc: String? = null,
    ): EditText {
        val bgShape = GradientDrawable().apply {
            setColor(colorSurfaceHi)
            cornerRadius = dp(MayaTokens.RADIUS_MD).toFloat()
            setStroke(dp(1), colorDivider)
        }
        return EditText(this).apply {
            hint = hintText
            setText(initial)
            setTextColor(colorCream)
            setHintTextColor(colorMuted)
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
                bgShape.setStroke(dp(if (hasFocus) 2 else 1), if (hasFocus) colorFocus else colorDivider)
            }
            if (password) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        }
    }

    private fun circleRipple(bgColor: Int, rippleColor: Int): Drawable {
        val shape = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(bgColor)
            setStroke(dp(1), colorDivider)
        }
        return RippleDrawable(ColorStateList.valueOf((rippleColor and 0x00FFFFFF) or 0x26000000), shape, shape)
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
        onClick: () -> Unit,
    ): Button {
        val restRadius = dp(MayaTokens.RADIUS_PILL).toFloat()
        val pressedRadius = dp(MayaTokens.RADIUS_SM).toFloat()
        val shape = GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = restRadius
        }
        val ripple = RippleDrawable(ColorStateList.valueOf((rippleColor and 0x00FFFFFF) or 0x26000000), shape, shape)
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_LABEL)
            stateListAnimator = null
            typeface = fontLabel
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
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
        }
    }

    private fun reducedMotion(): Boolean =
        Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    private fun dp(value: Int): Int = MayaTokens.dp(this, value)

    private class DotMatrixLoaderView(context: Context) : View(context) {
        enum class Mode { IDLE, THINKING, DONE }

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dotHandler = Handler(Looper.getMainLooper())
        private var mode: Mode = Mode.IDLE
        private var frame = 0
        private var animating = false
        private val dimColor = 0x26C8BFF2
        private val calmColor = 0xFFC8BFF2.toInt()
        private val activeColor = 0xFFFFD166.toInt()
        private val doneColor = 0xFF4ADE80.toInt()

        private val tick = object : Runnable {
            override fun run() {
                if (!animating) return
                frame = (frame + 1) % 12
                invalidate()
                dotHandler.postDelayed(this, if (mode == Mode.THINKING) 110L else 280L)
            }
        }

        fun setMode(next: Mode) {
            mode = next
            frame = 0
            invalidate()
        }

        fun setAnimated(enable: Boolean) {
            animating = enable
            dotHandler.removeCallbacks(tick)
            if (enable) dotHandler.post(tick)
        }

        override fun onDetachedFromWindow() {
            dotHandler.removeCallbacks(tick)
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val cols = 5
            val rows = 5
            val cellW = width.toFloat() / cols
            val cellH = height.toFloat() / rows
            val radius = minOf(cellW, cellH) * 0.30f

            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val lit = when (mode) {
                        Mode.IDLE -> {
                            val dist = kotlin.math.abs(r - 2) + kotlin.math.abs(c - 2)
                            val pulse = if ((frame % 6) < 3) 1 else 0
                            dist <= pulse
                        }
                        Mode.THINKING -> {
                            val wave = (r + c + frame) % 5
                            wave == 0 || wave == 1
                        }
                        Mode.DONE -> {
                            (r == 2 && c == 0) || (r == 3 && c == 1) || (r == 2 && c == 2) || (r == 1 && c == 3) || (r == 0 && c == 4)
                        }
                    }
                    paint.color = when {
                        !lit -> dimColor
                        mode == Mode.THINKING -> activeColor
                        mode == Mode.DONE -> doneColor
                        else -> calmColor
                    }
                    canvas.drawCircle(
                        c * cellW + cellW * 0.5f,
                        r * cellH + cellH * 0.5f,
                        radius,
                        paint,
                    )
                }
            }
        }
    }

    private class GearIconDrawable(private val color: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = this@GearIconDrawable.color
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val rOuter = minOf(b.width(), b.height()) * 0.24f
            val rInner = rOuter * 0.45f
            paint.strokeWidth = maxOf(2.5f, minOf(b.width(), b.height()) * 0.045f)
            canvas.drawCircle(cx, cy, rInner, paint)
            val path = Path()
            for (i in 0 until 8) {
                val angle = i * Math.PI / 4.0
                val x1 = cx + (rOuter * 0.85f * cos(angle)).toFloat()
                val y1 = cy + (rOuter * 0.85f * sin(angle)).toFloat()
                val x2 = cx + (rOuter * 1.18f * cos(angle)).toFloat()
                val y2 = cy + (rOuter * 1.18f * sin(angle)).toFloat()
                path.moveTo(x1, y1)
                path.lineTo(x2, y2)
            }
            canvas.drawCircle(cx, cy, rOuter * 0.85f, paint)
            canvas.drawPath(path, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(cf: android.graphics.ColorFilter?) { paint.colorFilter = cf }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    companion object {
        private const val REQ_MIC = 1001
        private const val REQ_CONTACTS = 1002
        private const val REQ_NOTIFICATIONS = 1003
        const val PREFS_NAME = "maya_prefs"
        const val KEY_API = "sarvam_api_key"
        const val KEY_TRUSTED_CONTACTS = "trusted_contacts"
        const val KEY_MASCOT_BORDERLESS = "mascot_borderless"
        const val KEY_WAKE_WORD = "wake_word_enabled"
        const val KEY_VOICE_WAKE_CUE = "voice_wake_cue"
        const val KEY_EXTRA_SENSITIVE_APPS = "extra_sensitive_apps"
        const val KEY_REPLY_LANGUAGE = "reply_language"
    }
}
