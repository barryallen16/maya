package app.maya.stubs.instagram

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.LinearLayout
import app.maya.stubs.core.InstagramLinks
import app.maya.stubs.core.InstagramTarget
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.Ui
import com.instagram.android.R

/**
 * Launcher and link target. Every open is an `intent` record; profile links also record
 * `profile` with the handle. The feed is static.
 */
class MainActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        route(intent)
    }

    override fun onNewLink(intent: Intent) = route(intent)

    private fun route(intent: Intent) {
        when (val t = InstagramLinks.parse(intent.dataString)) {
            is InstagramTarget.Profile -> profile(t.handle)
            InstagramTarget.Home -> feed()
        }
    }

    private fun feed() {
        record("open", "screen_shown" to "feed")
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, "Instagram", 22f, bold = true), back = false,
            actions = listOf(
                Ui.iconButton(this, android.R.drawable.star_off, "Notifications") { record("notifications") },
                Ui.iconButton(this, android.R.drawable.sym_action_chat, "Messenger") { record("direct") },
            )))
        val list = Ui.scrollList(this, root, R.id.feed)
        for (i in 1..4) {
            val who = "creator_$i"
            list.addView(Ui.listRow(this, who, "Photo by $who · Liked by friends", description = "Photo by $who", leading = Ui.swatch(this, who, 56)) {
                record("open_post", "author" to who)
            })
        }
        root.addView(tabs())
        setContentView(root)
    }

    private fun profile(handle: String) {
        record("profile", "handle" to handle)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, handle, 20f, bold = true, id = R.id.profile_header)))
        root.addView(Ui.text(this, "120 posts · 4,512 followers · 310 following", 14f).apply { setPadding(Ui.dp(this@MainActivity, 16), 0, 0, 0) })
        root.addView(Ui.rowLayout(this).apply {
            addView(Ui.button(this@MainActivity, "Follow") { record("follow", "handle" to handle) })
            addView(Ui.button(this@MainActivity, "Message") { record("message_button", "handle" to handle) })
        })
        root.addView(android.view.View(this), LinearLayout.LayoutParams(1, 0, 1f))
        root.addView(tabs())
        setContentView(root)
    }

    private fun tabs(): LinearLayout = Ui.rowLayout(this).apply {
        for ((desc, icon) in listOf("Home" to android.R.drawable.ic_menu_view, "Search and explore" to android.R.drawable.ic_menu_search,
            "Reels" to android.R.drawable.ic_media_play, "Profile" to android.R.drawable.ic_menu_myplaces)) {
            addView(Ui.iconButton(this@MainActivity, icon, desc) { record("tab", "tab" to desc) }, LinearLayout.LayoutParams(0, Ui.dp(this@MainActivity, 48), 1f))
        }
    }
}
