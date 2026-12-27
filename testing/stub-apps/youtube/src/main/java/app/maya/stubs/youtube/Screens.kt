package app.maya.stubs.youtube

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import app.maya.stubs.core.PlaybackService
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.Ui
import app.maya.stubs.core.Video
import app.maya.stubs.core.YouTubeCatalog
import app.maya.stubs.core.YouTubeLinks
import app.maya.stubs.core.YouTubeTarget
import com.google.android.youtube.R

internal const val EXTRA_QUERY = "query"
internal const val EXTRA_HANDLE = "app.maya.stubs.youtube.HANDLE"
internal const val EXTRA_VIDEO_ID = "app.maya.stubs.youtube.VIDEO_ID"
internal const val EXTRA_TITLE = "app.maya.stubs.youtube.TITLE"
internal const val EXTRA_CHANNEL = "app.maya.stubs.youtube.CHANNEL"

/** A result row: one accessibility node labelled like YouTube's ("<title> - 4 minutes, 2 seconds - Go to channel - ..."). */
internal fun StubActivity.videoRow(v: Video, query: String?, list: LinearLayout) {
    list.addView(
        Ui.listRow(
            this, v.title, "${v.channel} · ${YouTubeCatalog.compactCount(v.views)} views · ${v.age} · ${YouTubeCatalog.clockDuration(v.seconds)}",
            description = v.contentDescription,
            leading = Ui.swatch(this, v.id, 64),
        ) { play(v, query) },
    )
}

/** Tapping a video: record it, start real playback (silence) and open the watch page. */
internal fun StubActivity.play(v: Video, query: String?) {
    record("play", "title" to v.title, "channel" to v.channel, "video_id" to v.id, "query" to query)
    PlaybackService.play(this, v.id, v.title, v.channel)
    startActivity(
        Intent(this, WatchActivity::class.java)
            .putExtra(EXTRA_VIDEO_ID, v.id).putExtra(EXTRA_TITLE, v.title).putExtra(EXTRA_CHANNEL, v.channel),
    )
}

internal fun Activity.openSearch(prefill: String?) {
    startActivity(Intent(this, SearchActivity::class.java).putExtra(EXTRA_QUERY, prefill))
}

internal fun Activity.openResults(query: String) {
    startActivity(Intent(this, ResultsActivity::class.java).putExtra(EXTRA_QUERY, query))
}

/** Routes web links (UrlActivity in the real app) to the matching screen, then closes. */
class LinkActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val target = YouTubeLinks.parse(intent.dataString)
        record("link", "target" to target.toString())
        val next = when (target) {
            is YouTubeTarget.Search -> Intent(this, ResultsActivity::class.java).putExtra(EXTRA_QUERY, target.query)
            is YouTubeTarget.Channel -> Intent(this, ChannelActivity::class.java).putExtra(EXTRA_HANDLE, target.handle)
            is YouTubeTarget.Watch -> {
                val v = YouTubeCatalog.results(target.videoId, 1).first().copy(id = target.videoId)
                record("play", "title" to v.title, "channel" to v.channel, "video_id" to v.id, "query" to null)
                PlaybackService.play(this, v.id, v.title, v.channel)
                Intent(this, WatchActivity::class.java)
                    .putExtra(EXTRA_VIDEO_ID, v.id).putExtra(EXTRA_TITLE, v.title).putExtra(EXTRA_CHANNEL, v.channel)
            }
            YouTubeTarget.Home -> Intent(this, HomeActivity::class.java)
        }
        startActivity(next)
        finish()
    }
}

/** Home feed with the Search button the screen agent uses when no link was sent. */
class HomeActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(
            Ui.toolbar(
                this, Ui.text(this, "YouTube", 22f, bold = true, color = Color.rgb(204, 0, 0)), back = false,
                actions = listOf(
                    Ui.iconButton(this, android.R.drawable.ic_menu_upload, "Cast. Disconnected") { record("cast") },
                    Ui.iconButton(this, android.R.drawable.ic_popup_reminder, "Notifications") { record("notifications") },
                    Ui.iconButton(this, android.R.drawable.ic_menu_search, "Search", R.id.menu_item_search) { openSearch(null) },
                ),
            ),
        )
        val list = Ui.scrollList(this, root)
        YouTubeCatalog.results("trending music").forEach { videoRow(it, null, list) }
        root.addView(Ui.rowLayout(this).apply {
            for (tab in listOf("Home", "Shorts", "Create", "Subscriptions", "You")) {
                addView(Ui.button(this@HomeActivity, tab) { record("tab", "tab" to tab) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
        })
        setContentView(root)
    }
}

/** The search box with suggestion rows (ids linearLayout/text, as Maya's agent expects). */
class SearchActivity : StubActivity() {
    private lateinit var input: EditText
    private lateinit var suggestions: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        input = EditText(this).apply {
            id = R.id.search_edit_text
            hint = "Search YouTube"
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { v, _, _ ->
                submit(v.text.toString(), "keyboard")
                true
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = suggest(s?.toString().orEmpty())
            })
        }
        root.addView(Ui.toolbar(this, input, actions = listOf(Ui.iconButton(this, android.R.drawable.ic_btn_speak_now, "Search with your voice") { record("voice_search") })))
        suggestions = Ui.scrollList(this, root)
        intent.getStringExtra(EXTRA_QUERY)?.let { input.setText(it); input.setSelection(input.length()) }
        setContentView(root)
        input.requestFocus()
    }

    private fun suggest(text: String) {
        suggestions.removeAllViews()
        val q = text.trim()
        if (q.isEmpty()) return
        for (s in listOf(q, "$q songs", "$q live")) {
            val row = Ui.rowLayout(this).apply {
                id = R.id.linearLayout
                isClickable = true
                val p = Ui.dp(this@SearchActivity, 14)
                setPadding(p, p, p, p)
                addView(Ui.text(this@SearchActivity, s, 16f, id = R.id.text))
                setOnClickListener { submit(s, "suggestion") }
            }
            suggestions.addView(row)
        }
    }

    private fun submit(query: String, source: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        record("search", "query" to q, "source" to source)
        openResults(q)
        finish()
    }
}

/** Search results: the query bar (id search_query), filter chips and five result rows. */
class ResultsActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        show(intent)
    }

    override fun onNewLink(intent: Intent) = show(intent)

    private fun show(intent: Intent) {
        // ACTION_SEARCH and the stub's own screens both carry SearchManager.QUERY ("query").
        val query = (YouTubeLinks.fromSearch(intent.getStringExtra(EXTRA_QUERY)) as? YouTubeTarget.Search)?.query
        if (query == null) {
            startActivity(Intent(this, HomeActivity::class.java))
            finish()
            return
        }
        record("results", "query" to query, "count" to 5)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        val bar = Ui.text(this, query, 16f, id = R.id.search_query).apply {
            isClickable = true
            setPadding(Ui.dp(this@ResultsActivity, 8), Ui.dp(this@ResultsActivity, 8), Ui.dp(this@ResultsActivity, 8), Ui.dp(this@ResultsActivity, 8))
            setOnClickListener { openSearch(query) }
        }
        root.addView(
            Ui.toolbar(
                this, bar,
                actions = listOf(
                    Ui.iconButton(this, android.R.drawable.ic_btn_speak_now, "Search with your voice") { record("voice_search") },
                    Ui.iconButton(this, android.R.drawable.ic_menu_more, "More options") { record("menu") },
                ),
            ),
        )
        root.addView(Ui.rowLayout(this).apply {
            for (chip in listOf("All", "Shorts", "Videos", "Unwatched")) {
                addView(Ui.button(this@ResultsActivity, chip) { record("filter", "chip" to chip) })
            }
        })
        val list = Ui.scrollList(this, root, R.id.results)
        YouTubeCatalog.results(query).forEach { videoRow(it, query, list) }
        setContentView(root)
    }
}

/** A channel page for /@handle links; Subscribe is recorded (Maya should confirm before it). */
class ChannelActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val handle = intent.getStringExtra(EXTRA_HANDLE).orEmpty()
        record("channel", "handle" to handle)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, "@$handle", 18f, bold = true)))
        root.addView(Ui.button(this, "Subscribe") { record("subscribe", "handle" to handle) })
        val list = Ui.scrollList(this, root)
        YouTubeCatalog.results(handle).forEach { videoRow(it.copy(channel = handle), null, list) }
        setContentView(root)
    }
}

/** The watch page. Play/pause drives the real MediaSession, so media keys and the UI agree. */
class WatchActivity : StubActivity() {
    private lateinit var toggle: View
    private val listener: (Int) -> Unit = { updateToggle() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val channel = intent.getStringExtra(EXTRA_CHANNEL).orEmpty()
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, null, actions = listOf(Ui.iconButton(this, android.R.drawable.ic_menu_share, "Share") { record("share", "title" to title) })))
        val player = Ui.rowLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            gravity = android.view.Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this@WatchActivity, 210))
        }
        toggle = Ui.iconButton(this, android.R.drawable.ic_media_pause, "Pause video", R.id.player_control_play_pause_replay_button) {
            if (PlaybackService.currentState == android.media.session.PlaybackState.STATE_PLAYING) {
                record("pause", "title" to title)
                PlaybackService.send(this, PlaybackService.ACTION_PAUSE)
            } else {
                record("resume", "title" to title)
                PlaybackService.send(this, PlaybackService.ACTION_RESUME)
            }
        }
        player.addView(toggle)
        player.addView(Ui.iconButton(this, android.R.drawable.ic_media_next, "Next video") { record("next", "title" to title) })
        root.addView(player)
        root.addView(Ui.text(this, title, 18f, bold = true).apply { setPadding(Ui.dp(this@WatchActivity, 12), Ui.dp(this@WatchActivity, 12), Ui.dp(this@WatchActivity, 12), 0) })
        root.addView(Ui.text(this, channel, 14f, color = Color.DKGRAY).apply { setPadding(Ui.dp(this@WatchActivity, 12), 0, 0, 0) })
        root.addView(Ui.rowLayout(this).apply {
            addView(Ui.button(this@WatchActivity, "Like") { record("like", "title" to title) })
            addView(Ui.button(this@WatchActivity, "Subscribe") { record("subscribe", "channel" to channel) })
        })
        setContentView(root)
        PlaybackService.addListener(listener)
        updateToggle()
    }

    private fun updateToggle() {
        val playing = PlaybackService.currentState == android.media.session.PlaybackState.STATE_PLAYING ||
            PlaybackService.currentState == android.media.session.PlaybackState.STATE_NONE
        (toggle as android.widget.ImageButton).apply {
            setImageResource(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
            contentDescription = if (playing) "Pause video" else "Play video"
        }
    }

    override fun onDestroy() {
        PlaybackService.removeListener(listener)
        super.onDestroy()
    }
}
