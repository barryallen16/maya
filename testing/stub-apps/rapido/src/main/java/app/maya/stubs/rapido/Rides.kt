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

object Switches {
    val LOGIN_WALL = Switch("login_wall", listOf("on", "off"))
    val PROMO = Switch("promo", listOf("off", "on", "sticky"))
    val PROMO_DELAY = Switch("promo_delay", numeric = true)
    val LOCATION_DIALOG = Switch("location_dialog")
    val RATING = Switch("rating")
    val SURGE = Switch("surge")
    val NO_CAPTAINS = Switch("no_captains")
    val NO_CAB_CASH = Switch("no_cab_cash")
    val PICKUP_UNKNOWN = Switch("pickup_unknown")
    val ENTRY = Switch("entry", listOf("default", "alt"))
    val AUTOCOMPLETE_DELAY = Switch("autocomplete_delay", numeric = true)
    val SIMILAR_PLACES = Switch("similar_places")
    val CONFIRM_PICKUP = Switch("confirm_pickup")
    val PAYMENT = Switch("payment", listOf("upi", "cash", "wallet"))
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

enum class Payment(val label: String, val section: String, val subtitle: String) {
    WALLET("Rapido Wallet", "PERSONAL WALLETS", "₹65"),
    UPI("UPI", "UPI", "Pay using any UPI app"),
    CASH("Cash", "CASH", "Pay cash to the captain at the end of the ride"),
}

class Booking(val quote: RideQuote, val payment: Payment, val pickup: RidePlace, val drop: RidePlace) {
    enum class State { SEARCHING, ASSIGNED, NO_CAPTAINS }

    var state: State = State.SEARCHING
    var captain: Captain? = null
}

object Rides {
    const val ASSIGN_MS = 2_000L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<() -> Unit>()
    private var chosenPickup: RidePlace? = null
    private var chosenPayment: Payment? = null

    var coupon: String? = null

    var booking: Booking? = null
        private set

    val shownPopups = HashSet<String>()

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
