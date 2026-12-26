package app.maya.stubs.whatsapp

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.Ui

/** The outgoing-call screen. No call is placed; "End call" records call_ended and closes. */
class CallActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val phone = intent.getStringExtra(EXTRA_PHONE).orEmpty()
        val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
        val kind = intent.getStringExtra(EXTRA_KIND) ?: "voice"
        val root = Ui.column(this).apply {
            setBackgroundColor(Color.rgb(17, 27, 33))
            gravity = Gravity.CENTER_HORIZONTAL
            val p = Ui.dp(this@CallActivity, 24)
            setPadding(p, p * 2, p, p)
        }
        root.addView(Ui.text(this, "End-to-end encrypted", 13f, color = Color.LTGRAY))
        root.addView(Ui.text(this, name, 28f, bold = true, color = Color.WHITE).apply { setPadding(0, Ui.dp(this@CallActivity, 24), 0, 0) })
        root.addView(Ui.text(this, if (kind == "video") "WhatsApp video call · Calling…" else "Calling…", 16f, color = Color.LTGRAY))
        root.addView(android.view.View(this), LinearLayout.LayoutParams(1, 0, 1f))
        root.addView(Ui.rowLayout(this).apply {
            gravity = Gravity.CENTER
            addView(Ui.iconButton(this@CallActivity, android.R.drawable.ic_lock_silent_mode_off, "Speaker") { record("call_speaker", "phone" to phone) })
            addView(Ui.iconButton(this@CallActivity, android.R.drawable.ic_lock_silent_mode, "Mute") { record("call_mute", "phone" to phone) })
            addView(Ui.iconButton(this@CallActivity, android.R.drawable.ic_menu_close_clear_cancel, "End call") {
                record("call_ended", "phone" to phone, "kind" to kind)
                finish()
            })
        })
        setContentView(root)
    }

    companion object {
        const val EXTRA_PHONE = "app.maya.stubs.whatsapp.CALL_PHONE"
        const val EXTRA_NAME = "app.maya.stubs.whatsapp.CALL_NAME"
        const val EXTRA_KIND = "app.maya.stubs.whatsapp.CALL_KIND"
    }
}
