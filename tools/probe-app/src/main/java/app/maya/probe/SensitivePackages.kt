package app.maya.probe

internal object SensitivePackages {
    val ALL: Set<String> = setOf(
        "com.sbi.lotusintouch",
        "com.snapwork.hdfc",
        "com.csam.icici.bank.imobile",
        "com.axis.mobile",
        "com.msf.kbank.mobile",
        "com.phonepe.app",
        "net.one97.paytm",
        "com.google.android.apps.nbu.paisa.user",
        "in.org.npci.upiapp",
        "com.bitwarden.mobile",
        "com.onepassword.android",
        "com.lastpass.lpandroid",
    )

    fun isMasked(pkg: String?): Boolean = pkg != null && pkg in ALL
}
