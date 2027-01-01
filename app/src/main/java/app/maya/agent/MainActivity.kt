package app.maya.agent

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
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
import android.graphics.drawable.ColorDrawable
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
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.maya.agent.core.FactCommand
import app.maya.agent.core.PersonalFacts
import app.maya.agent.core.ReplyLanguages
import app.maya.agent.service.FACTS_FILE
import app.maya.agent.service.LogExportProvider
import app.maya.agent.service.MascotMood
import app.maya.agent.service.MayaService
import app.maya.agent.service.MessageListener
import app.maya.agent.service.RawLog
import app.maya.agent.service.SecretStore
import app.maya.agent.ui.MascotAnimator
import app.maya.agent.ui.MayaTokens
import java.io.File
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
    private lateinit var setupSkipBtn: Button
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
    private var settingsAssistantBtn: Button? = null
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
    private var mascotSideToggleBtn: Button? = null
    private var savedMemoryText: TextView? = null
    private var capabilitiesHost: LinearLayout? = null
    private var aliasesHost: LinearLayout? = null
    private var assistDisabledBanner: LinearLayout? = null
    private var fromAssistDisabled = false
    private var localMemoryStore: app.maya.agent.memory.MayaMemoryStore? = null

    private fun memoryStoreForUi(): app.maya.agent.memory.MayaMemoryStore {
        MayaService.instance?.memoryStore?.let { return it }
        return localMemoryStore ?: app.maya.agent.memory.MayaMemoryStore.openAndroid(this).also { localMemoryStore = it }
    }

    private var showingSettings = false
    private var isTaskRunning = false
    private var lastSetupSignature: String? = null

    private val setupPoll = object : Runnable {
        override fun run() {
            if (currentSetupStates().toString() != lastSetupSignature) {
                refreshStatus()
            }
            mainHandler.postDelayed(this, SETUP_POLL_MS)
        }
    }

    private fun currentSetupStates(): List<Boolean> = listOf(
        SecretStore.hasApiKey(this),
        MayaService.instance != null,
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        SetupPermissions.contactsStatus { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }.allGranted,
        MessageListener.isGranted(this),
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        },
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(android.app.AlarmManager::class.java)?.canScheduleExactAlarms() == true
        } else {
            true
        },
        getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true,
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_WAKE_WORD, false),
        isDefaultAssistant(),
    )
    private var pendingWakeEnable = false
    private var forceSetupOpen = false
    private var expandedStep = -1
    private var activeMood: MascotMood = MascotMood.IDLE
    private var idleCycleIdx = 0

    private val mainHandler = Handler(Looper.getMainLooper())
    private val springBack = OvershootInterpolator(1.22f)
    private var mascotAnimator: MascotAnimator? = null
    private var moodResetRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RawLog.init(this, RawLog.isEnabled(this))
        RawLog.log("ui", "main_create action=${intent?.action} flags=${intent?.flags} pkg=$callingPackage ref=$referrer")
        fromAssistDisabled = intent?.getBooleanExtra(EXTRA_FROM_ASSIST_DISABLED, false) == true
        val fromA11yEnabled = intent?.getBooleanExtra(EXTRA_FROM_A11Y_ENABLED, false) == true
        if (fromA11yEnabled) {
            fromAssistDisabled = false
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().remove(KEY_AWAITING_A11Y).apply()
            android.widget.Toast.makeText(this, "Accessibility is on. Maya is ready.", android.widget.Toast.LENGTH_LONG).show()
        }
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_FROM_A11Y_ENABLED, false)) {
            fromAssistDisabled = false
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().remove(KEY_AWAITING_A11Y).apply()
            if (showingSettings) setSettingsVisible(false)
            android.widget.Toast.makeText(this, "Accessibility is on. Maya is ready.", android.widget.Toast.LENGTH_LONG).show()
        } else if (intent.getBooleanExtra(EXTRA_FROM_ASSIST_DISABLED, false) && MayaService.instance == null) {
            fromAssistDisabled = true
            if (showingSettings) setSettingsVisible(false)
        }
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        if (showingSettings) {
            refreshCapabilitiesCard()
            refreshAliasesCard()
        }
        startMascotLife()
        mainHandler.removeCallbacks(setupPoll)
        mainHandler.postDelayed(setupPoll, SETUP_POLL_MS)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(setupPoll)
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
            } else {
                Toast.makeText(this, "Microphone not allowed. Maya needs it for voice. Tap Allow again on the setup steps.", Toast.LENGTH_LONG).show()
            }
            pendingWakeEnable = false
            refreshStatus()
        } else if (requestCode == REQ_CONTACTS || requestCode == REQ_NOTIFICATIONS) {
            val anyGranted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
            if (!anyGranted) {
                Toast.makeText(this, "Not allowed. Tap the setup step button again when you are ready.", Toast.LENGTH_LONG).show()
            }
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
            setBackgroundColor(colorBg)
            setPadding(0, 0, 0, dp(MayaTokens.SPACE_2))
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

        assistDisabledBanner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(colorPinkContainer)
                cornerRadius = dp(MayaTokens.RADIUS_LG).toFloat()
                setStroke(dp(1), colorPink)
            }
            setPadding(dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_3), dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_3))
            layoutParams = LinearLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(MayaTokens.SPACE_2)
            }
            visibility = View.GONE
            addView(bodyText("Triple-tap needs Accessibility on", colorCream, true))
            addView(captionText("Turn on Maya in Accessibility settings so triple-tap can start listening.", colorMuted).apply {
                setPadding(0, dp(MayaTokens.SPACE_1), 0, dp(MayaTokens.SPACE_2))
            })
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(styledPillButton("Enable Accessibility", colorAccent, colorInk, colorBg, 0, fullWidth = false) {
                openAccessibilitySettings()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(MayaTokens.SPACE_2)
                }
            })
            row.addView(styledPillButton("Dismiss", colorSurfaceHi, colorCream, colorCream, 0, fullWidth = false, minWidthDp = 84) {
                fromAssistDisabled = false
                visibility = View.GONE
            })
            addView(row)
        }
        container.addView(assistDisabledBanner)

        val middleScroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(maxW, 0, 1f)
        }
        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, dp(MayaTokens.SPACE_6), 0, dp(MayaTokens.SPACE_4))
        }

        val borderless = prefs.getBoolean(KEY_MASCOT_BORDERLESS, false)
        mascotWrap = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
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
        mascotAnimator = MascotAnimator(this, mascotImg) { reducedMotion() }.also { anim ->
            anim.borderless = borderless
            anim.setMood(activeMood, immediate = true)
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
        setupSkipBtn = styledPillButton("Skip optional steps", colorSurfaceHi, colorMuted, colorAccent, MayaTokens.SPACE_1) {
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_SETUP_SKIPPED, true).apply()
            refreshStatus()
        }
        setupTimelineCard.addView(setupSkipBtn)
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
            val text = keyInput.text.toString()
            if (text.isBlank()) {
                Toast.makeText(this@MainActivity, "Paste a key first. Tap Get my key below.", Toast.LENGTH_LONG).show()
                return@styledPillButton
            }
            val saved = SecretStore.saveApiKey(this@MainActivity, text)
            refreshStatus()
            Toast.makeText(this@MainActivity, if (saved) "Key saved" else "Could not save key", Toast.LENGTH_SHORT).show()
        })
        setupCard.addView(captionText(
            "No key yet? Tap the button, sign up or log in at indus.sarvam.ai, open API Keys, create a key and copy it. " +
                "Come back here, paste it above, and tap Save key.",
            colorMuted,
        ).apply { setPadding(0, dp(MayaTokens.SPACE_2), 0, 0) })
        setupCard.addView(styledPillButton("Get my key from indus.sarvam.ai", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_2) {
            openSarvamKeyPage()
        })
        setupCard.addView(styledPillButton("Setup guide with screenshots", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_2) {
            showSetupGuide(0)
        })
        val voiceLabelId = View.generateViewId()
        val voiceChip = stateChip(if (SecretStore.hasVoiceId(this)) colorAccent else colorMuted, colorSurfaceHi).apply {
            text = if (SecretStore.hasVoiceId(this@MainActivity)) "Custom" else "Default"
        }
        setupCard.addView(labeledStateRow("Custom voice ID (optional)", voiceChip, colorCream, MayaTokens.SPACE_4, voiceLabelId))
        val voiceInput = styledInput("Paste voice ID from your Sarvam account", SecretStore.readVoiceId(this), password = true, labelId = voiceLabelId)
        setupCard.addView(voiceInput)
        val saveVoiceBtn = styledPillButton("Save voice ID", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_2) {}
        saveVoiceBtn.setOnClickListener {
            val raw = voiceInput.text.toString().trim()
            fun refreshChip() {
                val hasCustom = SecretStore.hasVoiceId(this@MainActivity)
                voiceChip.text = if (hasCustom) "Custom" else "Default"
                voiceChip.setTextColor(if (hasCustom) colorAccent else colorMuted)
            }
            if (raw.isEmpty()) {
                val saved = SecretStore.saveVoiceId(this@MainActivity, "")
                refreshChip()
                Toast.makeText(this@MainActivity, if (saved) "Using default voice" else "Could not clear voice ID", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!SecretStore.isValidVoiceIdFormat(raw)) {
                Toast.makeText(this@MainActivity, "Invalid voice ID format", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val apiKey = SecretStore.readApiKey(this@MainActivity)
            if (apiKey.isEmpty()) {
                val saved = SecretStore.saveVoiceId(this@MainActivity, raw)
                refreshChip()
                Toast.makeText(this@MainActivity, if (saved) "Custom voice saved" else "Could not save voice ID", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            saveVoiceBtn.isEnabled = false
            Thread({
                val check = app.maya.agent.sarvam.SarvamClient(apiKey = apiKey).validateVoiceId(raw)
                runOnUiThread {
                    saveVoiceBtn.isEnabled = true
                    when (check) {
                        app.maya.agent.sarvam.VoiceValidationResult.OK -> {
                            val saved = SecretStore.saveVoiceId(this@MainActivity, raw)
                            refreshChip()
                            Toast.makeText(this@MainActivity, if (saved) "Custom voice saved" else "Could not save voice ID", Toast.LENGTH_SHORT).show()
                        }
                        app.maya.agent.sarvam.VoiceValidationResult.NETWORK_ERROR -> {
                            val saved = SecretStore.saveVoiceId(this@MainActivity, raw)
                            refreshChip()
                            Toast.makeText(this@MainActivity, if (saved) "Voice ID saved (could not verify online)" else "Could not save voice ID", Toast.LENGTH_SHORT).show()
                        }
                        app.maya.agent.sarvam.VoiceValidationResult.UNAUTHORIZED -> {
                            Toast.makeText(this@MainActivity, "API key rejected - check your Sarvam key", Toast.LENGTH_SHORT).show()
                        }
                        app.maya.agent.sarvam.VoiceValidationResult.INACCESSIBLE -> {
                            Toast.makeText(this@MainActivity, "Voice ID not accessible for this API key", Toast.LENGTH_SHORT).show()
                        }
                        app.maya.agent.sarvam.VoiceValidationResult.INVALID_FORMAT -> {
                            Toast.makeText(this@MainActivity, "Invalid voice ID format", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }, "maya-voice-validate").start()
        }
        setupCard.addView(saveVoiceBtn)
        setupCard.addView(captionText(
            "Optional. Create a voice on your own Sarvam account and paste its ID here. Only clone a voice with the person's permission. Leave blank and tap Save voice ID to use the default voice.",
            colorMuted,
        ).apply { setPadding(0, dp(MayaTokens.SPACE_2), 0, 0) })
        settingsA11yChip = stateChip(colorMuted, colorSurfaceHi)
        setupCard.addView(labeledStateRow("Accessibility service", settingsA11yChip, colorCream, MayaTokens.SPACE_4))
        settingsA11yBtn = styledPillButton("Open Accessibility settings", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
            openAccessibilitySettings()
        }
        setupCard.addView(settingsA11yBtn)
        setupCard.addView(captionText("Toggle grayed out? Android 13+ needs Allow restricted settings first. The photos show each tap.", colorMuted).apply {
            setPadding(0, dp(MayaTokens.SPACE_2), 0, 0)
        })
        setupCard.addView(styledPillButton("Grayed out? Show me how", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_2) {
            showSetupGuide(SetupGuide.RESTRICTED_START)
        })
        settingsMicChip = stateChip(colorMuted, colorSurfaceHi)
        setupCard.addView(labeledStateRow("Microphone access", settingsMicChip, colorCream, MayaTokens.SPACE_4))
        settingsMicBtn = styledPillButton("Allow microphone", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
            requestRuntimeOrAppSettings(SetupPermissions.MICROPHONE, REQ_MIC, ASKED_MIC, "Microphone")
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

        val sideRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(MayaTokens.SPACE_2), 0, dp(MayaTokens.SPACE_3))
        }
        sideRow.addView(bodyText("Mascot starting side", colorCream, true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(MayaTokens.SPACE_3)
            }
        })
        val onLeftNow = prefs.getBoolean(KEY_MASCOT_LEFT, true)
        mascotSideToggleBtn = styledPillButton(if (onLeftNow) "Left" else "Right", colorSurfaceHi, colorCream, colorAccent, 0, fullWidth = false, minWidthDp = 80) {
            val nextLeft = !prefs.getBoolean(KEY_MASCOT_LEFT, true)
            prefs.edit().putBoolean(KEY_MASCOT_LEFT, nextLeft).apply()
            MayaService.instance?.setMascotSide(nextLeft)
            refreshStatus()
        }
        sideRow.addView(mascotSideToggleBtn)
        voiceCard.addView(sideRow)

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
        voiceCard.addView(captionText("Makes the assist gesture (hold Home) open Maya instead of the current assistant.", colorMuted).apply {
            setPadding(0, dp(MayaTokens.SPACE_3), 0, 0)
        })
        settingsAssistantBtn = styledPillButton("Make Maya my assistant", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_2) {
            openDefaultAssistantSetup()
        }
        voiceCard.addView(settingsAssistantBtn)
        voiceCard.addView(styledPillButton("Show me how", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_2) {
            showSetupGuide(SetupGuide.ASSISTANT_START)
        })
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

        val aliasesCard = tonalCard(colorSurface, MayaTokens.SPACE_4)
        aliasesCard.addView(sectionHeading("Family and contact aliases", colorCream))
        aliasesCard.addView(captionText("Map who someone is or what name they are saved under in your contacts (for example, Amma saved as Mom New).", colorMuted))
        aliasesHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(MayaTokens.SPACE_2), 0, dp(MayaTokens.SPACE_2))
        }
        aliasesCard.addView(aliasesHost)
        val aliasRoleInput = styledInput("Call word / relation (e.g. Amma)", "", password = false, contentDesc = "Family role or call word")
        aliasesCard.addView(aliasRoleInput)
        val aliasSavedInput = styledInput("Saved contact name (e.g. Mom New)", "", password = false, contentDesc = "Saved contact name").apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(MayaTokens.SPACE_2)
            }
        }
        aliasesCard.addView(aliasSavedInput)
        aliasesCard.addView(styledPillButton("Save alias", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_2) {
            val roleRaw = aliasRoleInput.text.toString().trim()
            val savedName = aliasSavedInput.text.toString().trim()
            if (roleRaw.length !in 2..30 || savedName.length !in 2..60) {
                Toast.makeText(this@MainActivity, "Enter both a call word and a saved contact name.", Toast.LENGTH_SHORT).show()
                return@styledPillButton
            }
            val role = roleRaw.split(Regex("\\s+")).joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            applyPersonalFactCommand(FactCommand.Teach(PersonalFacts.ALIAS_PREFIX + role, savedName))
            aliasRoleInput.setText("")
            aliasSavedInput.setText("")
            refreshAliasesCard()
            Toast.makeText(this@MainActivity, "Saved $role as $savedName", Toast.LENGTH_SHORT).show()
        })
        col.addView(aliasesCard)
        refreshAliasesCard()

        val permCard = tonalCard(colorSurface, MayaTokens.SPACE_4)
        permCard.addView(sectionHeading("Optional permissions", colorCream))
        settingsContactsChip = stateChip(colorMuted, colorSurfaceHi)
        permCard.addView(labeledStateRow("Contacts & calls", settingsContactsChip, colorCream, MayaTokens.SPACE_2))
        settingsContactsSub = captionText("Matches names, places calls, and answers by voice.", colorMuted)
        permCard.addView(settingsContactsSub)
        settingsContactsBtn = styledPillButton("Allow contacts & calls", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
            requestRuntimeOrAppSettings(SetupPermissions.CONTACTS_AND_CALLS, REQ_CONTACTS, ASKED_CONTACTS, "Contacts & calls")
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
                requestRuntimeOrAppSettings(SetupPermissions.NOTIFICATIONS, REQ_NOTIFICATIONS, ASKED_NOTIFICATIONS, "Reminder notifications")
            }
            permCard.addView(settingsNotifBtn)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            settingsExactChip = stateChip(colorMuted, colorSurfaceHi)
            permCard.addView(labeledStateRow("Exact reminder times", settingsExactChip!!, colorCream, MayaTokens.SPACE_4))
            settingsExactBtn = styledPillButton("Allow exact reminder times", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
                val granted = getSystemService(android.app.AlarmManager::class.java)?.canScheduleExactAlarms() == true
                openExactAlarmSettings(granted)
            }
            permCard.addView(settingsExactBtn)
        }
        settingsBatteryChip = stateChip(colorMuted, colorSurfaceHi)
        permCard.addView(labeledStateRow("Screen-off listening (Battery)", settingsBatteryChip!!, colorCream, MayaTokens.SPACE_4))
        settingsBatteryBtn = styledPillButton("Allow battery exemption", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
            val granted = getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true
            openBatteryExemption(granted)
        }
        permCard.addView(settingsBatteryBtn)
        col.addView(permCard)

        val capabilitiesCard = tonalCard(colorSurface, MayaTokens.SPACE_4)
        capabilitiesCard.addView(sectionHeading("What Maya can do", colorCream))
        capabilitiesHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        capabilitiesCard.addView(capabilitiesHost)
        col.addView(capabilitiesCard)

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
            refreshSavedMemoryCard()
        })
        memoryCard.addView(styledPillButton("Clear memory", colorSurfaceHi, colorPink, colorPink, MayaTokens.SPACE_1) {
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Clear saved memory?")
                .setMessage("This removes all saved preferences, facts, and learned shortcuts.")
                .setPositiveButton("Clear") { _, _ ->
                    memoryStoreForUi().clearAll()
                    homeInput.setText("")
                    companionsInput.setText("")
                    refreshSavedMemoryCard()
                    Toast.makeText(this@MainActivity, "Memory cleared", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        })
        col.addView(memoryCard)

        val savedMemoryCard = tonalCard(colorSurface, MayaTokens.SPACE_4)
        savedMemoryCard.addView(sectionHeading("Saved memory", colorCream))
        savedMemoryText = captionText("No saved facts or skills yet.", colorMuted).apply {
            setPadding(0, dp(MayaTokens.SPACE_1), 0, dp(MayaTokens.SPACE_2))
        }
        savedMemoryCard.addView(savedMemoryText)
        savedMemoryCard.addView(styledPillButton("Clear memory", colorSurfaceHi, colorPink, colorPink, MayaTokens.SPACE_1) {
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Clear saved memory?")
                .setMessage("This removes all saved preferences, facts, and learned shortcuts.")
                .setPositiveButton("Clear") { _, _ ->
                    memoryStoreForUi().clearAll()
                    homeInput.setText("")
                    companionsInput.setText("")
                    refreshSavedMemoryCard()
                    Toast.makeText(this@MainActivity, "Memory cleared", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        })
        col.addView(savedMemoryCard)
        refreshSavedMemoryCard()

        val logsCard = tonalCard(colorSurface, MayaTokens.SPACE_4)
        logsCard.addView(sectionHeading("Troubleshooting", colorCream))
        val debugLogRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(MayaTokens.SPACE_1), 0, dp(MayaTokens.SPACE_2))
        }
        val debugLogCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(MayaTokens.SPACE_2)
            }
        }
        debugLogCol.addView(bodyText("Debug logging", colorCream, true))
        val debugLogDesc = if (RawLog.isUploadConfigured()) {
            "Saves raw logs, prompts, voice clips, and vision screenshots, and auto-uploads them after turns in debug builds."
        } else {
            "Saves raw logs, prompts, voice clips, and vision screenshots on device."
        }
        debugLogCol.addView(captionText(debugLogDesc, colorMuted))
        var debugLogToggleBtn: Button? = null
        debugLogToggleBtn = styledPillButton("Off", colorSurfaceHi, colorMuted, colorAccent, 0, fullWidth = false, minWidthDp = 80) {
            val next = !RawLog.isEnabled(this@MainActivity)
            RawLog.setEnabled(this@MainActivity, next)
            applyToggleAppearance(debugLogToggleBtn!!, "Debug logging", next)
        }
        applyToggleAppearance(debugLogToggleBtn, "Debug logging", RawLog.isEnabled(this@MainActivity))
        debugLogRow.addView(debugLogCol)
        debugLogRow.addView(debugLogToggleBtn)
        logsCard.addView(debugLogRow)
        if (RawLog.isUploadConfigured()) {
            logsCard.addView(styledPillButton("Upload logs now", colorSurfaceHi, colorCream, colorAccent, MayaTokens.SPACE_1) {
                uploadLogsNow()
            })
        }
        logsCard.addView(styledPillButton("Export & share logs (.zip)", colorSurfaceHi, colorCream, colorAccent, MayaTokens.SPACE_1) {
            exportAndShareLogs()
        })
        logsCard.addView(styledPillButton("Clear diagnostic logs", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
            RawLog.clear(this@MainActivity)
            Toast.makeText(this@MainActivity, "Logs cleared", Toast.LENGTH_SHORT).show()
        })
        col.addView(logsCard)

        val requestCard = tonalCard(colorSurface, MayaTokens.SPACE_4)
        requestCard.addView(sectionHeading("Request a feature", colorCream))
        requestCard.addView(captionText("Describe what you want Maya to do next. Opens your share sheet so you choose where to send it.", colorMuted).apply {
            setPadding(0, 0, 0, dp(MayaTokens.SPACE_2))
        })
        val featureInput = styledInput("What should Maya do?", "", password = false, contentDesc = "Feature request").apply {
            isSingleLine = false
            minLines = 2
            maxLines = 4
            gravity = Gravity.TOP or Gravity.START
        }
        requestCard.addView(featureInput)
        requestCard.addView(styledPillButton("Send request", colorSurfaceHi, colorCream, colorAccent, MayaTokens.SPACE_2) {
            sendFeatureRequest(featureInput.text.toString())
        })
        col.addView(requestCard)

        col.addView(captionText("Sarvam AI only. Volume Down stops Maya immediately.", colorMuted).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(MayaTokens.SPACE_2), 0, 0)
        })

        frame.addView(col)
        scroll.addView(frame)
        return scroll
    }

    private fun uploadLogsNow() {
        Toast.makeText(this, "Uploading logs...", Toast.LENGTH_SHORT).show()
        Thread {
            val res = RawLog.uploadPending(this@MainActivity)
            mainHandler.post {
                val msg = when (res) {
                    is RawLog.UploadResult.Uploaded -> "Uploaded ${res.entries} items (${res.bytes / 1024} KB)"
                    RawLog.UploadResult.NothingNew -> "No new logs to upload"
                    RawLog.UploadResult.Busy -> "Upload already running"
                    RawLog.UploadResult.Disabled -> "Upload not configured"
                    is RawLog.UploadResult.Failed -> "Upload failed: ${res.reason}"
                }
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    private fun exportAndShareLogs() {
        Toast.makeText(this, "Preparing logs...", Toast.LENGTH_SHORT).show()
        Thread {
            val zipFile = RawLog.exportZip(this@MainActivity)
            mainHandler.post {
                if (zipFile == null) {
                    Toast.makeText(this@MainActivity, "No logs to export yet", Toast.LENGTH_SHORT).show()
                    return@post
                }
                val uri = LogExportProvider.uriFor(packageName, zipFile)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Maya logs")
                    clipData = ClipData.newRawUri("Maya logs", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching {
                    startActivity(Intent.createChooser(share, "Share Maya logs"))
                }.onFailure {
                    Toast.makeText(this@MainActivity, "No app found to share zip", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun readPersonalFactsSnapshot(): Map<String, String> {
        MayaService.instance?.let { service ->
            return synchronized(service.personalFacts) { service.personalFacts.all() }
        }
        val file = File(filesDir, FACTS_FILE)
        val raw = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
        return PersonalFacts.fromJson(raw).all()
    }

    private fun applyPersonalFactCommand(cmd: FactCommand): Boolean {
        val file = File(filesDir, FACTS_FILE)
        MayaService.instance?.let { service ->
            return synchronized(service.personalFacts) {
                service.personalFacts.apply(cmd).also { changed ->
                    if (changed) runCatching { file.writeText(service.personalFacts.toJson()) }
                }
            }
        }
        val raw = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
        val facts = PersonalFacts.fromJson(raw)
        return facts.apply(cmd).also { changed ->
            if (changed) runCatching { file.writeText(facts.toJson()) }
        }
    }

    private fun refreshAliasesCard() {
        val host = aliasesHost ?: return
        host.removeAllViews()
        val entries = readPersonalFactsSnapshot().entries.filter {
            it.key.startsWith(PersonalFacts.ALIAS_PREFIX) || it.key.startsWith(PersonalFacts.PERSON_PREFIX)
        }
        if (entries.isEmpty()) {
            host.addView(captionText("No family members or contact aliases saved yet.", colorMuted))
            return
        }
        entries.forEach { (key, value) ->
            val label = if (key.startsWith(PersonalFacts.ALIAS_PREFIX)) {
                "${key.removePrefix(PersonalFacts.ALIAS_PREFIX)} -> $value"
            } else {
                "${key.removePrefix(PersonalFacts.PERSON_PREFIX)} ($value)"
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(MayaTokens.SPACE_1), 0, dp(MayaTokens.SPACE_1))
            }
            row.addView(bodyText(label, colorCream, false).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(MayaTokens.SPACE_2)
                }
            })
            row.addView(styledPillButton("Remove", colorSurfaceHi, colorPink, colorPink, 0, fullWidth = false, minWidthDp = 80) {
                applyPersonalFactCommand(FactCommand.Forget(key))
                refreshAliasesCard()
                Toast.makeText(this@MainActivity, "Removed", Toast.LENGTH_SHORT).show()
            })
            host.addView(row)
        }
    }

    private fun sendFeatureRequest(rawText: String) {
        val requestText = rawText.trim()
        if (requestText.isEmpty()) {
            Toast.makeText(this, "Write a short request first.", Toast.LENGTH_SHORT).show()
            return
        }
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty().ifBlank { "unknown" }
        val body = "Maya feature request (v$version)\n\n$requestText"
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Maya feature request")
            putExtra(Intent.EXTRA_TEXT, body)
        }
        runCatching {
            startActivity(Intent.createChooser(share, "Send feature request"))
        }.onFailure {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("Maya feature request", body))
            Toast.makeText(this, "Copied request to clipboard", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshSavedMemoryCard() {
        val target = savedMemoryText ?: return
        val store = runCatching { memoryStoreForUi() }.getOrNull() ?: return
        val facts = runCatching { store.listFacts(limit = 10) }.getOrDefault(emptyList())
        val skills = runCatching { store.listSkills() }.getOrDefault(emptyList())
        if (facts.isEmpty() && skills.isEmpty()) {
            target.text = "Facts: 0  ·  Skills: 0\nNo saved preferences or shortcuts yet."
            return
        }
        val lines = ArrayList<String>()
        lines.add("Facts: ${facts.size}  ·  Skills: ${skills.size}")
        facts.take(6).forEach { lines.add("- ${it.key}: ${it.value}") }
        skills.take(4).forEach { lines.add("- skill (${it.appPkg}): ${it.goalPattern}") }
        target.text = lines.joinToString("\n")
    }

    private fun refreshCapabilitiesCard() {
        val host = capabilitiesHost ?: return
        host.removeAllViews()
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val installed = runCatching {
            packageManager.queryIntentActivities(launcher, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .filter { it != packageName }
                .toSet()
        }.getOrDefault(emptySet())
        val snap = app.maya.agent.core.AppCapabilities.snapshot(installed)

        fun addSubHeading(text: String, topDp: Int) {
            host.addView(captionText(text, colorCream).apply {
                typeface = fontLabel
                setPadding(0, dp(topDp), 0, dp(MayaTokens.SPACE_1))
            })
        }

        fun addRow(title: String, detail: String, storePkg: String? = null) {
            host.addView(captionText("$title: $detail", colorMuted).apply {
                setPadding(0, dp(2), 0, dp(2))
            })
            if (storePkg != null) {
                host.addView(styledPillButton("Get $title", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_1) {
                    openPlayStoreListing(storePkg)
                })
            }
        }

        addSubHeading("Works without extra apps", MayaTokens.SPACE_1)
        snap.builtIn.forEach { host.addView(captionText("- $it", colorMuted)) }

        addSubHeading("Ready now (${snap.ready.size})", MayaTokens.SPACE_3)
        if (snap.ready.isEmpty()) {
            host.addView(captionText("No supported third-party apps detected yet.", colorMuted))
        } else {
            snap.ready.forEach { addRow(it.label, it.summary) }
        }

        if (snap.unlock.isNotEmpty()) {
            addSubHeading("Unlock by installing (${snap.unlock.size})", MayaTokens.SPACE_3)
            snap.unlock.forEach { cap ->
                val note = cap.regionNote?.let { " ($it)" }.orEmpty()
                addRow(cap.label, "${cap.summary}$note", cap.storePackage)
            }
        }

        if (snap.otherRideApps.isNotEmpty()) {
            addSubHeading("Other supported ride apps (${snap.otherRideApps.size})", MayaTokens.SPACE_3)
            snap.otherRideApps.forEach { cap ->
                addRow(cap.label, cap.summary, cap.storePackage)
            }
        }
    }

    private fun openPlayStoreListing(storePackage: String) {
        val spec = app.maya.agent.core.AppCapabilities.storeIntent(storePackage) ?: return
        val market = Intent(spec.action, Uri.parse(spec.data)).apply {
            spec.packageName?.let { setPackage(it) }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching { startActivity(market) }.isSuccess
        if (!opened) {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$storePackage")))
            }.onFailure {
                Toast.makeText(this, "Could not open Play Store", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setSettingsVisible(show: Boolean) {
        showingSettings = show
        homeView.visibility = if (show) View.GONE else View.VISIBLE
        settingsScroll.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            refreshCapabilitiesCard()
            refreshAliasesCard()
        } else {
            refreshStatus()
        }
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
        if (hasA11y) fromAssistDisabled = false
        assistDisabledBanner?.visibility = if (fromAssistDisabled && !hasA11y) View.VISIBLE else View.GONE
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
        val hasAssistantDefault = isDefaultAssistant()
        val wakeOn = prefs.getBoolean(KEY_WAKE_WORD, false)
        val useVoiceCue = prefs.getBoolean(KEY_VOICE_WAKE_CUE, false)
        val borderless = prefs.getBoolean(KEY_MASCOT_BORDERLESS, false)
        val mascotOnLeft = prefs.getBoolean(KEY_MASCOT_LEFT, true)
        val langPref = prefs.getString(KEY_REPLY_LANGUAGE, ReplyLanguages.AUTO).orEmpty()

        val doneCount = listOf(hasKey, hasA11y, hasMic).count { it }
        val allReady = doneCount == 3
        val optStates = buildList {
            add(wakeOn)
            add(hasAssistantDefault)
            add(contactsStatus.allGranted)
            add(hasMessages)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(hasNotif)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(hasExact)
            add(hasBattery)
        }
        settingsSummaryText?.text = SetupPermissions.statusSummary(doneCount, 3, optStates.count { it }, optStates.size)
        lastSetupSignature = listOf(
            hasKey, hasA11y, hasMic, contactsStatus.allGranted, hasMessages, hasNotif, hasExact, hasBattery, wakeOn, hasAssistantDefault,
        ).toString()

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
        mascotSideToggleBtn?.let { btn ->
            btn.text = if (mascotOnLeft) "Left" else "Right"
            btn.contentDescription = "Mascot starting side: ${btn.text}"
        }
        settingsLangButton.text = "Reply language: " + languageLabel(langPref)
        stylePermButton(settingsAssistantBtn, hasAssistantDefault, "Maya is default assistant", "Make Maya my assistant")
        refreshSavedMemoryCard()
        if (showingSettings) refreshAliasesCard()

        wakePillText.text = if (wakeOn) "Wake on" else "Wake off"
        langPillText.text = ReplyLanguages.pinned(langPref)?.englishName ?: "Auto lang"

        val allOptionalDone = optStates.all { it }
        val skippedOptional = prefs.getBoolean(KEY_SETUP_SKIPPED, false)
        val optionalSettled = allOptionalDone || skippedOptional
        if (!isTaskRunning) {
            if (allReady && optionalSettled) {
                stateTitle.text = "Ready"
                stateSubtitle.text = "Say Hey Maya or type a task below."
            } else if (allReady) {
                stateTitle.text = "Almost ready"
                stateSubtitle.text = "The optional steps below make calls, messages and reminders hands-free. Skip them if you prefer."
            } else {
                stateTitle.text = "Setup ($doneCount/3 required)"
                stateSubtitle.text = when {
                    !hasKey -> "Step 1 below gets your free Sarvam key."
                    !hasA11y -> "Turn on Accessibility so Maya can act. Grayed out? Photos below show the fix."
                    else -> "Allow microphone access for voice."
                }
            }
        }

        val showTimeline = !allReady || !optionalSettled || forceSetupOpen
        setupTimelineCard.visibility = if (showTimeline) View.VISIBLE else View.GONE
        readySummaryRow.visibility = if (allReady && optionalSettled) View.VISIBLE else View.GONE
        setupSkipBtn.visibility = if (allReady && !optionalSettled) View.VISIBLE else View.GONE
        val targetMascot = dp(if (showTimeline) 96 else 164)
        if (mascotWrap.layoutParams.width != targetMascot) {
            mascotWrap.layoutParams = LinearLayout.LayoutParams(targetMascot, targetMascot).apply {
                topMargin = dp(MayaTokens.SPACE_4)
                bottomMargin = dp(MayaTokens.SPACE_4)
            }
            mascotImg.layoutParams = FrameLayout.LayoutParams(targetMascot - dp(12), targetMascot - dp(12), Gravity.CENTER)
        }
        if (showTimeline) {
            renderSetupTimeline(hasKey, hasA11y, hasMic, contactsStatus, hasMessages, hasNotif, hasExact, hasBattery)
        }
        applyMascotDrawable()
    }

    private fun requestRuntimeOrAppSettings(perms: List<String>, code: Int, askedKey: String, label: String) {
        val missing = SetupPermissions.missing(perms) {
            checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            Toast.makeText(this, "$label already active", Toast.LENGTH_SHORT).show()
            return
        }
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val askedBefore = prefs.getBoolean(askedKey, false)
        if (askedBefore && missing.all { !shouldShowRequestPermissionRationale(it) }) {
            Toast.makeText(this, "Android will not ask again. Turn $label on in App info, Permissions.", Toast.LENGTH_LONG).show()
            openAppInfo()
            return
        }
        prefs.edit().putBoolean(askedKey, true).apply()
        requestPermissions(missing.toTypedArray(), code)
    }

    private fun isDefaultAssistant(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = getSystemService(android.app.role.RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(android.app.role.RoleManager.ROLE_ASSISTANT)) {
                return roles.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT)
            }
        }
        val current = Settings.Secure.getString(contentResolver, "voice_interaction_service").orEmpty()
        return current.contains(packageName) && current.contains("MayaVoiceInteractionService")
    }

    private fun openDefaultAssistantSetup() {
        if (isDefaultAssistant()) {
            Toast.makeText(this, "Maya is already your default assistant", Toast.LENGTH_SHORT).show()
            return
        }
        val opened = runCatching { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }.isSuccess
        if (!opened) {
            Toast.makeText(this, "Open Android Settings, Apps, Default apps, Assistant, and choose Maya.", Toast.LENGTH_LONG).show()
        }
    }

    private fun openSarvamKeyPage() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(SetupGuide.SARVAM_KEY_URL))
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(
                this,
                "No browser found. Open indus.sarvam.ai in your browser, copy your key, then paste it here.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun openAccessibilitySettings() {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_AWAITING_A11Y, true).apply()
        val component = ComponentName(this, MayaService::class.java).flattenToString()
        val deep = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            val args = Bundle().apply {
                putString(":settings:fragment_args_key", component)
            }
            putExtra(":settings:fragment_args_key", component)
            putExtra(":settings:show_fragment_args", args)
        }
        runCatching { startActivity(deep) }
            .onFailure { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    }

    private fun openAppInfo() {
        runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun openExactAlarmSettings(granted: Boolean) {
        if (granted) {
            Toast.makeText(this, "Exact reminder times already active", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
    }

    private fun openBatteryExemption(granted: Boolean) {
        if (granted) {
            Toast.makeText(this, "Battery exemption already active", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }

    private fun showSetupGuide(startIndex: Int) {
        val steps = SetupGuide.STEPS
        var idx = startIndex.coerceIn(steps.indices)

        val dialog = Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorBg)
            setPadding(dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_4), dp(MayaTokens.SPACE_5))
        }
        val title = TextView(this).apply {
            typeface = fontLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MayaTokens.TEXT_HEADLINE)
            setTextColor(colorCream)
            isAccessibilityHeading = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(MayaTokens.SPACE_3) }
        }
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val closeBtn = styledPillButton("Close", colorSurfaceHi, colorCream, colorCream, 0, fullWidth = false) {
            dialog.dismiss()
        }
        headerRow.addView(title)
        headerRow.addView(closeBtn)
        root.addView(headerRow)

        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Setup screenshot"
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            ).apply { topMargin = dp(MayaTokens.SPACE_3); bottomMargin = dp(MayaTokens.SPACE_3) }
        }
        root.addView(image)

        val caption = bodyText("", colorCream, true)
        root.addView(caption)

        val dotsHost = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(MayaTokens.SPACE_3)
            }
        }
        root.addView(dotsHost)

        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(MayaTokens.SPACE_3)
            }
        }
        val backBtn = styledPillButton("Back", colorSurfaceHi, colorCream, colorCream, 0, fullWidth = false) {
        }
        val nextBtn = styledPillButton("Next photo", colorAccent, colorInk, colorBg, 0, fullWidth = false) {
        }
        backBtn.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(MayaTokens.SPACE_2) }
        nextBtn.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        navRow.addView(backBtn)
        navRow.addView(nextBtn)
        root.addView(navRow)

        fun renderGuidePhoto() {
            val step = steps[idx]
            title.text = step.title
            image.setImageResource(step.imageRes)
            image.contentDescription = step.caption
            caption.text = step.caption
            backBtn.isEnabled = idx > 0
            backBtn.alpha = if (idx > 0) 1f else 0.4f
            nextBtn.isEnabled = idx < steps.lastIndex
            nextBtn.alpha = if (idx < steps.lastIndex) 1f else 0.4f
            nextBtn.text = if (idx == steps.lastIndex) "Close" else "Next photo"
            dotsHost.removeAllViews()
            steps.indices.forEach { i ->
                val current = i == idx
                val dot = View(this@MainActivity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(4).toFloat()
                        setColor(if (current) colorAccent else colorSurfaceHi)
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(if (current) 20 else 8), dp(8)).apply {
                        if (i < steps.lastIndex) marginEnd = dp(MayaTokens.SPACE_1)
                    }
                }
                dotsHost.addView(dot)
            }
        }
        backBtn.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            if (idx > 0) { idx -= 1; renderGuidePhoto() }
        }
        nextBtn.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            if (idx < steps.lastIndex) { idx += 1; renderGuidePhoto() } else dialog.dismiss()
        }

        var downX = 0f
        image.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - downX
                    if (dx < -dp(60) && idx < steps.lastIndex) {
                        idx += 1
                        renderGuidePhoto()
                    } else if (dx > dp(60) && idx > 0) {
                        idx -= 1
                        renderGuidePhoto()
                    }
                    true
                }
                else -> true
            }
        }

        dialog.setContentView(root)
        renderGuidePhoto()
        dialog.show()
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(colorBg))
        }
    }

    private fun addWhyHow(host: LinearLayout, why: String, how: List<String>) {
        host.addView(bodyText(why, colorCream, true).apply {
            setPadding(0, 0, 0, dp(MayaTokens.SPACE_2))
        })
        how.forEachIndexed { i, line ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                setPadding(0, 0, 0, dp(MayaTokens.SPACE_1))
            }
            val num = TextView(this).apply {
                text = "${i + 1}"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = fontLabel
                setTextColor(colorInk)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colorAccent)
                }
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                    marginEnd = dp(MayaTokens.SPACE_2)
                    topMargin = dp(2)
                }
            }
            row.addView(num)
            row.addView(captionText(line, colorMuted), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            host.addView(row)
        }
    }

    private fun addPhotoStrip(host: LinearLayout, startIndex: Int, count: Int, caption: String) {
        val steps = SetupGuide.STEPS
        host.addView(captionText(caption, colorCream).apply {
            typeface = fontBodyMedium
            setPadding(0, dp(MayaTokens.SPACE_3), 0, dp(MayaTokens.SPACE_2))
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (off in 0 until count) {
            val idx = startIndex + off
            val step = steps.getOrNull(idx) ?: continue
            val frame = FrameLayout(this).apply {
                isClickable = true
                isFocusable = true
                contentDescription = "Photo ${off + 1}: ${step.caption}. Tap to see full screen."
                setOnClickListener { showSetupGuide(idx) }
                layoutParams = LinearLayout.LayoutParams(dp(104), dp(208)).apply {
                    if (off < count - 1) marginEnd = dp(MayaTokens.SPACE_2)
                }
            }
            val thumb = ImageView(this).apply {
                setImageResource(step.imageRes)
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = null
                background = GradientDrawable().apply {
                    setColor(colorSurfaceHi)
                    cornerRadius = dp(MayaTokens.RADIUS_MD).toFloat()
                }
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            frame.addView(thumb)
            val badge = TextView(this).apply {
                text = "${off + 1}"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = fontLabel
                setTextColor(colorInk)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colorAccent)
                }
                layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.START).apply {
                    topMargin = dp(MayaTokens.SPACE_1)
                    leftMargin = dp(MayaTokens.SPACE_1)
                }
            }
            frame.addView(badge)
            row.addView(frame)
        }
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        host.addView(scroller)
        host.addView(captionText("Tap a photo to see it full screen.", colorMuted).apply {
            setPadding(0, dp(MayaTokens.SPACE_1), 0, 0)
        })
    }

    private fun renderSetupTimeline(
        hasKey: Boolean,
        hasA11y: Boolean,
        hasMic: Boolean,
        contactsStatus: SetupPermissions.ContactsPermStatus,
        hasMessages: Boolean,
        hasNotif: Boolean,
        hasExact: Boolean,
        hasBattery: Boolean,
    ) {
        val stepBodies = mutableListOf<LinearLayout.() -> Unit>()
        val stepTitles = mutableListOf<String>()
        val stepDone = mutableListOf<Boolean>()
        val stepStatus = mutableListOf<String>()

        stepTitles += "Sarvam API key - required"
        stepDone += hasKey
        stepStatus += if (hasKey) "Saved" else "Needed"
        stepBodies += {
            addWhyHow(
                this,
                "Maya thinks and speaks through Sarvam AI. Without a key, voice commands cannot work. Your key stays on this phone.",
                listOf(
                    "Tap Get my key below. indus.sarvam.ai opens in your browser.",
                    "Sign up or log in, then open API Keys.",
                    "Create a key and copy it.",
                    "Come back here, paste it, and tap Save key.",
                ),
            )
            addView(styledPillButton("Get my key from indus.sarvam.ai", colorAccent, colorInk, colorBg, MayaTokens.SPACE_2) {
                openSarvamKeyPage()
            })
            val inlineKey = styledInput("Paste the key you copied", SecretStore.readApiKey(this@MainActivity), password = true, contentDesc = "Sarvam API key")
            addView(inlineKey)
            addView(styledPillButton("Save key", colorAccent, colorInk, colorBg, MayaTokens.SPACE_2) {
                val text = inlineKey.text.toString()
                if (text.isBlank()) {
                    Toast.makeText(this@MainActivity, "Paste a key first. Tap Get my key above if you do not have one yet.", Toast.LENGTH_LONG).show()
                    return@styledPillButton
                }
                val saved = SecretStore.saveApiKey(this@MainActivity, text)
                if (saved) {
                    keyInput.setText(text)
                    showTemporaryMood(MascotMood.WINK, 1400L)
                }
                refreshStatus()
                Toast.makeText(this@MainActivity, if (saved) "Key saved" else "Could not save key", Toast.LENGTH_SHORT).show()
            })
        }

        stepTitles += "Accessibility service - required"
        stepDone += hasA11y
        stepStatus += if (hasA11y) "On" else "Needed"
        stepBodies += {
            addWhyHow(
                this,
                "This is Maya's hands and eyes. Without it, Maya cannot read your screen or tap controls for you.",
                listOf(
                    "Tap Open Accessibility settings below.",
                    "Find Maya in the list and switch it on.",
                    "Confirm the dialog Android shows.",
                ),
            )
            addView(styledPillButton("Open Accessibility settings", colorAccent, colorInk, colorBg, MayaTokens.SPACE_2) {
                openAccessibilitySettings()
            })
            addPhotoStrip(
                this,
                SetupGuide.RESTRICTED_START,
                3,
                "Switch grayed out? Android 13+ locks sideloaded APKs. Open App info -> 3 dots -> Allow restricted settings:",
            )
            addView(styledPillButton("Open Maya App info", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_3) {
                openAppInfo()
            })
        }

        stepTitles += "Microphone - required"
        stepDone += hasMic
        stepStatus += if (hasMic) "Allowed" else "Needed"
        stepBodies += {
            addWhyHow(
                this,
                "Without the microphone, Maya cannot hear your voice commands or the Hey Maya wake word.",
                listOf(
                    "Tap Allow microphone below.",
                    "Tap Allow in the dialog Android shows.",
                    "You can change this later in App info, Permissions.",
                ),
            )
            addView(styledPillButton("Allow microphone", colorAccent, colorInk, colorBg, MayaTokens.SPACE_2) {
                requestRuntimeOrAppSettings(SetupPermissions.MICROPHONE, REQ_MIC, ASKED_MIC, "Microphone")
            })
        }

        stepTitles += "Hey Maya wake word - optional"
        stepDone += getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_WAKE_WORD, false)
        stepStatus += if (stepDone.last()) "On" else "Off"
        stepBodies += {
            addWhyHow(
                this,
                "Hands-free start: say Hey Maya and Maya listens for your command. The wake word itself is detected on this phone.",
                listOf(
                    "Tap Turn on Hey Maya below.",
                    "Allow the microphone if Android asks.",
                    "Then just say Hey Maya, anywhere.",
                ),
            )
            val wakeNow = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_WAKE_WORD, false)
            addView(styledPillButton(
                if (wakeNow) "Turn Hey Maya off" else "Turn on Hey Maya",
                if (wakeNow) colorSurfaceHi else colorAccent,
                if (wakeNow) colorCream else colorInk,
                if (wakeNow) colorCream else colorBg,
                MayaTokens.SPACE_2,
            ) {
                val prefsNow = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val next = !prefsNow.getBoolean(KEY_WAKE_WORD, false)
                if (next && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    pendingWakeEnable = true
                    requestRuntimeOrAppSettings(SetupPermissions.MICROPHONE, REQ_MIC, ASKED_MIC, "Microphone")
                    return@styledPillButton
                }
                pendingWakeEnable = false
                prefsNow.edit().putBoolean(KEY_WAKE_WORD, next).apply()
                MayaService.instance?.setWakeWordEnabled(next)
                refreshStatus()
            })
        }

        stepTitles += "Default assistant - optional"
        stepDone += isDefaultAssistant()
        stepStatus += if (stepDone.last()) "Active" else "Off"
        stepBodies += {
            addWhyHow(
                this,
                "So the assist gesture opens Maya. Hold Home, or swipe from the corner, and Maya listens instead of the current assistant.",
                listOf(
                    "Tap Make Maya my assistant below.",
                    "In Android settings, choose Maya as the assist app.",
                    "Your previous assistant stays one tap away in Android settings.",
                ),
            )
            val assistantNow = isDefaultAssistant()
            addView(styledPillButton(
                if (assistantNow) "Maya is your default assistant" else "Make Maya my assistant",
                if (assistantNow) colorSurfaceHi else colorAccent,
                if (assistantNow) colorCream else colorInk,
                if (assistantNow) colorCream else colorBg,
                MayaTokens.SPACE_2,
            ) {
                openDefaultAssistantSetup()
            })
            addView(styledPillButton("Show me how", colorSurfaceHi, colorCream, colorCream, MayaTokens.SPACE_2) {
                showSetupGuide(SetupGuide.ASSISTANT_START)
            })
        }

        stepTitles += "Contacts and calls - optional"
        stepDone += contactsStatus.allGranted
        stepStatus += contactsStatus.label
        stepBodies += {
            addWhyHow(
                this,
                "So you can say a name and Maya calls them. Name matching happens on this phone; your phonebook is never uploaded.",
                listOf(
                    "Tap Allow contacts and calls below.",
                    "Allow each item in Android's prompt.",
                    "After that, saying a confirmed name places the call directly.",
                ),
            )
            addView(styledPillButton(
                if (contactsStatus.allGranted) "Contacts and calls active" else "Allow contacts and calls",
                colorAccent, colorInk, colorBg, MayaTokens.SPACE_2,
            ) {
                requestRuntimeOrAppSettings(SetupPermissions.CONTACTS_AND_CALLS, REQ_CONTACTS, ASKED_CONTACTS, "Contacts & calls")
            })
        }

        stepTitles += "Read and reply to messages - optional"
        stepDone += hasMessages
        stepStatus += if (hasMessages) "Active" else "Off"
        stepBodies += {
            addWhyHow(
                this,
                "So Maya can read your latest chats aloud and reply after your spoken yes.",
                listOf(
                    "Tap Allow message access below.",
                    "Turn on Maya in the Notification access list.",
                    "Confirm the dialog Android shows.",
                ),
            )
            addView(styledPillButton(
                if (hasMessages) "Message access active" else "Allow message access",
                colorAccent, colorInk, colorBg, MayaTokens.SPACE_2,
            ) {
                if (hasMessages) {
                    Toast.makeText(this@MainActivity, "Message access is already on", Toast.LENGTH_SHORT).show()
                } else {
                    MessageListener.openAccessSettings(this@MainActivity)
                }
            })
            addPhotoStrip(
                this,
                SetupGuide.RESTRICTED_START,
                3,
                "Switch grayed out? Unlock restricted settings first, with Maya's App info:",
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            stepTitles += "Reminder notifications - optional"
            stepDone += hasNotif
            stepStatus += if (hasNotif) "Active" else "Off"
            stepBodies += {
                addWhyHow(
                    this,
                    "Maya says reminders aloud either way. This permission also shows them as notifications.",
                    listOf(
                        "Tap Allow reminder notifications below.",
                        "Tap Allow in the dialog Android shows.",
                    ),
                )
                addView(styledPillButton(
                    if (hasNotif) "Notifications active" else "Allow reminder notifications",
                    colorAccent, colorInk, colorBg, MayaTokens.SPACE_2,
                ) {
                    requestRuntimeOrAppSettings(SetupPermissions.NOTIFICATIONS, REQ_NOTIFICATIONS, ASKED_NOTIFICATIONS, "Reminder notifications")
                })
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            stepTitles += "Exact reminder times - optional"
            stepDone += hasExact
            stepStatus += if (hasExact) "Active" else "Off"
            stepBodies += {
                addWhyHow(
                    this,
                    "So a reminder fires at the exact minute you said. Without it, Maya sets a labeled alarm in your Clock app instead.",
                    listOf(
                        "Tap Allow exact reminder times below.",
                        "Switch on Alarms and reminders for Maya.",
                    ),
                )
                addView(styledPillButton(
                    if (hasExact) "Exact times active" else "Allow exact reminder times",
                    colorAccent, colorInk, colorBg, MayaTokens.SPACE_2,
                ) {
                    openExactAlarmSettings(hasExact)
                })
            }
        }

        stepTitles += "Screen-off listening - optional"
        stepDone += hasBattery
        stepStatus += if (hasBattery) "Active" else "Off"
        stepBodies += {
            addWhyHow(
                this,
                "Without this, Android can put Maya to sleep when the screen is off, and Hey Maya stops listening.",
                listOf(
                    "Tap Allow battery exemption below.",
                    "Choose Allow, or Don't restrict, for Maya in the battery dialog.",
                ),
            )
            addView(styledPillButton(
                if (hasBattery) "Battery exemption active" else "Allow battery exemption",
                colorAccent, colorInk, colorBg, MayaTokens.SPACE_2,
            ) {
                openBatteryExemption(hasBattery)
            })
        }

        val total = stepDone.size
        val firstMissing = stepDone.indexOfFirst { !it }
        setupMetaText.text = when {
            firstMissing < 0 -> "All $total steps done"
            firstMissing < 3 -> "Required step ${firstMissing + 1} of 3"
            else -> "Required done. Optional step ${firstMissing - 2} of ${total - 3}"
        }

        setupSegRow.removeAllViews()
        stepDone.forEachIndexed { idx, done ->
            val seg = View(this).apply {
                background = GradientDrawable().apply {
                    setColor(when {
                        done -> colorAccent
                        idx == firstMissing -> colorPink
                        else -> colorSurfaceHi
                    })
                    cornerRadius = dp(4).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(0, dp(4), 1f).apply {
                    if (idx < total - 1) marginEnd = dp(MayaTokens.SPACE_1)
                }
            }
            setupSegRow.addView(seg)
        }

        setupStepsHost.removeAllViews()
        val effectiveExpanded = if (expandedStep in stepDone.indices) expandedStep else firstMissing
        stepTitles.forEachIndexed { idx, title ->
            addTimelineStep(
                index = idx,
                title = title,
                done = stepDone[idx],
                statusLabel = stepStatus[idx],
                isExpanded = effectiveExpanded == idx,
                isLast = idx == total - 1,
            ) { host ->
                stepBodies[idx](host)
            }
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
            minimumHeight = dp(MayaTokens.MIN_TOUCH)
            isClickable = true
            isFocusable = true
            contentDescription = "Step ${index + 1}: $title, $statusLabel. Tap to ${if (isExpanded) "collapse" else "expand"}."
            setOnClickListener {
                expandedStep = if (expandedStep == index) -1 else index
                refreshStatus()
            }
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
            mascotAnimator?.startIdleLife { !isTaskRunning && !showingSettings }
            return
        }
        dotMatrix.setAnimated(true)
        dotMatrix.setMode(if (isTaskRunning) DotMatrixLoaderView.Mode.THINKING else DotMatrixLoaderView.Mode.IDLE)
        mascotAnimator?.startIdleLife { !isTaskRunning && !showingSettings }
    }

    private fun stopMascotLife() {
        dotMatrix.setAnimated(false)
        mascotAnimator?.stop()
        moodResetRunnable?.let { mainHandler.removeCallbacks(it) }
        moodResetRunnable = null
    }

    private fun setMood(mood: MascotMood) {
        activeMood = mood
        val borderless = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_MASCOT_BORDERLESS, false)
        mascotAnimator?.let {
            it.borderless = borderless
            it.setMood(mood)
        } ?: mascotImg.setImageResource(mood.res(borderless))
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
        mascotAnimator?.let {
            it.borderless = borderless
            it.refreshBorder()
        } ?: mascotImg.setImageResource(activeMood.res(borderless))
    }

    private fun popMascot() {
        mascotAnimator?.pop()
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
        private const val ASKED_MIC = "asked_mic"
        private const val ASKED_CONTACTS = "asked_contacts"
        private const val ASKED_NOTIFICATIONS = "asked_notifications"
        const val PREFS_NAME = "maya_prefs"
        const val KEY_API = "sarvam_api_key"
        const val KEY_TRUSTED_CONTACTS = "trusted_contacts"
        const val KEY_MASCOT_BORDERLESS = "mascot_borderless"
        const val KEY_MASCOT_LEFT = "mascot_left"
        const val KEY_WAKE_WORD = "wake_word_enabled"
        const val KEY_VOICE_WAKE_CUE = "voice_wake_cue"
        const val KEY_EXTRA_SENSITIVE_APPS = "extra_sensitive_apps"
        const val KEY_REPLY_LANGUAGE = "reply_language"
        const val KEY_SETUP_SKIPPED = "setup_skipped_optional"
        const val KEY_AWAITING_A11Y = "awaiting_a11y_return"
        const val EXTRA_FROM_A11Y_ENABLED = "extra_from_a11y_enabled"
        const val EXTRA_FROM_ASSIST_DISABLED = app.maya.agent.service.AssistTriggerActivity.EXTRA_FROM_ASSIST_DISABLED
        private const val SETUP_POLL_MS = 1000L
    }
}
