package app.maya.agent.task

import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree

/** App-independent readers over a captured screen: find by id or label, read prices and minutes. */
internal object ScreenQuery {
    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
    private val RUPEES = Regex("(?:₹|rs\\.?|inr)\\s?([0-9][0-9,]*)", RegexOption.IGNORE_CASE)
    private val MINUTES = Regex("(\\d+)\\s*(?:min|mins|minutes|நிமிட|मिनट)", RegexOption.IGNORE_CASE)

    fun norm(s: String): String = s.lowercase().replace(NON_WORD, " ").trim()

    fun words(s: String): List<String> = norm(s).split(' ').filter { it.isNotEmpty() }

    fun idOf(node: ScreenNode): String = node.viewId?.substringAfterLast('/').orEmpty()

    fun byId(tree: ScreenTree, vararg ids: String): ScreenNode? =
        tree.nodes.firstOrNull { n -> ids.any { it == idOf(n) } }

    /** The smallest node whose label matches: the most specific one, not the row that contains it. */
    fun byLabel(tree: ScreenTree, pattern: Regex, clickable: Boolean = false): ScreenNode? =
        tree.nodes.filter { pattern.containsMatchIn(it.label) && (!clickable || it.clickable) && it.enabled }
            .minByOrNull { it.bounds.area }

    fun has(tree: ScreenTree, pattern: Regex): Boolean = tree.nodes.any { pattern.containsMatchIn(it.label) }

    fun firstEditable(tree: ScreenTree): ScreenNode? = tree.nodes.firstOrNull { it.editable && it.enabled }

    fun rupees(text: String): Int? = RUPEES.find(text)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()

    /** The amount to pay in a row that may also show a struck-through original price: the lowest one. */
    fun payable(text: String): Int? = RUPEES.findAll(text).mapNotNull { it.groupValues[1].replace(",", "").toIntOrNull() }.minOrNull()

    fun minutes(text: String): Int? = MINUTES.find(text)?.groupValues?.get(1)?.toIntOrNull()

    /** A clickable node that contains [node] on screen, so a tap on a text reaches its row. */
    fun clickableAround(tree: ScreenTree, node: ScreenNode): ScreenNode? {
        if (node.clickable) return node
        return tree.nodes.filter {
            it.clickable && it.enabled && it.bounds.left <= node.bounds.centerX && it.bounds.right >= node.bounds.centerX &&
                it.bounds.top <= node.bounds.centerY && it.bounds.bottom >= node.bounds.centerY
        }.minByOrNull { it.bounds.area }
    }

    /**
     * How well a label matches what the user asked for, 0..1: the share of the wanted words that
     * appear in the label, with a small bonus when the label starts with the first wanted word.
     */
    fun matchScore(label: String, wanted: String): Double {
        val want = words(wanted).filter { it.length > 1 }
        if (want.isEmpty()) return 0.0
        val have = words(label).toSet()
        val hits = want.count { w -> have.any { h -> h == w || (w.length >= 4 && (h.startsWith(w) || w.startsWith(h) && h.length >= 4)) } }
        val base = hits.toDouble() / want.size
        val starts = words(label).firstOrNull()?.let { it == want.first() } == true
        return (base + if (starts) 0.1 else 0.0).coerceAtMost(1.0)
    }

    /** The clickable rows that best match [wanted], best first, with their scores. */
    fun bestRows(tree: ScreenTree, wanted: String, exclude: Set<Int> = emptySet(), minScore: Double = 0.5): List<Pair<ScreenNode, Double>> =
        tree.nodes.asSequence()
            .filter { it.id !in exclude && !it.editable && it.label.isNotBlank() }
            .mapNotNull { n -> clickableAround(tree, n)?.let { row -> row to matchScore(n.label, wanted) } }
            .filter { it.second >= minScore }
            .groupBy { it.first.id }
            .map { (_, hits) -> hits.maxBy { it.second } }
            .sortedWith(compareByDescending<Pair<ScreenNode, Double>> { it.second }.thenBy { it.first.bounds.top })
            .toList()
}
