package app.maya.stubs.rapido

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Toast
import app.maya.stubs.core.RideCatalog
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.Ui
import com.rapido.passenger.R

/**
 * The ride after "Book": "Looking for captains…", then after about two seconds the captain with
 * the ride PIN (Rapido uses one static PIN), vehicle number, model and ETA, or "No captains
 * available" with "Try again". "Cancel Ride" asks for a reason first. Nothing is booked anywhere.
 */
class BookingActivity : StubActivity() {
    private val refresh: () -> Unit = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Rides.addListener(refresh)
        render()
    }

    override fun onDestroy() {
        Rides.removeListener(refresh)
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goHome()

    private fun goHome() {
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    private fun render() {
        if (isFinishing) return
        val b = Rides.booking ?: return goHome()
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, null))
        root.addView(View(this).apply { setBackgroundColor(Color.rgb(226, 236, 222)) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 160)))
        val body = sheetBody(this)
        fun line(text: String, size: Float = 16f, bold: Boolean = false, id: Int = View.NO_ID, color: Int = Color.BLACK) =
            body.addView(Ui.text(this, text, size, bold = bold, id = id, color = color).apply { setPadding(0, Ui.dp(this@BookingActivity, 3), 0, Ui.dp(this@BookingActivity, 3)) })

        when (b.state) {
            Booking.State.SEARCHING -> {
                line("Looking for captains…", 22f, bold = true, id = R.id.booking_status)
                body.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true })
                line("${b.quote.vehicle.label} · ${b.quote.fareText} · ${b.payment.label}", id = R.id.booking_detail)
                line("${b.pickup.name} → ${b.drop.name}", 14f, color = Color.DKGRAY)
                body.addView(Ui.button(this, "Cancel Ride", R.id.cancel_search) { askCancel("searching") })
            }
            Booking.State.ASSIGNED -> {
                val c = b.captain!!
                line("Captain on the way", 22f, bold = true, id = R.id.booking_status)
                line("Arriving in ${b.quote.etaMinutes} min", 15f, id = R.id.captain_eta, color = Color.DKGRAY)
                body.addView(Ui.rowLayout(this).apply {
                    background = GradientDrawable().apply { setColor(Color.rgb(246, 246, 246)); cornerRadius = Ui.dp(this@BookingActivity, 8).toFloat() }
                    val p = Ui.dp(this@BookingActivity, 12)
                    setPadding(p, p, p, p)
                    addView(Ui.text(this@BookingActivity, "PIN", 14f, color = Color.DKGRAY))
                    addView(Ui.text(this@BookingActivity, RideCatalog.RIDE_PIN, 22f, bold = true, id = R.id.ride_pin).apply { setPadding(Ui.dp(this@BookingActivity, 12), 0, 0, 0) })
                })
                line(c.vehicleNumber, 20f, bold = true, id = R.id.vehicle_number)
                line(c.model, id = R.id.vehicle_model, color = Color.DKGRAY)
                line(c.name, 18f, bold = true, id = R.id.captain_name)
                line("★ ${c.rating}", id = R.id.captain_rating)
                line("${b.quote.vehicle.label} · ${b.quote.fareText} · ${b.payment.label}", 14f, id = R.id.booking_detail, color = Color.DKGRAY)
                body.addView(Ui.rowLayout(this).apply {
                    addView(Ui.iconButton(this@BookingActivity, android.R.drawable.ic_menu_call, "Call", R.id.call_captain) { record("call_captain", "name" to c.name) })
                    // The chat button has no label in this build, as some real icons do.
                    addView(Ui.iconButton(this@BookingActivity, android.R.drawable.sym_action_chat, null, R.id.message_captain) { record("message_captain", "name" to c.name) })
                    addView(Ui.iconButton(this@BookingActivity, android.R.drawable.ic_menu_share, "Share ride details", R.id.share_ride) { record("share_ride") })
                    addView(Ui.iconButton(this@BookingActivity, android.R.drawable.ic_dialog_alert, "Safety", R.id.safety) { record("safety") })
                })
                body.addView(Ui.button(this, "Cancel Ride", R.id.cancel_ride) { askCancel("assigned") })
            }
            Booking.State.NO_CAPTAINS -> {
                line("No captains available", 22f, bold = true, id = R.id.booking_status)
                line("All captains nearby are busy. Please try again in a few minutes.")
                line("${b.quote.vehicle.label} · ${b.quote.fareText} · ${b.payment.label}", id = R.id.booking_detail)
                body.addView(Ui.button(this, "Try again", R.id.retry_booking) {
                    record("retry", "vehicle" to b.quote.vehicle.label)
                    Rides.search(applicationContext, b)
                })
                body.addView(Ui.button(this, "Cancel", R.id.cancel_search) { cancel("no_captains", null) })
            }
        }
        root.addView(body)
        setContentView(root)
    }

    /** "Why do you want to cancel?": a reason, then "Cancel Ride", or "Don't cancel". */
    private fun askCancel(stage: String) {
        record("cancel_opened", "stage" to stage)
        val d = sheet(this)
        val body = sheetBody(this)
        body.addView(Ui.text(this, "Why do you want to cancel?", 20f, bold = true))
        val group = RadioGroup(this).apply { id = R.id.cancel_reason }
        val reasons = listOf("Captain asked me to cancel", "Captain is taking too long", "Changed my mind", "Booked by mistake", "Other")
        reasons.forEachIndexed { i, r -> group.addView(RadioButton(this).apply { id = View.generateViewId(); text = r; tag = i }) }
        body.addView(group)
        body.addView(yellowButton(this, "Cancel Ride", R.id.confirm_cancel) {
            val checked = group.findViewById<RadioButton>(group.checkedRadioButtonId)
            d.dismiss()
            cancel(stage, checked?.text?.toString())
        })
        body.addView(Ui.button(this, "Don't cancel", R.id.keep_ride) {
            record("cancel_kept", "stage" to stage)
            d.dismiss()
        })
        d.setContentView(body)
        d.show()
    }

    private fun cancel(stage: String, reason: String?) {
        Rides.removeListener(refresh)
        Rides.cancel(this, stage, reason)
        Toast.makeText(applicationContext, "Ride cancelled", Toast.LENGTH_SHORT).show()
        goHome()
    }
}
