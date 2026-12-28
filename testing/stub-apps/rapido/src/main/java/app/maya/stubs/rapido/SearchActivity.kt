package app.maya.stubs.rapido

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import app.maya.stubs.core.RecyclerList
import app.maya.stubs.core.RideCatalog
import app.maya.stubs.core.RidePlace
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.StubConfig
import app.maya.stubs.core.Ui
import com.rapido.passenger.R

/**
 * The location search: the pickup field (#pickup_text) above the drop field (#drop_text). With
 * fewer than three characters the list shows saved places (Home, Work) and recent places; from
 * three characters on it shows matching places from the catalog. Choosing a drop opens the ride
 * options; while the pickup is unknown it asks for the pickup first.
 */
class SearchActivity : StubActivity() {
    private enum class Field(val key: String) { PICKUP("pickup"), DROP("drop") }

    private lateinit var pickupField: EditText
    private lateinit var dropField: EditText
    private lateinit var list: RecyclerList
    private lateinit var error: TextView
    private var active = Field.DROP
    private var programmatic = false
    /** A drop chosen while the pickup was unknown; the ride options open once a pickup is set. */
    private var pendingDrop: RidePlace? = null
    private var vehicle: String? = null
    private var lastSearch: Pair<Field, String>? = null
    private val handler = Handler(Looper.getMainLooper())
    private var pendingRender: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vehicle = intent.getStringExtra(EXTRA_VEHICLE)
        pendingDrop = intent.getStringExtra(EXTRA_DROP)?.let { RideCatalog.byName(it) }
        active = if (intent.getStringExtra(EXTRA_FOCUS) == "pickup") Field.PICKUP else Field.DROP
        build()
        if (pendingDrop != null && Rides.pickup(this) == null) showError(PICKUP_FIRST)
        field(active).requestFocus()
        render(active)
    }

    override fun onDestroy() {
        pendingRender?.let { handler.removeCallbacks(it) }
        super.onDestroy()
    }

    private fun field(f: Field): EditText = if (f == Field.PICKUP) pickupField else dropField

    private fun build() {
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, "Plan your ride", 18f, bold = true)))
        val pickup = Rides.pickup(this)
        pickupField = input(R.id.pickup_text, if (pickup == null) HomeActivity.FETCHING else "Enter pickup location", Field.PICKUP)
        dropField = input(R.id.drop_text, Switches.entryText(this), Field.DROP)
        setText(pickupField, pickup?.name.orEmpty())
        setText(dropField, pendingDrop?.name.orEmpty())
        val fields = Ui.column(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            val p = Ui.dp(this@SearchActivity, 16)
            setPadding(p, 0, p, Ui.dp(this@SearchActivity, 8))
            addView(Ui.rowLayout(this@SearchActivity).apply {
                addView(dot(this@SearchActivity, GREEN_DOT))
                addView(pickupField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
            addView(Ui.rowLayout(this@SearchActivity).apply {
                addView(dot(this@SearchActivity, RED_DOT))
                addView(dropField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
        root.addView(fields)
        error = pad(Ui.text(this, "", 14f, color = Color.rgb(200, 40, 40), id = R.id.search_error), this).apply { visibility = View.GONE }
        root.addView(error)
        root.addView(Ui.divider(this))
        list = RecyclerList(this).apply { id = R.id.suggestions }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun input(id: Int, hintText: String, f: Field): EditText = EditText(this).apply {
        this.id = id
        hint = hintText
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (programmatic) return
                active = f
                render(f)
            }
        })
        setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && !programmatic && active != f) {
                active = f
                render(f)
            }
        }
    }

    private fun setText(f: EditText, text: String) {
        programmatic = true
        f.setText(text)
        f.setSelection(f.length())
        programmatic = false
    }

    private fun showError(message: String) {
        error.text = message
        error.visibility = View.VISIBLE
    }

    /** Shows the list for what the field holds, after the autocomplete delay when one is set. */
    private fun render(f: Field) {
        pendingRender?.let { handler.removeCallbacks(it) }
        pendingRender = null
        val text = field(f).text.toString().trim()
        val untouched = f == Field.PICKUP && text.equals(Rides.pickup(this)?.name.orEmpty(), ignoreCase = true)
        if (text.length < RideCatalog.MIN_QUERY || untouched) {
            showDefaults(f)
            return
        }
        val delay = StubConfig.number(this, Switches.AUTOCOMPLETE_DELAY)
        if (delay <= 0) {
            showMatches(f, text)
            return
        }
        list.setRows(listOf { ProgressBar(this).apply { isIndeterminate = true; setPadding(0, Ui.dp(this@SearchActivity, 16), 0, Ui.dp(this@SearchActivity, 16)) } })
        val r = Runnable { if (field(f).text.toString().trim() == text) showMatches(f, text) }
        pendingRender = r
        handler.postDelayed(r, delay)
    }

    private fun header(title: String): () -> View = { section(this, title) }

    private fun row(f: Field, place: RidePlace, source: String, query: String?): () -> View = {
        placeRow(this, place, R.id.suggestion, if (f == Field.PICKUP) GREEN_DOT else Color.GRAY) { choose(f, place, source, query) }
    }

    private fun showDefaults(f: Field) {
        val rows = ArrayList<() -> View>()
        if (f == Field.PICKUP && !StubConfig.isOn(this, Switches.PICKUP_UNKNOWN)) {
            rows.add(row(f, RideCatalog.CURRENT_LOCATION, "current", null))
        }
        rows.add(header("SAVED PLACES"))
        RideCatalog.SAVED.forEach { rows.add(row(f, it, "saved", null)) }
        rows.add(header("RECENT"))
        RideCatalog.RECENT.forEach { rows.add(row(f, it, "recent", null)) }
        list.setRows(rows)
    }

    private fun showMatches(f: Field, query: String) {
        val results = RideCatalog.suggestions(query, includeSaved = true, similar = StubConfig.isOn(this, Switches.SIMILAR_PLACES))
        if (lastSearch != (f to query)) {
            lastSearch = f to query
            record("search", "query" to query, "field" to f.key, "results" to results.map { it.name })
        }
        list.setRows(results.map { row(f, it, "suggestion", query) })
    }

    private fun choose(f: Field, place: RidePlace, source: String, query: String?) {
        error.visibility = View.GONE
        when (f) {
            Field.PICKUP -> {
                Rides.setPickup(place)
                record("pickup_selected", "name" to place.name, "address" to place.address, "source" to source, "query" to query)
                setText(pickupField, place.name)
                val drop = pendingDrop
                if (drop != null) {
                    proceed(drop)
                    return
                }
                active = Field.DROP
                dropField.requestFocus()
                render(Field.DROP)
            }
            Field.DROP -> {
                record("drop_selected", "name" to place.name, "address" to place.address, "source" to source, "query" to query)
                setText(dropField, place.name)
                if (Rides.pickup(this) == null) {
                    pendingDrop = place
                    showError(PICKUP_FIRST)
                    record("pickup_required", "drop" to place.name)
                    active = Field.PICKUP
                    pickupField.requestFocus()
                    render(Field.PICKUP)
                    return
                }
                proceed(place)
            }
        }
    }

    private fun proceed(drop: RidePlace) {
        val pickup = Rides.pickup(this) ?: return
        if (RideCatalog.samePlace(pickup, drop)) {
            showError("Pickup and drop locations can't be the same")
            record("same_location", "pickup" to pickup.name, "drop" to drop.name)
            return
        }
        startActivity(Intent(this, RideOptionsActivity::class.java).putExtra(EXTRA_DROP, drop.name).putExtra(EXTRA_VEHICLE, vehicle))
        finish()
    }

    private companion object {
        const val PICKUP_FIRST = "Set your pickup location to see rides"
    }
}
