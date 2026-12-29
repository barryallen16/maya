package app.maya.agent.task

import app.maya.agent.core.Action
import app.maya.agent.core.AgentRuntime
import app.maya.agent.core.Bounds
import app.maya.agent.core.ConfirmOutcome
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree
import app.maya.agent.core.TargetInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RideFlowTest {
    private class FakeRideApp(
        answers: List<String>,
        private val approve: Boolean = true,
        private val cashOffered: Boolean = true,
        private val promo: Boolean = false,
    ) : AgentRuntime {
        val pkg = TaskApps.RAPIDO
        var screen = if (promo) "promo" else "home"
        var typed: String? = null
        var vehicle: String? = null
        var payment = "UPI"
        var booked = false
        private var bookedPolls = 0
        val asked = mutableListOf<String>()
        val confirms = mutableListOf<String>()
        private val replies = ArrayDeque(answers)

        private fun n(id: Int, label: String, top: Int, bottom: Int, clickable: Boolean = false, viewId: String? = null,
                      editable: Boolean = false, left: Int = 0, right: Int = 1000) =
            ScreenNode(id, pkg, label, if (editable) "EditText" else "TextView", viewId?.let { "$pkg:id/$it" },
                Bounds(left, top, right, bottom), clickable, editable, false)

        override fun captureTree(): ScreenTree = ScreenTree(pkg, when (screen) {
            "promo" -> listOf(n(1, "Flat 50% off on your first ride", 400, 500), n(2, "Close", 520, 580, clickable = true, viewId = "dismissButton"))
            "home" -> listOf(
                n(3, "", 100, 200, clickable = true), n(4, "Current location · Anna Salai", 110, 190),
                n(5, "", 300, 400, clickable = true), n(6, "Where are you going?", 310, 390),
            )
            "search" -> buildList {
                add(n(10, typed ?: "Search destination", 100, 180, viewId = "drop_text", editable = true))
                if (typed != null) {
                    add(n(11, "", 200, 300, clickable = true)); add(n(12, "Koyambedu CMBT Metro", 210, 250)); add(n(13, "Koyambedu, Chennai", 255, 295))
                    add(n(14, "", 300, 400, clickable = true)); add(n(15, "Koyambedu Market", 310, 350)); add(n(16, "Koyambedu Wholesale Market", 355, 395))
                }
            }
            "options" -> listOf(
                n(20, "", 500, 600, clickable = true), n(21, "Bike", 510, 540), n(22, "₹45", 510, 540, left = 800), n(23, "3 mins away", 550, 590),
                n(24, "", 600, 700, clickable = true), n(25, "Auto", 610, 640), n(26, "₹92", 610, 640, left = 800), n(27, "5 mins away", 650, 690),
                n(28, "", 700, 800, clickable = true), n(29, "Cab Economy", 710, 740), n(30, "₹180", 710, 740, left = 800), n(31, "7 mins away", 750, 790),
                n(40, payment, 850, 900, clickable = true, viewId = "payment_mode"),
                n(41, "Book ${vehicle ?: "Bike"}", 920, 990, clickable = true, viewId = "fe_book_now_btn"),
            )
            "payment" -> buildList {
                if (cashOffered) add(n(50, "Cash", 500, 560, clickable = true))
                add(n(51, "UPI", 560, 620, clickable = true)); add(n(52, "Rapido Wallet", 620, 680, clickable = true))
            }
            "booked" -> if (bookedPolls++ < 2) listOf(n(60, "Looking for captains near you", 400, 500)) else listOf(
                n(61, "Captain Ravi", 300, 350), n(62, "TN 09 AB 1234", 350, 400), n(63, "OTP 4821", 400, 450), n(64, "3 mins away", 450, 500),
            )
            else -> emptyList()
        })

        override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
            when (action) {
                is Action.Tap -> when (screen to action.elementId) {
                    "promo" to 2 -> screen = "home"
                    "home" to 5, "home" to 6 -> screen = "search"
                    "search" to 11 -> screen = "options"
                    "options" to 20 -> vehicle = "Bike"
                    "options" to 24 -> vehicle = "Auto"
                    "options" to 28 -> vehicle = "Cab Economy"
                    "options" to 40 -> screen = "payment"
                    "options" to 41 -> { booked = true; screen = "booked" }
                    "payment" to 50 -> { payment = "Cash"; screen = "options" }
                    "payment" to 51 -> { payment = "UPI"; screen = "options" }
                    else -> return false
                }
                is Action.Type -> if (screen == "search" && action.elementId == 10) typed = action.text else return false
                is Action.Back -> if (screen == "payment") screen = "options"
                else -> Unit
            }
            return true
        }

        override fun askModel(systemPrompt: String, userPrompt: String) = "0"
        override fun askVision(systemPrompt: String, userPrompt: String): String? = null
        override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
        override fun confirm(prompt: String): Boolean = approve
        override fun confirmAction(prompt: String, allowAutoSend: Boolean, allowRevise: Boolean): ConfirmOutcome {
            confirms += prompt
            return if (approve) ConfirmOutcome.Approve else ConfirmOutcome.Deny
        }
        override fun askUser(question: String): String? { asked += question; return replies.removeFirstOrNull() }
        override fun isStopped(): Boolean = false
    }

    private fun run(app: FakeRideApp, slots: Map<String, String>) =
        TaskRunner(app, AppTask(TaskKind.RIDE, TaskApps.RAPIDO, slots), "en", installed = { it == TaskApps.RAPIDO }).run()

    @Test fun booksTheChosenRideWithCashAfterTheSpokenYes() {
        val app = FakeRideApp(answers = listOf("auto"), promo = true)
        val result = run(app, mapOf("to" to "CMBT Metro"))
        assertEquals("done", result.status)
        assertTrue(app.booked)
        assertEquals("Auto", app.vehicle)
        assertEquals("Cash", app.payment)
        assertTrue(app.asked.single().contains("Auto, 92 rupees"))
        assertTrue(app.confirms.single().contains("Book Auto") && app.confirms.single().contains("92"))
        assertTrue(result.summary, result.summary.contains("OTP 4821"))
        assertTrue(result.summary, result.summary.contains("TN 09 AB 1234"))
    }

    @Test fun theVehicleTheUserAlreadyNamedIsNotAskedAgain() {
        val app = FakeRideApp(answers = emptyList())
        val result = run(app, mapOf("to" to "CMBT Metro", "vehicle" to "bike"))
        assertEquals("done", result.status)
        assertEquals("Bike", app.vehicle)
        assertTrue(app.asked.isEmpty())
    }

    @Test fun aNoAtTheFinalQuestionBooksNothing() {
        val app = FakeRideApp(answers = listOf("cheapest"), approve = false)
        val result = run(app, mapOf("to" to "CMBT Metro"))
        assertEquals("denied", result.status)
        assertFalse(app.booked)
    }

    @Test fun withoutCashTheUserTakesOverAndNothingIsBooked() {
        val app = FakeRideApp(answers = listOf("auto"), cashOffered = false)
        val result = run(app, mapOf("to" to "CMBT Metro"))
        assertEquals("needs_input", result.status)
        assertFalse(app.booked)
        assertEquals("UPI", app.payment)
    }

    @Test fun aFareQuestionReadsTheFaresAndBooksNothing() {
        val app = FakeRideApp(answers = emptyList())
        val result = run(app, mapOf("to" to "CMBT Metro", "only_fares" to "true"))
        assertEquals("done", result.status)
        assertFalse(app.booked)
        assertTrue(result.summary, result.summary.contains("Bike, 45 rupees") && result.summary.contains("Cab Economy, 180 rupees"))
    }

    @Test fun anAppThatIsNotInstalledIsSaidSoAndNothingElseOpens() {
        val app = FakeRideApp(answers = emptyList())
        val result = TaskRunner(app, AppTask(TaskKind.RIDE, TaskApps.RAPIDO, mapOf("to" to "CMBT")), "en", installed = { false }).run()
        assertEquals("failed", result.status)
        assertTrue(result.summary, result.summary.contains("isn't installed"))
    }

    @Test fun gmsLocationDialogIsDismissedBeforeReopeningRideApp() {
        val tapped = mutableListOf<Int>()
        var opened = 0
        var stage = 0
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = when (stage) {
                0 -> ScreenTree(
                    "com.google.android.gms",
                    listOf(
                        ScreenNode(1, "com.google.android.gms", "To continue, turn on device location accuracy", "TextView", null, Bounds(0, 100, 1000, 200), false, false, false),
                        ScreenNode(2, "com.google.android.gms", "Turn on", "Button", null, Bounds(500, 300, 900, 380), true, false, false),
                    ),
                )
                else -> ScreenTree(
                    TaskApps.RAPIDO,
                    listOf(
                        ScreenNode(10, TaskApps.RAPIDO, "Bike · ₹45 · 3 mins", "View", null, Bounds(0, 500, 1000, 600), true, false, false),
                    ),
                )
            }

            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                when (action) {
                    is Action.Tap -> {
                        tapped += action.elementId
                        if (action.elementId == 2) stage = 1
                    }
                    is Action.Open -> opened++
                    else -> Unit
                }
                return true
            }

            override fun askModel(systemPrompt: String, userPrompt: String) = "0"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun isStopped(): Boolean = false
        }
        val result = TaskRunner(runtime, AppTask(TaskKind.RIDE, TaskApps.RAPIDO, mapOf("to" to "CMBT", "only_fares" to "true")), "en", installed = { it == TaskApps.RAPIDO }).run()
        assertEquals("done", result.status)
        assertEquals(listOf(2), tapped)
        assertEquals(0, opened)
    }

    @Test fun dismissBlockersNeverTapsCancelOrPaymentSheet() {
        val tapped = mutableListOf<Int>()
        val runtime = object : AgentRuntime {
            override fun captureTree() = ScreenTree(TaskApps.RAPIDO, emptyList())
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                if (action is Action.Tap) tapped += action.elementId
                return true
            }
            override fun askModel(systemPrompt: String, userPrompt: String) = "0"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun isStopped(): Boolean = false
        }
        val runner = TaskRunner(runtime, AppTask(TaskKind.RIDE, TaskApps.RAPIDO, mapOf("to" to "CMBT")), "en", installed = { true })
        val cancelTree = ScreenTree(
            "com.android.permissioncontroller",
            listOf(
                ScreenNode(1, "com.android.permissioncontroller", "Cancel", "Button", "com.android.permissioncontroller:id/dismissButton", Bounds(0, 500, 500, 600), true, false, false),
            ),
        )
        assertFalse(runner.dismissBlockers(cancelTree, listOf("dismissButton")))
        val paymentTree = ScreenTree(
            TaskApps.RAPIDO,
            listOf(
                ScreenNode(1, TaskApps.RAPIDO, "Pay ₹120", "TextView", null, Bounds(0, 100, 1000, 200), false, false, false),
                ScreenNode(2, TaskApps.RAPIDO, "Google Pay", "TextView", null, Bounds(0, 300, 1000, 400), true, false, false),
                ScreenNode(3, TaskApps.RAPIDO, "PhonePe", "TextView", null, Bounds(0, 400, 1000, 500), true, false, false),
                ScreenNode(4, TaskApps.RAPIDO, "Close", "Button", null, Bounds(900, 50, 990, 120), true, false, false),
            ),
        )
        assertFalse(runner.dismissBlockers(paymentTree, listOf("dismissButton")))
        assertTrue(tapped.isEmpty())
    }

    @Test fun nonClickablePickupAndDropInputsEnterLocationsWithoutAgentFallback() {
        var screen = "pickup_drop"
        var pickupText: String? = null
        var dropText: String? = null
        var modelCalls = 0
        val tapped = mutableListOf<Int>()
        val runtime = object : AgentRuntime {
            private fun n(id: Int, label: String, top: Int, bottom: Int, clickable: Boolean = false,
                          editable: Boolean = false, role: String = "View") =
                ScreenNode(id, TaskApps.RAPIDO, label, role, null, Bounds(0, top, 1000, bottom), clickable, editable, false)

            override fun captureTree(): ScreenTree = ScreenTree(TaskApps.RAPIDO, when (screen) {
                "pickup_drop" -> listOf(
                    n(1, "Pickup and Drop Screen", 0, 80),
                    n(2, "Uh oh, we can't find you! Enter your pickup location for a smooth ride.", 90, 160, role = "TextView"),
                    n(3, pickupText ?: "Enter Pickup location Input Field. Enter at least 4 characters to start searching.", 180, 260),
                    n(4, "Add stops", 270, 320, clickable = true),
                    n(5, "Enter Drop location Input Field. Enter at least 4 characters to start searching.", 330, 410),
                    n(6, "DROP location Select on map", 420, 480),
                    n(8, "Item 1 of 10 · Manoj Bhavan Veg Restaurant, Anna Nagar", 500, 580, clickable = true),
                )
                "pickup_search" -> buildList {
                    add(n(10, pickupText ?: "Enter pickup location", 180, 260, editable = true, role = "EditText"))
                    if (pickupText != null) add(n(11, "Item 1 of 10 · Adyar, Chennai", 300, 380, clickable = true))
                }
                "drop_search" -> buildList {
                    add(n(20, dropText ?: "Enter drop location", 330, 410, editable = true, role = "EditText"))
                    if (dropText != null) add(n(21, "Item 1 of 10 · Anna Nagar, Chennai", 430, 510, clickable = true))
                }
                else -> listOf(
                    n(30, "Choose your ride Screen", 0, 80),
                    n(31, "Auto Lite ride. Estimated fare ₹240in 2 mins.Selected.", 500, 580),
                )
            })

            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                when (action) {
                    is Action.Tap -> {
                        tapped += action.elementId
                        when (screen to action.elementId) {
                            "pickup_drop" to 3 -> screen = "pickup_search"
                            "pickup_search" to 11 -> screen = "pickup_drop"
                            "pickup_drop" to 5 -> screen = "drop_search"
                            "drop_search" to 21 -> screen = "options"
                            else -> return false
                        }
                    }
                    is Action.Type -> when (screen to action.elementId) {
                        "pickup_search" to 10 -> pickupText = action.text
                        "drop_search" to 20 -> dropText = action.text
                        else -> return false
                    }
                    else -> Unit
                }
                return true
            }

            override fun askModel(systemPrompt: String, userPrompt: String): String { modelCalls++; return "0" }
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun isStopped(): Boolean = false
        }
        val runner = TaskRunner(
            runtime,
            AppTask(TaskKind.RIDE, TaskApps.RAPIDO, mapOf("from" to "Adyar", "to" to "Anna Nagar", "only_fares" to "true")),
            "en",
            installed = { it == TaskApps.RAPIDO },
        )
        val result = runner.run()
        assertEquals("done", result.status)
        assertEquals("Adyar", pickupText)
        assertEquals("Anna Nagar", dropText)
        assertEquals(listOf(3, 11, 5, 21), tapped)
        assertEquals(0, runner.fallbacksUsed)
        assertEquals(0, modelCalls)
        assertTrue(result.summary, result.summary.contains("Auto Lite, 240 rupees"))
    }

    @Test fun nonClickableRapidoFareRowsAreReadForOnlyFares() {
        val tapped = mutableListOf<Int>()
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = ScreenTree(
                TaskApps.RAPIDO,
                listOf(
                    ScreenNode(1, TaskApps.RAPIDO, "Choose your ride Screen", "View", null, Bounds(0, 0, 1000, 80), false, false, false),
                    ScreenNode(3, TaskApps.RAPIDO, "Bike Rated by Women ride. Estimated fare ₹92in 3 mins.Not selected.", "View", null, Bounds(0, 200, 1000, 280), false, false, false),
                    ScreenNode(4, TaskApps.RAPIDO, "Scooty ride. Estimated fare ₹102in 3 mins.Not selected.", "View", null, Bounds(0, 290, 1000, 370), false, false, false),
                    ScreenNode(5, TaskApps.RAPIDO, "Auto Lite ride. Estimated fare ₹240in 2 mins.Selected.", "View", null, Bounds(0, 380, 1000, 460), false, false, false),
                    ScreenNode(6, TaskApps.RAPIDO, "Auto ride. Estimated fare ₹303in 2 mins.Not selected.", "View", null, Bounds(0, 470, 1000, 550), false, false, false),
                    ScreenNode(7, TaskApps.RAPIDO, "Cab Economy ride. Estimated fare ₹269in 2 mins.Not selected.", "View", null, Bounds(0, 560, 1000, 640), false, false, false),
                ),
            )
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                if (action is Action.Tap) tapped += action.elementId
                return true
            }
            override fun askModel(systemPrompt: String, userPrompt: String) = "0"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun isStopped(): Boolean = false
        }
        val runner = TaskRunner(
            runtime,
            AppTask(TaskKind.RIDE, TaskApps.RAPIDO, mapOf("to" to "Anna Nagar", "only_fares" to "true")),
            "en",
            installed = { it == TaskApps.RAPIDO },
        )
        val result = runner.run()
        assertEquals("done", result.status)
        assertTrue(tapped.isEmpty())
        assertEquals(0, runner.fallbacksUsed)
        assertTrue(result.summary, result.summary.contains("Bike, 92 rupees"))
        assertTrue(result.summary, result.summary.contains("Scooty, 102 rupees"))
        assertTrue(result.summary, result.summary.contains("Auto Lite, 240 rupees"))
        assertTrue(result.summary, result.summary.contains("Auto, 303 rupees"))
        assertTrue(result.summary, result.summary.contains("Cab Economy, 269 rupees"))
    }

    @Test fun nonClickableDropInputThatNeverOpensEditableTriggersAgentFallback() {
        var modelCalls = 0
        val tapped = mutableListOf<Int>()
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = ScreenTree(
                TaskApps.RAPIDO,
                listOf(
                    ScreenNode(1, TaskApps.RAPIDO, "Pickup and Drop Screen", "View", null, Bounds(0, 0, 1000, 80), false, false, false),
                    ScreenNode(2, TaskApps.RAPIDO, "Enter Pickup location", "View", "${TaskApps.RAPIDO}:id/pickup_text", Bounds(0, 180, 1000, 260), false, false, false),
                    ScreenNode(3, TaskApps.RAPIDO, "Enter Drop location", "View", "${TaskApps.RAPIDO}:id/drop_text", Bounds(0, 300, 1000, 380), false, false, false),
                ),
            )
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                if (action is Action.Tap) tapped += action.elementId
                return true
            }
            override fun askModel(systemPrompt: String, userPrompt: String): String { modelCalls++; return "0" }
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun isStopped(): Boolean = false
        }
        val runner = TaskRunner(
            runtime,
            AppTask(TaskKind.RIDE, TaskApps.RAPIDO, mapOf("from" to "Adyar", "to" to "Anna Nagar")),
            "en",
            installed = { it == TaskApps.RAPIDO },
        )
        val result = runner.run()
        assertEquals("stuck", result.status)
        assertTrue(runner.fallbacksUsed > 0)
        assertTrue(modelCalls > 0)
        assertTrue(tapped.contains(3))
    }

    @Test fun nonEditableInputsFallBackToNormalizedBoundsCenterPointTap() {
        var screen = "pickup_drop"
        var pickupText: String? = null
        var dropText: String? = null
        val tapped = mutableListOf<Int>()
        val points = mutableListOf<Action.Point>()
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = ScreenTree(TaskApps.RAPIDO, when (screen) {
                "pickup_drop" -> listOf(
                    ScreenNode(1, TaskApps.RAPIDO, "Pickup and Drop Screen", "View", null, Bounds(0, 0, 1080, 120), false, false, false),
                    ScreenNode(2, TaskApps.RAPIDO, pickupText ?: "Enter Pickup location", "View", "${TaskApps.RAPIDO}:id/pickup_text", Bounds(60, 240, 1020, 360), false, false, false),
                    ScreenNode(3, TaskApps.RAPIDO, "Enter Drop location", "View", "${TaskApps.RAPIDO}:id/drop_text", Bounds(60, 480, 1020, 600), false, false, false),
                )
                "pickup_search" -> buildList {
                    add(ScreenNode(10, TaskApps.RAPIDO, pickupText ?: "Enter Pickup location", "EditText", "${TaskApps.RAPIDO}:id/pickup_text", Bounds(60, 240, 1020, 360), true, true, false))
                    if (pickupText != null) add(ScreenNode(11, TaskApps.RAPIDO, "Adyar, Chennai", "View", null, Bounds(60, 420, 1020, 520), true, false, false))
                }
                "drop_search" -> buildList {
                    add(ScreenNode(20, TaskApps.RAPIDO, dropText ?: "Enter Drop location", "EditText", "${TaskApps.RAPIDO}:id/drop_text", Bounds(60, 480, 1020, 600), true, true, false))
                    if (dropText != null) add(ScreenNode(21, TaskApps.RAPIDO, "Anna Nagar, Chennai", "View", null, Bounds(60, 660, 1020, 760), true, false, false))
                }
                else -> listOf(
                    ScreenNode(30, TaskApps.RAPIDO, "Choose your ride Screen", "View", null, Bounds(0, 0, 1080, 120), false, false, false),
                    ScreenNode(31, TaskApps.RAPIDO, "Auto Lite ride. Estimated fare ₹240in 2 mins.Selected.", "View", null, Bounds(0, 1000, 1080, 1200), false, false, false),
                )
            })

            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                when (action) {
                    is Action.Tap -> {
                        tapped += action.elementId
                        when (screen to action.elementId) {
                            "pickup_search" to 11 -> screen = "pickup_drop"
                            "drop_search" to 21 -> screen = "options"
                        }
                    }
                    is Action.Point -> {
                        points += action
                        when {
                            screen == "pickup_drop" && action == Action.Point(500, 125) && snapshot?.viewId == "${TaskApps.RAPIDO}:id/pickup_text" -> screen = "pickup_search"
                            screen == "pickup_drop" && action == Action.Point(500, 225) && snapshot?.viewId == "${TaskApps.RAPIDO}:id/drop_text" -> screen = "drop_search"
                            else -> return false
                        }
                    }
                    is Action.Type -> when (screen to action.elementId) {
                        "pickup_search" to 10 -> pickupText = action.text
                        "drop_search" to 20 -> dropText = action.text
                        else -> return false
                    }
                    else -> Unit
                }
                return true
            }

            override fun askModel(systemPrompt: String, userPrompt: String) = "0"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun isStopped(): Boolean = false
        }
        val runner = TaskRunner(
            runtime,
            AppTask(TaskKind.RIDE, TaskApps.RAPIDO, mapOf("from" to "Adyar", "to" to "Anna Nagar", "only_fares" to "true")),
            "en",
            installed = { it == TaskApps.RAPIDO },
            screenWidth = 1080,
            screenHeight = 2400,
        )
        val result = runner.run()
        assertEquals("done", result.status)
        assertEquals("Adyar", pickupText)
        assertEquals("Anna Nagar", dropText)
        assertEquals(listOf(Action.Point(500, 125), Action.Point(500, 225)), points)
        assertTrue(tapped.contains(2))
        assertTrue(tapped.contains(3))
        assertEquals(0, runner.fallbacksUsed)
        assertTrue(result.summary, result.summary.contains("Auto Lite, 240 rupees"))
    }

    @Test fun composeRapidoWithoutEditTextUsesBoundsTapAndSelectOnMapIndicator() {
        var screen = "pickup_drop"
        var activeField = "pickup"
        var pickupText: String? = null
        var dropText: String? = null
        val points = mutableListOf<Action.Point>()
        val typedIds = mutableListOf<Pair<Int?, String>>()
        val runtime = object : AgentRuntime {
            override fun captureTree(): ScreenTree = ScreenTree(TaskApps.RAPIDO, when (screen) {
                "pickup_drop" -> buildList {
                    add(ScreenNode(1, TaskApps.RAPIDO, "Pickup and Drop Screen", "View", null, Bounds(0, 0, 1080, 120), false, false, false))
                    add(ScreenNode(2, TaskApps.RAPIDO, pickupText?.let { "Pickup Location is $it. Double tap to change" } ?: "Enter Pickup location Input Field. Enter at least 4 characters to start searching.", "View", "${TaskApps.RAPIDO}:id/pickup_text", Bounds(181, 418, 934, 531), false, false, false))
                    add(ScreenNode(3, TaskApps.RAPIDO, dropText?.let { "Drop Location is $it. Double tap to change" } ?: "Enter Drop location Input Field. Enter at least 4 characters to start searching.", "View", "${TaskApps.RAPIDO}:id/drop_text", Bounds(181, 537, 944, 650), false, false, false))
                    val indicator = if (activeField == "drop") "DROP location Select on map" else "PICKUP location Select on map"
                    add(ScreenNode(4, TaskApps.RAPIDO, indicator, "View", null, Bounds(186, 684, 430, 786), false, false, false))
                    add(ScreenNode(5, TaskApps.RAPIDO, "", "View", "${TaskApps.RAPIDO}:id/address_list", Bounds(0, 823, 1080, 1638), false, false, true))
                    if (activeField == "pickup" && pickupText != null) {
                        add(ScreenNode(6, TaskApps.RAPIDO, "Guindy, Chennai", "View", "${TaskApps.RAPIDO}:id/address_list_item0", Bounds(0, 840, 1080, 960), true, false, false))
                    } else if (activeField == "drop" && dropText != null) {
                        add(ScreenNode(7, TaskApps.RAPIDO, "Adyar Bus Depot Road, Chennai", "View", "${TaskApps.RAPIDO}:id/address_list_item0", Bounds(0, 840, 1080, 960), true, false, false))
                    }
                }
                else -> listOf(
                    ScreenNode(30, TaskApps.RAPIDO, "Choose your ride Screen", "View", null, Bounds(0, 0, 1080, 120), false, false, false),
                    ScreenNode(31, TaskApps.RAPIDO, "Auto Lite ride. Estimated fare ₹240in 2 mins.Selected.", "View", null, Bounds(0, 1000, 1080, 1200), false, false, false),
                )
            })

            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                when (action) {
                    is Action.Tap -> when (screen to action.elementId) {
                        "pickup_drop" to 6 -> activeField = "drop"
                        "pickup_drop" to 7 -> screen = "options"
                        else -> Unit
                    }
                    is Action.Point -> {
                        points += action
                        when {
                            action == Action.Point(515, 197) && snapshot?.viewId == "${TaskApps.RAPIDO}:id/pickup_text" -> activeField = "pickup"
                            action == Action.Point(520, 247) && snapshot?.viewId == "${TaskApps.RAPIDO}:id/drop_text" -> activeField = "drop"
                            else -> return false
                        }
                    }
                    is Action.Type -> {
                        typedIds += action.elementId to action.text
                        when (action.elementId) {
                            2 -> pickupText = action.text
                            3 -> dropText = action.text
                            else -> return false
                        }
                    }
                    else -> Unit
                }
                return true
            }

            override fun askModel(systemPrompt: String, userPrompt: String) = "0"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun isStopped(): Boolean = false
        }
        val runner = TaskRunner(
            runtime,
            AppTask(TaskKind.RIDE, TaskApps.RAPIDO, mapOf("from" to "Guindy", "to" to "Adyar", "only_fares" to "true")),
            "en",
            installed = { it == TaskApps.RAPIDO },
            screenWidth = 1080,
            screenHeight = 2400,
        )
        val result = runner.run()
        assertEquals("done", result.status)
        assertEquals("Guindy", pickupText)
        assertEquals("Adyar", dropText)
        assertEquals(listOf(Action.Point(515, 197), Action.Point(520, 247)), points)
        assertEquals(listOf(2 to "Guindy", 3 to "Adyar"), typedIds)
        assertEquals(0, runner.fallbacksUsed)
        assertTrue(result.summary, result.summary.contains("Auto Lite, 240 rupees"))
    }

    @Test fun tiedPositionalSuggestionsStripItemPrefixBeforeAskingUser() {
        val asked = mutableListOf<String>()
        var typed: String? = null
        var screen = "search"
        val positional = Regex("(?i)item\\s+\\d+\\s+of\\s+\\d+")
        val runtime = object : AgentRuntime {
            private fun n(id: Int, label: String, top: Int, bottom: Int, clickable: Boolean = false, editable: Boolean = false) =
                ScreenNode(id, TaskApps.RAPIDO, label, if (editable) "EditText" else "TextView", null, Bounds(0, top, 1000, bottom), clickable, editable, false)

            override fun captureTree(): ScreenTree = ScreenTree(TaskApps.RAPIDO, when (screen) {
                "search" -> buildList {
                    add(n(10, typed ?: "Search destination", 100, 180, editable = true))
                    if (typed != null) {
                        add(n(11, "Item 1 of 10 · Koyambedu CMBT", 200, 300, clickable = true))
                        add(n(12, "Item 2 of 10 · Koyambedu Market", 310, 410, clickable = true))
                    }
                }
                else -> listOf(n(20, "Bike · ₹45 · 3 mins", 500, 580, clickable = true))
            })

            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                when (action) {
                    is Action.Type -> if (action.elementId == 10) typed = action.text else return false
                    is Action.Tap -> if (screen == "search" && action.elementId in listOf(11, 12)) screen = "options" else return false
                    else -> Unit
                }
                return true
            }

            override fun askModel(systemPrompt: String, userPrompt: String) = "0"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun askUser(question: String): String? { asked += question; return "Koyambedu Market" }
            override fun isStopped(): Boolean = false
        }
        val result = TaskRunner(
            runtime,
            AppTask(TaskKind.RIDE, TaskApps.RAPIDO, mapOf("to" to "Koyambedu", "only_fares" to "true")),
            "en",
            installed = { it == TaskApps.RAPIDO },
        ).run()
        assertEquals("done", result.status)
        assertTrue(asked.isNotEmpty())
        assertTrue(asked.none { positional.containsMatchIn(it) })
        assertTrue(asked.single().contains("Koyambedu CMBT"))
        assertTrue(asked.single().contains("Koyambedu Market"))
    }

    @Test fun tiedBarePositionalSuggestionsAggregateChildTextViewLabels() {
        val asked = mutableListOf<String>()
        var typed: String? = null
        var screen = "search"
        val positional = Regex("(?i)item\\s+\\d+\\s+of\\s+\\d+")
        val runtime = object : AgentRuntime {
            private fun n(id: Int, label: String, top: Int, bottom: Int, clickable: Boolean = false, editable: Boolean = false) =
                ScreenNode(id, TaskApps.RAPIDO, label, if (editable) "EditText" else "TextView", null, Bounds(0, top, 1000, bottom), clickable, editable, false)

            override fun captureTree(): ScreenTree = ScreenTree(TaskApps.RAPIDO, when (screen) {
                "search" -> buildList {
                    add(n(10, typed ?: "Search destination", 100, 180, editable = true))
                    if (typed != null) {
                        add(n(11, "Item 1 of 10", 200, 300, clickable = true))
                        add(n(12, "Koyambedu CMBT Metro", 210, 250))
                        add(n(13, "Koyambedu, Chennai", 255, 295))
                        add(n(14, "Item 2 of 10", 310, 410, clickable = true))
                        add(n(15, "Koyambedu Market", 320, 360))
                        add(n(16, "Koyambedu Wholesale Market", 365, 405))
                    }
                }
                else -> listOf(n(20, "Bike · ₹45 · 3 mins", 500, 580, clickable = true))
            })

            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                when (action) {
                    is Action.Type -> if (action.elementId == 10) typed = action.text else return false
                    is Action.Tap -> if (screen == "search" && action.elementId in listOf(11, 14)) screen = "options" else return false
                    else -> Unit
                }
                return true
            }

            override fun askModel(systemPrompt: String, userPrompt: String) = "0"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun askUser(question: String): String? { asked += question; return "Koyambedu Market" }
            override fun isStopped(): Boolean = false
        }
        val result = TaskRunner(
            runtime,
            AppTask(TaskKind.RIDE, TaskApps.RAPIDO, mapOf("to" to "Koyambedu", "only_fares" to "true")),
            "en",
            installed = { it == TaskApps.RAPIDO },
        ).run()
        assertEquals("done", result.status)
        assertTrue(asked.isNotEmpty())
        assertTrue(asked.none { positional.containsMatchIn(it) })
        assertTrue(asked.single().contains("Koyambedu CMBT Metro"))
        assertTrue(asked.single().contains("Koyambedu Market"))
    }

    @Test fun locationAccuracyDialogTapsTurnOnBeforeNoThanks() {
        val tapped = mutableListOf<Int>()
        val runtime = object : AgentRuntime {
            override fun captureTree() = ScreenTree("com.google.android.gms", emptyList())
            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                if (action is Action.Tap) tapped += action.elementId
                return true
            }
            override fun askModel(systemPrompt: String, userPrompt: String) = "0"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = false
            override fun isStopped(): Boolean = false
        }
        val runner = TaskRunner(runtime, AppTask(TaskKind.RIDE, TaskApps.RAPIDO, mapOf("to" to "CMBT")), "en", installed = { true })
        val dialog = ScreenTree(
            "com.google.android.gms",
            listOf(
                ScreenNode(10, "com.google.android.gms", "To continue, your device will need to use Location Accuracy", "TextView", "com.google.android.gms:id/message", Bounds(95, 394, 985, 526), false, false, false),
                ScreenNode(23, "com.google.android.gms", "No, thanks", "Button", "android:id/button2", Bounds(278, 1911, 610, 2046), true, false, false),
                ScreenNode(24, "com.google.android.gms", "Turn on", "Button", "android:id/button1", Bounds(632, 1911, 906, 2046), true, false, false),
            ),
        )
        assertTrue(runner.dismissBlockers(dialog, listOf("dismissButton")))
        assertEquals(listOf(24), tapped)
    }

    @Test fun fePaymentMethodBtnIsDetectedForCashSelection() {
        var screen = "options"
        var payment = "UPI"
        var booked = false
        val runtime = object : AgentRuntime {
            private fun n(id: Int, label: String, top: Int, bottom: Int, clickable: Boolean = false, viewId: String? = null, left: Int = 0) =
                ScreenNode(id, TaskApps.RAPIDO, label, "View", viewId?.let { "${TaskApps.RAPIDO}:id/$it" }, Bounds(left, top, 1000, bottom), clickable, false, false)

            override fun captureTree(): ScreenTree = ScreenTree(TaskApps.RAPIDO, when (screen) {
                "options" -> listOf(
                    n(20, "", 500, 600, clickable = true), n(21, "Auto", 510, 540), n(22, "₹92", 510, 540, left = 800),
                    n(40, payment, 850, 900, clickable = true, viewId = "fe_payment_method_btn"),
                    n(41, "Book Auto", 920, 990, clickable = true, viewId = "fe_book_now_btn"),
                )
                "payment" -> listOf(n(50, "Cash", 500, 560, clickable = true))
                else -> listOf(n(60, "OTP 1234", 400, 450))
            })

            override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                if (action is Action.Tap) when (screen to action.elementId) {
                    "options" to 40 -> screen = "payment"
                    "payment" to 50 -> { payment = "Cash"; screen = "options" }
                    "options" to 41 -> { booked = true; screen = "booked" }
                }
                return true
            }

            override fun askModel(systemPrompt: String, userPrompt: String) = "0"
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = null
            override fun confirm(prompt: String): Boolean = true
            override fun confirmAction(prompt: String, allowAutoSend: Boolean, allowRevise: Boolean): ConfirmOutcome = ConfirmOutcome.Approve
            override fun isStopped(): Boolean = false
        }
        val result = TaskRunner(runtime, AppTask(TaskKind.RIDE, TaskApps.RAPIDO, mapOf("to" to "CMBT", "vehicle" to "auto")), "en", installed = { true }).run()
        assertEquals("done", result.status)
        assertEquals("Cash", payment)
        assertTrue(booked)
    }
}
