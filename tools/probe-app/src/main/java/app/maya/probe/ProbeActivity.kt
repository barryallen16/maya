package app.maya.probe

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Minimal launcher: instructions plus shortcuts to enable the accessibility service and IME. */
class ProbeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(32), dp(24), dp(16))
        }
        layout.addView(
            TextView(this).apply {
                text = "Probe app: enable the accessibility service and the Maya probe input method, " +
                    "then drive captures with adb broadcasts."
                textSize = 16f
            }
        )
        layout.addView(button("Enable accessibility service", Settings.ACTION_ACCESSIBILITY_SETTINGS))
        layout.addView(button("Enable input method", Settings.ACTION_INPUT_METHOD_SETTINGS))
        setContentView(layout)
    }

    private fun button(label: String, action: String): Button =
        Button(this).apply {
            text = label
            setOnClickListener { startActivity(Intent(action)) }
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
