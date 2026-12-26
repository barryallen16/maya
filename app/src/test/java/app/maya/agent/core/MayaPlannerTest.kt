package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MayaPlannerTest {
    @Test
    fun parsesReplyAskAndCompoundRunWithCodeFences() {
        val reply = MayaPlanner.parse("```json\n{\"type\":\"reply\",\"spoken\":\"Sari, mudinjiduchu.\"}\n```")
        assertEquals(PlanDecision.Reply("Sari, mudinjiduchu."), reply)

        val ask = MayaPlanner.parse("Sure:\n{\"type\":\"ask\",\"question\":\"Endha Vikram?\",\"candidates\":[\"Vikram Home\",\"Vikram Work\",\"list contacts\"]}")
        assertEquals(PlanDecision.Ask("Endha Vikram?", listOf("Vikram Home", "Vikram Work")), ask)

        val run = MayaPlanner.parse(
            """
            {"type":"run","spoken":"Pannren","tasks":[
              {"goal":"Message Vikram on WhatsApp: Veettukku vandhuttaen","app":"whatsapp","contact":"Vikram","draft":"Veettukku vandhuttaen"},
              {"quick":"timer","seconds":600}
            ]}
            """.trimIndent(),
        )
        assertTrue(run is PlanDecision.RunTasks)
        val tasks = (run as PlanDecision.RunTasks).tasks
        assertEquals(2, tasks.size)
        assertEquals("Vikram", tasks[0].contact)
        assertEquals("Veettukku vandhuttaen", tasks[0].draft)
        assertEquals(QuickCommand.SetTimer(600), tasks[1].quick)
    }

    @Test
    fun rejectsMalformedOrOutOfRangePayloads() {
        assertNull(MayaPlanner.parse("not json at all"))
        assertNull(MayaPlanner.parse("{\"type\":\"run\",\"tasks\":[]}"))
        assertNull(MayaPlanner.parse("{\"type\":\"quick\",\"quick\":\"timer\",\"seconds\":999999}"))
        assertNull(MayaPlanner.parse("{\"type\":\"quick\",\"quick\":\"settings\",\"action\":\"pay\"}"))
        assertNull(MayaPlanner.parse("{\"type\":\"ask\",\"question\":\"\"}"))
    }

    @Test
    fun parsesTopLevelQuickShorthand() {
        val alarm = MayaPlanner.parse("{\"type\":\"quick\",\"quick\":\"alarm\",\"hour\":7,\"minute\":30,\"spoken\":\"Alarm set\"}")
        assertTrue(alarm is PlanDecision.RunTasks)
        val cmd = (alarm as PlanDecision.RunTasks).tasks.single().quick
        assertEquals(QuickCommand.SetAlarm(7, 30), cmd)

        val wifi = MayaPlanner.parse("{\"type\":\"quick\",\"quick\":\"settings\",\"action\":\"wifi\"}")
        val wifiCmd = (wifi as PlanDecision.RunTasks).tasks.single().quick
        assertEquals(
            QuickCommand.OpenSettings("android.settings.WIFI_SETTINGS", "Opened Wi-Fi settings"),
            wifiCmd,
        )
    }

    @Test
    fun includesSessionAndContactsInPrompt() {
        val prompt = MayaPlanner.buildUserPrompt(
            utterance = "also tell him call me",
            sessionSummary = "activeContact: Vikram",
            matchedContacts = listOf("Vikram"),
            foregroundPackage = "com.whatsapp",
        )
        assertTrue(prompt.contains("<utterance>\nalso tell him call me\n</utterance>"))
        assertTrue(prompt.contains("activeContact: Vikram"))
        assertTrue(prompt.contains("<contacts>\nVikram\n</contacts>"))
        assertTrue(prompt.contains("<foreground>\ncom.whatsapp\n</foreground>"))
    }

    @Test
    fun includesOriginalRequestWhenClarifying() {
        val prompt = MayaPlanner.buildUserPrompt(
            utterance = "Vikram.",
            sessionSummary = "maya: Yaarukku?",
            matchedContacts = listOf("Vikram"),
            foregroundPackage = "com.android.launcher",
            originalRequest = "Veettukke vandhuttanaannu kelu.",
        )
        assertTrue(prompt.contains("<original_request>\nVeettukke vandhuttanaannu kelu.\n</original_request>"))
    }

    @Test
    fun blocksPaymentRequestsButAllowsPaymentWordsInsideMessageBody() {
        assertTrue(MayaPlanner.isPaymentRequest("Amma-ku 500 rupees GPay pannu"))
        assertTrue(MayaPlanner.isPaymentRequest("electricity bill pay pannu"))
        assertTrue(MayaPlanner.isPaymentRequest("pay 200 rs to ram"))
        assertTrue(MayaPlanner.isPaymentRequest("tell me my bank balance"))
        assertTrue(MayaPlanner.isPaymentRequest("send message to Rahul and pay electricity bill"))
        assertEquals(false, MayaPlanner.isPaymentRequest("Vikram-ku message pannu GPay la panam anuppitten"))
        assertEquals(false, MayaPlanner.isPaymentRequest("open youtube and search tamil songs"))
    }
}
