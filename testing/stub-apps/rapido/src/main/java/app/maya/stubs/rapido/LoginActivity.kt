package app.maya.stubs.rapido

import android.os.Bundle
import app.maya.stubs.core.LoginIds
import app.maya.stubs.core.LoginTexts
import app.maya.stubs.core.OtpLogin
import app.maya.stubs.core.StubActivity
import com.rapido.passenger.R

/**
 * The login wall (`login_wall`, on until a test turns it off): mobile number, then an OTP that
 * never arrives. The Play Store guides describe sign-up as "enter your mobile number to get an
 * OTP"; the exact wording here is a guess.
 */
class LoginActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OtpLogin(
            this,
            LoginTexts(
                brand = "rapido",
                title = "Enter your mobile number",
                subtitle = "We will send you an OTP to verify your number",
                continueLabel = "Continue",
                otpTitle = "Enter OTP",
                verifyLabel = "Verify",
                terms = "By continuing, you agree to the Terms & Conditions and Privacy Policy",
            ),
            LoginIds(R.id.mobile_number, R.id.login_continue, R.id.otp_input, R.id.login_error),
            RAPIDO_YELLOW,
        ).show()
    }
}
