package app.maya.agent.task

import app.maya.agent.core.LoopResult
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree

internal class RideFlow(private val r: TaskRunner, private val pkg: String) {
    private val p = r.phrases
    private var drop: String? = r.task.slot("to")
    private val pickupWanted: String? = r.task.slot("from")
    private val vehicleWanted: String? = r.task.slot("vehicle")
    private var pickupDone = false
    private var dropTyped = false
    private var dropTries = 0
    private var fallbacks = 0

    fun run(): LoopResult {
        if (drop == null) {
            drop = r.ask(p.needDestination()) ?: return LoopResult("needs_input", 0, p.needDestination())
        }
        repeat(MAX_ROUNDS) {
            if (r.stopped()) return LoopResult("stopped", r.steps, "Stopped")
            val tree = r.capture()
            if (tree.packageName != pkg) {
                if (tree.packageName in SYSTEM_DIALOG_PKGS && r.dismissBlockers(tree, DISMISS_IDS)) return@repeat
                if (!r.open(pkg) || r.waitFor(OPEN_MS) { it.packageName == pkg } == null) return stuck("open")
                return@repeat
            }
            if (r.dismissBlockers(tree, DISMISS_IDS)) return@repeat
            when {
                isBooked(tree) -> return finish(null)
                ScreenQuery.has(tree, NO_CAPTAINS) -> return LoopResult("failed", r.steps, p.noCaptains())
                readChoices(tree).isNotEmpty() -> return choose(tree)
                (searchField(tree) != null || dropInput(tree) != null) -> enterDrop(tree)?.let { return it }
                entry(tree) != null -> r.tap(entry(tree)!!)
                else -> {
                    if (++fallbacks > MAX_FALLBACKS) return stuck("home")
                    r.agentStep("In ${r.appName}, open the box where you type the destination of a ride, then stop.", 3)
                }
            }
        }
        return stuck("rounds")
    }


    private fun enterDrop(first: ScreenTree): LoopResult? {
        val place = drop ?: return LoopResult("needs_input", r.steps, p.needDestination())
        var tree = first
        if (!pickupDone && pickupWanted != null && pickupWanted.lowercase() !in CURRENT_WORDS && pickupInput(tree) != null) {
            pickupDone = true
            tree = if (setPickupIfNeeded(tree)) {
                r.waitFor(SUGGEST_MS) { searchField(it) != null || dropInput(it) != null || readChoices(it).isNotEmpty() } ?: r.capture()
            } else {
                r.capture()
            }
            if (readChoices(tree).isNotEmpty()) return null
        }
        val field = searchField(tree) ?: run {
            val nonEditableDrop = dropInput(tree) ?: return null
            val (focused, usedBoundsTap) = openInput(
                nonEditableDrop,
                ready = { t -> searchField(t) != null || ScreenQuery.firstEditable(t) != null || readChoices(t).isNotEmpty() },
                boundsReady = { t -> isDropOpen(t) },
            ) ?: return dropFallback(place)
            if (readChoices(focused).isNotEmpty()) return null
            searchField(focused)
                ?: ScreenQuery.firstEditable(focused)
                ?: dropInput(focused)?.takeIf { usedBoundsTap }
                ?: return dropFallback(place)
        }
        if (!dropTyped || ScreenQuery.matchScore(field.label, place) < 0.5) {
            if (dropTries >= 2 || !r.type(field, place)) {
                return if (!field.editable) dropFallback(place) else stuck("drop_type")
            }
            dropTries++
            dropTyped = true
        }
        val listed = r.waitFor(SUGGEST_MS) { t -> suggestions(t, place).isNotEmpty() || readChoices(t).isNotEmpty() }
            ?: return LoopResult("failed", r.steps, p.placeNotFound(place))
        if (readChoices(listed).isNotEmpty()) return null
        val rows = suggestions(listed, place)
        val exact = rows.firstOrNull { suggestionName(listed, it.first).let { name -> name.isNotBlank() && ScreenQuery.norm(name) == ScreenQuery.norm(place) } }?.first
        val pickRow = if (exact != null) {
            exact
        } else if (rows.size >= 2 && rows[0].second - rows[1].second < TIE && distinct(listed, rows)) {
            val candidates = rows.take(3).map { it.first to suggestionName(listed, it.first) }
            val readable = candidates.filter { it.second.isNotBlank() && !POSITIONAL_ONLY.matches(it.second) }
            if (readable.isEmpty()) {
                val prompt = p.needDestination()
                r.ask(prompt)
                return LoopResult("needs_input", r.steps, prompt)
            }
            val names = readable.map { it.second }
            val answer = r.ask(p.whichPlace(names)) ?: return LoopResult("needs_input", r.steps, p.whichPlace(names))
            val i = ChoiceResolver.resolve(answer, readable.map { (row, name) -> Choice(name, null, null, row.id) })
                ?: names.indexOfFirst { ScreenQuery.matchScore(it, answer) >= 0.5 }.takeIf { it >= 0 }
                ?: return LoopResult("needs_input", r.steps, p.whichPlace(names))
            readable[i].first
        } else {
            rows.first().first
        }
        r.log("ride milestone=drop_set candidates=${rows.size}")
        r.tap(pickRow)
        r.waitFor(OPTIONS_MS) { readChoices(it).isNotEmpty() || isBooked(it) }
        return null
    }

    private fun choose(first: ScreenTree): LoopResult {
        var tree = first
        if (!pickupDone) {
            pickupDone = true
            if (setPickupIfNeeded(tree)) tree = r.waitFor(OPTIONS_MS) { readChoices(it).isNotEmpty() } ?: return stuck("pickup")
        }
        val choices = readChoices(tree)
        r.log("ride milestone=options count=${choices.size} surge=${ScreenQuery.has(tree, SURGE)}")
        if (r.task.slot("only_fares") == "true") return LoopResult("done", r.steps, p.faresOnly(choices, ScreenQuery.has(tree, SURGE)))
        var index = vehicleWanted?.let { ChoiceResolver.resolve(it, choices) }
        if (index == null) {
            val question = p.whichRide(choices, ScreenQuery.has(tree, SURGE))
            for (attempt in 0 until 2) {
                val answer = r.ask(if (attempt == 0) question else p.notUnderstood() + " " + p.choicesLine(choices))
                    ?: return LoopResult("needs_input", r.steps, question)
                if (ChoiceResolver.isNo(answer)) return LoopResult("denied", r.steps, p.notBooked())
                index = ChoiceResolver.resolve(answer, choices) ?: r.modelPick(answer, choices)
                if (index != null) break
            }
        }
        val choice = choices.getOrNull(index ?: -1) ?: return LoopResult("needs_input", r.steps, p.notUnderstood())
        r.log("ride milestone=choice index=$index")
        tree.findById(choice.nodeId)?.let { r.tap(it) }
        r.waitFor(SELECT_MS) { t -> bookButton(t)?.label?.let { ScreenQuery.matchScore(it, choice.name) >= 0.5 } == true || isBooked(t) }
        when (ensureCash()) {
            CashResult.SET, CashResult.ALREADY -> Unit
            CashResult.UNAVAILABLE -> return LoopResult("needs_input", r.steps, p.cashUnavailable(choice))
        }
        val pickupLabel = pickupLabel(r.capture())
        if (!r.confirm(p.confirmRide(choice, drop.orEmpty(), pickupLabel, "Cash"))) {
            return LoopResult("denied", r.steps, p.notBooked())
        }
        val beforeBook = r.capture()
        val book = bookButton(beforeBook) ?: return stuck("book_button")
        r.log("ride milestone=book")
        r.tap(book)
        var after = r.waitFor(BOOK_MS) { isBooked(it) || confirmPickup(it) != null }
        confirmPickup(after ?: r.capture())?.let { r.tap(it); after = r.waitFor(BOOK_MS) { t -> isBooked(t) } }
        if (after == null || !isBooked(after!!)) return stuck("booked")
        return finish(choice)
    }

    private fun finish(choice: Choice?): LoopResult {
        val picked = choice ?: Choice("Ride", null, null, -1)
        val assigned = r.waitFor(CAPTAIN_MS) { ScreenQuery.has(it, OTP) || ScreenQuery.byId(it, "ride_pin") != null } ?: return LoopResult("done", r.steps, p.searchingCaptain(picked))
        val text = assigned.nodes.joinToString(" \u0001 ") { it.label }
        val otp = ScreenQuery.byId(assigned, "ride_pin")?.label?.trim()?.takeIf { it.matches(Regex("\\d{4}")) }
            ?: OTP.find(text)?.groupValues?.get(2)
        val codeName = if (Regex("(?i)\\bPIN\\b").containsMatchIn(text)) "PIN" else "OTP"
        val vehicle = PLATE.find(text)?.value
        val captain = CAPTAIN_NAME.find(text)?.groupValues?.get(1)?.trim()
        val eta = ScreenQuery.minutes(assigned.nodes.firstOrNull { ScreenQuery.minutes(it.label) != null && ARRIVING.containsMatchIn(it.label) }?.label.orEmpty())
        r.log("ride milestone=captain otp=${otp != null} plate=${vehicle != null}")
        return LoopResult("done", r.steps, p.booked(picked, captain, vehicle, otp, eta, codeName))
    }

    private fun setPickupIfNeeded(tree: ScreenTree): Boolean {
        val want = pickupWanted?.lowercase() ?: return false
        if (want in CURRENT_WORDS) return false
        val current = pickupLabel(tree).orEmpty()
        val field = pickupInput(tree) ?: ScreenQuery.byLabel(tree, PICKUP_LABEL, clickable = true)
        if (ScreenQuery.matchScore(current, want) >= 0.5) return false
        field ?: return false
        val (listed, usedBoundsTap) = openInput(
            field,
            ready = { ScreenQuery.firstEditable(it) != null || (want in HOME_WORDS && ScreenQuery.bestRows(it, want).isNotEmpty()) },
            boundsReady = { isPickupOpen(it, want) },
        ) ?: return false
        val saved = ScreenQuery.bestRows(listed, want).firstOrNull()?.first
        if (saved != null && want in HOME_WORDS) {
            r.tap(saved)
            r.log("ride milestone=pickup saved=true")
            return true
        }
        val edit = ScreenQuery.byId(listed, *PICKUP_IDS)?.takeIf { it.editable }
            ?: ScreenQuery.firstEditable(listed)
            ?: pickupInput(listed)?.takeIf { usedBoundsTap }
            ?: return false
        if (!r.type(edit, pickupWanted)) return false
        val rows = r.waitFor(SUGGEST_MS) { ScreenQuery.bestRows(it, want, setOf(edit.id)).isNotEmpty() } ?: return false
        ScreenQuery.bestRows(rows, want, setOf(edit.id)).firstOrNull()?.first?.let { r.tap(it) } ?: return false
        r.log("ride milestone=pickup saved=false")
        return true
    }

    private enum class CashResult { ALREADY, SET, UNAVAILABLE }

    private fun ensureCash(): CashResult {
        val tree = r.capture()
        val row = paymentRow(tree) ?: return CashResult.UNAVAILABLE
        if (CASH.containsMatchIn(row.label)) return CashResult.ALREADY
        r.tap(row)
        val sheet = r.waitFor(SHEET_MS) { cashOption(it) != null } ?: run { r.back(); return CashResult.UNAVAILABLE }
        val cash = cashOption(sheet)!!
        if (!cash.enabled) { r.back(); return CashResult.UNAVAILABLE }
        r.tap(cash)
        val set = r.waitFor(SHEET_MS) { t -> paymentRow(t)?.let { CASH.containsMatchIn(it.label) } == true }
        r.log("ride milestone=payment cash=${set != null}")
        return if (set != null) CashResult.SET else CashResult.UNAVAILABLE
    }


    private fun readChoices(tree: ScreenTree): List<Choice> {
        val seen = HashSet<String>()
        return rowTexts(tree)
            .filter { (_, text) -> VEHICLE.containsMatchIn(text) && ScreenQuery.rupees(text) != null && !BOOK_LABEL.containsMatchIn(text) }
            .sortedBy { it.first.bounds.top }
            .mapNotNull { (row, text) ->
                val name = rideName(text) ?: return@mapNotNull null
                if (!seen.add(name.lowercase())) return@mapNotNull null
                Choice(name, ScreenQuery.payable(text), ScreenQuery.minutes(text), row.id)
            }
    }

    private fun rowTexts(tree: ScreenTree): List<Pair<ScreenNode, String>> =
        tree.nodes.filter { it.enabled && (it.clickable || isSelfDescribingRideRow(it.label)) }.map { row ->
            val inside = tree.nodes.filter {
                it.id != row.id && it.bounds.left >= row.bounds.left && it.bounds.right <= row.bounds.right &&
                    it.bounds.top >= row.bounds.top && it.bounds.bottom <= row.bounds.bottom
            }.joinToString(" · ") { it.label }
            row to if (ScreenQuery.rupees(row.label) != null) row.label else listOf(row.label, inside).filter { it.isNotBlank() }.joinToString(" · ")
        }

    private fun isSelfDescribingRideRow(label: String): Boolean =
        VEHICLE.containsMatchIn(label) && ScreenQuery.rupees(label) != null && FARE_ROW_HINT.containsMatchIn(label)

    private fun rideName(text: String): String? {
        val head = text.split(" · ", "₹").firstOrNull { VEHICLE.containsMatchIn(it) } ?: return null
        return VEHICLE_NAME.find(head)?.value?.trim()?.replaceFirstChar { it.uppercase() }
    }

    private fun suggestions(tree: ScreenTree, place: String): List<Pair<ScreenNode, Double>> {
        val field = searchField(tree)
        return ScreenQuery.bestRows(tree, place, setOfNotNull(field?.id)).filterNot { (row, _) -> row.editable }
    }

    private fun distinct(tree: ScreenTree, rows: List<Pair<ScreenNode, Double>>): Boolean =
        suggestionName(tree, rows[0].first).lowercase() != suggestionName(tree, rows[1].first).lowercase()

    private fun suggestionName(tree: ScreenTree, row: ScreenNode): String =
        shortName(suggestionLabel(tree, row))

    private fun suggestionLabel(tree: ScreenTree, row: ScreenNode): String {
        val own = stripPositional(row.label)
        if (own.isNotBlank()) return own
        return tree.nodes.asSequence()
            .filter {
                it.id != row.id && it.bounds.left >= row.bounds.left && it.bounds.right <= row.bounds.right &&
                    it.bounds.top >= row.bounds.top && it.bounds.bottom <= row.bounds.bottom
            }
            .map { stripPositional(it.label) }
            .filter { it.isNotBlank() && !POSITIONAL_ONLY.matches(it) }
            .joinToString(" · ")
    }

    private fun stripPositional(label: String): String =
        label.trim().replace(POSITIONAL_PREFIX, "").trim()

    private fun shortName(label: String): String =
        stripPositional(label).split(" · ", ",").first().trim().takeUnless { POSITIONAL_ONLY.matches(it) }.orEmpty()

    private fun entry(tree: ScreenTree): ScreenNode? = ScreenQuery.byLabel(tree, ENTRY, clickable = false)?.let { ScreenQuery.clickableAround(tree, it) ?: it }

    private fun searchField(tree: ScreenTree): ScreenNode? =
        ScreenQuery.byId(tree, *DROP_IDS)?.takeIf { it.editable } ?: tree.nodes.firstOrNull { it.editable && DROP_HINT.containsMatchIn(it.label) }

    private fun dropInput(tree: ScreenTree): ScreenNode? =
        ScreenQuery.byId(tree, *DROP_IDS) ?: ScreenQuery.byLabel(tree, DROP_INPUT_LABEL, clickable = false)

    private fun pickupInput(tree: ScreenTree): ScreenNode? =
        ScreenQuery.byId(tree, *PICKUP_IDS) ?: ScreenQuery.byLabel(tree, PICKUP_INPUT_LABEL, clickable = false)

    private fun bookButton(tree: ScreenTree): ScreenNode? =
        ScreenQuery.byId(tree, *BOOK_IDS) ?: ScreenQuery.byLabel(tree, BOOK_LABEL, clickable = true)

    private fun paymentRow(tree: ScreenTree): ScreenNode? =
        ScreenQuery.byId(tree, *PAYMENT_IDS) ?: tree.nodes.filter {
            it.clickable && PAYMENT.containsMatchIn(it.label) && ScreenQuery.rupees(it.label) == null && !BOOK_LABEL.containsMatchIn(it.label)
        }.maxByOrNull { it.bounds.top }

    private fun cashOption(tree: ScreenTree): ScreenNode? =
        tree.nodes.filter { CASH_OPTION.matches(it.label.trim()) || it.label.trim().startsWith("Cash ·") }
            .mapNotNull { ScreenQuery.clickableAround(tree, it) }.minByOrNull { it.bounds.area }

    private fun pickupLabel(tree: ScreenTree): String? =
        (pickupInput(tree) ?: ScreenQuery.byLabel(tree, PICKUP_LABEL))?.label?.takeIf { it.isNotBlank() }

    private fun confirmPickup(tree: ScreenTree): ScreenNode? = ScreenQuery.byLabel(tree, CONFIRM_PICKUP, clickable = true)

    private fun isBooked(tree: ScreenTree): Boolean = ScreenQuery.has(tree, BOOKED)

    private fun isDropOpen(tree: ScreenTree): Boolean =
        searchField(tree) != null || ScreenQuery.firstEditable(tree) != null ||
            ScreenQuery.has(tree, DROP_ACTIVE) || (!ScreenQuery.has(tree, PICKUP_ACTIVE) && isAddressListVisible(tree)) ||
            readChoices(tree).isNotEmpty()

    private fun isPickupOpen(tree: ScreenTree, want: String): Boolean =
        ScreenQuery.firstEditable(tree) != null || ScreenQuery.has(tree, PICKUP_ACTIVE) ||
            (!ScreenQuery.has(tree, DROP_ACTIVE) && isAddressListVisible(tree)) ||
            (want in HOME_WORDS && ScreenQuery.bestRows(tree, want).isNotEmpty())

    private fun isAddressListVisible(tree: ScreenTree): Boolean =
        ScreenQuery.byId(tree, "address_list") != null || tree.nodes.any { ScreenQuery.idOf(it).startsWith("address_list_item") }

    private fun openInput(
        node: ScreenNode,
        ready: (ScreenTree) -> Boolean,
        boundsReady: (ScreenTree) -> Boolean = ready,
    ): Pair<ScreenTree, Boolean>? {
        val opened = if (r.tap(node)) r.waitFor(PICKER_MS, ready) else null
        if (opened != null) return opened to false
        if (!node.clickable && !node.editable && r.tapBounds(node)) {
            return r.waitFor(PICKER_MS, boundsReady)?.let { it to true }
        }
        return null
    }

    private fun dropFallback(place: String): LoopResult? {
        if (++fallbacks > MAX_FALLBACKS) return stuck("drop_input")
        r.agentStep("In ${r.appName}, open the drop location input field by its exact element id, type $place, and pick the best matching suggestion, then stop. Do not guess blind point 500 500 coordinates.", 4)
        return null
    }

    private fun stuck(where: String): LoopResult {
        r.log("ride stuck=$where")
        return LoopResult("stuck", r.steps, p.stuck(r.appName))
    }

    companion object {
        private const val MAX_ROUNDS = 14
        private const val MAX_FALLBACKS = 2
        private const val OPEN_MS = 6_000L
        private const val PICKER_MS = 2_000L
        private const val SUGGEST_MS = 5_000L
        private const val OPTIONS_MS = 6_000L
        private const val SELECT_MS = 2_000L
        private const val SHEET_MS = 3_000L
        private const val BOOK_MS = 8_000L
        private const val CAPTAIN_MS = 12_000L
        private const val TIE = 0.1

        private val DROP_IDS = arrayOf("drop_text", "drop_location", "destination_text")
        private val PICKUP_IDS = arrayOf("pickup_text", "pickup_location", "trip_pickup")
        private val BOOK_IDS = arrayOf("fe_book_now_btn", "book_button")
        private val PAYMENT_IDS = arrayOf("fe_payment_method_btn", "payment_mode", "payment_method")
        private val DISMISS_IDS = listOf("dismissButton")
        private val SYSTEM_DIALOG_PKGS = setOf(
            "com.google.android.gms",
            "com.android.permissioncontroller",
        )

        private val ENTRY = Regex("(?i)where (are you going|do you want to go|to)\\??|enter destination|search destination")
        private val DROP_HINT = Regex("(?i)destination|drop|where to|search")
        private val DROP_INPUT_LABEL = Regex("(?i)enter\\s+drop\\s+location|drop\\s+location\\s+input")
        private val PICKUP_INPUT_LABEL = Regex("(?i)enter\\s+pickup\\s+location|pickup\\s+location\\s+input")
        private val DROP_ACTIVE = Regex("(?i)\\bdrop\\s+location\\s+select\\s+on\\s+map\\b")
        private val PICKUP_ACTIVE = Regex("(?i)\\bpickup\\s+location\\s+select\\s+on\\s+map\\b")
        private val PICKUP_LABEL = Regex("(?i)pickup|current location|your location")
        private val FARE_ROW_HINT = Regex("(?i)estimated fare|(?:not )?selected")
        private val VEHICLE = Regex("(?i)\\b(bike|scooty|auto|cab|taxi|mini|sedan|prime|suv|xl|moto|rickshaw|e-?rickshaw)\\b")
        private val VEHICLE_NAME = Regex("(?i)\\b(bike lite|bike|scooty|auto lite|auto|e-?rickshaw|cab economy|cab premium|cab xl|cab|taxi|mini|sedan|prime \\w+|prime|suv|xl|moto)\\b(\\s+(economy|premium|xl|plus|lite))?")
        private val BOOK_LABEL = Regex("(?i)^(double tap to book|book( now)?\\b.*|confirm booking|request( ride)?)$")
        private val PAYMENT = Regex("(?i)\\b(cash|upi|wallet|card|paytm|gpay|phonepe|pay later|payment)\\b")
        private val CASH = Regex("(?i)\\bcash\\b")
        private val CASH_OPTION = Regex("(?i)cash")
        private val CONFIRM_PICKUP = Regex("(?i)^confirm (pickup|pick-up|location)$")
        private val SURGE = Regex("(?i)fares are higher|high demand|surge")
        private val NO_CAPTAINS = Regex("(?i)no captains? (are )?available|no rides available|no drivers")
        private val BOOKED = Regex("(?i)looking for (a )?captains?|finding (a |your )?(captain|driver)|searching for (a )?(captain|driver)|captain (is )?(assigned|on the way|arriving)|\\bOTP\\b|\\bPIN\\b")
        private val OTP = Regex("(?i)\\b(OTP|PIN)\\b[^0-9]{0,8}([0-9]{4})")
        private val PLATE = Regex("\\b[A-Z]{2}\\s?\\d{1,2}\\s?[A-Z]{1,3}\\s?\\d{3,4}\\b")
        private val CAPTAIN_NAME = Regex("(?i)captain\\s*[:·-]?\\s*([A-Z][a-z]+(?: [A-Z][a-z]+)?)")
        private val ARRIVING = Regex("(?i)away|arriving|mins?|minutes")
        private val POSITIONAL_PREFIX = Regex("(?i)^item\\s+\\d+\\s+of\\s+\\d+\\s*[·,\\-]?\\s*")
        private val POSITIONAL_ONLY = Regex("(?i)^item\\s+\\d+\\s+of\\s+\\d+$")
        private val HOME_WORDS = setOf("home", "house", "veedu", "veettu", "ghar")
        private val CURRENT_WORDS = setOf("current", "current location", "here", "inga", "yahan", "my location")
    }
}
