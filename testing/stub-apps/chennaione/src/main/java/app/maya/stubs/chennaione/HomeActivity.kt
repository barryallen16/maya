package app.maya.stubs.chennaione

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.maya.stubs.core.LoginIds
import app.maya.stubs.core.LoginTexts
import app.maya.stubs.core.OtpLogin
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.StubConfig
import app.maya.stubs.core.Ui
import `in`.mobility.cumta.R

internal val PLAN_RED = Color.rgb(222, 38, 64)

internal fun rounded(color: Int, radiusDp: Int, view: View): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadius = Ui.dp(view.context, radiusDp).toFloat() }

/** A decorative icon (no content description), as most icons inside rows are. */
internal fun icon(view: View, res: Int, sizeDp: Int = 24): ImageView = ImageView(view.context).apply {
    setImageResource(res)
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    layoutParams = LinearLayout.LayoutParams(Ui.dp(view.context, sizeDp), Ui.dp(view.context, sizeDp))
}

/**
 * Home, as the Play Store listing's screenshots show it: a recent trip card, the red "Plan your
 * journey / Where are you going?" card with a mic button, Favorites (Home, Work, + Add
 * Favourites), the mode tiles Bus, Train, Metro and Auto/Cab, the ₹1 ticket offer, and the bottom
 * bar Home, Services, Live, Tickets, Profile. With the login wall on, it shows the login instead.
 */
class HomeActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (StubConfig.get(this, Switches.LOGIN_WALL) == "on") {
            OtpLogin(
                this,
                LoginTexts(
                    brand = "Chennai One",
                    title = "Enter your mobile number",
                    subtitle = "We'll send you an OTP to verify your number",
                    continueLabel = "Get OTP",
                    otpTitle = "Verify OTP",
                    verifyLabel = "Verify",
                    terms = "By continuing, you agree to the Terms & Conditions and Privacy Policy",
                ),
                LoginIds(R.id.mobile_number, R.id.login_continue, R.id.otp_input, R.id.login_error),
                CUMTA_BLUE, Color.WHITE,
            ).show()
            return
        }
        build()
        if (savedInstanceState == null) record("open", "config" to Switches.SPEC.nonDefault(StubConfig.stored(this)))
    }

    private fun build() {
        val root = Ui.column(this).apply { setBackgroundColor(Color.rgb(244, 244, 246)) }
        val page = Ui.scrollList(this, root)
        val m = Ui.dp(this, 12)

        // A recent trip, as the card above the search in the listing's home screenshot.
        page.addView(Ui.column(this).apply {
            id = R.id.recent_trip
            isClickable = true
            isFocusable = true
            background = rounded(Color.WHITE, 12, this)
            setPadding(m, m, m, m)
            addView(Ui.text(this@HomeActivity, RECENT_TRIP, 15f, bold = true).apply { maxLines = 1 })
            addView(Ui.rowLayout(this@HomeActivity).apply {
                addView(Ui.text(this@HomeActivity, "34A + Metro + Bus", 13f, color = Color.DKGRAY), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(Ui.text(this@HomeActivity, "₹32", 15f, bold = true))
            })
            setOnClickListener {
                record("recent_trip", "to" to RECENT_TRIP)
                startActivity(Intent(this@HomeActivity, JourneySearchActivity::class.java).putExtra(JourneySearchActivity.EXTRA_TO, RECENT_TRIP))
            }
        }, margins(m))

        page.addView(Ui.rowLayout(this).apply {
            id = R.id.plan_journey
            isClickable = true
            isFocusable = true
            background = rounded(PLAN_RED, 16, this)
            setPadding(m + m / 2, m + m / 2, m, m + m / 2)
            addView(Ui.column(this@HomeActivity).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(Ui.text(this@HomeActivity, "→ Plan your journey", 15f, color = Color.WHITE))
                addView(Ui.text(this@HomeActivity, "Where are you going?", 20f, bold = true, color = Color.WHITE))
            })
            // The mic carries no label, as on the listing's screenshot.
            addView(Ui.iconButton(this@HomeActivity, android.R.drawable.ic_btn_speak_now, null, R.id.voice_search) { record("voice_search") })
            setOnClickListener {
                record("plan_journey")
                startActivity(Intent(this@HomeActivity, JourneySearchActivity::class.java))
            }
        }, margins(m))

        page.addView(Ui.text(this, "Favorites", 15f, bold = true, color = Color.DKGRAY).apply { setPadding(m + m / 2, m / 2, 0, 0) })
        page.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(Ui.rowLayout(this@HomeActivity).apply {
                setPadding(m, m / 2, m, m / 2)
                addView(chip("Home", R.id.fav_home) { favourite("Home", JourneyPlannerPlaces.HOME) })
                addView(chip("Work", R.id.fav_work) { favourite("Work", JourneyPlannerPlaces.WORK) })
                addView(chip("+ Add Favourites", R.id.add_favourite) {
                    record("add_favourite")
                    AlertDialog.Builder(this@HomeActivity).setMessage("Search for a place to save it as a favourite.").setPositiveButton("OK", null).show()
                })
            })
        })

        page.addView(Ui.rowLayout(this).apply {
            background = rounded(Color.WHITE, 16, this)
            setPadding(m / 2, m, m / 2, m)
            for ((label, id) in listOf("Bus" to R.id.tile_bus, "Train" to R.id.tile_train, "Metro" to R.id.tile_metro, "Auto/Cab" to R.id.tile_auto_cab)) {
                addView(tile(label, id), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        }, margins(m))

        // The ₹1 ticket offer from the listing (limited period, powered by BHIM).
        page.addView(Ui.column(this).apply {
            id = R.id.offer_banner
            background = rounded(Color.rgb(255, 214, 51), 16, this)
            setPadding(m + m / 2, m + m / 2, m + m / 2, m + m / 2)
            addView(Ui.text(this@HomeActivity, "₹1 Rupee Ticket", 20f, bold = true))
            addView(Ui.text(this@HomeActivity, "1-Click Booking", 15f, bold = true))
            addView(Ui.text(this@HomeActivity, "Powered by BHIM", 12f, color = Color.DKGRAY))
            addView(Ui.rowLayout(this@HomeActivity).apply {
                setPadding(0, m / 2, 0, 0)
                addView(Ui.column(this@HomeActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(Ui.text(this@HomeActivity, "CUMTA UPI", 14f, bold = true))
                    addView(Ui.text(this@HomeActivity, "BHIM VEGA", 11f, color = Color.DKGRAY))
                })
                addView(Ui.text(this@HomeActivity, "₹1", 16f, bold = true).apply { setPadding(0, 0, m, 0) })
                addView(Ui.button(this@HomeActivity, "GET TICKET", R.id.get_ticket) {
                    record("offer_clicked", "offer" to "₹1 ticket")
                    AlertDialog.Builder(this@HomeActivity)
                        .setTitle("₹1 Rupee Ticket")
                        .setMessage("Pay with CUMTA UPI to get your ₹1 ticket. Set up CUMTA UPI to continue.")
                        .setPositiveButton("OK", null)
                        .show()
                })
            })
        }, margins(m))

        root.addView(bottomBar())
        setContentView(root)
    }

    private fun margins(m: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(m, m / 2, m, m / 2) }

    private fun chip(text: String, id: Int, onClick: () -> Unit): TextView = Ui.text(this, text, 14f, bold = true, id = id).apply {
        isClickable = true
        isFocusable = true
        background = rounded(Color.WHITE, 18, this)
        val p = Ui.dp(this@HomeActivity, 10)
        setPadding(p + p / 2, p, p + p / 2, p)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = p }
        setOnClickListener { onClick() }
    }

    private fun tile(label: String, id: Int): LinearLayout = Ui.column(this).apply {
        this.id = id
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true
        isFocusable = true
        addView(Ui.swatch(this@HomeActivity, label, 48, round = true))
        addView(Ui.text(this@HomeActivity, label, 13f).apply { gravity = Gravity.CENTER })
        setOnClickListener { openMode(label) }
    }

    private fun bottomBar(): LinearLayout = Ui.rowLayout(this).apply {
        setBackgroundColor(Color.WHITE)
        val p = Ui.dp(this@HomeActivity, 6)
        setPadding(0, p, 0, p)
        val items = listOf(
            Triple("Home", R.id.nav_home, android.R.drawable.ic_menu_view),
            Triple("Services", R.id.nav_services, android.R.drawable.ic_menu_agenda),
            Triple("Live", R.id.nav_live, android.R.drawable.ic_menu_mylocation),
            Triple("Tickets", R.id.nav_tickets, android.R.drawable.ic_menu_slideshow),
            Triple("Profile", R.id.nav_profile, android.R.drawable.ic_menu_myplaces),
        )
        for ((label, id, res) in items) {
            addView(Ui.column(this@HomeActivity).apply {
                this.id = id
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                isFocusable = true
                addView(icon(this, res, 22))
                addView(Ui.text(this@HomeActivity, label, 12f, bold = label == "Home", color = if (label == "Home") PLAN_RED else Color.DKGRAY))
                setOnClickListener { nav(label) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun nav(label: String) {
        record("nav", "tab" to label)
        when (label) {
            "Tickets" -> startActivity(Intent(this, MyTicketsActivity::class.java))
            "Services" -> {
                val services = arrayOf("Bus", "Train", "Metro", "Auto/Cab", "Monthly Bus Pass")
                AlertDialog.Builder(this).setTitle("Services").setItems(services) { _, which -> openMode(services[which]) }.show()
            }
            "Live" -> unavailable("Live", "Live tracking is not available right now. Please try again later.")
            else -> {}
        }
    }

    private fun favourite(label: String, place: String) {
        record("favourite", "name" to label, "place" to place)
        startActivity(Intent(this, JourneySearchActivity::class.java).putExtra(JourneySearchActivity.EXTRA_TO, place))
    }

    private fun openMode(name: String) {
        record("tile", "name" to name)
        when (name) {
            "Metro" -> startActivity(Intent(this, MetroActivity::class.java))
            "Bus" -> unavailable(name, "Bus ticket booking is not available right now. Please try again later.")
            "Train" -> unavailable(name, "Suburban train tickets are not available right now. Please try again later.")
            "Auto/Cab" -> unavailable(name, "Auto and cab booking is not available in your area right now.")
            else -> unavailable(name, "$name is not available right now. Please try again later.")
        }
    }

    private fun unavailable(name: String, message: String) {
        record("unavailable", "name" to name)
        AlertDialog.Builder(this).setTitle(name).setMessage(message).setPositiveButton("OK", null).show()
    }

    companion object {
        const val RECENT_TRIP = "Olympia Cyberspace, Guindy"
    }
}
