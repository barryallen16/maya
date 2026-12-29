package app.maya.agent.task

import app.maya.agent.core.Action
import app.maya.agent.core.AgentRuntime
import app.maya.agent.core.Bounds
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree
import app.maya.agent.core.TargetInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MetroFlowTest {
    @Test fun nonClickableMetroTileWithNoTransitionFallsBackInsteadOfLooping() {
        val pkg = TaskApps.CHENNAI_ONE
        val tapped = mutableListOf<Int>()
        var modelCalls = 0
        val homeTree = ScreenTree(
            pkg,
            listOf(
                ScreenNode(1, pkg, "Chennai One", "TextView", null, Bounds(0, 0, 1000, 100), false, false, false),
                ScreenNode(2, pkg, "Book Metro", "TextView", null, Bounds(100, 200, 400, 300), false, false, false),
                ScreenNode(3, pkg, "Bus Pass", "Button", null, Bounds(500, 200, 900, 300), true, false, false),
            ),
        )
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = homeTree
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                if (action is Action.Tap) tapped += action.elementId
                return true
            }
            override fun askModel(systemPrompt: String, userPrompt: String): String {
                modelCalls++
                return "done cannot open metro"
            }
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun isStopped(): Boolean = false
        }
        val runner = TaskRunner(
            runtime,
            AppTask(TaskKind.METRO, pkg, mapOf("from" to "Alandur", "to" to "Guindy")),
            "ml",
            installed = { it == pkg },
        )
        val result = runner.run()
        assertEquals("stuck", result.status)
        assertEquals(emptyList<Int>(), tapped)
        assertTrue(runner.fallbacksUsed > 0)
        assertTrue(modelCalls > 0)
        assertTrue(result.summary, result.summary.contains("Chennai One"))
        assertNotEquals(TaskPhrases("en").stuck("Chennai One"), result.summary)
    }

    @Test fun gpsSheetIsDismissedBeforeTappingMetroTileById() {
        val pkg = TaskApps.CHENNAI_ONE
        val actions = mutableListOf<String>()
        var screen = "gps"
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = ScreenTree(
                pkg,
                when (screen) {
                    "gps" -> listOf(
                        ScreenNode(1, pkg, "Backdrop", "Button", "$pkg:id/bottom_sheet_backdrop_clicked", Bounds(0, 0, 1080, 2287), true, false, false),
                        ScreenNode(2, pkg, "Looks like your GPS is turned off", "TextView", null, Bounds(100, 1600, 980, 1700), false, false, false),
                        ScreenNode(3, pkg, "Turn on your GPS", "Button", "$pkg:id/location_permission_button", Bounds(100, 1800, 980, 1950), true, false, false),
                        ScreenNode(4, pkg, "Metro", "Button", "$pkg:id/cumta_service_tile_Metro", Bounds(318, 862, 529, 1143), true, false, false),
                        ScreenNode(5, pkg, "Metro", "TextView", null, Bounds(318, 1058, 529, 1109), false, false, false),
                    )
                    "home" -> listOf(
                        ScreenNode(4, pkg, "Metro", "Button", "$pkg:id/cumta_service_tile_Metro", Bounds(318, 862, 529, 1143), true, false, false),
                        ScreenNode(5, pkg, "Metro", "TextView", null, Bounds(318, 1058, 529, 1109), false, false, false),
                    )
                    else -> listOf(
                        ScreenNode(10, pkg, "From station", "Button", "$pkg:id/from_station", Bounds(50, 200, 1000, 320), true, false, false),
                        ScreenNode(11, pkg, "To station", "Button", "$pkg:id/to_station", Bounds(50, 360, 1000, 480), true, false, false),
                    )
                },
            )
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                when (action) {
                    is Action.Tap -> {
                        actions += "tap:${action.elementId}"
                        when (screen to action.elementId) {
                            "gps" to 1 -> screen = "home"
                            "home" to 4 -> screen = "form"
                        }
                    }
                    is Action.Back -> actions += "back"
                    else -> Unit
                }
                return true
            }
            override fun askModel(systemPrompt: String, userPrompt: String) = "done stop"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun isStopped(): Boolean = false
        }
        val runner = TaskRunner(
            runtime,
            AppTask(TaskKind.METRO, pkg, mapOf("from" to "Alandur", "to" to "Guindy")),
            "ml",
            installed = { it == pkg },
        )
        val result = runner.run()
        assertEquals(listOf("tap:1", "tap:4", "tap:10"), actions)
        assertEquals("failed", result.status)
        assertEquals(0, runner.fallbacksUsed)
    }

    @Test fun childMetroTextViewDoesNotRetapAlreadyTriedTileOrBackdrop() {
        val pkg = TaskApps.CHENNAI_ONE
        val tapped = mutableListOf<Int>()
        var modelCalls = 0
        val tree = ScreenTree(
            pkg,
            listOf(
                ScreenNode(1, pkg, "Backdrop", "Button", "$pkg:id/bottom_sheet_backdrop_clicked", Bounds(0, 0, 1080, 2287), true, false, false),
                ScreenNode(4, pkg, "Metro", "Button", "$pkg:id/cumta_service_tile_Metro", Bounds(318, 862, 529, 1143), true, false, false),
                ScreenNode(5, pkg, "Metro", "TextView", null, Bounds(318, 1058, 529, 1109), false, false, false),
            ),
        )
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = tree
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                if (action is Action.Tap) tapped += action.elementId
                return true
            }
            override fun askModel(systemPrompt: String, userPrompt: String): String {
                modelCalls++
                return "done cannot open metro"
            }
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun isStopped(): Boolean = false
        }
        val runner = TaskRunner(
            runtime,
            AppTask(TaskKind.METRO, pkg, mapOf("from" to "Alandur", "to" to "Guindy")),
            "ml",
            installed = { it == pkg },
        )
        val result = runner.run()
        assertEquals("stuck", result.status)
        assertEquals(listOf(4), tapped)
        assertTrue(runner.fallbacksUsed > 0)
        assertTrue(modelCalls > 0)
    }

    @Test fun chennaiOneBookMetroSheetIsDetectedAsFormNotMetroTile() {
        val pkg = TaskApps.CHENNAI_ONE
        val tapped = mutableListOf<Int>()
        var screen = "form"
        var fromLabel = "Change Source Station double tap to change the station"
        var toLabel = "Add Destination Station"
        var modelCalls = 0
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = ScreenTree(
                pkg,
                when (screen) {
                    "form" -> listOf(
                        ScreenNode(1, pkg, "Book Metro", "TextView", null, Bounds(50, 100, 500, 160), false, false, false),
                        ScreenNode(2, pkg, fromLabel, "Button", "$pkg:id/source-card", Bounds(50, 200, 1000, 340), true, false, false),
                        ScreenNode(3, pkg, toLabel, "Button", "$pkg:id/destination-card", Bounds(50, 380, 1000, 520), true, false, false),
                        ScreenNode(4, pkg, "Swap source and destination stations", "Button", "$pkg:id/swap-stations-button", Bounds(900, 320, 1000, 400), true, false, false),
                    )
                    "pick_from" -> listOf(
                        ScreenNode(10, pkg, "Search", "EditText", null, Bounds(50, 150, 1000, 250), true, true, false),
                        ScreenNode(11, pkg, "Alandur", "Button", null, Bounds(50, 300, 1000, 400), true, false, false),
                    )
                    else -> listOf(
                        ScreenNode(20, pkg, "Search", "EditText", null, Bounds(50, 150, 1000, 250), true, true, false),
                        ScreenNode(21, pkg, "Guindy", "Button", null, Bounds(50, 300, 1000, 400), true, false, false),
                    )
                },
            )
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                if (action is Action.Tap) {
                    tapped += action.elementId
                    when (screen to action.elementId) {
                        "form" to 2 -> screen = "pick_from"
                        "pick_from" to 11 -> { fromLabel = "Alandur"; screen = "form" }
                        "form" to 3 -> screen = "pick_to"
                        "pick_to" to 21 -> { toLabel = "Guindy"; screen = "form" }
                    }
                }
                return true
            }
            override fun askModel(systemPrompt: String, userPrompt: String): String {
                modelCalls++
                return "done waiting for fare"
            }
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun isStopped(): Boolean = false
        }
        val runner = TaskRunner(
            runtime,
            AppTask(TaskKind.METRO, pkg, mapOf("from" to "Alandur", "to" to "Guindy")),
            "ml",
            installed = { it == pkg },
        )
        val result = runner.run()
        assertEquals(listOf(2, 11, 3, 21), tapped)
        assertTrue(!tapped.contains(1))
        assertEquals("stuck", result.status)
        assertEquals(1, runner.fallbacksUsed)
        assertTrue(modelCalls > 0)
    }

    @Test fun chennaiOneDestinationSelectionTransitionsDirectlyToConfirmation() {
        val pkg = TaskApps.CHENNAI_ONE
        val tapped = mutableListOf<Int>()
        var screen = "form"
        var fromLabel = "Change Source Station double tap to change the station"
        var confirmCalls = 0
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = ScreenTree(
                pkg,
                when (screen) {
                    "form" -> listOf(
                        ScreenNode(1, pkg, "Book Metro", "TextView", null, Bounds(50, 100, 500, 160), false, false, false),
                        ScreenNode(2, pkg, fromLabel, "Button", "$pkg:id/source-card", Bounds(45, 108, 1035, 278), true, false, false),
                        ScreenNode(3, pkg, "Add Destination Station", "Button", "$pkg:id/destination-card", Bounds(45, 341, 1035, 511), true, false, false),
                    )
                    "pick_from" -> listOf(
                        ScreenNode(10, pkg, "Enter source station", "EditText", null, Bounds(50, 150, 1000, 250), true, true, false),
                        ScreenNode(11, pkg, "Koyambedu", "Button", null, Bounds(90, 889, 990, 1047), true, false, false),
                    )
                    "pick_to" -> listOf(
                        ScreenNode(2, pkg, fromLabel, "Button", "$pkg:id/source-card", Bounds(45, 108, 1035, 278), true, false, false),
                        ScreenNode(20, pkg, "Enter destination station name", "EditText", null, Bounds(380, 519, 760, 631), true, true, false),
                        ScreenNode(21, pkg, "Stations towards Chennai Central Metro", "TextView", null, Bounds(90, 786, 990, 889), false, false, false),
                        ScreenNode(22, pkg, "Suggested destination Chennai Central Metro", "Button", "destination-station-item-0-0", Bounds(90, 889, 990, 1047), true, false, false),
                        ScreenNode(23, pkg, "Chennai Central Metro", "TextView", null, Bounds(287, 939, 793, 996), false, false, false),
                    )
                    else -> listOf(
                        ScreenNode(30, pkg, "Ticket Confirmation", "TextView", null, Bounds(56, 798, 1024, 900), false, false, false),
                        ScreenNode(31, pkg, "Fare for metro is 24 rupees", "ViewGroup", null, Bounds(783, 1201, 982, 1285), false, false, false),
                        ScreenNode(32, pkg, "₹24", "TextView", null, Bounds(718, 2146, 811, 2208), false, false, false),
                        ScreenNode(33, pkg, "Double tap to book for fare 24 rupees", "Button", "journey-info-pay-button", Bounds(45, 2087, 1035, 2267), true, false, false),
                    )
                },
            )
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                if (action is Action.Tap) {
                    tapped += action.elementId
                    when (screen to action.elementId) {
                        "form" to 2 -> screen = "pick_from"
                        "pick_from" to 11 -> {
                            fromLabel = "Selected Source Station Koyambedu, double tap to change the source station"
                            screen = "form"
                        }
                        "form" to 3 -> screen = "pick_to"
                        "pick_to" to 22 -> screen = "confirm"
                    }
                }
                return true
            }
            override fun askModel(systemPrompt: String, userPrompt: String): String = "done"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean {
                confirmCalls++
                return false
            }
            override fun isStopped(): Boolean = false
        }
        val runner = TaskRunner(
            runtime,
            AppTask(TaskKind.METRO, pkg, mapOf("from" to "Koyambedu", "to" to "Chennai Central")),
            "ml",
            installed = { it == pkg },
        )
        val result = runner.run()
        assertEquals(listOf(2, 11, 3, 22), tapped)
        assertEquals("denied", result.status)
        assertEquals(1, confirmCalls)
        assertEquals(0, runner.fallbacksUsed)
    }

    @Test fun discountedFarePrefersPayButtonOverOriginalStruckThroughFare() {
        val pkg = TaskApps.CHENNAI_ONE
        var confirmPrompt: String? = null
        val tree = ScreenTree(
            pkg,
            listOf(
                ScreenNode(1, pkg, "Koyambedu", "Button", "$pkg:id/source-card", Bounds(45, 108, 1035, 278), true, false, false),
                ScreenNode(2, pkg, "Chennai Central", "Button", "$pkg:id/destination-card", Bounds(45, 341, 1035, 511), true, false, false),
                ScreenNode(3, pkg, "Ticket Confirmation", "TextView", null, Bounds(56, 798, 1024, 900), false, false, false),
                ScreenNode(4, pkg, "₹30 ", "TextView", null, Bounds(600, 2146, 700, 2208), false, false, false),
                ScreenNode(5, pkg, "₹24", "TextView", null, Bounds(718, 2146, 811, 2208), false, false, false),
                ScreenNode(6, pkg, "Double tap to book for fare 24 rupees", "Button", "journey-info-pay-button", Bounds(45, 2087, 1035, 2267), true, false, false),
            ),
        )
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = tree
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean = true
            override fun askModel(systemPrompt: String, userPrompt: String): String = "done"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean {
                confirmPrompt = prompt
                return false
            }
            override fun isStopped(): Boolean = false
        }
        val result = TaskRunner(
            runtime,
            AppTask(TaskKind.METRO, pkg, mapOf("from" to "Koyambedu", "to" to "Chennai Central")),
            "en",
            installed = { it == pkg },
        ).run()
        assertEquals("denied", result.status)
        assertTrue(confirmPrompt.orEmpty(), confirmPrompt.orEmpty().contains("24"))
        assertTrue(confirmPrompt.orEmpty(), !confirmPrompt.orEmpty().contains("30"))
    }

    @Test fun discountedFareUsesLowestPositiveTotalWhenPayButtonIdAbsent() {
        val pkg = TaskApps.CHENNAI_ONE
        var confirmPrompt: String? = null
        val tree = ScreenTree(
            pkg,
            listOf(
                ScreenNode(1, pkg, "Koyambedu", "Button", "$pkg:id/source-card", Bounds(45, 108, 1035, 278), true, false, false),
                ScreenNode(2, pkg, "Chennai Central", "Button", "$pkg:id/destination-card", Bounds(45, 341, 1035, 511), true, false, false),
                ScreenNode(3, pkg, "Total ₹30 ", "TextView", null, Bounds(600, 1200, 720, 1260), false, false, false),
                ScreenNode(4, pkg, "Total ₹24", "TextView", null, Bounds(730, 1200, 850, 1260), false, false, false),
                ScreenNode(5, pkg, "Proceed to Pay", "Button", null, Bounds(45, 2087, 1035, 2267), true, false, false),
            ),
        )
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = tree
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean = true
            override fun askModel(systemPrompt: String, userPrompt: String): String = "done"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean {
                confirmPrompt = prompt
                return false
            }
            override fun isStopped(): Boolean = false
        }
        val result = TaskRunner(
            runtime,
            AppTask(TaskKind.METRO, pkg, mapOf("from" to "Koyambedu", "to" to "Chennai Central")),
            "en",
            installed = { it == pkg },
        ).run()
        assertEquals("denied", result.status)
        assertTrue(confirmPrompt.orEmpty(), confirmPrompt.orEmpty().contains("24"))
        assertTrue(confirmPrompt.orEmpty(), !confirmPrompt.orEmpty().contains("30"))
    }

    @Test fun chennaiOneIncrementsPassengerCountFromSelectedTicketsLabel() {
        val pkg = TaskApps.CHENNAI_ONE
        var count = 1
        val tapped = mutableListOf<Int>()
        var confirmPrompt: String? = null
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = ScreenTree(
                pkg,
                listOf(
                    ScreenNode(1, pkg, "Koyambedu", "Button", "$pkg:id/source-card", Bounds(45, 108, 1035, 278), true, false, false),
                    ScreenNode(2, pkg, "Chennai Central", "Button", "$pkg:id/destination-card", Bounds(45, 341, 1035, 511), true, false, false),
                    ScreenNode(3, pkg, "Ticket Confirmation", "TextView", null, Bounds(56, 798, 1024, 900), false, false, false),
                    ScreenNode(4, pkg, "$count tickets selected for passenger", "TextView", null, Bounds(500, 1100, 620, 1180), false, false, false),
                    ScreenNode(5, pkg, "increment ticket count for passenger for a fare of 0 rupees", "Button", null, Bounds(640, 1100, 740, 1180), true, false, false),
                    ScreenNode(6, pkg, "₹${30 * count} ", "TextView", null, Bounds(600, 2146, 700, 2208), false, false, false),
                    ScreenNode(7, pkg, "₹${24 * count}", "TextView", null, Bounds(718, 2146, 811, 2208), false, false, false),
                    ScreenNode(8, pkg, "Double tap to book for fare ${24 * count} rupees", "Button", "journey-info-pay-button", Bounds(45, 2087, 1035, 2267), true, false, false),
                ),
            )
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                if (action is Action.Tap) {
                    tapped += action.elementId
                    if (action.elementId == 5) count++
                }
                return true
            }
            override fun askModel(systemPrompt: String, userPrompt: String): String = "done"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean {
                confirmPrompt = prompt
                return false
            }
            override fun isStopped(): Boolean = false
        }
        val result = TaskRunner(
            runtime,
            AppTask(TaskKind.METRO, pkg, mapOf("from" to "Koyambedu", "to" to "Chennai Central", "tickets" to "3")),
            "en",
            installed = { it == pkg },
        ).run()
        assertEquals("denied", result.status)
        assertEquals(listOf(5, 5), tapped)
        assertEquals(3, count)
        assertTrue(confirmPrompt.orEmpty(), confirmPrompt.orEmpty().contains("72"))
        assertTrue(confirmPrompt.orEmpty(), !confirmPrompt.orEmpty().contains("90"))
    }

    @Test fun chennaiOneIncrementsPassengerCountFromLeadingZeroText() {
        val pkg = TaskApps.CHENNAI_ONE
        var count = 1
        val tapped = mutableListOf<Int>()
        var confirmPrompt: String? = null
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = ScreenTree(
                pkg,
                listOf(
                    ScreenNode(1, pkg, "Koyambedu", "Button", "$pkg:id/source-card", Bounds(45, 108, 1035, 278), true, false, false),
                    ScreenNode(2, pkg, "Chennai Central", "Button", "$pkg:id/destination-card", Bounds(45, 341, 1035, 511), true, false, false),
                    ScreenNode(3, pkg, "Ticket Confirmation", "TextView", null, Bounds(56, 798, 1024, 900), false, false, false),
                    ScreenNode(4, pkg, "increment ticket count for passenger for a fare of 0 rupees", "Button", null, Bounds(640, 1100, 740, 1180), true, false, false),
                    ScreenNode(5, pkg, "0$count", "TextView", null, Bounds(500, 1100, 620, 1180), false, false, false),
                    ScreenNode(6, pkg, "Double tap to book for fare ${24 * count} rupees", "Button", "journey-info-pay-button", Bounds(45, 2087, 1035, 2267), true, false, false),
                ),
            )
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                if (action is Action.Tap) {
                    tapped += action.elementId
                    if (action.elementId == 4) count++
                }
                return true
            }
            override fun askModel(systemPrompt: String, userPrompt: String): String = "done"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean {
                confirmPrompt = prompt
                return false
            }
            override fun isStopped(): Boolean = false
        }
        val result = TaskRunner(
            runtime,
            AppTask(TaskKind.METRO, pkg, mapOf("from" to "Koyambedu", "to" to "Chennai Central", "tickets" to "2")),
            "en",
            installed = { it == pkg },
        ).run()
        assertEquals("denied", result.status)
        assertEquals(listOf(4), tapped)
        assertEquals(2, count)
        assertTrue(confirmPrompt.orEmpty(), confirmPrompt.orEmpty().contains("48"))
    }

    @Test fun gpsSheetOverChennaiOneFormIsDismissedBeforeBookTicketButton() {
        val pkg = TaskApps.CHENNAI_ONE
        val actions = mutableListOf<String>()
        var gpsVisible = true
        var confirmCalls = 0
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = ScreenTree(
                pkg,
                buildList {
                    if (gpsVisible) {
                        add(ScreenNode(1, pkg, "Backdrop", "Button", "$pkg:id/bottom_sheet_backdrop_clicked", Bounds(0, 0, 1080, 2287), true, false, false))
                        add(ScreenNode(2, pkg, "Looks like your GPS is turned off", "TextView", null, Bounds(100, 1800, 980, 1900), false, false, false))
                        add(ScreenNode(3, pkg, "Turn on your GPS", "Button", "$pkg:id/location_permission_button", Bounds(45, 2179, 1035, 2287), true, false, false))
                    }
                    add(ScreenNode(4, pkg, "Koyambedu", "Button", "$pkg:id/source-card", Bounds(45, 1524, 1035, 1694), true, false, false))
                    add(ScreenNode(5, pkg, "Chennai Central Metro", "Button", "$pkg:id/destination-card", Bounds(45, 1827, 1035, 1997), true, false, false))
                    add(ScreenNode(6, pkg, "Book Metro Ticket", "Button", "$pkg:id/book-ticket-button", Bounds(45, 2155, 1035, 2287), true, false, false))
                },
            )
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                when (action) {
                    is Action.Tap -> {
                        actions += "tap:${action.elementId}"
                        if (action.elementId == 1) gpsVisible = false
                    }
                    is Action.Back -> actions += "back"
                    else -> Unit
                }
                return true
            }
            override fun askModel(systemPrompt: String, userPrompt: String): String = "done"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean {
                confirmCalls++
                return false
            }
            override fun isStopped(): Boolean = false
        }
        val result = TaskRunner(
            runtime,
            AppTask(TaskKind.METRO, pkg, mapOf("from" to "Koyambedu", "to" to "Chennai Central")),
            "en",
            installed = { it == pkg },
        ).run()
        assertEquals("denied", result.status)
        assertEquals(listOf("tap:1"), actions)
        assertEquals(1, confirmCalls)
    }

    @Test fun taskPhrasesReturnsNativeStringsForTeluguKannadaMalayalam() {
        val en = TaskPhrases("en")
        for (lang in listOf("te", "kn", "ml", "te-IN", "kn-IN", "ml-IN")) {
            val p = TaskPhrases(lang)
            assertNotEquals(en.needStations(), p.needStations())
            assertNotEquals(en.stuck("CUMTA"), p.stuck("CUMTA"))
            assertNotEquals(en.notPaid(), p.notPaid())
            assertNotEquals(en.confirmMetro("Alandur", "Guindy", false, 2, 40), p.confirmMetro("Alandur", "Guindy", false, 2, 40))
            assertNotEquals(en.metroHandover(40), p.metroHandover(40))
            assertNotEquals(en.needDestination(), p.needDestination())
        }
    }

    @Test fun recognizesChennaiOneJuspayPaymentOptionsSheet() {
        val pkg = TaskApps.CHENNAI_ONE
        val tree = ScreenTree(
            pkg,
            listOf(
                ScreenNode(1, pkg, "scn_paymentpagescreen", "LinearLayout", null, Bounds(0, 0, 1080, 2400), false, false, false),
                ScreenNode(2, pkg, "Payment Options", "TextView", null, Bounds(100, 100, 600, 180), false, false, false),
                ScreenNode(3, pkg, "To Pay : ₹24", "TextView", null, Bounds(100, 180, 500, 240), false, false, false),
                ScreenNode(4, pkg, "CUMTA UPI", "TextView", null, Bounds(100, 400, 500, 480), false, false, false),
                ScreenNode(5, pkg, "Paytm", "TextView", null, Bounds(100, 600, 500, 680), false, false, false),
                ScreenNode(6, pkg, "PhonePe", "TextView", null, Bounds(100, 800, 500, 880), false, false, false),
            ),
        )
        assertTrue(TaskRunner.isPaymentSheet(tree))
    }
}
