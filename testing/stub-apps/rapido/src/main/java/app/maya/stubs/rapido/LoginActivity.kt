package app.maya.stubs.rapido

import android.os.Bundle
import app.maya.stubs.core.LoginIds
import app.maya.stubs.core.LoginTexts
import app.maya.stubs.core.OtpLogin
import app.maya.stubs.core.StubActivity
import com.rapido.passenger.R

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
