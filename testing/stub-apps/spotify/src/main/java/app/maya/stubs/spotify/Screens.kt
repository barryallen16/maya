package app.maya.stubs.spotify

import android.content.Intent
import android.graphics.Color
import android.media.session.PlaybackState
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import app.maya.stubs.core.PlaybackService
import app.maya.stubs.core.SpotifyCatalog
import app.maya.stubs.core.SpotifyLinks
import app.maya.stubs.core.SpotifyTarget
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.Track
import app.maya.stubs.core.Ui
import com.spotify.music.R

private const val EXTRA_QUERY = "app.maya.stubs.spotify.QUERY"

/** Home with a Search tab; the screen agent's route when no link was sent. */
class HomeActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, "Good evening", 22f, bold = true), back = false,
            actions = listOf(Ui.iconButton(this, android.R.drawable.ic_menu_recent_history, "What's New") { record("whats_new") })))
        val list = Ui.scrollList(this, root)
        for (mix in listOf("Daily Mix 1", "Liked Songs", "Tamil Hits", "Release Radar")) {
            list.addView(Ui.listRow(this, mix, "Playlist", leading = Ui.swatch(this, mix)) { record("open_playlist", "name" to mix) })
        }
        root.addView(Ui.rowLayout(this).apply {
            for (tab in listOf("Home", "Search", "Your Library", "Premium")) {
                addView(Ui.button(this@HomeActivity, tab) {
                    record("tab", "tab" to tab)
                    if (tab == "Search") startActivity(Intent(this@HomeActivity, SearchActivity::class.java))
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
        })
        setContentView(root)
    }
}

/**
 * Search: opened by open.spotify.com/search/<query> or from Home. Shows four tracks; tapping one
 * records "play" and starts real playback (silence) with a now-playing bar, as Spotify does.
 */
class SearchActivity : StubActivity() {
    private lateinit var input: EditText
    private lateinit var list: LinearLayout
    private lateinit var bar: LinearLayout
    private lateinit var barTitle: TextView
    private lateinit var toggle: ImageButton
    private val listener: (Int) -> Unit = { updateBar() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        input = EditText(this).apply {
            id = R.id.query
            hint = "What do you want to listen to?"
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { v, _, _ ->
                show(v.text.toString(), "keyboard")
                true
            }
        }
        root.addView(Ui.toolbar(this, input))
        list = Ui.scrollList(this, root, R.id.results)
        barTitle = Ui.text(this, "", 15f, bold = true)
        toggle = Ui.iconButton(this, android.R.drawable.ic_media_pause, "Pause", R.id.play_pause_button) {
            if (PlaybackService.currentState == PlaybackState.STATE_PLAYING) {
                record("pause")
                PlaybackService.send(this, PlaybackService.ACTION_PAUSE)
            } else {
                record("resume")
                PlaybackService.send(this, PlaybackService.ACTION_RESUME)
            }
        }
        bar = Ui.rowLayout(this).apply {
            id = R.id.now_playing_bar
            setBackgroundColor(Color.rgb(230, 230, 230))
            visibility = View.GONE
            addView(barTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(toggle)
        }
        root.addView(bar)
        setContentView(root)
        PlaybackService.addListener(listener)
        route(intent)
    }

    override fun onNewLink(intent: Intent) = route(intent)

    private fun route(intent: Intent) {
        val query = intent.getStringExtra(EXTRA_QUERY)
        when (val target = if (query != null) SpotifyTarget.Search(query) else SpotifyLinks.parse(intent.dataString)) {
            is SpotifyTarget.Search -> show(target.query, if (query != null) "app" else "link")
            is SpotifyTarget.Item -> {
                record("open_item", "kind" to target.kind, "id" to target.id)
                show(target.id, "link")
            }
            SpotifyTarget.Home -> if (intent.dataString != null) {
                startActivity(Intent(this, HomeActivity::class.java))
                finish()
            }
        }
    }

    private fun show(query: String, source: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        input.setText(q)
        record("search", "query" to q, "source" to source)
        list.removeAllViews()
        list.addView(Ui.text(this, "Songs", 18f, bold = true).apply { setPadding(Ui.dp(this@SearchActivity, 12), Ui.dp(this@SearchActivity, 8), 0, 0) })
        SpotifyCatalog.results(q).forEach { t ->
            list.addView(Ui.listRow(this, t.title, t.subtitle, leading = Ui.swatch(this, t.id)) { play(t, q) })
        }
    }

    private fun play(t: Track, query: String) {
        record("play", "title" to t.title, "artist" to t.artist, "track_id" to t.id, "query" to query)
        PlaybackService.play(this, t.id, t.title, t.artist)
        barTitle.text = "${t.title} • ${t.artist}"
        bar.visibility = View.VISIBLE
        updateBar()
    }

    private fun updateBar() {
        val playing = PlaybackService.currentState == PlaybackState.STATE_PLAYING || PlaybackService.currentState == PlaybackState.STATE_NONE
        toggle.setImageResource(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
        toggle.contentDescription = if (playing) "Pause" else "Play"
    }

    override fun onDestroy() {
        PlaybackService.removeListener(listener)
        super.onDestroy()
    }
}
