package app.maya.stubs.maps

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import app.maya.stubs.core.MapsCatalog
import app.maya.stubs.core.MapsLinks
import app.maya.stubs.core.MapsTarget
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.Ui
import com.google.android.apps.maps.R

/**
 * The single Maps entry point (com.google.android.maps.MapsActivity in the real app):
 * google.navigation:q= starts "navigation" and records `navigate`; geo:0,0?q= and Maps web links
 * show places and record `search`; a bare launch shows the map with its search box.
 */
class MapActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        route(intent)
    }

    override fun onNewLink(intent: Intent) = route(intent)

    private fun route(intent: Intent) {
        when (val t = MapsLinks.parse(intent.dataString)) {
            is MapsTarget.Navigate -> navigate(t.destination, t.mode, "link")
            is MapsTarget.Search -> places(t.query, "link")
            is MapsTarget.Point -> {
                record("point", "lat" to t.lat, "lng" to t.lng)
                home("Dropped pin ${t.lat}, ${t.lng}")
            }
            MapsTarget.Home -> home(null)
        }
    }

    private fun home(banner: String?) {
        val root = Ui.column(this).apply { setBackgroundColor(Color.rgb(232, 240, 228)) }
        val box = EditText(this).apply {
            id = R.id.search_omnibox_text_box
            hint = "Search here"
            setSingleLine()
            setBackgroundColor(Color.WHITE)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { v, _, _ ->
                v.text.toString().trim().takeIf { it.isNotEmpty() }?.let { places(it, "keyboard") }
                true
            }
        }
        root.addView(Ui.toolbar(this, box, back = false, actions = listOf(Ui.iconButton(this, android.R.drawable.ic_btn_speak_now, "Voice search") { record("voice_search") })))
        root.addView(Ui.text(this, banner ?: "Map", 16f).apply { setPadding(Ui.dp(this@MapActivity, 16), Ui.dp(this@MapActivity, 16), 0, 0) })
        root.addView(android.view.View(this), LinearLayout.LayoutParams(1, 0, 1f))
        root.addView(Ui.rowLayout(this).apply {
            for (tab in listOf("Explore", "You", "Contribute")) {
                addView(Ui.button(this@MapActivity, tab) { record("tab", "tab" to tab) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
        })
        setContentView(root)
    }

    private fun places(query: String, source: String) {
        record("search", "query" to query, "source" to source)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, query, 18f, bold = true, id = R.id.search_omnibox_text_box)))
        val list = Ui.scrollList(this, root, R.id.results)
        for (p in MapsCatalog.results(query)) {
            list.addView(Ui.listRow(this, p.name, "${p.address} · ${p.km} km") {
                record("place_selected", "name" to p.name, "query" to query)
            })
            list.addView(Ui.button(this, "Directions", description = "Directions to ${p.name}") { navigate(p.name, null, "directions") })
        }
        setContentView(root)
    }

    private fun navigate(destination: String, mode: String?, source: String) {
        val route = MapsCatalog.route(destination)
        record("navigate", "destination" to destination, "mode" to mode, "source" to source)
        val root = Ui.column(this).apply { setBackgroundColor(Color.rgb(16, 94, 56)) }
        root.addView(Ui.text(this, "Head north", 26f, bold = true, color = Color.WHITE).apply { setPadding(Ui.dp(this@MapActivity, 16), Ui.dp(this@MapActivity, 24), 0, 0) })
        root.addView(Ui.text(this, "Navigating to $destination", 18f, color = Color.WHITE, id = R.id.destination).apply { setPadding(Ui.dp(this@MapActivity, 16), Ui.dp(this@MapActivity, 8), 0, 0) })
        root.addView(android.view.View(this), LinearLayout.LayoutParams(1, 0, 1f))
        root.addView(Ui.text(this, "${route.minutes} min · ${route.km} km", 20f, bold = true, color = Color.WHITE).apply { setPadding(Ui.dp(this@MapActivity, 16), 0, 0, Ui.dp(this@MapActivity, 8)) })
        root.addView(Ui.button(this, "Exit navigation", description = "Close navigation") {
            record("navigation_exit", "destination" to destination)
            home(null)
        })
        setContentView(root)
    }
}
