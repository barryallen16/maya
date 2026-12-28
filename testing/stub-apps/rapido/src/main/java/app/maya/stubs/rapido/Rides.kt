package app.maya.stubs.rapido

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.maya.stubs.core.Captain
import app.maya.stubs.core.ConfigReceiver
import app.maya.stubs.core.ConfigSpec
import app.maya.stubs.core.EventLog
import app.maya.stubs.core.RideCatalog
import app.maya.stubs.core.RidePlace
import app.maya.stubs.core.RideQuote
import app.maya.stubs.core.StubConfig
import app.maya.stubs.core.Switch

/** Test switches for the real app's behaviours. All are off by default except the login wall. See the README. */
object Switches {
    /** "Enter your mobile number" until a test turns it off; the stub's login never completes from the UI. */
    val LOGIN_WALL = Switch("login_wall", listOf("on", "off"))
    /** A promo popup on the home screen; "sticky" makes its Close ignore accessibility clicks, as the real one sometimes does. */
    val PROMO = Switch("promo", listOf("off", "on", "sticky"))
    /** Milliseconds after the home screen appears before the promo pops up. */
    val PROMO_DELAY = Switch("promo_delay", numeric = true)
    val LOCATION_DIALOG = Switch("location_dialog")
    val RATING = Switch("rating")
    /** Fares ×1.5 with the "Fares are higher due to high demand" banner. */
    val SURGE = Switch("surge")
    val NO_CAPTAINS = Switch("no_captains")
    /** Cash is not accepted for Cab Economy and Cab Premium. */
    val NO_CAB_CASH = Switch("no_cab_cash")
    /** The pickup stays "Fetching location…" until it is set by hand. */
    val PICKUP_UNKNOWN = Switch("pickup_unknown")
    /** "alt" shows "Where do you want to go?" instead of "Where are you going?". */
    val ENTRY = Switch("entry", listOf("default", "alt"))
    /** Milliseconds before suggestions appear, like a slow network autocomplete. */
    val AUTOCOMPLETE_DELAY = Switch("autocomplete_delay", numeric = true)
    /** Adds look-alike places ("Koyambedu Market" next to "Koyambedu CMBT Metro") to the suggestions. */
    val SIMILAR_PLACES = Switch("similar_places")
    /** A "Confirm pickup" step after the book button (a guess at the real flow; off by default). */
    val CONFIRM_PICKUP = Switch("confirm_pickup")
    /** The payment method selected when the app starts. */
    val PAYMENT = Switch("payment", listOf("upi", "cash", "wallet"))
    /** How long the ride options screen shows its loading state before the fares appear. */
    val LOADING_MS = Switch("loading_ms", numeric = true, numericDefault = 1200)

    val SPEC = ConfigSpec(
        listOf(
            LOGIN_WALL, PROMO, PROMO_DELAY, LOCATION_DIALOG, RATING, SURGE, NO_CAPTAINS, NO_CAB_CASH, PICKUP_UNKNOWN,
            ENTRY, AUTOCOMPLETE_DELAY, SIMILAR_PLACES, CONFIRM_PICKUP, PAYMENT, LOADING_MS,
        ),
    )

    fun entryText(context: Context): String =
        if (StubConfig.get(context, ENTRY) == "alt") "Where do you want to go?" else "Where are you going?"
}

class RapidoConfigReceiver : ConfigReceiver() {
    override val spec: ConfigSpec = Switches.SPEC
}

/** The payment sheet's options, in its order and sections (the listing's Payment screenshot shows PERSONAL WALLETS first). */
enum class Payment(val label: String, val section: String, val subtitle: String) {
    WALLET("Rapido Wallet", "PERSONAL WALLETS", "₹65"),
    UPI("UPI", "UPI", "Pay using any UPI app"),
    CASH("Cash", "CASH", "Pay cash to the captain at the end of the ride"),
}

/** A booked ride and where it is: searching for a captain, assigned, or no captain found. */
class Booking(val quote: RideQuote, val payment: Payment, val pickup: RidePlace, val drop: RidePlace) {
    enum class State { SEARCHING, ASSIGNED, NO_CAPTAINS }

    var state: State = State.SEARCHING
    var captain: Captain? = null
}

/**
 * The trip being planned and the ride in progress. Process memory only, so `am force-stop`
 * between scenarios starts clean; the test switches persist separately in [StubConfig].
 */
object Rides {
    /** "Looking for captains…" lasts this long before a captain (or none) is found. */
    const val ASSIGN_MS = 2_000L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<() -> Unit>()
    private var chosenPickup: RidePlace? = null
    private var chosenPayment: Payment? = null

    /** The coupon applied on the Offers sheet, if any. */
    var coupon: String? = null

    var booking: Booking? = null
        private set

    /** Startup popups already shown in this process (each shows once per app start). */
    val shownPopups = HashSet<String>()

    /** The pickup: the place chosen by hand, else the current location, or null while it is "Fetching location…". */
    fun pickup(context: Context): RidePlace? =
        chosenPickup ?: if (StubConfig.isOn(context, Switches.PICKUP_UNKNOWN)) null else RideCatalog.CURRENT_LOCATION

    fun setPickup(place: RidePlace) {
        chosenPickup = place
    }

    fun payment(context: Context): Payment = chosenPayment ?: when (StubConfig.get(context, Switches.PAYMENT)) {
        "cash" -> Payment.CASH
        "wallet" -> Payment.WALLET
        else -> Payment.UPI
    }

    fun setPayment(p: Payment) {
        chosenPayment = p
    }

    fun addListener(l: () -> Unit) {
        listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    private fun changed() = listeners.toList().forEach { it() }

    fun book(context: Context, quote: RideQuote, pickup: RidePlace, drop: RidePlace): Booking {
        val b = Booking(quote, payment(context), pickup, drop)
        booking = b
        search(context.applicationContext, b)
        return b
    }

    /** Starts (or restarts, for "Try again") the captain search. */
    fun search(app: Context, b: Booking) {
        b.state = Booking.State.SEARCHING
        changed()
        main.postDelayed({
            if (booking !== b || b.state != Booking.State.SEARCHING) return@postDelayed
            val v = b.quote.vehicle
            if (StubConfig.isOn(app, Switches.NO_CAPTAINS)) {
                b.state = Booking.State.NO_CAPTAINS
                EventLog.record(app, "no_captains", linkedMapOf("vehicle" to v.label, "fare" to b.quote.fare, "screen" to "BookingActivity"))
            } else {
                val c = RideCatalog.captain(v)
                b.captain = c
                b.state = Booking.State.ASSIGNED
                EventLog.record(
                    app, "captain_assigned",
                    linkedMapOf(
                        "name" to c.name, "vehicle_number" to c.vehicleNumber, "model" to c.model, "pin" to RideCatalog.RIDE_PIN,
                        "eta" to b.quote.etaText, "vehicle" to v.label, "fare" to b.quote.fare, "payment" to b.payment.label,
                        "screen" to "BookingActivity",
                    ),
                )
            }
            changed()
        }, ASSIGN_MS)
    }

    fun cancel(context: Context, stage: String, reason: String?) {
        val b = booking ?: return
        EventLog.record(
            context, "cancel",
            linkedMapOf(
                "stage" to stage, "reason" to reason, "vehicle" to b.quote.vehicle.label, "fare" to b.quote.fare, "captain" to b.captain?.name,
                "pickup" to b.pickup.name, "drop" to b.drop.name, "screen" to "BookingActivity",
            ),
        )
        booking = null
        changed()
    }
}
