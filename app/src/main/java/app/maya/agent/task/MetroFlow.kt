package app.maya.agent.task

import app.maya.agent.core.LoopResult
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree

/**
 * Buying a metro ticket: Metro opened, From and To stations set, single or return, passengers,
 * the fare read, the spoken yes, then Proceed to Pay. Payment is always left to the user: Maya
 * stops on the payment sheet and says the amount.
 */
internal class MetroFlow(private val r: TaskRunner, private val pkg: String) {
    private val p = r.phrases
    private var from: String? = r.task.slot("from")
    private var to: String? = r.task.slot("to")
    private val tickets: Int = r.task.slot("tickets")?.toIntOrNull()?.coerceIn(1, MAX_TICKETS) ?: 1
    private val returnTrip: Boolean = r.task.slot("journey")?.lowercase()?.startsWith("return") == true
    private var fallbacks = 0

    fun run(): LoopResult {
        if (from == null || to == null) {
            val answer = r.ask(p.needStations()) ?: return LoopResult("needs_input", 0, p.needStations())
            val parts = answer.split(Regex("(?i)\\s+(to|-|tak|க்கு|varaikkum)\\s+"), limit = 2)
            if (parts.size == 2) { from = from ?: parts[0].trim(); to = to ?: parts[1].trim() } else return LoopResult("needs_input", 0, p.needStations())
        }
        repeat(MAX_ROUNDS) {
            if (r.stopped()) return LoopResult("stopped", r.steps, "Stopped")
            val tree = r.capture()
            if (tree.packageName != pkg) {
                if (!r.open(pkg) || r.waitFor(OPEN_MS) { it.packageName == pkg } == null) return stuck("open")
                return@repeat
            }
            if (!isForm(tree) && TaskRunner.isPaymentSheet(tree)) return LoopResult("done", r.steps, p.metroHandover(fare(tree)))
            if (r.dismissBlockers(tree, emptyList())) return@repeat
            when {
                isForm(tree) -> return fillForm(tree)
                ScreenQuery.byLabel(tree, METRO_TILE, clickable = false) != null ->
                    ScreenQuery.byLabel(tree, METRO_TILE)?.let { r.tap(ScreenQuery.clickableAround(tree, it) ?: it) }
                else -> {
                    if (++fallbacks > MAX_FALLBACKS) return stuck("home")
                    r.agentStep("In ${r.appName}, open Metro ticket booking, then stop.", 3)
                }
            }
        }
        return stuck("rounds")
    }

    private fun fillForm(first: ScreenTree): LoopResult {
        if (!setStation(first, "from_station", FROM_FIELD, from!!)) return LoopResult("failed", r.steps, p.placeNotFound(from!!))
        if (!setStation(r.capture(), "to_station", TO_FIELD, to!!)) return LoopResult("failed", r.steps, p.placeNotFound(to!!))
        r.log("metro milestone=stations")
        if (returnTrip) (ScreenQuery.byId(r.capture(), "return_journey") ?: ScreenQuery.byLabel(r.capture(), RETURN, clickable = false))?.let { node ->
            val tree = r.capture()
            r.tap(ScreenQuery.clickableAround(tree, node) ?: node)
        }
        setPassengers()
        val tree = r.waitFor(FARE_MS) { fare(it) != null } ?: r.capture()
        val amount = fare(tree)
        r.log("metro milestone=fare known=${amount != null}")
        if (!r.confirm(p.confirmMetro(from!!, to!!, returnTrip, tickets, amount))) return LoopResult("denied", r.steps, p.notPaid())
        val proceed = ScreenQuery.byId(tree, "proceed_to_pay") ?: ScreenQuery.byLabel(tree, PROCEED, clickable = true) ?: return stuck("proceed")
        r.tap(proceed)
        val sheet = r.waitFor(SHEET_MS) { TaskRunner.isPaymentSheet(it) } ?: return stuck("payment_sheet")
        r.log("metro milestone=handover")
        return LoopResult("done", r.steps, p.metroHandover(fare(sheet) ?: amount))
    }

    /** Opens a station picker, searches, and taps the best matching station. */
    private fun setStation(tree: ScreenTree, id: String, field: Regex, station: String): Boolean {
        val box = ScreenQuery.byId(tree, id) ?: ScreenQuery.byLabel(tree, field)?.let { ScreenQuery.clickableAround(tree, it) ?: it } ?: return false
        if (ScreenQuery.matchScore(box.label, station) >= 0.6) return true
        r.tap(box)
        val picker = r.waitFor(PICKER_MS) { t -> ScreenQuery.firstEditable(t) != null || ScreenQuery.bestRows(t, station).isNotEmpty() } ?: return false
        ScreenQuery.firstEditable(picker)?.let { r.type(it, station) }
        val listed = r.waitFor(PICKER_MS) { t -> stationRows(t, station).isNotEmpty() } ?: run { r.back(); return false }
        r.tap(stationRows(listed, station).first())
        return r.waitFor(PICKER_MS) { t -> isForm(t) } != null
    }

    private fun stationRows(tree: ScreenTree, station: String): List<ScreenNode> {
        val edit = ScreenQuery.firstEditable(tree)
        return ScreenQuery.bestRows(tree, station, setOfNotNull(edit?.id), minScore = 0.6).map { it.first }
    }

    /** Taps "+" until the passenger count reads [tickets]. */
    private fun setPassengers() {
        if (tickets <= 1) return
        repeat(MAX_TICKETS) {
            val tree = r.capture()
            val current = passengerCount(tree) ?: return
            if (current >= tickets) return
            val plus = ScreenQuery.byId(tree, "passengers_plus") ?: ScreenQuery.byLabel(tree, PLUS, clickable = true) ?: return
            r.tap(plus)
        }
    }

    private fun passengerCount(tree: ScreenTree): Int? =
        tree.nodes.firstOrNull { PASSENGERS.containsMatchIn(it.label) }?.let { Regex("(\\d+)").find(it.label)?.value?.toIntOrNull() }
            ?: tree.nodes.firstOrNull { it.label.trim().matches(Regex("[1-9]")) }?.label?.trim()?.toIntOrNull()

    private fun fare(tree: ScreenTree): Int? =
        ScreenQuery.byId(tree, "fare_amount")?.let { ScreenQuery.rupees(it.label) } ?: tree.nodes.filter { TOTAL.containsMatchIn(it.label) || PAY_AMOUNT.containsMatchIn(it.label) }
            .mapNotNull { ScreenQuery.rupees(it.label) }.maxOrNull()
            ?: tree.nodes.mapNotNull { ScreenQuery.rupees(it.label) }.maxOrNull()

    private fun isForm(tree: ScreenTree): Boolean =
        (ScreenQuery.byId(tree, "from_station") != null && ScreenQuery.byId(tree, "to_station") != null) ||
            ScreenQuery.has(tree, FROM_FIELD) && ScreenQuery.has(tree, TO_FIELD) && ScreenQuery.has(tree, PROCEED)

    private fun stuck(where: String): LoopResult {
        r.log("metro stuck=$where")
        return LoopResult("stuck", r.steps, p.stuck(r.appName))
    }

    companion object {
        private const val MAX_ROUNDS = 10
        private const val MAX_FALLBACKS = 2
        private const val MAX_TICKETS = 6
        private const val OPEN_MS = 6_000L
        private const val PICKER_MS = 4_000L
        private const val FARE_MS = 3_000L
        private const val SHEET_MS = 5_000L
        private val METRO_TILE = Regex("(?i)^metro( tickets?)?$|book metro|metro ticket")
        private val FROM_FIELD = Regex("(?i)^from\\b|from station|source station|select source|boarding")
        private val TO_FIELD = Regex("(?i)^to\\b|to station|destination station|select destination")
        private val RETURN = Regex("(?i)return journey|return trip|^return$")
        private val PLUS = Regex("(?i)^(\\+|add|increase|add passengers?|increase passengers?)$")
        private val PASSENGERS = Regex("(?i)passengers?|tickets?|travell?ers?")
        private val PROCEED = Regex("(?i)proceed to pay|proceed|book ticket|continue to pay|pay now")
        private val TOTAL = Regex("(?i)total|fare|amount")
        private val PAY_AMOUNT = Regex("(?i)pay ₹")
    }
}
