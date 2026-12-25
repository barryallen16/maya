package app.maya.agent

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
        }

        val title = TextView(this).apply {
            text = "Maya"
            textSize = 28f
        }
        val subtitle = TextView(this).apply {
            text = "Sarvam-only voice and screen agent for Android."
            textSize = 14f
        }
        val keyInput = EditText(this).apply {
            hint = "Sarvam API key (from indus.sarvam.ai)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString(KEY_API, ""))
        }
        val saveButton = Button(this).apply {
            text = "Save key"
            setOnClickListener {
                prefs.edit().putString(KEY_API, keyInput.text.toString().trim()).apply()
                Toast.makeText(this@MainActivity, "Key saved locally", Toast.LENGTH_SHORT).show()
            }
        }
        val a11yButton = Button(this).apply {
            text = "Open Accessibility settings"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(keyInput)
        root.addView(saveButton)
        root.addView(a11yButton)
        setContentView(root)
    }

    companion object {
        const val PREFS_NAME = "maya_prefs"
        const val KEY_API = "sarvam_api_key"
    }
}
