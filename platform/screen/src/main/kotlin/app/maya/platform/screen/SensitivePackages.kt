package app.maya.platform.screen

/**
 * Banking, UPI and password-manager packages masked in snapshots. Base design §5.1, PRIV-4.
 *
 * shortcut: the list mirrors `policy/sensitive_packages.json` because that file is not a resource
 * of `:platform:screen`; upgrade when `:core:policy` exposes a sensitive-package loader.
 */
object SensitivePackages {
    private val EXACT: Set<String> = setOf(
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

    /** True when [pkg] is a masked payment, banking or password-manager package. */
    fun isSensitive(pkg: String?): Boolean = pkg != null && pkg.trim().lowercase() in EXACT
}
