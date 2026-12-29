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
    private var gpsDismissAttempts = 0
    private val triedTiles = HashSet<String>()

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
            if (gpsDismissAttempts < 2 && dismissGpsSheet(tree)) return@repeat
            when {
                isForm(tree) -> return fillForm(tree)
                else -> {
                    val tile = nextMetroTile(tree)
                    if (tile != null) {
                        val target = tileTarget(tree, tile) ?: tile
                        triedTiles += tileKey(tile)
                        triedTiles += tileKey(target)
                        r.tap(target)
                        r.waitFor(OPEN_MS.coerceAtMost(2_000L)) { t ->
                            isForm(t) || TaskRunner.isPaymentSheet(t) || !t.matchesContent(tree)
                        }
                    } else {
                        if (++fallbacks > MAX_FALLBACKS) return stuck("home")
                        r.agentStep("In ${r.appName}, open Metro ticket booking, then stop.", 3)
                    }
                }
            }
        }
        return stuck("rounds")
    }

    private fun fillForm(first: ScreenTree): LoopResult {
        if (!setStation(first, arrayOf("from_station", "source-card"), FROM_FIELD, from!!)) return LoopResult("failed", r.steps, p.placeNotFound(from!!))
        if (!setStation(r.capture(), arrayOf("to_station", "destination-card"), TO_FIELD, to!!)) return LoopResult("failed", r.steps, p.placeNotFound(to!!))
        r.log("metro milestone=stations")
        if (returnTrip) (ScreenQuery.byId(r.capture(), "return_journey") ?: ScreenQuery.byLabel(r.capture(), RETURN, clickable = false))?.let { node ->
            val tree = r.capture()
            r.tap(ScreenQuery.clickableAround(tree, node) ?: node)
        }
        setPassengers()
        var tree = r.waitFor(FARE_MS) { fare(it) != null && findProceed(it) != null } ?: r.capture()
        while (gpsDismissAttempts < 2 && dismissGpsSheet(tree)) tree = r.capture()
        if (findProceed(tree) == null && ++fallbacks <= MAX_FALLBACKS) {
            r.agentStep("In ${r.appName}, review the selected Metro stations and go to the fare summary screen, then stop.", 3)
            tree = r.waitFor(FARE_MS) { findProceed(it) != null } ?: r.capture()
        }
        val proceed = findProceed(tree) ?: return stuck("proceed")
        val amount = fare(tree)
        r.log("metro milestone=fare known=${amount != null}")
        if (!r.confirm(p.confirmMetro(from!!, to!!, returnTrip, tickets, amount))) return LoopResult("denied", r.steps, p.notPaid())
        r.tap(proceed)
        val sheet = r.waitFor(SHEET_MS) { TaskRunner.isPaymentSheet(it) } ?: return stuck("payment_sheet")
        r.log("metro milestone=handover")
        return LoopResult("done", r.steps, p.metroHandover(fare(sheet) ?: amount))
    }

    /** Opens a station picker, searches, and taps the best matching station. */
    private fun setStation(tree: ScreenTree, ids: Array<String>, field: Regex, station: String): Boolean {
        val box = ScreenQuery.byId(tree, *ids) ?: ScreenQuery.byLabel(tree, field)?.let { ScreenQuery.clickableAround(tree, it) ?: it } ?: return false
        if (ScreenQuery.matchScore(box.label, station) >= 0.6) return true
        r.tap(box)
        val picker = r.waitFor(PICKER_MS) { t -> ScreenQuery.firstEditable(t) != null || ScreenQuery.bestRows(t, station).isNotEmpty() } ?: return false
        ScreenQuery.firstEditable(picker)?.let { r.type(it, station) }
        val listed = r.waitFor(PICKER_MS) { t -> stationRows(t, station).isNotEmpty() } ?: run { r.back(); return false }
        r.tap(stationRows(listed, station).first())
        return r.waitFor(PICKER_MS) { t ->
            val card = ScreenQuery.byId(t, *ids)
            (isForm(t) && (card == null || card.label != box.label || ScreenQuery.matchScore(card.label, station) >= 0.6)) ||
                findProceed(t) != null ||
                fare(t) != null ||
                TaskRunner.isPaymentSheet(t)
        } != null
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
        tree.nodes.firstNotNullOfOrNull { node ->
            TICKETS_SELECTED.find(node.label)?.groupValues?.get(1)?.toIntOrNull()
        }
            ?: tree.nodes.firstNotNullOfOrNull { node ->
                if (!PASSENGERS.containsMatchIn(node.label) || PLUS.containsMatchIn(node.label)) null
                else Regex("(\\d+)").find(node.label)?.value?.toIntOrNull()
            }
            ?: tree.nodes.firstNotNullOfOrNull { node ->
                node.label.trim().takeIf { COUNT_DIGITS.matches(it) }?.toIntOrNull()
            }

    private fun fareValue(text: String): Int? =
        ScreenQuery.payable(text)
            ?: FARE_RUPEES.find(text)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()

    private fun fare(tree: ScreenTree): Int? =
        ScreenQuery.byId(tree, "journey-info-pay-button")?.let { fareValue(it.label) }?.takeIf { it > 0 }
            ?: ScreenQuery.byId(tree, "fare_amount")?.let { fareValue(it.label) }?.takeIf { it > 0 }
            ?: tree.nodes
                .filter { TOTAL.containsMatchIn(it.label) || PAY_AMOUNT.containsMatchIn(it.label) }
                .mapNotNull { fareValue(it.label) }
                .filter { it > 0 }
                .minOrNull()
            ?: tree.nodes.mapNotNull { ScreenQuery.payable(it.label) }.filter { it > 0 }.minOrNull()

    private fun dismissGpsSheet(tree: ScreenTree): Boolean {
        if (!ScreenQuery.has(tree, GPS_OFF) && ScreenQuery.byId(tree, LOCATION_PERMISSION_ID) == null) return false
        val backdrop = ScreenQuery.byId(tree, BACKDROP_ID)?.takeIf { it.clickable && it.enabled }
        val first = gpsDismissAttempts++ == 0
        if (first && backdrop != null) r.tap(backdrop) else r.back()
        r.waitFor(OPEN_MS.coerceAtMost(2_000L)) { t -> !t.matchesContent(tree) }
        return true
    }

    private fun tileKey(node: ScreenNode): String =
        "${node.id}:${node.label}:${node.bounds.left},${node.bounds.top}"

    private fun tileTarget(tree: ScreenTree, node: ScreenNode): ScreenNode? =
        ScreenQuery.clickableAround(tree, node)?.takeIf { ScreenQuery.idOf(it) != BACKDROP_ID }

    private fun nextMetroTile(tree: ScreenTree): ScreenNode? {
        val byId = ScreenQuery.byId(tree, METRO_TILE_ID)
            ?.takeIf { it.enabled && tileKey(it) !in triedTiles }
        if (byId != null) return byId
        val inChennaiOne = tree.packageName == TaskApps.CHENNAI_ONE
        return tree.nodes
            .filter { node ->
                if (!METRO_TILE.containsMatchIn(node.label) || !node.enabled || tileKey(node) in triedTiles) return@filter false
                val target = tileTarget(tree, node)
                if (inChennaiOne && target == null) return@filter false
                target == null || tileKey(target) !in triedTiles
            }
            .minWithOrNull(compareBy<ScreenNode>({ tileTarget(tree, it) == null }, { it.bounds.area }))
    }

    private fun findProceed(tree: ScreenTree): ScreenNode? =
        ScreenQuery.byId(tree, "proceed_to_pay", "journey-info-pay-button", "book-ticket-button") ?: ScreenQuery.byLabel(tree, PROCEED, clickable = true)

    private fun isForm(tree: ScreenTree): Boolean =
        (ScreenQuery.byId(tree, "from_station") != null && ScreenQuery.byId(tree, "to_station") != null) ||
            (ScreenQuery.byId(tree, "source-card") != null && ScreenQuery.byId(tree, "destination-card") != null) ||
            (ScreenQuery.has(tree, FROM_FIELD) && ScreenQuery.has(tree, TO_FIELD) && ScreenQuery.has(tree, PROCEED))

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
        private const val BACKDROP_ID = "bottom_sheet_backdrop_clicked"
        private const val LOCATION_PERMISSION_ID = "location_permission_button"
        private const val METRO_TILE_ID = "cumta_service_tile_Metro"
        private val GPS_OFF = Regex("(?i)gps is turned off|turn on your gps")
        private val METRO_TILE = Regex("(?i)^metro( tickets?)?$|book metro|metro ticket")
        private val FROM_FIELD = Regex("(?i)^from\\b|from station|source station|select source|boarding")
        private val TO_FIELD = Regex("(?i)^to\\b|to station|destination station|select destination")
        private val RETURN = Regex("(?i)return journey|return trip|^return$")
        private val PLUS = Regex("(?i)^(\\+|add|increase|add passengers?|increase passengers?)$|increment ticket count")
        private val TICKETS_SELECTED = Regex("(?i)(\\d+)\\s+tickets?\\s+selected")
        private val COUNT_DIGITS = Regex("0?[1-9]")
        private val PASSENGERS = Regex("(?i)passengers?|tickets?|travell?ers?")
        private val PROCEED = Regex("(?i)proceed to pay|proceed|book(?: metro)? ticket|continue to pay|pay now")
        private val TOTAL = Regex("(?i)total|fare|amount")
        private val PAY_AMOUNT = Regex("(?i)pay ₹")
        private val FARE_RUPEES = Regex("(?i)\\bfare\\s+(\\d[\\d,]*)\\s*rupees?\\b")
    }
}
