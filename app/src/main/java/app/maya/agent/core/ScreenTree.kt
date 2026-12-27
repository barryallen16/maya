package app.maya.agent.core

data class Bounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val area: Long get() = width.toLong() * height.toLong()
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2

    fun contains(x: Int, y: Int): Boolean {
        return x in left..right && y in top..bottom
    }
}

data class ScreenNode(
    val id: Int,
    val packageName: String,
    val label: String,
    val role: String,
    val viewId: String?,
    val bounds: Bounds,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val enabled: Boolean = true,
    val activeContact: String? = null,
    val password: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
) {
    fun toTargetInfo(): TargetInfo {
        return TargetInfo(
            packageName = packageName,
            label = label,
            role = role,
            activeContact = activeContact,
            viewId = viewId,
        )
    }

    fun matchesSnapshot(other: ScreenNode): Boolean {
        return packageName == other.packageName &&
            label == other.label &&
            role == other.role &&
            viewId == other.viewId &&
            bounds == other.bounds
    }
}

data class ScreenTree(
    val packageName: String,
    val nodes: List<ScreenNode>,
    val sensitiveMasked: Boolean = false,
    val hiddenCount: Int = 0,
) {
    val isEmpty: Boolean get() = nodes.isEmpty()

    fun findById(id: Int): ScreenNode? = nodes.firstOrNull { it.id == id }

    fun matchesContent(other: ScreenTree): Boolean {
        if (packageName != other.packageName || sensitiveMasked != other.sensitiveMasked) return false
        if (nodes.size != other.nodes.size) return false
        for (i in nodes.indices) {
            // A flipped switch is a real change even when nothing else on screen moves; without
            // this the agent hears "did not change" and taps the switch back.
            if (!nodes[i].matchesSnapshot(other.nodes[i]) || nodes[i].checked != other.nodes[i].checked) return false
        }
        return true
    }

    fun findAtPoint(x: Int, y: Int): ScreenNode? {
        return nodes
            .filter { it.bounds.contains(x, y) }
            .minWithOrNull(compareBy<ScreenNode>({ !it.clickable }, { it.bounds.area }))
    }

    fun findDraftMessage(): String? {
        val hints = setOf("message", "type a message", "text message", "search", "search…", "ask meta ai or search")
        val preferred = nodes.firstOrNull { node ->
            node.editable &&
                node.label.isNotBlank() &&
                node.label.trim().lowercase() !in hints &&
                (node.viewId?.endsWith(":id/entry") == true ||
                    node.viewId?.contains("compose", ignoreCase = true) == true)
        }
        if (preferred != null) return preferred.label.trim()
        return nodes.lastOrNull { node ->
            node.editable &&
                node.label.isNotBlank() &&
                node.label.trim().lowercase() !in hints &&
                node.viewId?.contains("search", ignoreCase = true) != true
        }?.label?.trim()
    }

    fun format(): String {
        val header = if (packageName.isBlank()) "package: unknown" else "package: $packageName"
        if (sensitiveMasked) {
            return "$header\n[MASKED: sensitive app screen]"
        }
        if (nodes.isEmpty()) {
            return "$header\n[empty]"
        }
        val lines = nodes.map { node ->
            val flags = buildList {
                if (node.clickable) add("clickable")
                if (node.editable) add("editable")
                if (node.scrollable) add("scrollable")
                if (node.checkable) add(if (node.checked) "on" else "off")
                if (!node.enabled) add("disabled")
                if (node.password) add("password")
            }
            val rolePart = if (node.role.isNotBlank()) " ${node.role}" else ""
            val labelPart = if (node.label.isNotBlank()) " \"${formatLabel(node.label)}\"" else ""
            val idSuffix = node.viewId?.substringAfter(":id/", "")?.takeIf { it.isNotEmpty() }
            val idPart = if (idSuffix != null && (node.clickable || node.editable)) " #$idSuffix" else ""
            val flagPart = if (flags.isNotEmpty()) " (${flags.joinToString(",")})" else ""
            "[${node.id}]$rolePart$labelPart$idPart$flagPart"
        }
        val body = "$header\n${lines.joinToString("\n")}"
        return if (hiddenCount > 0) "$body\n[truncated: $hiddenCount items hidden]" else body
    }

    private fun formatLabel(label: String): String = redactOtpLabel(stripScreenTags(label)).take(110)
}

private val SCREEN_TAG = Regex("</?screen(?:_content)?", RegexOption.IGNORE_CASE)

/**
 * A screen label as it may go into any model prompt: one-time codes redacted and the delimiting
 * tags removed, so on-screen text can neither leak a code nor close the untrusted block.
 */
fun promptSafeLabel(label: String): String = redactOtpLabel(stripScreenTags(label))

private fun stripScreenTags(label: String): String {
    var current = label
    while (true) {
        val next = SCREEN_TAG.replace(current, "")
        if (next == current) return current
        current = next
    }
}

private val OTP_KEYWORDS = listOf(
    "otp",
    "one-time",
    "one time",
    "verification",
    "passcode",
    "security code",
    "code is",
)
private val CODE_RUN = Regex("(?<!\\d)\\d{4,8}(?!\\d)")

fun redactOtpLabel(label: String): String {
    val flat = label.replace("\n", " ")
    return if (OTP_KEYWORDS.any { flat.lowercase().contains(it) }) {
        CODE_RUN.replace(flat, "[code]")
    } else {
        flat
    }
}

const val MAX_VISIBLE_NODES = 120

data class ScreenNodeSelection(
    val nodes: List<ScreenNode>,
    val oldToNewId: Map<Int, Int>,
)

fun selectScreenNodes(nodes: List<ScreenNode>, maxNodes: Int = MAX_VISIBLE_NODES): ScreenNodeSelection {
    val keptIndexes = nodes.indices
        .sortedWith(compareBy<Int>({ nodePriority(nodes[it]) }, { it }))
        .take(maxNodes)
        .sorted()
    val keptNodes = keptIndexes.mapIndexed { index, originalIndex ->
        nodes[originalIndex].copy(id = index + 1)
    }
    val oldToNewId = keptIndexes.mapIndexed { index, originalIndex ->
        nodes[originalIndex].id to index + 1
    }.toMap()
    return ScreenNodeSelection(keptNodes, oldToNewId)
}

fun <T> remapByOldToNewId(oldToNewId: Map<Int, Int>, values: Map<Int, T>): Map<Int, T> {
    return oldToNewId.mapNotNull { (oldId, newId) -> values[oldId]?.let { newId to it } }.toMap()
}

private fun nodePriority(node: ScreenNode): Int = when {
    node.editable -> 0
    node.clickable || node.scrollable -> 1
    else -> 2
}

object SensitiveApps {
    private val EXACT_PACKAGES = setOf(
        "com.google.android.apps.walletnfcrel",
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.sbi.lotusintouch",
        "com.hdfcbank.android.now",
        "com.snapwork.hdfc",
        "com.snapwork.idbi",
        "com.sbi.sbifreedomplus",
        "com.axis.mobile",
        "com.msf.kbank.mobile",
        "com.kotak.bank.mobile",
        "com.dreamplug.androidapp",
        "com.nextbillion.groww",
        "com.zerodha.kite3",
        "com.mobikwik_new",
        "io.metamask",
        "com.digilocker.android",
        "com.x8bit.bitwarden",
        "com.agilebits.onepassword",
        "com.lastpass.lpandroid",
        "keepass2android.keepass2android",
        "com.google.android.apps.authenticator2",
        "com.google.android.apps.healthdata",
        "com.google.android.apps.fitness",
    )

    private val PACKAGE_TOKENS = listOf(
        ".bank",
        "banking",
        ".upi",
        "paytm",
        "phonepe",
        "paisa",
        "gpay",
        "bitwarden",
        "1password",
        "lastpass",
        "keepass",
        "authenticator",
        "healthconnect",
    )

    fun isSensitive(packageName: String, extra: Set<String> = emptySet()): Boolean {
        val pkg = packageName.trim().lowercase()
        if (pkg.isEmpty()) return false
        if (pkg in EXACT_PACKAGES) return true
        if (extra.any { it.trim().lowercase() == pkg }) return true
        return PACKAGE_TOKENS.any { pkg.contains(it) }
    }

    fun parseExtra(raw: String): Set<String> =
        raw.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
}
