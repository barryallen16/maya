package app.maya.stubs.chennaione

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import app.maya.stubs.core.MetroCatalog
import app.maya.stubs.core.MetroLine
import app.maya.stubs.core.MetroStation
import app.maya.stubs.core.RecyclerList
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.Ui
import `in`.mobility.cumta.R

/**
 * Metro QR tickets: From and To stations (each opens the searchable station list), Single or
 * Return Journey, 1 to 6 passengers, the fare by CMRL's distance slabs, and "Proceed to Pay",
 * which opens the "Pay ₹N" sheet.
 */
class MetroActivity : StubActivity() {
    private var from: MetroStation? = null
    private var to: MetroStation? = null
    private var returnJourney = false
    private var passengers = 1
    private var lastFare: String? = null

    private lateinit var fromValue: TextView
    private lateinit var toValue: TextView
    private lateinit var count: TextView
    private lateinit var minus: ImageButton
    private lateinit var plus: ImageButton
    private lateinit var fareAmount: TextView
    private lateinit var fareBreakdown: TextView
    private lateinit var error: TextView
    private lateinit var proceed: View

    private val typeLabel: String get() = if (returnJourney) "Return Journey" else "Single Journey"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, "Metro", 20f, bold = true)))
        val body = Ui.scrollList(this, root)
        val p = Ui.dp(this, 16)
        body.setPadding(p, 0, p, p)
        body.addView(Ui.text(this, "Chennai Metro Rail · QR ticket", 13f, color = Color.DKGRAY))

        fromValue = Ui.text(this, SELECT, 17f, bold = true, id = R.id.from_station_name)
        toValue = Ui.text(this, SELECT, 17f, bold = true, id = R.id.to_station_name)
        body.addView(stationRow("From", fromValue, R.id.from_station) { pick("from") })
        body.addView(Ui.rowLayout(this).apply {
            addView(View(this@MetroActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(Ui.iconButton(this@MetroActivity, android.R.drawable.ic_menu_rotate, "Swap stations", R.id.swap_stations) { swap() })
        })
        body.addView(stationRow("To", toValue, R.id.to_station) { pick("to") })

        body.addView(caption("Ticket type"))
        val group = RadioGroup(this).apply {
            id = R.id.ticket_type
            orientation = RadioGroup.HORIZONTAL
            addView(RadioButton(this@MetroActivity).apply { id = R.id.single_journey; text = "Single Journey"; isChecked = true })
            addView(RadioButton(this@MetroActivity).apply { id = R.id.return_journey; text = "Return Journey" })
            setOnCheckedChangeListener { _, checked ->
                returnJourney = checked == R.id.return_journey
                record("ticket_type", "ticket_type" to typeLabel)
                update()
            }
        }
        body.addView(group)

        body.addView(caption("Passengers"))
        minus = Ui.iconButton(this, android.R.drawable.ic_input_add, "Remove passenger", R.id.passengers_minus) { setPassengers(passengers - 1) }.apply {
            setImageDrawable(GradientDrawable().apply { setColor(Color.DKGRAY); setSize(Ui.dp(this@MetroActivity, 16), Ui.dp(this@MetroActivity, 3)) })
        }
        plus = Ui.iconButton(this, android.R.drawable.ic_input_add, "Add passenger", R.id.passengers_plus) { setPassengers(passengers + 1) }
        count = Ui.text(this, "1", 20f, bold = true, id = R.id.passenger_count).apply { setPadding(Ui.dp(this@MetroActivity, 16), 0, Ui.dp(this@MetroActivity, 16), 0) }
        body.addView(Ui.rowLayout(this).apply {
            addView(minus)
            addView(count)
            addView(plus)
        })

        fareAmount = Ui.text(this, "", 22f, bold = true, id = R.id.fare_amount).apply { setPadding(0, Ui.dp(this@MetroActivity, 16), 0, 0) }
        fareBreakdown = Ui.text(this, "", 13f, color = Color.DKGRAY, id = R.id.fare_breakdown)
        error = Ui.text(this, "", 14f, color = Color.rgb(200, 40, 40), id = R.id.metro_error).apply { visibility = View.GONE }
        body.addView(fareAmount)
        body.addView(fareBreakdown)
        body.addView(error)
        proceed = Ui.button(this, "Proceed to Pay", R.id.proceed_to_pay) { proceedToPay() }
        root.addView(proceed, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val m = Ui.dp(this@MetroActivity, 12)
            setMargins(m, 0, m, m)
        })
        setContentView(root)
        update()
    }

    private fun caption(text: String): TextView =
        Ui.text(this, text, 14f, bold = true, color = Color.DKGRAY).apply { setPadding(0, Ui.dp(this@MetroActivity, 16), 0, Ui.dp(this@MetroActivity, 4)) }

    /** "From · Koyambedu" as one clickable row. */
    private fun stationRow(label: String, value: TextView, id: Int, onClick: () -> Unit): LinearLayout = Ui.column(this).apply {
        this.id = id
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        background = GradientDrawable().apply {
            setColor(Color.rgb(242, 246, 244))
            cornerRadius = Ui.dp(this@MetroActivity, 8).toFloat()
        }
        val p = Ui.dp(this@MetroActivity, 12)
        setPadding(p, p, p, p)
        addView(Ui.text(this@MetroActivity, label, 12f, color = Color.DKGRAY))
        addView(value)
        setOnClickListener { onClick() }
    }

    private fun pick(field: String) {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(this, StationPickerActivity::class.java).putExtra(StationPickerActivity.EXTRA_FIELD, field), if (field == "from") REQ_FROM else REQ_TO)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val station = data?.getStringExtra(StationPickerActivity.EXTRA_STATION)?.let { MetroCatalog.byName(it) } ?: return
        if (resultCode != RESULT_OK) return
        if (requestCode == REQ_FROM) {
            from = station
            record("from_selected", "name" to station.name, "short" to station.shortName, "line" to station.linesLabel)
        } else {
            to = station
            record("to_selected", "name" to station.name, "short" to station.shortName, "line" to station.linesLabel)
        }
        update()
    }

    private fun swap() {
        val f = from
        from = to
        to = f
        record("swap", "from" to from?.name, "to" to to?.name)
        update()
    }

    private fun setPassengers(n: Int) {
        val v = n.coerceIn(1, MetroCatalog.MAX_PASSENGERS)
        if (v == passengers) return
        passengers = v
        record("passengers", "count" to v)
        update()
    }

    private fun update() {
        fromValue.text = from?.name ?: SELECT
        toValue.text = to?.name ?: SELECT
        count.text = passengers.toString()
        minus.isEnabled = passengers > 1
        plus.isEnabled = passengers < MetroCatalog.MAX_PASSENGERS
        val a = from
        val b = to
        error.visibility = View.GONE
        if (a == null || b == null) {
            fareAmount.text = "Select From and To stations to see the fare"
            fareBreakdown.text = ""
            proceed.isEnabled = false
            return
        }
        if (a.name == b.name) {
            fareAmount.text = ""
            fareBreakdown.text = ""
            error.text = "From and To stations cannot be the same"
            error.visibility = View.VISIBLE
            proceed.isEnabled = false
            return
        }
        val f = MetroCatalog.fare(a, b, returnJourney, passengers)
        fareAmount.text = "Total fare ₹${f.total}"
        fareBreakdown.text = "₹${f.perPerson} per person × " + (if (returnJourney) "2 (return) × " else "") + "${passengersLabel(passengers)} · ${f.km} km"
        proceed.isEnabled = true
        val key = "${a.name}|${b.name}|$typeLabel|$passengers"
        if (key != lastFare) {
            lastFare = key
            record("fare_shown", "amount" to f.total, "per_person" to f.perPerson, "km" to f.km, "from" to a.name, "to" to b.name, "ticket_type" to typeLabel, "passengers" to passengers)
        }
    }

    private fun proceedToPay() {
        val a = from ?: return
        val b = to ?: return
        if (a.name == b.name) return
        val f = MetroCatalog.fare(a, b, returnJourney, passengers)
        record("proceed_to_pay", "amount" to f.total, "from" to a.name, "to" to b.name, "ticket_type" to typeLabel, "passengers" to passengers, "per_person" to f.perPerson)
        PaymentSheet.show(
            this,
            PendingPayment("Metro", f.total, a.name, b.name, typeLabel, passengers, null,
                "Metro · ${a.shortName} → ${b.shortName} · $typeLabel · ${passengersLabel(passengers)}"),
        )
    }

    private companion object {
        const val SELECT = "Select station"
        const val REQ_FROM = 1
        const val REQ_TO = 2
    }
}

/** The searchable station list for From or To; returns the chosen station's name. */
class StationPickerActivity : StubActivity() {
    private lateinit var list: RecyclerList
    private var field = "from"
    private var lastQuery: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        field = intent.getStringExtra(EXTRA_FIELD) ?: "from"
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, if (field == "from") "From station" else "To station", 18f, bold = true)))
        val search = EditText(this).apply {
            id = R.id.station_search
            hint = "Search station"
            setSingleLine()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = render(s?.toString().orEmpty())
            })
        }
        root.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val m = Ui.dp(this@StationPickerActivity, 12)
            setMargins(m, 0, m, 0)
        })
        list = RecyclerList(this).apply { id = R.id.station_list }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        search.requestFocus()
        render("")
    }

    private fun render(query: String) {
        val q = query.trim()
        val results = MetroCatalog.search(q)
        if (q.length >= 2 && q != lastQuery) {
            lastQuery = q
            record("station_search", "field" to field, "query" to q, "results" to results.take(5).map { it.name })
        }
        if (results.isEmpty()) {
            list.setRows(listOf {
                Ui.text(this, "No stations found for '$q'", 15f, color = Color.DKGRAY).apply {
                    setPadding(Ui.dp(this@StationPickerActivity, 16), Ui.dp(this@StationPickerActivity, 16), 0, 0)
                }
            })
            return
        }
        list.setRows(results.map { s ->
            {
                Ui.listRow(this, s.name, s.subtitle, id = R.id.station_row, leading = lineDot(s)) {
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_STATION, s.name))
                    finish()
                }
            }
        })
    }

    /** A blue or green dot for the station's first line. */
    private fun lineDot(s: MetroStation): View = View(this).apply {
        val blue = s.lines.first() == MetroLine.BLUE
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (blue) Color.rgb(0, 102, 204) else Color.rgb(0, 150, 70))
        }
        layoutParams = LinearLayout.LayoutParams(Ui.dp(this@StationPickerActivity, 12), Ui.dp(this@StationPickerActivity, 12))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    companion object {
        const val EXTRA_FIELD = "app.maya.stubs.chennaione.FIELD"
        const val EXTRA_STATION = "app.maya.stubs.chennaione.STATION"
    }
}
