package app.maya.stubs.chennaione

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Switch
import android.widget.TextView
import app.maya.stubs.core.JourneyPlanner
import app.maya.stubs.core.JourneyRoute
import app.maya.stubs.core.RecyclerList
import app.maya.stubs.core.RideCatalog
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.StubConfig
import app.maya.stubs.core.Ui
import `in`.mobility.cumta.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The places the Favorites chips stand for. */
object JourneyPlannerPlaces {
    const val CURRENT = "Current location"
    const val HOME = "Mylapore"
    const val WORK = "Tidel Park"
}

/**
 * "Plan your journey": From (the current location unless changed) and To, each with place
 * suggestions from three characters on. Choosing the To place opens the Route Options. With the
 * `location_prompt` switch it first asks for the real location permission if it is not granted.
 */
class JourneySearchActivity : StubActivity() {
    private lateinit var fromField: EditText
    private lateinit var toField: EditText
    private lateinit var list: RecyclerList
    private var active: EditText? = null
    private var programmatic = false
    private var lastQuery: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, "Plan your journey", 18f, bold = true)))
        fromField = field(R.id.journey_from, "From")
        toField = field(R.id.journey_to, "Where are you going?")
        set(fromField, JourneyPlannerPlaces.CURRENT)
        root.addView(fromField)
        root.addView(toField)
        list = RecyclerList(this).apply { id = R.id.place_suggestions }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        toField.requestFocus()
        active = toField
        intent.getStringExtra(EXTRA_TO)?.let { to ->
            set(toField, to)
            openRoutes()
            return
        }
        if (savedInstanceState == null && StubConfig.isOn(this, Switches.LOCATION_PROMPT) &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            record("location_permission_requested")
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION) {
            record("location_permission", "granted" to (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED))
        }
    }

    private fun field(id: Int, hintText: String): EditText = EditText(this).apply {
        this.id = id
        hint = hintText
        setSingleLine()
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val m = Ui.dp(this@JourneySearchActivity, 12)
            setMargins(m, 0, m, 0)
        }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (programmatic) return
                active = this@apply
                suggest(s?.toString().orEmpty())
            }
        })
    }

    private fun set(f: EditText, text: String) {
        programmatic = true
        f.setText(text)
        f.setSelection(f.length())
        programmatic = false
    }

    private fun suggest(text: String) {
        val q = text.trim()
        if (q.length < RideCatalog.MIN_QUERY || q == JourneyPlannerPlaces.CURRENT) {
            list.setRows(emptyList())
            return
        }
        val results = RideCatalog.suggestions(q)
        if (q != lastQuery) {
            lastQuery = q
            record("place_search", "field" to if (active === fromField) "from" else "to", "query" to q, "results" to results.map { it.name })
        }
        list.setRows(results.map { p ->
            {
                Ui.listRow(this, p.name, p.address, id = R.id.place_row) {
                    val f = active ?: toField
                    set(f, p.name)
                    record("place_selected", "field" to if (f === fromField) "from" else "to", "name" to p.name)
                    list.setRows(emptyList())
                    if (f === fromField) {
                        active = toField
                        toField.requestFocus()
                    } else openRoutes()
                }
            }
        })
    }

    private fun openRoutes() {
        val from = fromField.text.toString().trim()
        val to = toField.text.toString().trim()
        if (from.isEmpty() || to.isEmpty()) return
        startActivity(Intent(this, RouteOptionsActivity::class.java).putExtra(RouteOptionsActivity.EXTRA_FROM, from).putExtra(RouteOptionsActivity.EXTRA_TO, to))
    }

    companion object {
        const val EXTRA_TO = "app.maya.stubs.chennaione.TO"
        private const val REQ_LOCATION = 7
    }
}

/**
 * Route Options, as in the listing: the from/to card, sort chips (Best route, Fewer transfers,
 * Less walking: the preferences The Hindu describes), "Choose modes" filters, then route rows
 * ("15.1km Trip", EARLIEST, "Starting in 5 mins", ₹57, leg chips). A route opens its details with
 * "Proceed to Pay", which shows the "Pay ₹N" sheet.
 */
class RouteOptionsActivity : StubActivity() {
    private var from = ""
    private var to = ""
    private var routes: List<JourneyRoute> = emptyList()
    private var sort = "Best route"
    private val modesOn = linkedMapOf("Bus Transit" to true, "Metro Transit" to true, "Local Train" to false)
    private lateinit var list: RecyclerList
    private lateinit var loading: View
    private lateinit var empty: TextView
    private val chips = LinkedHashMap<String, TextView>()
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        from = intent.getStringExtra(EXTRA_FROM).orEmpty()
        to = intent.getStringExtra(EXTRA_TO).orEmpty()
        routes = JourneyPlanner.routes(planText(from), planText(to)).map { it.copy(from = from, to = to) }
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.rowLayout(this).apply {
            val p = Ui.dp(this@RouteOptionsActivity, 8)
            setPadding(p, p, p, p)
            addView(View(this@RouteOptionsActivity), LinearLayout.LayoutParams(Ui.dp(this@RouteOptionsActivity, 48), 1))
            addView(Ui.text(this@RouteOptionsActivity, "Route Options", 16f, bold = true, color = Color.DKGRAY).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(Ui.iconButton(this@RouteOptionsActivity, android.R.drawable.ic_menu_close_clear_cancel, "Close", R.id.close_routes) { finish() })
        })
        root.addView(Ui.column(this).apply {
            background = rounded(Color.rgb(244, 244, 246), 12, this)
            val p = Ui.dp(this@RouteOptionsActivity, 12)
            setPadding(p, p, p, p)
            addView(Ui.text(this@RouteOptionsActivity, from, 15f, bold = true, id = R.id.route_from))
            addView(Ui.text(this@RouteOptionsActivity, "↘ $to", 15f, bold = true, id = R.id.route_to))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val m = Ui.dp(this@RouteOptionsActivity, 12)
            setMargins(m, 0, m, m / 2)
        })
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(Ui.rowLayout(this@RouteOptionsActivity).apply {
                setPadding(Ui.dp(this@RouteOptionsActivity, 12), 0, Ui.dp(this@RouteOptionsActivity, 12), 0)
                for ((label, id) in listOf("Best route" to R.id.sort_best, "Fewer transfers" to R.id.sort_transfers, "Less walking" to R.id.sort_walking)) {
                    addView(sortChip(label, id))
                }
                addView(sortChip("Filters", R.id.filters).apply { setOnClickListener { chooseModes() } })
            })
        })
        loading = Ui.column(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            id = R.id.routes_loading
            gravity = Gravity.CENTER
            val p = Ui.dp(this@RouteOptionsActivity, 24)
            setPadding(p, p, p, p)
            addView(ProgressBar(this@RouteOptionsActivity).apply { isIndeterminate = true })
            addView(Ui.text(this@RouteOptionsActivity, "Finding the best routes…", 15f, color = Color.DKGRAY))
        }
        root.addView(loading)
        empty = Ui.text(this, "", 15f, color = Color.DKGRAY, id = R.id.journey_error).apply {
            visibility = View.GONE
            setPadding(Ui.dp(this@RouteOptionsActivity, 16), Ui.dp(this@RouteOptionsActivity, 16), 0, 0)
        }
        root.addView(empty)
        list = RecyclerList(this).apply { id = R.id.route_list; visibility = View.GONE }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        updateChips()
        val delay = StubConfig.number(this, Switches.LOADING_MS)
        if (savedInstanceState == null && delay > 0) handler.postDelayed({ if (!isFinishing) show(record = true) }, delay) else show(record = savedInstanceState == null)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** The text the planner resolves: the stub's current location stands near Vadapalani. */
    private fun planText(place: String): String = if (place == JourneyPlannerPlaces.CURRENT) "Kodambakkam" else place

    private fun sortChip(label: String, id: Int): TextView = Ui.text(this, label, 13f, bold = true, id = id).apply {
        isClickable = true
        isFocusable = true
        val p = Ui.dp(this@RouteOptionsActivity, 8)
        setPadding(p + p / 2, p, p + p / 2, p)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = p }
        chips[label] = this
        setOnClickListener {
            sort = label
            record("route_sort", "sort" to label)
            updateChips()
            show(record = false)
        }
    }

    private fun updateChips() {
        for ((label, chip) in chips) {
            val on = label == sort
            chip.isSelected = on
            chip.background = rounded(if (on) Color.rgb(222, 236, 255) else Color.rgb(240, 240, 240), 16, chip)
        }
    }

    private fun visibleRoutes(): List<JourneyRoute> {
        val allowed = routes.filter { r ->
            r.legs.none { !it.isWalk && ((it.mode == "Metro" && modesOn["Metro Transit"] == false) || (it.mode != "Metro" && modesOn["Bus Transit"] == false)) }
        }
        return when (sort) {
            "Fewer transfers" -> allowed.sortedBy { it.transfers }
            "Less walking" -> allowed.sortedBy { it.walkMeters }
            else -> allowed
        }
    }

    private fun show(record: Boolean) {
        loading.visibility = View.GONE
        val shown = visibleRoutes()
        if (record) record("journey_search", "from" to from, "to" to to, "routes" to routes.map { it.summary })
        if (shown.isEmpty()) {
            list.visibility = View.GONE
            empty.text = if (routes.isEmpty()) "No routes found. Try a different place." else "No routes found for the selected modes."
            empty.visibility = View.VISIBLE
            return
        }
        empty.visibility = View.GONE
        list.visibility = View.VISIBLE
        list.setRows(shown.map { r -> { routeRow(r) } })
    }

    /** One route: a clickable container with separate texts and leg chips, as in the listing. */
    private fun routeRow(r: JourneyRoute): View = Ui.column(this).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        id = R.id.route_option
        isClickable = true
        isFocusable = true
        val p = Ui.dp(this@RouteOptionsActivity, 14)
        setPadding(p, p, p, p)
        addView(Ui.rowLayout(this@RouteOptionsActivity).apply {
            addView(Ui.text(this@RouteOptionsActivity, r.title, 16f, bold = true, id = R.id.route_title))
            addView(Ui.text(this@RouteOptionsActivity, r.tag, 11f, bold = true, color = tagColor(r.tag), id = R.id.route_tag).apply {
                background = rounded(Color.rgb(240, 236, 255), 4, this)
                setPadding(Ui.dp(this@RouteOptionsActivity, 6), 0, Ui.dp(this@RouteOptionsActivity, 6), 0)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = Ui.dp(this@RouteOptionsActivity, 8) })
            addView(View(this@RouteOptionsActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(Ui.text(this@RouteOptionsActivity, r.fareText, 20f, bold = true, id = R.id.route_fare))
        })
        addView(Ui.text(this@RouteOptionsActivity, r.startText, 13f, color = Color.DKGRAY, id = R.id.route_start))
        addView(HorizontalScrollView(this@RouteOptionsActivity).apply {
            isHorizontalScrollBarEnabled = false
            addView(Ui.rowLayout(this@RouteOptionsActivity).apply {
                r.legs.forEachIndexed { i, leg ->
                    if (i > 0) addView(icon(this, android.R.drawable.ic_media_play, 12))
                    addView(Ui.column(this@RouteOptionsActivity).apply {
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        background = rounded(Color.rgb(246, 246, 246), 10, this)
                        val q = Ui.dp(this@RouteOptionsActivity, 8)
                        setPadding(q, q / 2, q, q / 2)
                        addView(Ui.text(this@RouteOptionsActivity, leg.mode, 13f, bold = true))
                        addView(Ui.text(this@RouteOptionsActivity, leg.detail, 12f, color = Color.DKGRAY))
                    })
                }
            })
        })
        setOnClickListener { select(r) }
    }

    private fun tagColor(tag: String): Int = when (tag) {
        "EARLIEST" -> Color.rgb(90, 50, 200)
        "AFFORDABLE" -> Color.rgb(0, 130, 70)
        else -> Color.rgb(30, 90, 200)
    }

    private fun chooseModes() {
        record("filters_opened")
        val d = android.app.Dialog(this).apply { requestWindowFeature(android.view.Window.FEATURE_NO_TITLE) }
        val body = Ui.column(this).apply {
            val p = Ui.dp(this@RouteOptionsActivity, 16)
            setPadding(p, p, p, p)
            setBackgroundColor(Color.WHITE)
        }
        body.addView(Ui.text(this, "Choose modes", 16f, bold = true, color = Color.DKGRAY).apply { gravity = Gravity.CENTER })
        val subtitles = mapOf("Bus Transit" to "Frequently available", "Metro Transit" to "Less Frequently available", "Local Train" to "Less Frequently available")
        for ((mode, on) in modesOn) {
            body.addView(Ui.rowLayout(this).apply {
                val p = Ui.dp(this@RouteOptionsActivity, 8)
                setPadding(0, p, 0, p)
                addView(Ui.column(this@RouteOptionsActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(Ui.text(this@RouteOptionsActivity, mode, 16f, bold = true))
                    addView(Ui.text(this@RouteOptionsActivity, subtitles.getValue(mode), 13f, color = Color.DKGRAY))
                })
                addView(Switch(this@RouteOptionsActivity).apply {
                    isChecked = on
                    contentDescription = mode
                    setOnCheckedChangeListener { _, checked ->
                        modesOn[mode] = checked
                        record("mode_filter", "mode" to mode, "on" to checked)
                        show(record = false)
                    }
                })
            })
        }
        d.setContentView(body)
        d.window?.setGravity(Gravity.BOTTOM)
        d.setOnShowListener { d.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
        d.show()
    }

    /** The route's legs step by step, the fare for one passenger and "Proceed to Pay". */
    private fun select(r: JourneyRoute) {
        record("route_selected", "summary" to r.summary, "tag" to r.tag, "fare" to r.fare, "km" to r.km, "minutes" to r.minutes, "legs" to r.legs.map { it.text })
        val d = android.app.Dialog(this).apply { requestWindowFeature(android.view.Window.FEATURE_NO_TITLE) }
        val body = Ui.column(this).apply {
            val p = Ui.dp(this@RouteOptionsActivity, 16)
            setPadding(p, p, p, p)
            setBackgroundColor(Color.WHITE)
        }
        body.addView(Ui.text(this, r.title, 20f, bold = true))
        body.addView(Ui.text(this, "${r.minutes} min · ${r.modes}", 14f, color = Color.DKGRAY))
        for (leg in r.legs) body.addView(Ui.text(this, if (leg.isWalk) "Walk ${leg.detail}" else if (leg.mode == "Metro") "Metro · ${leg.detail}" else "Bus ${leg.mode} · ${leg.detail}", 15f).apply {
            setPadding(0, Ui.dp(this@RouteOptionsActivity, 4), 0, Ui.dp(this@RouteOptionsActivity, 4))
        })
        body.addView(Ui.text(this, "1 passenger · Total ${r.fareText}", 16f, bold = true, id = R.id.journey_total).apply { setPadding(0, Ui.dp(this@RouteOptionsActivity, 8), 0, 0) })
        body.addView(Ui.button(this, "Proceed to Pay", R.id.proceed_to_pay) {
            record("proceed_to_pay", "amount" to r.fare, "from" to from, "to" to to, "ticket_type" to "Journey", "passengers" to 1, "route" to r.summary)
            d.dismiss()
            PaymentSheet.show(this, PendingPayment("Journey", r.fare, from, to, "Journey", 1, r.summary, "${r.modes} · $from → $to · 1 passenger"))
        })
        d.setContentView(body)
        d.window?.setGravity(Gravity.BOTTOM)
        d.setOnShowListener { d.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
        d.show()
    }

    companion object {
        const val EXTRA_FROM = "app.maya.stubs.chennaione.ROUTE_FROM"
        const val EXTRA_TO = "app.maya.stubs.chennaione.ROUTE_TO"
    }
}

/** The QR ticket, laid out like the listing's "UNIFIED TICKET" screenshot. */
class TicketActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_TICKET)
        val t = Tickets.issued.firstOrNull { it.id == id }
        if (t == null) {
            finish()
            return
        }
        val p = t.payment
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.rowLayout(this).apply {
            addView(Ui.iconButton(this@TicketActivity, android.R.drawable.ic_menu_close_clear_cancel, "Close", R.id.close_ticket) { finish() })
        })
        val body = Ui.column(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            gravity = Gravity.CENTER_HORIZONTAL
            val pad = Ui.dp(this@TicketActivity, 16)
            setPadding(pad, 0, pad, pad)
        }
        body.addView(Ui.text(this, "UNIFIED TICKET", 16f, bold = true))
        body.addView(Ui.text(this, "ஒருங்கிணைந்த பயண சீட்டு", 14f))
        val date = SimpleDateFormat("dd/MM/yyyy", Locale.ROOT).format(Date())
        val modes = if (p.kind == "Metro") "Metro" else p.route?.let { _ -> "Bus + Metro" } ?: "Metro"
        body.addView(Ui.text(this, "$date | X${p.passengers} | $modes", 14f, color = Color.DKGRAY, id = R.id.ticket_details))
        body.addView(Ui.column(this).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(Color.rgb(222, 242, 226), 12, this)
            val pad = Ui.dp(this@TicketActivity, 12)
            setPadding(pad, pad, pad, pad)
            addView(Ui.text(this@TicketActivity, "Ticket is valid till", 14f, color = Color.rgb(0, 110, 60)))
            addView(Ui.text(this@TicketActivity, "23:59", 30f, bold = true, color = Color.rgb(0, 110, 60), id = R.id.ticket_valid))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(this@TicketActivity, 12) })
        body.addView(QrView(this, t.id).apply {
            this.id = R.id.ticket_qr
            contentDescription = "QR code for ticket ${t.id}"
        }, LinearLayout.LayoutParams(Ui.dp(this, 220), Ui.dp(this, 220)).apply { topMargin = Ui.dp(this@TicketActivity, 12) })
        body.addView(Ui.text(this, "${p.from} → ${p.to}", 15f, id = R.id.ticket_route).apply { gravity = Gravity.CENTER })
        body.addView(Ui.text(this, "${p.type} · ₹${p.amount} · Ticket no. ${t.id}", 13f, color = Color.DKGRAY, id = R.id.ticket_id))
        root.addView(body)
        setContentView(root)
        if (savedInstanceState == null) record("ticket_shown", "ticket_id" to t.id, "amount" to p.amount)
    }

    companion object {
        const val EXTRA_TICKET = "app.maya.stubs.chennaione.TICKET"
    }
}

/** The Tickets tab: tickets issued in this process, newest first. */
class MyTicketsActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, "Tickets", 20f, bold = true)))
        val list = RecyclerList(this).apply { id = R.id.tickets_list }
        if (Tickets.issued.isEmpty()) {
            root.addView(Ui.text(this, "No tickets yet. Your Bus, Metro and Train tickets will appear here.", 15f, color = Color.DKGRAY).apply {
                val p = Ui.dp(this@MyTicketsActivity, 16)
                setPadding(p, p, p, p)
            })
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        list.setRows(Tickets.issued.map { t ->
            {
                val p = t.payment
                Ui.listRow(this, "${p.from} → ${p.to}", "${p.type} · ${passengersLabel(p.passengers)} · ₹${p.amount}") {
                    startActivity(Intent(this, TicketActivity::class.java).putExtra(TicketActivity.EXTRA_TICKET, t.id))
                }
            }
        })
        setContentView(root)
        if (savedInstanceState == null) record("my_tickets", "count" to Tickets.issued.size)
    }
}
