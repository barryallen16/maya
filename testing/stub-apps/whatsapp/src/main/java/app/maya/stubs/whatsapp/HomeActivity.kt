package app.maya.stubs.whatsapp

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.Ui
import app.maya.stubs.core.WhatsAppLinks
import com.whatsapp.R

/**
 * The chat list (launcher screen). Rows come from the phonebook, so the screen agent can open a
 * chat by name the way it does in the real app. With a pending text (a link with no number) the
 * list acts as WhatsApp's "Send to" picker.
 */
class HomeActivity : StubActivity() {
    private var pendingText: String? = null
    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private var people: List<Person> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingText = intent.getStringExtra(EXTRA_PENDING_TEXT)
        people = Contacts.all(this)
        buildUi()
    }

    override fun onNewLink(intent: Intent) {
        pendingText = intent.getStringExtra(EXTRA_PENDING_TEXT)
        people = Contacts.all(this)
        buildUi()
    }

    private fun buildUi() {
        val green = Color.rgb(0, 128, 105)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        val title = Ui.text(this, if (pendingText != null) "Send to…" else "WhatsApp", 22f, bold = true, color = green).apply {
            setPadding(Ui.dp(this@HomeActivity, 12), 0, 0, 0)
        }
        root.addView(
            Ui.toolbar(
                this, title, back = pendingText != null,
                actions = listOf(
                    Ui.iconButton(this, android.R.drawable.ic_menu_camera, "Camera") { record("camera") },
                    Ui.iconButton(this, android.R.drawable.ic_menu_search, "Search", R.id.menuitem_search) { search.requestFocus() },
                    Ui.iconButton(this, android.R.drawable.ic_menu_more, "More options") { record("menu") },
                ),
            ),
        )
        search = EditText(this).apply {
            id = R.id.search_input
            hint = "Search"
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = fillList(s?.toString().orEmpty())
            })
            setOnEditorActionListener { v, _, _ ->
                record("search", "query" to v.text.toString())
                true
            }
        }
        root.addView(search)
        list = Ui.scrollList(this, root)
        fillList("")
        val tabs = Ui.rowLayout(this).apply {
            for (tab in listOf("Chats", "Updates", "Communities", "Calls")) {
                addView(Ui.button(this@HomeActivity, tab) { record("tab", "tab" to tab) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
        }
        root.addView(tabs)
        setContentView(root)
    }

    private fun fillList(filter: String) {
        list.removeAllViews()
        val f = filter.trim().lowercase()
        val shown = people.filter { f.isEmpty() || it.name.lowercase().contains(f) || it.number.contains(f) }
        if (shown.isEmpty()) {
            list.addView(Ui.text(this, if (people.isEmpty()) "No chats yet" else "No results found for '$filter'", 15f, color = Color.DKGRAY).apply {
                setPadding(Ui.dp(this@HomeActivity, 16), Ui.dp(this@HomeActivity, 16), 0, 0)
            })
            return
        }
        for (p in shown) {
            val number = Contacts.international(p.number)
            list.addView(
                Ui.listRow(
                    this, p.name, WhatsAppLinks.displayNumber(number),
                    leading = Ui.swatch(this, number, 48, round = true),
                    titleId = R.id.conversations_row_contact_name,
                ) { openChat(p, number) },
            )
        }
    }

    private fun openChat(p: Person, number: String) {
        record("open_chat", "phone" to number, "contact" to p.name)
        startActivity(
            Intent(this, ChatActivity::class.java)
                .putExtra(ChatActivity.EXTRA_PHONE, number)
                .putExtra(ChatActivity.EXTRA_TEXT, pendingText),
        )
        pendingText = null
    }

    companion object {
        const val EXTRA_PENDING_TEXT = "app.maya.stubs.whatsapp.PENDING_TEXT"
    }
}
