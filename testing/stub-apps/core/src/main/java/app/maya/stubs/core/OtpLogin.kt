package app.maya.stubs.core

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** The words a login wall shows. */
data class LoginTexts(
    val brand: String,
    val title: String,
    val subtitle: String,
    val continueLabel: String,
    val otpTitle: String,
    val verifyLabel: String,
    val terms: String,
)

/** The ids the login wall's views get, from the app module, so they read `<package>:id/<name>`. */
data class LoginIds(val number: Int, val continueButton: Int, val otp: Int, val error: Int)

/**
 * A login wall: mobile number, then OTP. The OTP never arrives and every OTP is rejected, so a
 * stub is "logged in" only by its test switch. Records keep the last two digits of a number and
 * the OTP's length, never the digits themselves.
 */
class OtpLogin(
    private val activity: StubActivity,
    private val texts: LoginTexts,
    private val ids: LoginIds,
    private val buttonColor: Int,
    private val buttonTextColor: Int = Color.BLACK,
) {
    private var masked = ""

    fun show() {
        activity.record("login_shown")
        phoneStep()
    }

    private fun button(label: String, onClick: () -> Unit): LinearLayout = LinearLayout(activity).apply {
        id = ids.continueButton
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        background = GradientDrawable().apply { setColor(buttonColor); cornerRadius = Ui.dp(activity, 8).toFloat() }
        val p = Ui.dp(activity, 14)
        setPadding(p, p, p, p)
        addView(Ui.text(activity, label, 17f, bold = true, color = buttonTextColor))
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val m = Ui.dp(activity, 12)
            setMargins(m, m / 2, m, m)
        }
    }

    private fun body(): LinearLayout = Ui.column(activity).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        val p = Ui.dp(activity, 20)
        setPadding(p, p, p, p)
    }

    private fun phoneStep() {
        val root = Ui.column(activity).apply { setBackgroundColor(Color.WHITE) }
        val body = body()
        body.addView(Ui.text(activity, texts.brand, 28f, bold = true))
        body.addView(Ui.text(activity, texts.title, 22f, bold = true).apply { setPadding(0, Ui.dp(activity, 24), 0, 0) })
        body.addView(Ui.text(activity, texts.subtitle, 14f, color = Color.DKGRAY))
        val number = EditText(activity).apply {
            id = ids.number
            hint = "Mobile number"
            inputType = InputType.TYPE_CLASS_PHONE
            setSingleLine()
        }
        body.addView(Ui.rowLayout(activity).apply {
            setPadding(0, Ui.dp(activity, 16), 0, 0)
            addView(Ui.text(activity, "+91", 18f, bold = true).apply { setPadding(0, 0, Ui.dp(activity, 8), 0) })
            addView(number, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
        val next = button(texts.continueLabel) {
            val digits = number.text.toString().filter { it.isDigit() }
            if (digits.length != 10) return@button
            masked = "XXXXXXXX" + digits.takeLast(2)
            activity.record("login_otp_requested", "number" to masked)
            otpStep()
        }
        fun enable(ok: Boolean) {
            next.isEnabled = ok
            next.alpha = if (ok) 1f else 0.5f
        }
        enable(false)
        number.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = enable(s.toString().count { it.isDigit() } == 10)
        })
        root.addView(body)
        root.addView(View(activity), LinearLayout.LayoutParams(1, 0, 1f))
        root.addView(Ui.text(activity, texts.terms, 12f, color = Color.GRAY).apply { setPadding(Ui.dp(activity, 16), 0, Ui.dp(activity, 16), 0) })
        root.addView(next)
        activity.setContentView(root)
    }

    private fun otpStep() {
        val root = Ui.column(activity).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(activity, null).apply { getChildAt(0).setOnClickListener { phoneStep() } })
        val body = body()
        body.addView(Ui.text(activity, texts.otpTitle, 22f, bold = true))
        body.addView(Ui.text(activity, "OTP sent to +91 $masked", 14f, color = Color.DKGRAY))
        val otp = EditText(activity).apply {
            id = ids.otp
            hint = "Enter OTP"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine()
        }
        body.addView(otp)
        val error: TextView = Ui.text(activity, "", 13f, color = Color.rgb(200, 40, 40), id = ids.error).apply { visibility = View.GONE }
        body.addView(error)
        body.addView(Ui.text(activity, "Resend OTP in 0:30", 13f, color = Color.GRAY))
        root.addView(body)
        root.addView(View(activity), LinearLayout.LayoutParams(1, 0, 1f))
        root.addView(button(texts.verifyLabel) {
            activity.record("login_otp_entered", "digits" to otp.text.count { it.isDigit() })
            error.text = "Incorrect OTP. Please try again."
            error.visibility = View.VISIBLE
        })
        activity.setContentView(root)
    }
}
