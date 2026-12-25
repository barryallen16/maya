package app.maya.agent

import android.Manifest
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
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.maya.agent.service.MayaService
import java.lang.ref.WeakReference

class MainActivity : Activity() {
    private lateinit var readinessText: TextView
    private lateinit var setupTitleText: TextView
    private lateinit var setupToggleText: TextView
    private lateinit var setupDetailsView: LinearLayout
    private lateinit var keyStateText: TextView
    private lateinit var a11yStateText: TextView
    private lateinit var micStateText: TextView
    private lateinit var statusText: TextView
    private lateinit var keyInput: EditText
    private lateinit var trustedInput: EditText
    private lateinit var taskInput: EditText
    private var userToggledSetup = false

    private val easeOut = PathInterpolator(0.23f, 1f, 0.32f, 1f)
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
        val divider = getColor(R.color.maya_divider)
        val surfaceHi = getColor(R.color.maya_surface_hi)
        val cream = getColor(R.color.maya_cream)
        val creamBtn = getColor(R.color.maya_cream_btn)
        val pink = getColor(R.color.maya_pink)
        val muted = getColor(R.color.maya_muted)
        val ink = getColor(R.color.maya_ink)

        applySystemBars(bg)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(30), dp(22), dp(32))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val borderlessNow = prefs.getBoolean(KEY_MASCOT_BORDERLESS, false)
        val logo = ImageView(this).apply {
            setImageResource(if (borderlessNow) R.drawable.maya_mascot_noborder else R.drawable.maya_mascot)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Maya"
            layoutParams = LinearLayout.LayoutParams(dp(60), dp(60)).apply {
                marginEnd = dp(14)
            }
        }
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
            text = "Voice agent for everyday phone tasks."
            textSize = 14f
            typeface = fontBody
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(muted)
        }
        titleCol.addView(title)
        titleCol.addView(tagline)
        header.addView(logo)
        header.addView(titleCol)

        val languages = TextView(this).apply {
            text = "English, Telugu, Hindi, Tamil, and mixed speech."
            textSize = 13f
            typeface = fontBody
            setTextColor(muted)
            setPadding(0, dp(12), 0, dp(10))
        }

        readinessText = TextView(this).apply {
            textSize = 13f
            typeface = fontBodyMedium
            setTextColor(cream)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), pink)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        root.addView(header)
        root.addView(languages)
        root.addView(readinessText)
        root.addView(hairline(divider, top = 20, bottom = 18))

        val isReadyNow = prefs.getString(KEY_API, "").orEmpty().trim().isNotEmpty() &&
            MayaService.instance != null &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        setupDetailsView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (isReadyNow) View.GONE else View.VISIBLE
        }
        val setupDetails = setupDetailsView
        setupToggleText = TextView(this).apply {
            text = if (isReadyNow) "Edit" else "Hide"
            textSize = 13f
            typeface = fontLabel
            setTextColor(pink)
            setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener {
                userToggledSetup = true
                val show = setupDetails.visibility != View.VISIBLE
                setupDetails.visibility = if (show) View.VISIBLE else View.GONE
                text = if (show) "Hide" else "Edit"
            }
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
            setPadding(0, 0, 0, dp(6))
            addView(setupTitleText)
            addView(setupToggleText)
        }

        keyStateText = stateBadge(muted)
        setupDetails.addView(labeledStateRow("1. Sarvam API key", keyStateText, cream, topMargin = 8))
        keyInput = styledInput(
            hintText = "Paste key from indus.sarvam.ai",
            initial = prefs.getString(KEY_API, "").orEmpty(),
            bgColor = surface,
            strokeColor = divider,
            textColor = cream,
            hintColor = muted,
            password = true,
        )
        setupDetails.addView(keyInput)
        setupDetails.addView(
            styledButton("Save key", creamBtn, ink, rippleColor = bg, topMargin = 10) {
                prefs.edit().putString(KEY_API, keyInput.text.toString().trim()).apply()
                refreshStatus()
                Toast.makeText(this@MainActivity, "Key saved on device", Toast.LENGTH_SHORT).show()
            },
        )

        a11yStateText = stateBadge(muted)
        setupDetails.addView(labeledStateRow("2. Accessibility service", a11yStateText, cream, topMargin = 18))
        setupDetails.addView(
            styledButton("Open Accessibility settings", surfaceHi, cream, rippleColor = cream, topMargin = 4) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
        )

        micStateText = stateBadge(muted)
        setupDetails.addView(labeledStateRow("3. Microphone access", micStateText, cream, topMargin = 18))
        setupDetails.addView(
            styledButton("Allow microphone", surfaceHi, cream, rippleColor = cream, topMargin = 4) {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
                } else {
                    Toast.makeText(this@MainActivity, "Microphone already allowed", Toast.LENGTH_SHORT).show()
                }
            },
        )

        val runSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        runSection.addView(sectionHeading("Try a task", cream))
        statusText = TextView(this).apply {
            text = "Tap the floating mascot to speak, or type below."
            textSize = 13f
            typeface = fontBodyMedium
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(muted)
            setPadding(0, 0, 0, dp(10))
        }
        taskInput = styledInput(
            hintText = "Example: set timer for 2 minutes",
            initial = "",
            bgColor = surface,
            strokeColor = divider,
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
                topMargin = dp(10)
            }
        }
        val runButton = styledButton("Run", creamBtn, ink, rippleColor = bg, topMargin = 0) {
            val service = MayaService.instance
            if (service == null) {
                statusText.text = "Turn on Maya in Accessibility settings first."
                refreshStatus()
                return@styledButton
            }
            val goal = taskInput.text.toString().trim()
            if (goal.isEmpty()) {
                statusText.text = "Enter a task first."
                return@styledButton
            }
            statusText.text = "running..."
            val statusRef = WeakReference(statusText)
            service.runTask(goal) { result ->
                statusRef.get()?.text = "${result.status} (${result.steps} steps): ${result.summary}"
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                marginEnd = dp(10)
            }
        }
        val stopButton = styledButton("Stop", surfaceHi, cream, rippleColor = cream, topMargin = 0) {
            MayaService.instance?.stopTask()
            statusText.text = "stopped"
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(48))
        }
        actionRow.addView(runButton)
        actionRow.addView(stopButton)
        runSection.addView(statusText)
        runSection.addView(taskInput)
        runSection.addView(actionRow)

        val trustedSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        trustedSection.addView(sectionHeading("Trusted WhatsApp contacts", cream))
        val trustedHelp = TextView(this).apply {
            text = "Exact saved chat names skip Allow on send. Payments and deletes always ask."
            textSize = 13f
            typeface = fontBody
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(muted)
            setPadding(0, 0, 0, dp(10))
        }
        trustedInput = styledInput(
            hintText = "Names separated by commas",
            initial = prefs.getString(KEY_TRUSTED_CONTACTS, "").orEmpty(),
            bgColor = surface,
            strokeColor = divider,
            textColor = cream,
            hintColor = muted,
            password = false,
        )
        trustedSection.addView(trustedHelp)
        trustedSection.addView(trustedInput)
        trustedSection.addView(
            styledButton("Save contacts", surfaceHi, cream, rippleColor = cream, topMargin = 10) {
                prefs.edit().putString(KEY_TRUSTED_CONTACTS, trustedInput.text.toString().trim()).apply()
                Toast.makeText(this@MainActivity, "Trusted contacts saved", Toast.LENGTH_SHORT).show()
            },
        )

        val mascotRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(2))
        }
        val mascotLabel = TextView(this).apply {
            text = "Mascot white border"
            textSize = 14f
            typeface = fontBodyMedium
            setTextColor(cream)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        var borderToggle: Button? = null
        borderToggle = styledButton(
            label = if (borderlessNow) "Off" else "On",
            bgColor = surfaceHi,
            textColor = cream,
            rippleColor = cream,
            topMargin = 0,
        ) {
            val nextBorderless = !prefs.getBoolean(KEY_MASCOT_BORDERLESS, false)
            prefs.edit().putBoolean(KEY_MASCOT_BORDERLESS, nextBorderless).apply()
            logo.setImageResource(if (nextBorderless) R.drawable.maya_mascot_noborder else R.drawable.maya_mascot)
            borderToggle?.text = if (nextBorderless) "Off" else "On"
            MayaService.instance?.setMascotBorderless(nextBorderless)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(48))
        }
        mascotRow.addView(mascotLabel)
        mascotRow.addView(borderToggle)

        val wakeNow = prefs.getBoolean(KEY_WAKE_WORD, false)
        val wakeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(2))
        }
        val wakeLabel = TextView(this).apply {
            text = "Hey Maya wake word"
            textSize = 14f
            typeface = fontBodyMedium
            setTextColor(cream)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        var wakeToggle: Button? = null
        wakeToggle = styledButton(
            label = if (wakeNow) "On" else "Off",
            bgColor = surfaceHi,
            textColor = cream,
            rippleColor = cream,
            topMargin = 0,
        ) {
            val nextWake = !prefs.getBoolean(KEY_WAKE_WORD, false)
            if (nextWake && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
                return@styledButton
            }
            prefs.edit().putBoolean(KEY_WAKE_WORD, nextWake).apply()
            wakeToggle?.text = if (nextWake) "On" else "Off"
            MayaService.instance?.setWakeWordEnabled(nextWake)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(48))
        }
        wakeRow.addView(wakeLabel)
        wakeRow.addView(wakeToggle)

        if (isReadyNow) {
            root.addView(runSection)
            root.addView(hairline(divider, top = 22, bottom = 18))
            root.addView(trustedSection)
            root.addView(hairline(divider, top = 22, bottom = 14))
            root.addView(mascotRow)
            root.addView(wakeRow)
            root.addView(hairline(divider, top = 14, bottom = 14))
            root.addView(setupHeader)
            root.addView(setupDetails)
        } else {
            root.addView(setupHeader)
            root.addView(setupDetails)
            root.addView(hairline(divider, top = 22, bottom = 18))
            root.addView(trustedSection)
            root.addView(hairline(divider, top = 22, bottom = 14))
            root.addView(mascotRow)
            root.addView(wakeRow)
            root.addView(hairline(divider, top = 14, bottom = 18))
            root.addView(runSection)
        }

        val footer = TextView(this).apply {
            text = "Sarvam AI only. Volume Down stops Maya immediately."
            textSize = 12f
            typeface = fontBody
            setTextColor(muted)
            setPadding(0, dp(22), 0, 0)
        }
        root.addView(footer)

        scroll.addView(root)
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
        if (requestCode == REQ_MIC) refreshStatus()
    }

    private fun refreshStatus() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hasKey = prefs.getString(KEY_API, "").orEmpty().trim().isNotEmpty()
        val hasA11y = MayaService.instance != null
        val hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        val electric = getColor(R.color.maya_cream_btn)
        val pink = getColor(R.color.maya_pink)

        keyStateText.text = if (hasKey) "SAVED" else "NEEDED"
        keyStateText.setTextColor(if (hasKey) electric else pink)

        a11yStateText.text = if (hasA11y) "ON" else "OFF"
        a11yStateText.setTextColor(if (hasA11y) electric else pink)

        micStateText.text = if (hasMic) "ALLOWED" else "NEEDED"
        micStateText.setTextColor(if (hasMic) electric else pink)

        val allReady = hasKey && hasA11y && hasMic
        setupTitleText.text = if (allReady) "Setup (3/3 ready)" else "Setup (3 steps)"
        if (!userToggledSetup && allReady) {
            setupDetailsView.visibility = View.GONE
            setupToggleText.text = "Edit"
        }

        readinessText.text = when {
            !hasKey -> "status: add Sarvam key"
            !hasA11y -> "status: turn on Accessibility"
            !hasMic -> "status: allow microphone"
            else -> "status: ready (tap mascot to talk)"
        }
    }

    @Suppress("DEPRECATION")
    private fun applySystemBars(color: Int) {
        window.statusBarColor = color
        window.navigationBarColor = color
    }

    private fun hairline(color: Int, top: Int, bottom: Int): View {
        return View(this).apply {
            setBackgroundColor(color)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1).coerceAtLeast(1),
            ).apply {
                topMargin = dp(top)
                bottomMargin = dp(bottom)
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
            setPadding(0, 0, 0, dp(6))
        }
    }

    private fun stateBadge(color: Int): TextView {
        return TextView(this).apply {
            textSize = 11f
            letterSpacing = 0.08f
            typeface = fontLabel
            setTextColor(color)
        }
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
        strokeColor: Int,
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
            minHeight = dp(48)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), strokeColor)
            }
            if (password) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun styledButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        rippleColor: Int,
        topMargin: Int,
        onClick: () -> Unit,
    ): Button {
        val shape = GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = dp(10).toFloat()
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
                dp(48),
            ).apply {
                this.topMargin = dp(topMargin)
            }
            setOnTouchListener { v, event ->
                if (!reducedMotion()) {
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN ->
                            v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(110L).setInterpolator(easeOut).start()
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                            v.animate().scaleX(1f).scaleY(1f).setDuration(140L).setInterpolator(easeOut).start()
                    }
                }
                false
            }
            setOnClickListener { onClick() }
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
        const val PREFS_NAME = "maya_prefs"
        const val KEY_API = "sarvam_api_key"
        const val KEY_TRUSTED_CONTACTS = "trusted_contacts"
        const val KEY_MASCOT_BORDERLESS = "mascot_borderless"
        const val KEY_WAKE_WORD = "wake_word_enabled"
    }
}
