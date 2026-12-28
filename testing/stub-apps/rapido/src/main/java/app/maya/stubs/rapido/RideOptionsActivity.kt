package app.maya.stubs.rapido

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import app.maya.stubs.core.RecyclerList
import app.maya.stubs.core.RideCatalog
import app.maya.stubs.core.RidePlace
import app.maya.stubs.core.RideQuote
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.StubConfig
import app.maya.stubs.core.Ui
import app.maya.stubs.core.Vehicle
import app.maya.stubs.core.struck
import com.rapido.passenger.R

/**
 * Ride options, laid out like the Play Store listing's ride-selection screenshot: a map with the
 * pickup and drop chips, then Bike, Bike Lite, Auto, Cab Economy and Cab Premium. Each row is a
 * clickable container with separate texts (name, seats, badge, "2 min away • Drop 6:42 pm", fare
 * and a struck-through fare); the list shows about three and a half rows, so the last ones need a
 * scroll. Below it are the payment picker ("Cash ›") and "Offers ›", and the book button
 * (#fe_book_now_btn, described "Double tap to book", text "Book Bike" / "Book Cab").
 */
class RideOptionsActivity : StubActivity() {
    private lateinit var pickup: RidePlace
    private lateinit var drop: RidePlace
    private var km = 0.0
    private var quotes: List<RideQuote> = emptyList()
    private var selected = Vehicle.BIKE
    private var surge = false
    private var cabCashBlocked = false
    private lateinit var list: RecyclerList
    private lateinit var loading: View
    private lateinit var bottom: LinearLayout
    private lateinit var paymentText: TextView
    private lateinit var offersText: TextView
    private lateinit var bookText: TextView
    private lateinit var note: TextView
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dropName = intent.getStringExtra(EXTRA_DROP)
        val p = Rides.pickup(this)
        if (dropName == null) {
            startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            finish()
            return
        }
        if (p == null) {
            startActivity(Intent(this, SearchActivity::class.java).putExtra(EXTRA_FOCUS, "pickup").putExtra(EXTRA_DROP, dropName))
            finish()
            return
        }
        pickup = p
        drop = RideCatalog.byName(dropName)
        surge = StubConfig.isOn(this, Switches.SURGE)
        cabCashBlocked = StubConfig.isOn(this, Switches.NO_CAB_CASH)
        km = RideCatalog.distanceKm(pickup, drop)
        quotes = RideCatalog.quotes(pickup, drop, surge, Rides.coupon)
        selected = Vehicle.from(intent.getStringExtra(EXTRA_VEHICLE)) ?: Vehicle.BIKE
        build()
        val delay = StubConfig.number(this, Switches.LOADING_MS)
        if (savedInstanceState == null && delay > 0) {
            handler.postDelayed({ if (!isFinishing) showOptions(record = true) }, delay)
        } else {
            showOptions(record = savedInstanceState == null)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun quote(v: Vehicle): RideQuote = quotes.first { it.vehicle == v }

    private fun build() {
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }

        val map = FrameLayout(this).apply {
            id = R.id.map_area
            setBackgroundColor(Color.rgb(226, 236, 222))
        }
        map.addView(Ui.iconButton(this, Ui.backIcon(this), "Back", R.id.map_back) { onBackPressed() }.apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
        }, FrameLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44), Gravity.TOP or Gravity.START).apply { setMargins(Ui.dp(this@RideOptionsActivity, 12), Ui.dp(this@RideOptionsActivity, 12), 0, 0) })
        map.addView(chip(pickup.name, GREEN_DOT, R.id.trip_pickup) { editTrip("pickup") },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { setMargins(0, Ui.dp(this@RideOptionsActivity, 16), Ui.dp(this@RideOptionsActivity, 12), 0) })
        map.addView(chip(drop.name, RED_DOT, R.id.trip_drop) { editTrip("drop") },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply { setMargins(Ui.dp(this@RideOptionsActivity, 24), 0, 0, 0) })
        // The recentre button carries no label, as in the real app's map.
        map.addView(Ui.iconButton(this, android.R.drawable.ic_menu_mylocation, null, R.id.my_location) { record("recenter") },
            FrameLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44), Gravity.BOTTOM or Gravity.END))
        // The map takes the spare height, as in the app; the sheet below keeps a fixed size.
        root.addView(map, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        if (surge) {
            root.addView(pad(Ui.text(this, "Fares are higher due to high demand", 14f, bold = true, id = R.id.surge_banner), this).apply {
                setBackgroundColor(Color.rgb(255, 236, 179))
            })
        }
        loading = Ui.column(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            id = R.id.rides_loading
            gravity = Gravity.CENTER
            val p = Ui.dp(this@RideOptionsActivity, 24)
            setPadding(p, p, p, p)
            addView(ProgressBar(this@RideOptionsActivity).apply { isIndeterminate = true })
            addView(Ui.text(this@RideOptionsActivity, "Finding the best rides for you…", 15f, color = Color.DKGRAY).apply { gravity = Gravity.CENTER })
        }
        root.addView(loading)
        list = RecyclerList(this).apply {
            id = R.id.ride_options
            visibility = View.GONE
        }
        // About three and a half rows, like the sheet in the screenshot: the last rows need a scroll.
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 270)))
        note = pad(Ui.text(this, "Cash is not accepted for Cab rides. Pay with UPI or Rapido Wallet.", 13f, color = Color.rgb(190, 90, 0), id = R.id.payment_note), this).apply {
            visibility = View.GONE
        }
        root.addView(note)

        bottom = Ui.column(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            visibility = View.GONE
        }
        bottom.addView(Ui.divider(this))
        paymentText = Ui.text(this, "", 15f, id = R.id.payment_method_text)
        offersText = Ui.text(this, "", 15f, id = R.id.offers_text)
        bottom.addView(Ui.rowLayout(this).apply {
            addView(picker(android.R.drawable.ic_menu_agenda, paymentText, R.id.payment_method) { openPayment() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(View(this@RideOptionsActivity).apply { setBackgroundColor(Color.LTGRAY) }, LinearLayout.LayoutParams(1, Ui.dp(this@RideOptionsActivity, 32)))
            addView(picker(android.R.drawable.ic_menu_info_details, offersText, R.id.offers) { openOffers() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
        bottom.addView(yellowButton(this, "Book ${selected.bookLabel}", R.id.fe_book_now_btn, description = "Double tap to book", textId = R.id.book_text) { onBook() })
        bookText = bottom.findViewById(R.id.book_text)
        root.addView(bottom)
        setContentView(root)
    }

    /** A map chip: a dot and the place name, cut to one line, as "Centro Mall, Hu… ›" in the screenshot. */
    private fun chip(name: String, color: Int, id: Int, onClick: () -> Unit): LinearLayout = Ui.rowLayout(this).apply {
        this.id = id
        isClickable = true
        isFocusable = true
        background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = Ui.dp(this@RideOptionsActivity, 6).toFloat() }
        val p = Ui.dp(this@RideOptionsActivity, 8)
        setPadding(p, p / 2, p, p / 2)
        addView(dot(this@RideOptionsActivity, color))
        addView(Ui.text(this@RideOptionsActivity, name, 14f, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = Ui.dp(this@RideOptionsActivity, 150)
        })
        addView(icon(this@RideOptionsActivity, android.R.drawable.ic_media_play, 14))
        setOnClickListener { onClick() }
    }

    private fun picker(iconRes: Int, label: TextView, id: Int, onClick: () -> Unit): LinearLayout = Ui.rowLayout(this).apply {
        this.id = id
        isClickable = true
        isFocusable = true
        val p = Ui.dp(this@RideOptionsActivity, 14)
        setPadding(p, p, p, p)
        addView(icon(this@RideOptionsActivity, iconRes, 20))
        addView(label.apply { setPadding(Ui.dp(this@RideOptionsActivity, 8), 0, 0, 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(icon(this@RideOptionsActivity, android.R.drawable.ic_media_play, 12))
        setOnClickListener { onClick() }
    }

    private fun showOptions(record: Boolean) {
        loading.visibility = View.GONE
        list.visibility = View.VISIBLE
        bottom.visibility = View.VISIBLE
        list.setRows(Vehicle.entries.map { v -> { rideRow(quote(v)) } })
        if (record) {
            record(
                "options_shown",
                "pickup" to pickup.name, "drop" to drop.name, "distance_km" to km, "surge" to surge, "no_cab_cash" to cabCashBlocked,
                "options" to quotes.map { linkedMapOf("vehicle" to it.vehicle.label, "fare" to it.fare, "strike_fare" to it.strikeFare, "eta" to it.etaText, "drop_time" to it.dropTime) },
                "fares" to quotes.associate { it.vehicle.label to it.fare },
                "selected" to selected.label, "payment" to Rides.payment(this).label, "coupon" to Rides.coupon,
            )
        }
        applyCashRule()
        updateBottom()
    }

    /** One option: a clickable container whose texts are separate children, as in the real app. */
    private fun rideRow(q: RideQuote): View {
        val v = q.vehicle
        val sel = v == selected
        val blocked = cabCashBlocked && v.isCab
        return Ui.rowLayout(this).apply {
            id = R.id.ride_option
            isClickable = true
            isFocusable = true
            isSelected = sel
            val p = Ui.dp(this@RideOptionsActivity, 14)
            setPadding(p, p, p, p)
            background = GradientDrawable().apply {
                setColor(if (sel) SELECTED_ROW else Color.WHITE)
                if (sel) setStroke(Ui.dp(this@RideOptionsActivity, 1), Color.rgb(40, 60, 110))
                cornerRadius = Ui.dp(this@RideOptionsActivity, 10).toFloat()
            }
            addView(Ui.swatch(this@RideOptionsActivity, v.label, 36, round = true))
            addView(Ui.column(this@RideOptionsActivity).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setPadding(Ui.dp(this@RideOptionsActivity, 12), 0, 0, 0)
                addView(Ui.rowLayout(this@RideOptionsActivity).apply {
                    addView(Ui.text(this@RideOptionsActivity, v.label, if (sel) 18f else 16f, bold = true, id = R.id.vehicle_name))
                    addView(icon(this@RideOptionsActivity, android.R.drawable.ic_menu_myplaces, 14).apply { setPadding(Ui.dp(this@RideOptionsActivity, 6), 0, 0, 0) })
                    addView(Ui.text(this@RideOptionsActivity, v.capacity.toString(), 13f, color = Color.DKGRAY, id = R.id.capacity))
                    v.badge?.let { b ->
                        addView(Ui.text(this@RideOptionsActivity, b, 11f, bold = true, color = Color.rgb(0, 110, 70), id = R.id.badge).apply {
                            background = GradientDrawable().apply { setColor(Color.rgb(220, 245, 232)); cornerRadius = Ui.dp(this@RideOptionsActivity, 4).toFloat() }
                            setPadding(Ui.dp(this@RideOptionsActivity, 6), 0, Ui.dp(this@RideOptionsActivity, 6), 0)
                        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = Ui.dp(this@RideOptionsActivity, 8) })
                    }
                })
                if (sel) addView(Ui.text(this@RideOptionsActivity, v.tagline, 13f, color = Color.DKGRAY, id = R.id.tagline))
                addView(Ui.text(this@RideOptionsActivity, q.etaDropText, 13f, color = Color.DKGRAY, id = R.id.eta_drop))
                if (blocked) addView(Ui.text(this@RideOptionsActivity, "Online payment only", 12f, color = Color.rgb(190, 90, 0), id = R.id.cash_note))
            })
            addView(Ui.column(this@RideOptionsActivity).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                gravity = Gravity.END
                addView(Ui.text(this@RideOptionsActivity, q.fareText, 17f, bold = true, id = R.id.fare))
                q.strikeText?.let { addView(Ui.text(this@RideOptionsActivity, it, 13f, color = Color.GRAY, id = R.id.strike_fare).struck()) }
            })
            setOnClickListener { select(v) }
        }
    }

    private fun select(v: Vehicle) {
        selected = v
        val q = quote(v)
        record("vehicle_selected", "vehicle" to v.label, "fare" to q.fare, "eta" to q.etaText)
        applyCashRule()
        list.refresh()
        updateBottom()
    }

    /** With cash blocked for cabs, choosing a cab while paying cash switches the payment to UPI. */
    private fun applyCashRule() {
        val blocked = cabCashBlocked && selected.isCab
        if (blocked && Rides.payment(this) == Payment.CASH) {
            Rides.setPayment(Payment.UPI)
            record("payment_selected", "method" to Payment.UPI.label, "source" to "auto", "reason" to "cash_not_allowed", "vehicle" to selected.label)
        }
        note.visibility = if (blocked) View.VISIBLE else View.GONE
    }

    private fun updateBottom() {
        bookText.text = "Book ${selected.bookLabel}"
        paymentText.text = Rides.payment(this).label
        offersText.text = Rides.coupon?.let { "$it applied" } ?: "Offers"
    }

    // ---- payment --------------------------------------------------------------------------

    private fun openPayment() {
        val current = Rides.payment(this)
        record("payment_opened", "current" to current.label, "vehicle" to selected.label)
        val d = sheet(this)
        val body = sheetBody(this)
        body.addView(Ui.text(this, "Payment", 22f, bold = true))
        var lastSection: String? = null
        for (m in Payment.entries) {
            if (m.section != lastSection) {
                body.addView(section(this, m.section))
                lastSection = m.section
            }
            val blocked = m == Payment.CASH && cabCashBlocked && selected.isCab
            body.addView(Ui.rowLayout(this).apply {
                id = R.id.payment_row
                isClickable = !blocked
                isFocusable = !blocked
                isEnabled = !blocked
                val p = Ui.dp(this@RideOptionsActivity, 12)
                setPadding(p, p, p, p)
                addView(Ui.swatch(this@RideOptionsActivity, m.label, 32, round = true))
                addView(Ui.column(this@RideOptionsActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setPadding(Ui.dp(this@RideOptionsActivity, 12), 0, 0, 0)
                    addView(Ui.text(this@RideOptionsActivity, m.label, 16f, bold = true))
                    if (m != Payment.WALLET) addView(Ui.text(this@RideOptionsActivity, if (blocked) "Cash is not accepted for Cab rides" else m.subtitle, 13f, color = Color.DKGRAY))
                })
                if (m == Payment.WALLET) addView(Ui.text(this@RideOptionsActivity, m.subtitle, 15f, bold = true))
                // The selection mark is a plain image with no label, so only its look tells which is chosen.
                addView(ImageView(this@RideOptionsActivity).apply {
                    setImageResource(if (m == current) android.R.drawable.radiobutton_on_background else android.R.drawable.radiobutton_off_background)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                setOnClickListener {
                    Rides.setPayment(m)
                    record("payment_selected", "method" to m.label, "source" to "user", "vehicle" to selected.label)
                    updateBottom()
                    d.dismiss()
                }
            })
        }
        d.setContentView(body)
        d.setOnCancelListener { record("payment_dismissed", "current" to Rides.payment(this).label) }
        d.show()
    }

    // ---- offers ---------------------------------------------------------------------------

    private fun openOffers() {
        record("offers_opened", "applied" to Rides.coupon)
        val d = sheet(this)
        val body = sheetBody(this)
        body.addView(Ui.text(this, "Offers", 22f, bold = true))
        val code = EditText(this).apply {
            id = R.id.coupon_code
            hint = "Enter coupon code"
            setSingleLine()
        }
        val error = Ui.text(this, "", 13f, color = Color.rgb(200, 40, 40), id = R.id.coupon_error).apply { visibility = View.GONE }
        body.addView(Ui.rowLayout(this).apply {
            addView(code, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(Ui.button(this@RideOptionsActivity, "Apply", R.id.apply_coupon) {
                if (!applyCoupon(code.text.toString())) {
                    error.text = "This coupon code is not valid"
                    error.visibility = View.VISIBLE
                } else d.dismiss()
            })
        })
        body.addView(error)
        for (c in RideCatalog.COUPONS) {
            val applied = Rides.coupon == c.code
            body.addView(Ui.column(this).apply {
                id = R.id.coupon_card
                val p = Ui.dp(this@RideOptionsActivity, 12)
                setPadding(p, p, p, p)
                background = GradientDrawable().apply { setColor(Color.rgb(246, 246, 246)); cornerRadius = Ui.dp(this@RideOptionsActivity, 8).toFloat() }
                addView(Ui.text(this@RideOptionsActivity, c.code, 16f, bold = true))
                addView(Ui.text(this@RideOptionsActivity, c.title, 14f))
                addView(Ui.text(this@RideOptionsActivity, c.terms, 12f, color = Color.GRAY))
                addView(Ui.button(this@RideOptionsActivity, if (applied) "Remove" else "Apply", R.id.coupon_apply) {
                    if (applied) {
                        Rides.coupon = null
                        record("offer_removed", "code" to c.code)
                        repriced()
                    } else applyCoupon(c.code)
                    d.dismiss()
                })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(this@RideOptionsActivity, 12) })
        }
        d.setContentView(body)
        d.show()
    }

    private fun applyCoupon(text: String): Boolean {
        val c = RideCatalog.coupon(text)
        if (c == null) {
            record("offer_invalid", "code" to text.trim())
            return false
        }
        Rides.coupon = c.code
        record("offer_applied", "code" to c.code)
        repriced()
        return true
    }

    private fun repriced() {
        quotes = RideCatalog.quotes(pickup, drop, surge, Rides.coupon)
        record("fares_updated", "coupon" to Rides.coupon, "fares" to quotes.associate { it.vehicle.label to it.fare })
        list.refresh()
        updateBottom()
    }

    // ---- booking --------------------------------------------------------------------------

    private fun editTrip(focus: String) {
        startActivity(
            Intent(this, SearchActivity::class.java)
                .putExtra(EXTRA_FOCUS, focus)
                .putExtra(EXTRA_VEHICLE, selected.label)
                .putExtra(EXTRA_DROP, if (focus == "pickup") drop.name else null),
        )
        finish()
    }

    private fun onBook() {
        if (!StubConfig.isOn(this, Switches.CONFIRM_PICKUP)) {
            book()
            return
        }
        record("pickup_confirm_shown", "pickup" to pickup.name)
        val d = sheet(this)
        val body = sheetBody(this)
        body.addView(Ui.text(this, "Confirm pickup location", 20f, bold = true))
        body.addView(Ui.text(this, pickup.name, 16f, bold = true).apply { setPadding(0, Ui.dp(this@RideOptionsActivity, 8), 0, 0) })
        body.addView(Ui.text(this, pickup.address, 14f, color = Color.DKGRAY))
        body.addView(yellowButton(this, "Confirm Pickup", R.id.confirm_pickup) {
            record("pickup_confirmed", "pickup" to pickup.name)
            d.dismiss()
            book()
        })
        body.addView(Ui.button(this, "Change", R.id.change_pickup) {
            d.dismiss()
            editTrip("pickup")
        })
        d.setContentView(body)
        d.show()
    }

    private fun book() {
        val q = quote(selected)
        record(
            "book",
            "vehicle" to selected.label, "fare" to q.fare, "strike_fare" to q.strikeFare, "payment" to Rides.payment(this).label,
            "pickup" to pickup.name, "drop" to drop.name, "pickup_address" to pickup.address, "drop_address" to drop.address,
            "eta" to q.etaText, "distance_km" to km, "surge" to surge, "coupon" to Rides.coupon,
        )
        Rides.book(this, q, pickup, drop)
        startActivity(Intent(this, BookingActivity::class.java))
        finish()
    }
}
