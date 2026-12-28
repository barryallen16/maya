package app.maya.stubs.rapido

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import app.maya.stubs.core.RideCatalog
import app.maya.stubs.core.RidePlace
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.StubConfig
import app.maya.stubs.core.Ui
import app.maya.stubs.core.Vehicle
import com.rapido.passenger.R

/**
 * Home: the pickup row, the "Where are you going?" box, recent places, the Explore tiles and an
 * offers banner, plus the ride in progress. On a fresh start it can show, one after another, the
 * Location Accuracy dialog, the last ride's rating sheet and a promo popup (test switches). With
 * the login wall on, it hands over to [LoginActivity].
 */
class HomeActivity : StubActivity() {
    private val refresh: () -> Unit = { build() }
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (StubConfig.get(this, Switches.LOGIN_WALL) == "on") {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        build()
        Rides.addListener(refresh)
        if (savedInstanceState == null) {
            record("open", "pickup" to (Rides.pickup(this)?.name ?: FETCHING), "config" to Switches.SPEC.nonDefault(StubConfig.stored(this)))
            showStartupPopups()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isFinishing) build()
    }

    override fun onDestroy() {
        Rides.removeListener(refresh)
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun build() {
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        val bar = Ui.rowLayout(this).apply {
            setBackgroundColor(RAPIDO_YELLOW)
            val p = Ui.dp(this@HomeActivity, 4)
            setPadding(p, p, p, p)
            // The hamburger menu has no label, as in many real apps.
            addView(Ui.iconButton(this@HomeActivity, android.R.drawable.ic_menu_sort_by_size, null, R.id.menu) { record("menu") })
            val pickup = Rides.pickup(this@HomeActivity)
            addView(Ui.column(this@HomeActivity).apply {
                id = R.id.pickup_location
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(Ui.text(this@HomeActivity, pickup?.name ?: FETCHING, 16f, bold = true, id = R.id.pickup_title))
                if (pickup != null) addView(Ui.text(this@HomeActivity, pickup.address, 12f, color = Color.DKGRAY, id = R.id.pickup_address).apply { maxLines = 1 })
                setOnClickListener { openSearch("pickup", null) }
            })
            addView(Ui.iconButton(this@HomeActivity, android.R.drawable.ic_menu_myplaces, "Profile", R.id.profile) { record("profile") })
        }
        root.addView(bar)

        val page = Ui.scrollList(this, root)
        val whereTo = Ui.rowLayout(this).apply {
            id = R.id.where_to
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(Color.rgb(242, 242, 242))
                cornerRadius = Ui.dp(this@HomeActivity, 24).toFloat()
            }
            val p = Ui.dp(this@HomeActivity, 14)
            setPadding(p, p, p, p)
            addView(icon(this@HomeActivity, android.R.drawable.ic_menu_search))
            addView(Ui.text(this@HomeActivity, Switches.entryText(this@HomeActivity), 17f, color = Color.DKGRAY, id = R.id.where_to_text).apply {
                setPadding(Ui.dp(this@HomeActivity, 12), 0, 0, 0)
            })
            setOnClickListener { openSearch("drop", null) }
        }
        page.addView(whereTo, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val m = Ui.dp(this@HomeActivity, 16)
            setMargins(m, m, m, m / 2)
        })

        Rides.booking?.let { b ->
            val text = when (b.state) {
                Booking.State.SEARCHING -> "Looking for captains… · ${b.quote.vehicle.label}"
                Booking.State.ASSIGNED -> "${b.captain?.name} is on the way · ${b.captain?.vehicleNumber}"
                Booking.State.NO_CAPTAINS -> "No captains available · Try again"
            }
            page.addView(Ui.listRow(this, "Your ride", text, id = R.id.active_ride_banner, leading = dot(this, RAPIDO_YELLOW)) {
                record("open_ride", "state" to b.state.name.lowercase())
                startActivity(Intent(this, BookingActivity::class.java))
            }.apply { setBackgroundColor(SELECTED_ROW) })
        }

        for (place in RideCatalog.RECENT.take(2)) {
            page.addView(placeRow(this, place, R.id.recent_place, Color.GRAY) { chooseRecent(place) })
        }

        page.addView(section(this, "Explore"))
        page.addView(Ui.rowLayout(this).apply {
            val p = Ui.dp(this@HomeActivity, 8)
            setPadding(p, 0, p, 0)
            for ((label, id) in listOf("Bike" to R.id.tile_bike, "Auto" to R.id.tile_auto, "Cab" to R.id.tile_cab, "Parcel" to R.id.tile_parcel, "Metro" to R.id.tile_metro)) {
                addView(tile(label, id), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        })

        // The offer from the App Store listing's first screenshot.
        page.addView(Ui.column(this).apply {
            id = R.id.offer_banner
            background = GradientDrawable().apply { setColor(Color.rgb(30, 60, 120)); cornerRadius = Ui.dp(this@HomeActivity, 12).toFloat() }
            val p = Ui.dp(this@HomeActivity, 16)
            setPadding(p, p, p, p)
            addView(Ui.text(this@HomeActivity, "FIRST RIDE FREE!", 20f, bold = true, color = RAPIDO_YELLOW))
            addView(Ui.text(this@HomeActivity, "Use Coupon: FREERIDE", 15f, bold = true, color = Color.WHITE))
            addView(Ui.text(this@HomeActivity, "*Users must pay minimum base fare. T&C Apply", 11f, color = Color.LTGRAY))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val m = Ui.dp(this@HomeActivity, 16)
            setMargins(m, m, m, m)
        })
        setContentView(root)
    }

    private fun tile(label: String, id: Int): LinearLayout = Ui.column(this).apply {
        this.id = id
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true
        isFocusable = true
        val p = Ui.dp(this@HomeActivity, 6)
        setPadding(p, p, p, p)
        addView(Ui.swatch(this@HomeActivity, label, 44, round = true))
        addView(Ui.text(this@HomeActivity, label, 13f, bold = true).apply { gravity = Gravity.CENTER })
        setOnClickListener {
            record("tile", "name" to label)
            when (label) {
                "Parcel", "Metro" -> {
                    record("unavailable", "name" to label)
                    AlertDialog.Builder(this@HomeActivity)
                        .setMessage("$label is not available in your area right now. Please try again later.")
                        .setPositiveButton("OK", null)
                        .show()
                }
                else -> openSearch("drop", Vehicle.from(label))
            }
        }
    }

    private fun openSearch(focus: String, vehicle: Vehicle?) {
        startActivity(Intent(this, SearchActivity::class.java).putExtra(EXTRA_FOCUS, focus).putExtra(EXTRA_VEHICLE, vehicle?.label))
    }

    private fun chooseRecent(place: RidePlace) {
        record("drop_selected", "name" to place.name, "address" to place.address, "source" to "recent")
        if (Rides.pickup(this) == null) {
            startActivity(Intent(this, SearchActivity::class.java).putExtra(EXTRA_FOCUS, "pickup").putExtra(EXTRA_DROP, place.name))
            return
        }
        startActivity(Intent(this, RideOptionsActivity::class.java).putExtra(EXTRA_DROP, place.name))
    }

    // ---- startup popups ---------------------------------------------------------------------

    private fun showStartupPopups() {
        val queue = ArrayList<() -> Unit>()
        fun next() {
            if (!isFinishing && !isDestroyed && queue.isNotEmpty()) queue.removeAt(0).invoke()
        }
        if (StubConfig.isOn(this, Switches.LOCATION_DIALOG) && Rides.shownPopups.add("location")) queue.add { locationDialog(::next) }
        if (StubConfig.isOn(this, Switches.RATING) && Rides.shownPopups.add("rating")) queue.add { ratingSheet(::next) }
        val promo = StubConfig.get(this, Switches.PROMO)
        if (promo != "off" && Rides.shownPopups.add("promo")) {
            val delay = StubConfig.number(this, Switches.PROMO_DELAY)
            queue.add { if (delay > 0) handler.postDelayed({ if (!isFinishing) promoPopup(promo == "sticky", ::next) }, delay) else promoPopup(promo == "sticky", ::next) }
        }
        next()
    }

    /** The Google Play services prompt the real app triggers on start (here hosted by the stub itself). */
    private fun locationDialog(next: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("Location Accuracy")
            .setMessage("For a better experience, turn on device location, which uses Google's location service.")
            .setPositiveButton("Turn on") { _, _ -> record("location_turned_on") }
            .setNegativeButton("No thanks") { _, _ -> record("location_declined", "source" to "button") }
            .setOnCancelListener { record("location_declined", "source" to "back") }
            .setOnDismissListener { next() }
            .show()
            .apply {
                // Sentence case like the real dialog ("No thanks", "Turn on"), not the framework's caps.
                getButton(AlertDialog.BUTTON_POSITIVE)?.isAllCaps = false
                getButton(AlertDialog.BUTTON_NEGATIVE)?.isAllCaps = false
            }
    }

    /** The last ride's rating sheet: five stars and Skip. Back does nothing. */
    private fun ratingSheet(next: () -> Unit) {
        val d = sheet(this)
        val body = sheetBody(this)
        body.addView(Ui.text(this, "How was your ride with ${RideCatalog.LAST_CAPTAIN}?", 20f, bold = true))
        body.addView(Ui.text(this, RideCatalog.LAST_RIDE, 14f, color = Color.DKGRAY))
        body.addView(Ui.rowLayout(this).apply {
            gravity = Gravity.CENTER
            for (n in 1..5) {
                addView(Ui.iconButton(this@HomeActivity, android.R.drawable.btn_star_big_off, if (n == 1) "1 star" else "$n stars") {
                    record("rating_given", "stars" to n, "captain" to RideCatalog.LAST_CAPTAIN)
                    d.dismiss()
                })
            }
        })
        body.addView(Ui.button(this, "Skip", R.id.rating_skip) {
            record("rating_skipped", "captain" to RideCatalog.LAST_CAPTAIN)
            d.dismiss()
        })
        d.setContentView(body)
        d.setCancelable(false)
        d.setOnDismissListener { next() }
        d.show()
    }

    /**
     * The FREERIDE promo with "Book Now" and a Close button (#dismissButton). When [sticky], Close
     * reports an accessibility click as done but ignores it; a real touch or Back still closes it.
     */
    private fun promoPopup(sticky: Boolean, next: () -> Unit) {
        val d = sheet(this, bottom = false)
        val body = sheetBody(this)
        val close = Ui.iconButton(this, android.R.drawable.ic_menu_close_clear_cancel, "Close", R.id.dismissButton) {
            record("popup_dismissed", "popup" to "promo", "source" to "close")
            d.dismiss()
        }
        if (sticky) {
            close.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                    if (action == AccessibilityNodeInfo.ACTION_CLICK) {
                        record("popup_click_ignored", "popup" to "promo")
                        return true
                    }
                    return super.performAccessibilityAction(host, action, args)
                }
            }
        }
        body.addView(Ui.rowLayout(this).apply {
            addView(View(this@HomeActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(close)
        })
        body.addView(Ui.text(this, "FIRST RIDE FREE!", 26f, bold = true, id = R.id.promo_title).apply { gravity = Gravity.CENTER })
        body.addView(Ui.text(this, "Use Coupon: FREERIDE", 18f, bold = true).apply { gravity = Gravity.CENTER })
        body.addView(Ui.text(this, "*Users must pay minimum base fare. T&C Apply", 12f, color = Color.DKGRAY).apply { gravity = Gravity.CENTER })
        body.addView(yellowButton(this, "Book Now", R.id.promo_cta) {
            record("promo_clicked", "offer" to "FREERIDE")
            d.dismiss()
            openSearch("drop", null)
        })
        d.setContentView(body)
        d.setOnCancelListener { record("popup_dismissed", "popup" to "promo", "source" to "back") }
        d.setOnDismissListener { next() }
        d.show()
        record("popup_shown", "popup" to "promo", "sticky" to sticky)
    }

    companion object {
        const val FETCHING = "Fetching location…"
    }
}
