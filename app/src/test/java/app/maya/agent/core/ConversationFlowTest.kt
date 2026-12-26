package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationFlowTest {
    @Test
    fun cancelsGloballyAcrossLanguagesAndStates() {
        for (phrase in listOf("Cancel.", "Stop.", "Cancel karo.", "vendam", "illa", "nahi", "ruko", "vaddu", "abort")) {
            assertTrue(phrase, ConversationFlow.isCancelOrStop(phrase))
            assertEquals(FlowAction.CancelAndReset, ConversationFlow.reduce(FlowState.Idle, phrase))
            assertEquals(
                FlowAction.CancelAndReset,
                ConversationFlow.reduce(FlowState.EditingDraft("Naga", "hi"), phrase),
            )
            assertEquals(
                FlowAction.CancelAndReset,
                ConversationFlow.reduce(FlowState.DraftingMessage(null, "hi"), phrase),
            )
        }
        assertFalse(ConversationFlow.isCancelOrStop("no, say reached home"))
        assertFalse(ConversationFlow.isCancelOrStop("Naga message stop pannathe"))
    }

    @Test
    fun gatesMissingContactAndCommandEchoDrafts() {
        val noContact = ConversationFlow.gatePlannedMessage(
            PlannedTask(goal = "Send message", app = "whatsapp", contact = null, draft = "Veettukku vandhuttana?"),
            originalUtterance = "Veettukku vandhuttanaannu kelu.",
            matchedContacts = emptyList(),
        )
        assertTrue(noContact is FlowAction.Ask)
        val ask1 = noContact as FlowAction.Ask
        assertEquals("Yaarukku anuppanum?", ask1.question)
        assertTrue(ask1.nextState is FlowState.DraftingMessage)

        val filledContact = ConversationFlow.reduce(ask1.nextState, "Vikram.", matchedContacts = listOf("Vikram"))
        assertEquals(FlowAction.RunMessage("Vikram", "Veettukku vandhuttana?", "whatsapp"), filledContact)

        val echoDraft = ConversationFlow.gatePlannedMessage(
            PlannedTask(goal = "Message Naga", app = "whatsapp", contact = "Naga", draft = "Naga Nagavukku message பண்ணு."),
            originalUtterance = "Naga Nagavukku message pannu.",
            matchedContacts = listOf("Naga"),
        )
        assertTrue(echoDraft is FlowAction.Ask)
        assertEquals("Enna message anuppanum?", (echoDraft as FlowAction.Ask).question)

        val filledBody = ConversationFlow.reduce((echoDraft).nextState, "Veettukku vandhuttiya-nu kelu")
        assertEquals(FlowAction.RunMessage("Naga", "Veettukku vandhuttiya", "whatsapp"), filledBody)
    }

    @Test
    fun handlesEditingDraftDirectlyWithoutHistoryLeak() {
        val editing = FlowState.EditingDraft("Naga", "Rapido vandhuttanunga", "whatsapp")

        val bare = ConversationFlow.reduce(editing, "Change.")
        assertTrue(bare is FlowAction.Ask)
        assertEquals("Enna maathanum?", (bare as FlowAction.Ask).question)

        val garbage = ConversationFlow.reduce(editing, "WhatsApp WhatsApp.")
        assertTrue(garbage is FlowAction.Ask)
        assertEquals("Puriyala, message-ah thirumba sollunga.", (garbage as FlowAction.Ask).question)

        val directEdit = ConversationFlow.reduce(editing, "Kudichittu vandhuttiya?")
        assertEquals(FlowAction.RunMessage("Naga", "Kudichittu vandhuttiya?", "whatsapp"), directEdit)

        val switchContact = ConversationFlow.reduce(editing, "Send to Vikram instead", listOf("Vikram"))
        assertEquals(FlowAction.RunMessage("Vikram", "Rapido vandhuttanunga", "whatsapp"), switchContact)
    }

    @Test
    fun stripsQuotativeTailsAndFiltersSentenceCandidates() {
        assertEquals(
            "Saappittu vandtaama, pulichittu vandtaama",
            ConversationFlow.stripMessageWrappers("Saappittu vandtaama, pulichittu vandtaamannu kelu."),
        )
        assertEquals(
            "Veettukku vandhuttaen",
            ConversationFlow.stripMessageWrappers("Veettukku vandhuttaen appadinnu sollittu"),
        )
        assertEquals(
            "Kitta message pannanuma?",
            ConversationFlow.formatAskSpeech("Kitta message pannanuma?", listOf("Aama, anuppuren", "Illai, cancel pannidu")),
        )
        assertEquals(
            "Endha Vikram? (Vikram Home / Vikram Work)",
            ConversationFlow.formatAskSpeech("Endha Vikram?", listOf("Vikram Home", "Vikram Work")),
        )
    }

    @Test
    fun skipsContactMatchingOnPureBodyAndBareEditTurns() {
        assertFalse(ConversationFlow.needsContactMatch(FlowState.DraftingMessage(contact = "Naga", draft = null), "Thoongittiya?"))
        assertTrue(ConversationFlow.needsContactMatch(FlowState.DraftingMessage(contact = null, draft = null), "Vikram."))
        assertFalse(ConversationFlow.needsContactMatch(FlowState.EditingDraft("Vikram", "old"), "Change."))
        assertFalse(ConversationFlow.needsContactMatch(FlowState.EditingDraft("Vikram", "old"), "Vandhuttiya?"))
        assertTrue(ConversationFlow.needsContactMatch(FlowState.EditingDraft("Vikram", "old"), "Send to Naga instead"))
        assertTrue(ConversationFlow.needsContactMatch(FlowState.ClarifyingPlan("Yaarukku?", "Veettukku vandhuttana?"), "Vikram."))
    }

    @Test
    fun stripsLeadingRecipientPrefixFromDraft() {
        assertEquals("Thoongittiya?", ConversationFlow.stripLeadingRecipient("Naga-ku Thoongittiya?", "Naga"))
        assertEquals("Vandhuttiya?", ConversationFlow.stripLeadingRecipient("Vikram: Vandhuttiya?", "Vikram"))
        assertEquals("Hi", ConversationFlow.stripLeadingRecipient("Hi", "Naga"))
        val gated = ConversationFlow.gatePlannedMessage(
            PlannedTask("Message Naga", "whatsapp", "Naga", "Naga-ku Thoongittiya?"),
            "Naga-ku Thoongittiya?-nu message anuppu",
            listOf("Naga"),
        )
        assertEquals(FlowAction.RunMessage("Naga", "Thoongittiya?", "whatsapp"), gated)
    }

    @Test
    fun cancelsTamilScriptPhrasesAndGuardsNegatedTamilReply() {
        for (phrase in listOf("வேண்டாம்", "அனுப்பாத", "நிறுத்துங்க", "இல்லை", "ரத்து பண்ணு")) {
            assertTrue(phrase, ConversationFlow.isCancelOrStop(phrase))
            assertEquals(FlowAction.CancelAndReset, ConversationFlow.reduce(FlowState.Idle, phrase))
            assertEquals(
                FlowAction.CancelAndReset,
                ConversationFlow.reduce(FlowState.EditingDraft("Vikram", "hi"), phrase),
            )
            assertEquals(
                FlowAction.CancelAndReset,
                ConversationFlow.reduce(FlowState.DraftingMessage("Arun", null), phrase),
            )
        }
        assertTrue(ConversationFlow.isCancelOrStop("vena"))
        assertFalse(ConversationFlow.isCancelOrStop("இல்லை, சாப்பிட்டியா சொல்லு"))
    }

    @Test
    fun gatesTamilScriptEchoDraftAndBareEdit() {
        val echoDraft = ConversationFlow.gatePlannedMessage(
            PlannedTask(goal = "Message Vikram", app = "whatsapp", contact = "Vikram", draft = "Vikram-க்கு மெசேஜ் பண்ணு"),
            originalUtterance = "Vikram-க்கு மெசேஜ் பண்ணு",
            matchedContacts = listOf("Vikram"),
        )
        assertTrue(echoDraft is FlowAction.Ask)
        assertEquals("Enna message anuppanum?", (echoDraft as FlowAction.Ask).question)
        assertTrue(
            ConversationFlow.looksLikeCommandEcho(
                "Vikram-க்கு மெசேஜ் பண்ணு",
                "Vikram-க்கு மெசேஜ் பண்ணு",
                "Vikram",
            ),
        )

        val bareEdit = ConversationFlow.reduce(FlowState.EditingDraft("Priya", "old"), "மெசேஜ் மாத்து")
        assertTrue(bareEdit is FlowAction.Ask)
        assertEquals("Enna maathanum?", (bareEdit as FlowAction.Ask).question)
    }

    @Test
    fun stripsTamilScriptQuotativesAndRecipientPrefixes() {
        assertEquals(
            "வீட்டுக்கு வந்துட்டியா",
            ConversationFlow.stripMessageWrappers("வீட்டுக்கு வந்துட்டியா அப்படின்னு சொல்லிட்டு"),
        )
        assertEquals(
            "சாப்பிட்டியா",
            ConversationFlow.stripMessageWrappers("சாப்பிட்டியா-ன்னு அனுப்புங்க."),
        )
        assertEquals(
            "சாப்பிட்டியா?",
            ConversationFlow.stripLeadingRecipient("Vikram-க்கு சாப்பிட்டியா?", "Vikram"),
        )
        assertEquals(
            "வந்தியா?",
            ConversationFlow.stripLeadingRecipient("Arun-உக்கு வந்தியா?", "Arun"),
        )
        assertEquals(
            "கிளம்பிட்டியா?",
            ConversationFlow.stripLeadingRecipient("Priya கிட்ட கிளம்பிட்டியா?", "Priya"),
        )
    }
}
