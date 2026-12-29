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
    fun bareCancelIsOnlyCancelWords() {
        assertTrue(ConversationFlow.isBareCancel("cancel"))
        assertTrue(ConversationFlow.isBareCancel("Vendam."))
        assertTrue(ConversationFlow.isBareCancel("வேண்டாம்"))
        // Each of these is a command of its own when nothing is pending.
        assertFalse(ConversationFlow.isBareCancel("paatu niruthu"))
        assertFalse(ConversationFlow.isBareCancel("wifi band"))
        assertFalse(ConversationFlow.isBareCancel("torch aapu"))
        assertFalse(ConversationFlow.isBareCancel("open youtube"))
    }

    @Test
    fun fillsInTheMissingPersonOrTextOverTwoTurns() {
        // Planner asked "who?" and kept the spoken text.
        val noContact = FlowState.DraftingMessage(contact = null, draft = "Veettukku vandhuttana?")
        assertEquals(FlowAction.RunMessage("Vikram", "Veettukku vandhuttana?", "whatsapp"), ConversationFlow.reduce(noContact, "Vikram.", listOf("Vikram")))
        val twoPeople = ConversationFlow.reduce(noContact, "Jaya", listOf("Jaya", "Jaya Akka"))
        assertTrue(twoPeople is FlowAction.Ask)
        assertEquals("Endha contact? (Jaya / Jaya Akka)", (twoPeople as FlowAction.Ask).question)

        // Planner asked "what message?" for Naga: the answer is the message, wrappers removed.
        val noText = FlowState.DraftingMessage(contact = "Naga", draft = null)
        assertEquals(FlowAction.RunMessage("Naga", "Veettukku vandhuttiya", "whatsapp"), ConversationFlow.reduce(noText, "Veettukku vandhuttiya-nu kelu"))
        assertTrue(ConversationFlow.reduce(noText, "Naga-kku message pannu") is FlowAction.Ask)
        assertTrue(ConversationFlow.reduce(noText, "hmm") is FlowAction.Ask)
    }

    @Test
    fun keepsMessageWordsThatOnlyLookLikeCommands() {
        assertEquals("I got your message", ConversationFlow.stripMessageWrappers("I got your message"))
        assertEquals("konjam wait pannu", ConversationFlow.stripMessageWrappers("konjam wait pannu"))
        assertEquals("please send the report", ConversationFlow.stripMessageWrappers("please send the report"))
        assertEquals("naan varen", ConversationFlow.stripMessageWrappers("naan varen nu message pannu"))
        assertEquals("en ponnu", ConversationFlow.stripMessageWrappers("en ponnu"))
    }

    @Test
    fun correctionReplacesTheDraftWithoutTheCorrectionWord() {
        val editing = FlowState.EditingDraft("Jaya", "naan late-aa varen")
        assertEquals(FlowAction.RunMessage("Jaya", "on time-aa varen", "whatsapp"), ConversationFlow.reduce(editing, "illa, on time-aa varen nu anuppu"))
        assertEquals("illa", ConversationFlow.stripLeadingCorrection("illa"))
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
        val answer = ConversationFlow.stripMessageWrappers("Naga-ku Thoongittiya?-nu message anuppu")
        assertEquals("Thoongittiya?", ConversationFlow.stripLeadingRecipient(answer, "Naga"))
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
    fun recognisesTamilScriptEchoDraftAndBareEdit() {
        assertTrue(ConversationFlow.looksLikeCommandEcho("Vikram-க்கு மெசேஜ் பண்ணு", "Vikram-க்கு மெசேஜ் பண்ணு", "Vikram"))
        assertTrue(ConversationFlow.reduce(FlowState.DraftingMessage("Vikram", null), "Vikram-க்கு மெசேஜ் பண்ணு") is FlowAction.Ask)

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

    @Test
    fun cancelWordsWorkInEveryReplyLanguageScript() {
        for (text in listOf("रद्द करो", "मत भेजो", "नहीं", "వద్దు", "ಬೇಡ", "വേണ്ട", "বাতিল করো", "না", "નહીં", "ਰੱਦ ਕਰੋ", "ବାତିଲ କର", "नको")) {
            assertTrue(text, ConversationFlow.isCancelOrStop(text))
            assertTrue(text, ConversationFlow.isBareCancel(text))
        }
        // A command that only contains a cancel word is not a cancel.
        assertFalse(ConversationFlow.isCancelOrStop("wifi बंद करो"))
        assertFalse(ConversationFlow.isCancelOrStop("जया को मत भूलना message भेजो"))
    }

    @Test
    fun detectsFreshCommandsToEscapeDraftingMessage() {
        assertTrue(ConversationFlow.looksLikeFreshCommand("Chrome open பண்ணி, Instagram, WhatsApp, YouTube"))
        assertTrue(ConversationFlow.looksLikeFreshCommand("YouTube music open pannu"))
        assertTrue(ConversationFlow.looksLikeFreshCommand("set timer for 5 minutes"))
        assertFalse(ConversationFlow.looksLikeFreshCommand("naan late-aa varen"))
        assertFalse(ConversationFlow.looksLikeFreshCommand("Vikram"))
        assertFalse(ConversationFlow.looksLikeFreshCommand("hi"))
    }

    @Test
    fun collectsMultipleShoppingItemsUntilDoneThenAsksForApp() {
        val start = FlowState.ShoppingList(items = emptyList(), category = "grocery")
        val a1 = ConversationFlow.advance(start, "10 soaps") as FlowAction.Ask
        assertEquals("Added 10 soaps. Anything else?", a1.question)
        val s1 = a1.nextState as FlowState.ShoppingList
        assertEquals(listOf("10 soaps"), s1.items)
        assertEquals(FlowState.ShoppingList.Stage.COLLECTING, s1.stage)

        val a2 = ConversationFlow.advance(s1, "add milk") as FlowAction.Ask
        assertEquals("Added milk. Anything else?", a2.question)
        val s2 = a2.nextState as FlowState.ShoppingList
        assertEquals(listOf("10 soaps", "milk"), s2.items)

        val a3 = ConversationFlow.advance(s2, "done") as FlowAction.Ask
        assertTrue(a3.question.contains("10 soaps, milk"))
        assertTrue(a3.question.contains("Instamart or Blinkit"))
        val s3 = a3.nextState as FlowState.ShoppingList
        assertEquals(FlowState.ShoppingList.Stage.PICK_APP, s3.stage)

        assertTrue(ConversationFlow.looksLikeShoppingStarter("10 soaps"))
        assertTrue(ConversationFlow.looksLikeShoppingStarter("add 2 milk"))
        assertTrue(ConversationFlow.looksLikeShoppingStarter("order soap and shampoo"))
        assertFalse(ConversationFlow.looksLikeShoppingStarter("call Vikram"))
        assertFalse(ConversationFlow.looksLikeShoppingStarter("message Naga"))
        assertFalse(ConversationFlow.looksLikeShoppingStarter("set alarm for 7 am"))
        assertFalse(ConversationFlow.looksLikeShoppingStarter("navigate to CMBT"))
        assertFalse(ConversationFlow.looksLikeShoppingStarter("how much for soap on Instamart?"))
    }

    @Test
    fun routesInstamartAndBlinkitForGroceryAndSwiggyAndZomatoForFood() {
        val groceryPick = FlowState.ShoppingList(
            items = listOf("10 soaps", "milk"),
            category = "grocery",
            stage = FlowState.ShoppingList.Stage.PICK_APP,
        )
        assertEquals(
            FlowAction.StartShoppingOrder(listOf("10 soaps", "milk"), "in.swiggy.android", "grocery"),
            ConversationFlow.advance(groceryPick, "Instamart"),
        )
        assertEquals(
            FlowAction.StartShoppingOrder(listOf("10 soaps", "milk"), "com.grofers.customerapp", "grocery"),
            ConversationFlow.advance(groceryPick, "Blinkit"),
        )

        val foodPick = FlowState.ShoppingList(
            items = listOf("biryani"),
            category = "food",
            stage = FlowState.ShoppingList.Stage.PICK_APP,
        )
        assertEquals(
            FlowAction.StartShoppingOrder(listOf("biryani"), "in.swiggy.android", "food"),
            ConversationFlow.advance(foodPick, "Swiggy"),
        )
        assertEquals(
            FlowAction.StartShoppingOrder(listOf("biryani"), "com.application.zomato", "food"),
            ConversationFlow.advance(foodPick, "Zomato"),
        )
        assertEquals("com.grofers.customerapp" to "Blinkit", ConversationFlow.fallbackAppFor("in.swiggy.android", "grocery"))
        assertEquals("in.swiggy.android" to "Instamart", ConversationFlow.fallbackAppFor("com.grofers.customerapp", "grocery"))
        assertEquals("com.application.zomato" to "Zomato", ConversationFlow.fallbackAppFor("in.swiggy.android", "food"))
        assertEquals("in.swiggy.android" to "Swiggy", ConversationFlow.fallbackAppFor("com.application.zomato", "food"))
    }

    @Test
    fun offersFallbackAppWithMissingItemsWhenYesOrCancelsOnNo() {
        val fallbackState = FlowState.ShoppingList(
            items = listOf("washing powder"),
            category = "grocery",
            targetApp = "in.swiggy.android",
            stage = FlowState.ShoppingList.Stage.CONFIRM_FALLBACK,
        )
        assertEquals(
            FlowAction.StartShoppingOrder(listOf("washing powder"), "com.grofers.customerapp", "grocery"),
            ConversationFlow.advance(fallbackState, "yes"),
        )
        assertEquals(FlowAction.CancelAndReset, ConversationFlow.advance(fallbackState, "no"))
        assertEquals(FlowAction.CancelAndReset, ConversationFlow.advance(fallbackState, "cancel"))
    }

    @Test
    fun supportsTamilHindiTeluguDonePhrasesInShoppingList() {
        val collecting = FlowState.ShoppingList(items = listOf("milk"), category = "grocery")
        for (phrase in listOf("போதும்", "அவ்வளவுதான்", "முடிஞ்சது", "ஆர்டர்", "बस", "हो गया", "ऑर्डर", "చాలు", "అంతే", "ఆర్డర్")) {
            val action = ConversationFlow.advance(collecting, phrase) as FlowAction.Ask
            assertEquals(phrase, FlowState.ShoppingList.Stage.PICK_APP, (action.nextState as FlowState.ShoppingList).stage)
        }
    }

    @Test
    fun picksPlaceByOrdinalOrNameInEnTaHiTe() {
        val state = FlowState.PickingPlace(
            options = listOf("Indian Oil Petrol Bunk", "HP Petrol Pump", "Shell Station"),
        )
        for (first in listOf("first one", "1", "one", "முதல்", "पहला", "మొదటి")) {
            assertEquals(FlowAction.NavigatePlace("Indian Oil Petrol Bunk"), ConversationFlow.advance(state, first))
        }
        for (second in listOf("second", "2", "two", "ரெண்டாவது", "दूसरा", "రెండో")) {
            assertEquals(FlowAction.NavigatePlace("HP Petrol Pump"), ConversationFlow.advance(state, second))
        }
        for (third in listOf("third", "3", "three", "மூணாவது", "तीसरा", "మూడో")) {
            assertEquals(FlowAction.NavigatePlace("Shell Station"), ConversationFlow.advance(state, third))
        }
        assertEquals(FlowAction.NavigatePlace("Shell Station"), ConversationFlow.advance(state, "Shell"))
        assertEquals(FlowAction.CancelAndReset, ConversationFlow.advance(state, "cancel"))
        assertTrue(ConversationFlow.advance(state, "something unrelated") is FlowAction.Ask)
    }
}
