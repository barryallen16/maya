package app.maya.stubs.whatsapp

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.Ui
import app.maya.stubs.core.WhatsAppLinks

/** Contact info: the dead end Maya's agent must avoid when it means to type a message. */
class ContactInfoActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val phone = intent.getStringExtra(CallActivity.EXTRA_PHONE).orEmpty()
        val name = intent.getStringExtra(CallActivity.EXTRA_NAME).orEmpty()
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, "Contact info", 20f, bold = true)))
        root.addView(Ui.swatch(this, phone, 96, round = true).apply { (layoutParams as? android.widget.LinearLayout.LayoutParams)?.gravity = Gravity.CENTER_HORIZONTAL })
        root.addView(Ui.text(this, name, 24f, bold = true).apply { gravity = Gravity.CENTER })
        root.addView(Ui.text(this, WhatsAppLinks.displayNumber(phone), 16f, color = Color.DKGRAY).apply { gravity = Gravity.CENTER })
        setContentView(root)
    }
}
