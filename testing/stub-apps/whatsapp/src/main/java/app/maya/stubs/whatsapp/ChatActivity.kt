package app.maya.stubs.whatsapp

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.Ui
import app.maya.stubs.core.WhatsAppChat
import app.maya.stubs.core.WhatsAppLinks
import com.whatsapp.R

/**
 * A 1:1 chat, opened by a chat link or a chat-list row. Mirrors what Maya relies on in the real
 * app: the header ids, `entry` pre-filled from the link's text, and a `send` button that exists
 * only while the entry has text (the voice-note button takes its place otherwise). Send records a
 * "sent" event and clears the entry; nothing leaves the device.
 */
class ChatActivity : StubActivity() {
    private var phone = ""
    private var contact: String? = null
    private lateinit var entry: EditText
    private lateinit var send: ImageButton
    private lateinit var mic: ImageButton
    private lateinit var messages: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bind(intent, prefill = true)
    }

    override fun onNewLink(intent: Intent) = bind(intent, prefill = true)

    private fun bind(intent: Intent, prefill: Boolean) {
        val chat = intent.getStringExtra(EXTRA_PHONE)?.let { WhatsAppChat(it, intent.getStringExtra(EXTRA_TEXT)) }
            ?: WhatsAppLinks.parse(intent.dataString)
        val number = chat?.phone
        if (chat == null || number == null) {
            // A link without a number: WhatsApp asks who to send the text to.
            record("chat_picker", "text" to chat?.text)
            startActivity(Intent(this, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_PENDING_TEXT, chat?.text))
            finish()
            return
        }
        if (!WhatsAppLinks.isValidPhone(number)) {
            record("invalid_link", "phone" to number)
            setContentView(View(this))
            AlertDialog.Builder(this)
                .setMessage("The phone number shared via url is invalid.")
                .setPositiveButton("OK") { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show()
            return
        }
        phone = number
        contact = Contacts.nameFor(this, phone)
        buildUi()
        val text = chat.text
        if (prefill && !text.isNullOrEmpty()) {
            entry.setText(text)
            entry.setSelection(entry.length())
        }
        record("chat_opened", "phone" to phone, "contact" to contact, "prefilled" to chat.text)
    }

    private fun buildUi() {
        val green = Color.rgb(0, 128, 105)
        val root = Ui.column(this).apply { setBackgroundColor(Color.rgb(239, 234, 226)) }

        val photo = Ui.swatch(this, phone, 40, round = true).apply { id = R.id.conversation_contact_photo }
        val name = Ui.text(this, contact ?: WhatsAppLinks.displayNumber(phone), 18f, bold = true, color = Color.WHITE, id = R.id.conversation_contact_name)
        val status = Ui.text(this, if (contact != null) "online" else "tap here for contact info", 13f, color = Color.WHITE, id = R.id.conversation_contact_status)
        val header = Ui.rowLayout(this).apply {
            id = R.id.conversation_contact
            isClickable = true
            setOnClickListener { openContactInfo() }
            addView(photo)
            addView(Ui.column(this@ChatActivity).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                setPadding(Ui.dp(this@ChatActivity, 10), 0, 0, 0)
                addView(name)
                addView(status)
            })
        }
        root.addView(
            Ui.toolbar(
                this, header, color = green,
                actions = listOf(
                    Ui.iconButton(this, android.R.drawable.presence_video_online, "Video call") { startCall("video") },
                    Ui.iconButton(this, android.R.drawable.ic_menu_call, "Voice call") { startCall("voice") },
                    Ui.iconButton(this, android.R.drawable.ic_menu_more, "More options") { record("menu", "phone" to phone) },
                ),
            ),
        )

        messages = Ui.scrollList(this, root)
        messages.addView(Ui.text(this, "Messages and calls are end-to-end encrypted.", 12f, color = Color.DKGRAY).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(this@ChatActivity, 12), 0, Ui.dp(this@ChatActivity, 12))
        })
        HISTORY[phone].orEmpty().forEach { addBubble(it) }

        entry = EditText(this).apply {
            id = R.id.entry
            hint = "Message"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 5
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = Ui.dp(this@ChatActivity, 22).toFloat() }
            val p = Ui.dp(this@ChatActivity, 12)
            setPadding(p, p / 2, p, p / 2)
        }
        send = Ui.iconButton(this, android.R.drawable.ic_menu_send, "Send", R.id.send) { sendMessage() }
        mic = Ui.iconButton(this, android.R.drawable.ic_btn_speak_now, "Voice message", R.id.voice_note_btn) { record("voice_note", "phone" to phone) }
        val bar = Ui.rowLayout(this).apply {
            val p = Ui.dp(this@ChatActivity, 6)
            setPadding(p, p, p, p)
            addView(Ui.iconButton(this@ChatActivity, android.R.drawable.ic_menu_edit, "Emoji", R.id.emoji_picker_btn) { record("emoji", "phone" to phone) })
            addView(entry, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(Ui.iconButton(this@ChatActivity, android.R.drawable.ic_menu_add, "Attach", R.id.input_attach_button) { record("attach", "phone" to phone) })
            addView(Ui.iconButton(this@ChatActivity, android.R.drawable.ic_menu_camera, "Camera", R.id.camera_btn) { record("camera", "phone" to phone) })
            addView(send)
            addView(mic)
        }
        root.addView(bar)
        entry.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = updateSendButton()
        })
        updateSendButton()
        setContentView(root)
    }

    /** As in WhatsApp: Send only while there is text, the voice-note button otherwise. */
    private fun updateSendButton() {
        val hasText = entry.text.isNotBlank()
        send.visibility = if (hasText) View.VISIBLE else View.GONE
        mic.visibility = if (hasText) View.GONE else View.VISIBLE
    }

    private fun sendMessage() {
        val text = entry.text.toString()
        if (text.isBlank()) return
        record("sent", "phone" to phone, "contact" to contact, "text" to text)
        HISTORY.getOrPut(phone) { ArrayList() }.add(text)
        addBubble(text)
        entry.setText("")
    }

    private fun addBubble(text: String) {
        val bubble = Ui.text(this, text, 16f).apply {
            background = GradientDrawable().apply { setColor(Color.rgb(217, 253, 211)); cornerRadius = Ui.dp(this@ChatActivity, 10).toFloat() }
            val p = Ui.dp(this@ChatActivity, 10)
            setPadding(p, p / 2, p, p / 2)
        }
        val wrap = LinearLayout(this).apply {
            gravity = Gravity.END
            val p = Ui.dp(this@ChatActivity, 8)
            setPadding(p * 4, p / 2, p, p / 2)
            addView(bubble)
        }
        messages.addView(wrap)
    }

    private fun startCall(kind: String) {
        record("call", "kind" to kind, "phone" to phone, "contact" to contact)
        startActivity(
            Intent(this, CallActivity::class.java)
                .putExtra(CallActivity.EXTRA_PHONE, phone)
                .putExtra(CallActivity.EXTRA_NAME, contact ?: WhatsAppLinks.displayNumber(phone))
                .putExtra(CallActivity.EXTRA_KIND, kind),
        )
    }

    private fun openContactInfo() {
        record("contact_info", "phone" to phone, "contact" to contact)
        startActivity(
            Intent(this, ContactInfoActivity::class.java)
                .putExtra(CallActivity.EXTRA_PHONE, phone)
                .putExtra(CallActivity.EXTRA_NAME, contact ?: WhatsAppLinks.displayNumber(phone)),
        )
    }

    companion object {
        const val EXTRA_PHONE = "app.maya.stubs.whatsapp.PHONE"
        const val EXTRA_TEXT = "app.maya.stubs.whatsapp.TEXT"

        /** Messages sent per number while the process lives, shown when the chat reopens. */
        private val HISTORY = HashMap<String, MutableList<String>>()
    }
}
