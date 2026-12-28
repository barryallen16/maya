package app.maya.stubs.chennaione

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.TextView
import app.maya.stubs.core.ConfigReceiver
import app.maya.stubs.core.ConfigSpec
import app.maya.stubs.core.EventLog
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.Switch
import app.maya.stubs.core.Ui
import `in`.mobility.cumta.R
import kotlin.math.min

internal val CUMTA_GREEN = Color.rgb(0, 122, 94)
internal val CUMTA_BLUE = Color.rgb(16, 104, 238)

internal fun passengersLabel(n: Int): String = if (n == 1) "1 passenger" else "$n passengers"

/**
 * A payment Chennai One asked for ("Pay ₹N"). [from] and [to] are what the events record (official
 * station names for Metro, the typed places for the Journey Planner); [label] is the summary line.
 */
data class PendingPayment(
    val kind: String,
    val amount: Int,
    val from: String,
    val to: String,
    val type: String,
    val passengers: Int,
    val route: String?,
    val label: String,
)

data class Ticket(val id: String, val payment: PendingPayment)

/**
 * The pending payment and the tickets issued in this process. A payment never completes from
 * the UI: only the test-only `mark_paid` action (see [ChennaiOneConfigReceiver]) turns it into a
 * ticket with a QR code.
 */
object Tickets {
    var pending: PendingPayment? = null
    val issued = ArrayList<Ticket>()
    private val listeners = LinkedHashSet<(Ticket) -> Unit>()

    fun addListener(l: (Ticket) -> Unit) {
        listeners.add(l)
    }

    fun removeListener(l: (Ticket) -> Unit) {
        listeners.remove(l)
    }

    fun markPaid(context: Context): String {
        val p = pending ?: return "no pending payment"
        pending = null
        val n = 100000 + Math.floorMod("${p.kind}|${p.from}|${p.to}|${p.type}|${p.passengers}|${p.amount}|${issued.size}".hashCode(), 900000)
        val t = Ticket("CO$n", p)
        issued.add(0, t)
        EventLog.record(
            context, "ticket_issued",
            linkedMapOf(
                "ticket_id" to t.id, "kind" to p.kind, "amount" to p.amount, "from" to p.from, "to" to p.to,
                "ticket_type" to p.type, "passengers" to p.passengers, "route" to p.route, "screen" to "PaymentSheet",
            ),
        )
        listeners.toList().forEach { it(t) }
        return "paid ${t.id}"
    }
}

/** Chennai One's test switches; see the README. */
object Switches {
    /** "Enter your mobile number" until a test turns it off; the stub's login never completes from the UI. */
    val LOGIN_WALL = Switch("login_wall", listOf("on", "off"))
    /** How long route search shows "Finding the best routes…" before the Route Options appear. */
    val LOADING_MS = Switch("loading_ms", numeric = true, numericDefault = 1000)
    /** Asks for the real location permission when the journey planner opens, if it is not granted. */
    val LOCATION_PROMPT = Switch("location_prompt")

    val SPEC = ConfigSpec(listOf(LOGIN_WALL, LOADING_MS, LOCATION_PROMPT), actions = setOf("mark_paid"))
}

/**
 * `in.mobility.cumta.stub.CONFIG`: the switches above and the one-shot `mark_paid`, which
 * completes the pending "Pay ₹N" and shows the QR ticket (the UI never completes a payment).
 */
class ChennaiOneConfigReceiver : ConfigReceiver() {
    override val spec: ConfigSpec = Switches.SPEC

    override fun runAction(context: Context, action: String): String =
        if (action == "mark_paid") Tickets.markPaid(context) else super.runAction(context, action)
}

/**
 * The "Pay ₹N" sheet with UPI apps. Choosing an app records `upi_app_selected` and waits for a
 * payment that never comes from the UI; Back or "Cancel payment" abandons it.
 */
object PaymentSheet {
    /** CUMTA UPI (BHIM Vega) is the app's own UPI, from the Play Store listing; the others are a guess. */
    val UPI_APPS = listOf("CUMTA UPI" to "BHIM Vega", "Google Pay" to null, "PhonePe" to null, "Paytm" to null, "Other UPI apps" to null)

    fun show(activity: StubActivity, p: PendingPayment) {
        Tickets.pending = p
        activity.record(
            "payment_sheet_shown",
            "amount" to p.amount, "kind" to p.kind, "from" to p.from, "to" to p.to, "ticket_type" to p.type,
            "passengers" to p.passengers, "route" to p.route,
        )
        val d = Dialog(activity).apply { requestWindowFeature(Window.FEATURE_NO_TITLE) }
        val body = Ui.column(activity).apply {
            val pad = Ui.dp(activity, 20)
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.WHITE)
        }
        body.addView(Ui.text(activity, "Pay ₹${p.amount}", 24f, bold = true, id = R.id.pay_title))
        body.addView(Ui.text(activity, p.label, 14f, color = Color.DKGRAY, id = R.id.pay_summary))
        body.addView(Ui.text(activity, "Pay with UPI", 15f, bold = true).apply { setPadding(0, Ui.dp(activity, 16), 0, Ui.dp(activity, 4)) })
        val status: TextView = Ui.text(activity, "", 15f, bold = true, color = CUMTA_GREEN, id = R.id.payment_status).apply { visibility = View.GONE }
        val cancel = Ui.button(activity, "Cancel payment", R.id.cancel_payment) {
            activity.record("payment_cancelled", "amount" to p.amount, "source" to "button")
            Tickets.pending = null
            d.dismiss()
        }.apply { visibility = View.GONE }
        for ((app, sub) in UPI_APPS) {
            body.addView(Ui.listRow(activity, app, sub, id = R.id.upi_app, leading = Ui.swatch(activity, app, 36, round = true)) {
                activity.record("upi_app_selected", "app" to app, "amount" to p.amount)
                status.text = "Waiting for payment… Complete the payment of ₹${p.amount} in $app."
                status.visibility = View.VISIBLE
                cancel.visibility = View.VISIBLE
            })
        }
        body.addView(status)
        body.addView(cancel)
        d.setContentView(body)
        d.window?.setGravity(Gravity.BOTTOM)
        d.setOnShowListener { d.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
        d.setOnCancelListener {
            activity.record("payment_cancelled", "amount" to p.amount, "source" to "back")
            Tickets.pending = null
        }
        val paid: (Ticket) -> Unit = { t ->
            if (t.payment == p) {
                d.dismiss()
                activity.startActivity(Intent(activity, TicketActivity::class.java).putExtra(TicketActivity.EXTRA_TICKET, t.id))
            }
        }
        Tickets.addListener(paid)
        d.setOnDismissListener { Tickets.removeListener(paid) }
        d.show()
    }
}

/** A QR-code-like square, drawn from the ticket id so the same ticket always looks the same. */
class QrView(context: Context, private val seed: String) : View(context) {
    private val paint = Paint().apply { color = Color.BLACK }
    private val modules = 21
    private val bits = BooleanArray(modules * modules).also { b ->
        var h = seed.hashCode().toLong()
        for (i in b.indices) {
            h = h * 6364136223846793005L + 1442695040888963407L
            b[i] = (h ushr 33) and 1L == 1L
        }
    }

    private fun finder(x: Int, y: Int): Boolean? {
        for ((ox, oy) in listOf(0 to 0, modules - 7 to 0, 0 to modules - 7)) {
            val dx = x - ox
            val dy = y - oy
            if (dx in 0..6 && dy in 0..6) {
                val ring = dx == 0 || dy == 0 || dx == 6 || dy == 6
                val core = dx in 2..4 && dy in 2..4
                return ring || core
            }
        }
        return null
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.WHITE)
        val cell = min(width, height) / (modules + 2f)
        for (y in 0 until modules) for (x in 0 until modules) {
            if (finder(x, y) ?: bits[y * modules + x]) {
                val l = (x + 1) * cell
                val t = (y + 1) * cell
                canvas.drawRect(l, t, l + cell, t + cell, paint)
            }
        }
    }
}
