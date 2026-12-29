package app.maya.probe

/**
 * Mirror of policy/sensitive_packages.json (base design §5.2, PRIV-4): snapshots of these
 * packages set `masked = true` and carry no nodes.
 */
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
