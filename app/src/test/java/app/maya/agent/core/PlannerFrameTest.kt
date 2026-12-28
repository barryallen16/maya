package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** Words inside a message never become actions or recipients, whatever the model planned. */
class PlannerFrameTest {
    private val names = listOf("Appa", "Amma", "Vikram")
    private val apps = setOf("com.whatsapp")

    private fun parse(json: String, said: String) = Planner.parse(json, names, apps, said)!!.steps

    @Test fun aNumberInsideAMessageIsNeverDialled() {
        val model = """{"steps":[{"tool":"call_number","number":"100"},{"tool":"set_alarm","hour":18,"minute":0}]}"""
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "call me after 6")), parse(model, "text Appa call me after 6"))
    }

    @Test fun aCallInsideAMessageIsNotPlaced() {
        val model = """{"steps":[{"tool":"call","contact":1},{"tool":"whatsapp_message","contact":1,"text":"6 மணிக்கு call பண்ணுங்க"}]}"""
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "6 manikku call pannu")), parse(model, "Appa kitta 6 manikku call pannu nu solli vidu"))
    }

    @Test fun aNameInsideAMessageIsNotARecipient() {
        val model = """{"steps":[{"tool":"whatsapp_message","contact":3,"text":"Amma kitta kelu"},{"tool":"whatsapp_message","contact":2,"text":"வீட்டுக்கு வந்துட்டியா?"}]}"""
        assertEquals(listOf(PlanStep.WhatsAppMessage(2, "Amma kitta kelu")), parse(model, "Vikram-kku message pannu, Amma kitta kelu nu"))
    }

    @Test fun nothingToAskIsAQuestionNotAnInventedMessage() {
        val model = """{"steps":[{"tool":"whatsapp_message","contact":3,"text":"என்ன விஷயம்?"}]}"""
        assertEquals(listOf(PlanStep.Ask("என்ன message அனுப்பணும்?")), parse(model, "Vikram-kitta kelu"))
    }

    @Test fun anAlarmInsideAMessageIsNotSet() {
        val model = """{"steps":[{"tool":"set_alarm","hour":5,"minute":0},{"tool":"whatsapp_message","contact":1,"text":"காலை அஞ்சு மணிக்கு alarm வச்சிடுங்க"}]}"""
        val steps = parse(model, "tell Appa to set an alarm for 5 am")
        assertEquals(0, steps.count { it is PlanStep.SetAlarm })
        assertEquals(true, steps.isNotEmpty())
    }

    @Test fun aRephrasingForTheWrongPersonIsNotSent() {
        // "tell Appa to call Amma": the model wrote to Amma. Nothing goes to Amma, and Appa's message is asked for.
        val model = """{"steps":[{"tool":"whatsapp_message","contact":2,"text":"Appa-க்கு call பண்ண சொல்லுங்க."}]}"""
        assertEquals(listOf(PlanStep.Ask("என்ன message அனுப்பணும்?")), parse(model, "tell Appa to call Amma"))
    }

    @Test fun anExactNameWinsOverASimilarOne() {
        val model = """{"steps":[{"tool":"whatsapp_message","contact":1,"text":"dinner is ready"}]}"""
        assertEquals(listOf(PlanStep.WhatsAppMessage(1, "dinner is ready")),
            Planner.parse(model, listOf("Jaya ❤️", "Jaya Akka"), apps, "can you message Jaya Akka dinner is ready")!!.steps)
    }

    @Test fun twoRecipientsAreLeftToThePlanner() {
        val model = """{"steps":[{"tool":"whatsapp_message","contact":1,"text":"Did you leave home?"},{"tool":"whatsapp_message","contact":2,"text":"Did you leave home?"}]}"""
        assertEquals(2, Planner.parse(model, listOf("Vikram", "Naga"), apps, "Ask Vikram and Naga if they left home")!!.steps.size)
    }

    @Test fun tanglishIsNotTurnedIntoTamilScript() {
        val model = """{"steps":[{"tool":"whatsapp_message","contact":1,"text":"சாப்பாடு ready"}]}"""
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "saapadu ready")), Planner.parse(model, listOf("Naga"), apps, "Naga kitta sollu saapadu ready nu")!!.steps)
    }
}
