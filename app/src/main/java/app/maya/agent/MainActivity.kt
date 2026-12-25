package app.maya.agent

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val bg = getColor(R.color.maya_bg)
        val surface = getColor(R.color.maya_surface)
        val surfaceHi = getColor(R.color.maya_surface_hi)
        val cream = getColor(R.color.maya_cream)
        val creamBtn = getColor(R.color.maya_cream_btn)
        val muted = getColor(R.color.maya_muted)
        val ink = getColor(R.color.maya_ink)

        window.statusBarColor = bg
        window.navigationBarColor = bg

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(28))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(20))
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.maya_mascot)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Maya logo"
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(64)).apply {
                marginEnd = dp(14)
            }
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val title = TextView(this).apply {
            text = "Maya"
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cream)
        }
        val subtitle = TextView(this).apply {
            text = "Voice and screen agent powered by Sarvam AI"
            textSize = 13f
            setTextColor(muted)
        }
        titleCol.addView(title)
        titleCol.addView(subtitle)
        header.addView(logo)
        header.addView(titleCol)

        val setupCard = card(surface)
        val setupLabel = sectionLabel("Setup", cream)
        val keyInput = styledInput(
            hintText = "Sarvam API key (from indus.sarvam.ai)",
            initial = prefs.getString(KEY_API, "").orEmpty(),
            bgColor = bg,
            strokeColor = surfaceHi,
            textColor = cream,
            hintColor = muted,
            password = true,
        )
        val saveButton = styledButton("Save key", creamBtn, ink, topMargin = 10) {
            prefs.edit().putString(KEY_API, keyInput.text.toString().trim()).apply()
            Toast.makeText(this@MainActivity, "Key saved locally", Toast.LENGTH_SHORT).show()
        }
        val a11yButton = styledButton("Open Accessibility settings", surfaceHi, cream, topMargin = 10) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        val micButton = styledButton("Grant mic permission", surfaceHi, cream, topMargin = 8) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            } else {
                Toast.makeText(this@MainActivity, "Mic already granted", Toast.LENGTH_SHORT).show()
            }
        }
        setupCard.addView(setupLabel)
        setupCard.addView(keyInput)
        setupCard.addView(saveButton)
        setupCard.addView(a11yButton)
        setupCard.addView(micButton)

        val safetyCard = card(surface)
        val safetyLabel = sectionLabel("Trusted WhatsApp contacts", cream)
        val trustedInput = styledInput(
            hintText = "Exact names, comma-separated",
            initial = prefs.getString(KEY_TRUSTED_CONTACTS, "").orEmpty(),
            bgColor = bg,
            strokeColor = surfaceHi,
            textColor = cream,
            hintColor = muted,
            password = false,
        )
        val saveTrustedButton = styledButton("Save trusted contacts", creamBtn, ink, topMargin = 10) {
            prefs.edit().putString(KEY_TRUSTED_CONTACTS, trustedInput.text.toString().trim()).apply()
            Toast.makeText(this@MainActivity, "Trusted contacts saved", Toast.LENGTH_SHORT).show()
        }
        safetyCard.addView(safetyLabel)
        safetyCard.addView(trustedInput)
        safetyCard.addView(saveTrustedButton)

        val runCard = card(surface)
        val runLabel = sectionLabel("Test task", cream)
        val statusText = TextView(this).apply {
            text = "Idle"
            textSize = 13f
            setTextColor(muted)
            setPadding(0, 0, 0, dp(10))
        }
        val taskInput = styledInput(
            hintText = "Task (e.g. Open Settings and tap Display)",
            initial = "",
            bgColor = bg,
            strokeColor = surfaceHi,
            textColor = cream,
            hintColor = muted,
            password = false,
        )
        val runRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(10)
            }
        }
        val runButton = styledButton("Run task", creamBtn, ink, topMargin = 0) {
            val service = MayaService.instance
            if (service == null) {
                statusText.text = "Enable Maya in Accessibility settings first"
                return@styledButton
            }
            val goal = taskInput.text.toString().trim()
            if (goal.isEmpty()) {
                statusText.text = "Enter a task first"
                return@styledButton
            }
            statusText.text = "Running..."
            val statusRef = WeakReference(statusText)
            service.runTask(goal) { result ->
                statusRef.get()?.text = "${result.status} (${result.steps} steps): ${result.summary}"
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                marginEnd = dp(8)
            }
        }
        val stopButton = styledButton("Stop", surfaceHi, cream, topMargin = 0) {
            MayaService.instance?.stopTask()
            statusText.text = "Stopped"
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(46))
        }
        runRow.addView(runButton)
        runRow.addView(stopButton)
        runCard.addView(runLabel)
        runCard.addView(statusText)
        runCard.addView(taskInput)
        runCard.addView(runRow)

        root.addView(header)
        root.addView(setupCard)
        root.addView(safetyCard)
        root.addView(runCard)
        scroll.addView(root)
        setContentView(scroll)
    }

    private fun card(bgColor: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(16).toFloat()
            }
            setPadding(dp(16), dp(14), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(14)
            }
        }
    }

    private fun sectionLabel(label: String, textColor: Int): TextView {
        return TextView(this).apply {
            text = label
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textColor)
            setPadding(0, 0, 0, dp(10))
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
            textSize = 14f
            setPadding(dp(12), dp(10), dp(12), dp(10))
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

    private fun styledButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        topMargin: Int,
        onClick: () -> Unit,
    ): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textColor)
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(46),
            ).apply {
                this.topMargin = dp(topMargin)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val REQ_MIC = 1001
        const val PREFS_NAME = "maya_prefs"
        const val KEY_API = "sarvam_api_key"
        const val KEY_TRUSTED_CONTACTS = "trusted_contacts"
    }
}
