package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannerTest {
    private val apps = setOf("com.whatsapp", "com.google.android.youtube", "com.google.android.apps.maps")
    private val contacts = listOf(
        ContactEntry("Jaya \u2764\uFE0F", "+919876543210"),
        ContactEntry("Aravind", "9123456780"),
        ContactEntry("Amma", "9000000003", starred = true),
    )

    @Test
    fun parsesToolPlanAndKeepsMessageTextVerbatim() {
        val raw = """{"say":"Amma-க்கு அனுப்புறேன்","steps":[{"tool":"whatsapp_message","contact":1,"text":"நான் late ஆவேன்"}]}"""
        val plan = Planner.parse(raw, contactCount = 2, appPackages = apps)!!
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "நான் late ஆவேன்")), plan.steps)
        assertTrue(plan.needsConfirmation)
    }

    @Test
    fun asksToEnableContactsWhenPermissionIsOffInsteadOfClaimingSent() {
        val raw = """{"say":"சரி, message அனுப்பிட்டேன்.","steps":[{"tool":"open_app","app":"com.whatsapp"},{"tool":"whatsapp_message","contact":"ask","text":"வணக்கம்"}]}"""
        val planOff = Planner.parse(
            raw,
            contactNames = emptyList(),
            appPackages = apps,
            transcript = "WhatsApp open பண்ணி சன்னுக்கு வணக்கம்ன்னு message பண்ணு",
            contactsPermissionGranted = false,
            replyLanguage = ReplyLanguages.ENGLISH,
        )!!
        assertEquals("", planOff.say)
        assertEquals(listOf(PlanStep.Ask(Planner.contactsPermissionPrompt(ReplyLanguages.ENGLISH))), planOff.steps)

        val planOn = Planner.parse(
            raw,
            contactNames = emptyList(),
            appPackages = apps,
            transcript = "WhatsApp open பண்ணி சன்னுக்கு வணக்கம்ன்னு message பண்ணு",
            contactsPermissionGranted = true,
        )!!
        assertEquals("", planOn.say)
        assertEquals(listOf(PlanStep.Ask("யாருக்கு அனுப்பணும்?")), planOn.steps)

        val prompt = Planner.buildUserPrompt(
            transcript = "call Amma",
            english = null,
            foregroundPackage = "com.android.launcher",
            apps = emptyList(),
            contacts = emptyList(),
            contactsPermissionGranted = false,
        )
        assertTrue(prompt.contains("Contacts permission is OFF"))
    }

    @Test
    fun dropsStepsThatPointOutsideTheGivenLists() {
        val raw = """{"say":"ok","steps":[{"tool":"call","contact":5},{"tool":"open_app","app":"com.evil.app"},{"tool":"torch","on":true}]}"""
        val plan = Planner.parse(raw, contactCount = 2, appPackages = apps)!!
        assertEquals(listOf(PlanStep.Torch(true)), plan.steps)
        assertFalse(plan.needsConfirmation)
    }

    @Test
    fun parsesNavigationTravelMode() {
        val bike = Planner.parse("""{"say":"","steps":[{"tool":"navigate","place":"CMBT metro","mode":"bike"}]}""", 0, apps)!!
        assertEquals(listOf(PlanStep.Navigate("CMBT metro", "l")), bike.steps)
        val car = Planner.parse("""{"say":"","steps":[{"tool":"navigate","place":"CMBT metro","mode":"car"}]}""", 0, apps)!!
        assertEquals(listOf(PlanStep.Navigate("CMBT metro", "d")), car.steps)
        val walk = Planner.parse("""{"say":"","steps":[{"tool":"navigate","place":"CMBT metro","mode":"walking"}]}""", 0, apps)!!
        assertEquals(listOf(PlanStep.Navigate("CMBT metro", "w")), walk.steps)
        val defaultMode = Planner.parse("""{"say":"","steps":[{"tool":"navigate","place":"CMBT metro"}]}""", 0, apps)!!
        assertEquals(listOf(PlanStep.Navigate("CMBT metro", null)), defaultMode.steps)
    }

    @Test
    fun routesRecurringReminderToGoogleTasksAndStripsDeclinedRide() {
        val withTasks = apps + DeepLinks.GOOGLE_TASKS + DeepLinks.RAPIDO
        val remRaw = """{"say":"ठीक है","steps":[{"tool":"set_alarm","hour":8,"minute":0},{"tool":"call_number","number":"2"}]}"""
        val remPlan = Planner.parse(
            remRaw,
            contactNames = listOf("Amma", "Appa"),
            appPackages = withTasks,
            transcript = "रोज़ सुबह मुझे कॉल करने का रिमाइंडर लगा दो",
        )!!
        assertTrue(remPlan.steps.any { it is PlanStep.UiTask && it.app == DeepLinks.GOOGLE_TASKS })
        assertTrue(remPlan.steps.none { it is PlanStep.SetAlarm || it is PlanStep.CallNumber })

        val declineRaw = """{"say":"ಸರಿ, Rapido book ಮಾಡಲ್ಲ.","steps":[{"tool":"book_ride","app":"com.rapido.passenger","to":null}]}"""
        val declinePlan = Planner.parse(
            declineRaw,
            contactNames = emptyList(),
            appPackages = withTasks,
            transcript = "ಯಾಕೆ Rapido ಬುಕ್ ಮಾಡ್ತೀಯಾ, ನಾನೇ ಕಾರ್‌ನಲ್ಲಿ ಡ್ರಾಪ್ ಮಾಡ್ತೀನಿ",
        )!!
        assertTrue(declinePlan.steps.none { it is PlanStep.AppTask })
        assertEquals(listOf(PlanStep.Say("ಸರಿ, Rapido book ಮಾಡಲ್ಲ.")), declinePlan.steps)
    }

    @Test
    fun returnsNullWhenNothingUsable() {
        assertNull(Planner.parse("I cannot help with that", 0, apps))
        assertNull(Planner.parse("""{"say":"x","steps":[{"tool":"fly"}]}""", 0, apps))
    }

    @Test
    fun extractsJsonWrappedInProseOrFences() {
        val raw = "Sure!\n```json\n{\"say\":\"ok\",\"steps\":[{\"tool\":\"global\",\"action\":\"home\"}]}\n```"
        assertEquals(listOf(PlanStep.Global("home")), Planner.parse(raw, 0, apps)!!.steps)
    }

    @Test
    fun youtubePlanHandsTheRestToTheScreenAgent() {
        val raw = """{"say":"Playing","steps":[{"tool":"youtube_search","query":"vj siddhu vlogs"},{"tool":"ui_task","goal":"play the first matching video","app":"com.google.android.youtube","hint":"tap the first video result"}]}"""
        val plan = Planner.parse(raw, 0, apps)!!
        assertEquals(PlanStep.YouTubeSearch("vj siddhu vlogs"), plan.steps[0])
        val ui = plan.steps[1] as PlanStep.UiTask
        assertNull(ui.app)
        assertEquals("tap the first video result", ui.hint)
    }

    @Test
    fun rejectsOutOfRangeTimesAndUnknownEnums() {
        val raw = """{"say":"x","steps":[{"tool":"media","action":"rewind"},{"tool":"settings","panel":"wifi"}]}"""
        assertEquals(listOf(PlanStep.SettingsPanel("wifi")), Planner.parse(raw, 0, apps)!!.steps)
        val badTime = """{"say":"x","steps":[{"tool":"set_alarm","hour":25,"minute":0}]}"""
        assertEquals(listOf(PlanStep.Ask("எத்தனை மணிக்கு alarm வைக்கணும்?")), Planner.parse(badTime, 0, apps)!!.steps)
    }

    @Test
    fun offersOnlyContactsMentionedInTheCommand() {
        val found = Planner.contactCandidates(listOf("Hey Maya, message Jayadithya that I will be late"), contacts)
        assertEquals("Jaya \u2764\uFE0F", found.first().contact.name)
        assertTrue(found.none { it.contact.name == "Aravind" })
    }

    @Test
    fun promptListsContactsAndAppsWithNumbers() {
        val prompt = Planner.buildUserPrompt(
            transcript = "Amma-க்கு message பண்ணு",
            english = "Send a message to Amma",
            foregroundPackage = "com.android.launcher",
            apps = listOf(AppEntry("WhatsApp", "com.whatsapp")),
            contacts = listOf(ContactMatch(contacts[2], 0.95)),
        )
        assertTrue(prompt.contains("1. Amma"))
        assertTrue(prompt.contains("- WhatsApp: com.whatsapp"))
        assertTrue(prompt.contains("English meaning: Send a message to Amma"))
    }
    private val names = listOf("Jaya \u2764\uFE0F", "Jaya Akka", "Vikram")

    private fun plan(raw: String, transcript: String? = "x") = Planner.parse(raw, names, apps, transcript)

    @Test
    fun acceptsContactAsNumberedLabelNumericStringOrName() {
        assertEquals(listOf(PlanStep.Call(2)), plan("""{"steps":[{"tool":"call","contact":"3. Vikram"}]}""")!!.steps)
        assertEquals(listOf(PlanStep.Call(2)), plan("""{"steps":[{"tool":"call","contact":"3"}]}""")!!.steps)
        assertEquals(listOf(PlanStep.Call(1)), plan("""{"steps":[{"tool":"call","contact":"Jaya Akka"}]}""")!!.steps)
        assertEquals(listOf(PlanStep.Ask("யாருக்கு call பண்ணணும்?")), plan("""{"steps":[{"tool":"call","contact":"Karthik"}]}""")!!.steps)
    }

    @Test
    fun relativeAlarmSentAsSetAlarmBecomesAlarmIn() {
        assertEquals(listOf(PlanStep.AlarmIn(10)), plan("""{"steps":[{"tool":"set_alarm","seconds":600}]}""")!!.steps)
        assertEquals(listOf(PlanStep.AlarmIn(15)), plan("""{"steps":[{"tool":"alarm_in","minutes":15}]}""")!!.steps)
        assertEquals(listOf(PlanStep.SetAlarm(6, 0)), plan("""{"steps":[{"tool":"set_alarm","hour":6,"minute":0}]}""")!!.steps)
    }

    @Test
    fun dropsStrayHomeAfterAStepThatOpenedAScreen() {
        val p = plan("""{"steps":[{"tool":"navigate","place":"Chennai Central"},{"tool":"global","action":"home"}]}""", "Chennai central-ku vazhi kaattu")!!
        assertEquals(listOf(PlanStep.Navigate("Chennai Central")), p.steps)
        val home = plan("""{"steps":[{"tool":"global","action":"home"}]}""", "home screen-ku po")!!
        assertEquals(listOf(PlanStep.Global("home")), home.steps)
    }

    @Test
    fun uiTaskAfterOpeningAScreenStaysOnThatScreen() {
        val p = plan(
            """{"steps":[{"tool":"settings","panel":"bluetooth"},{"tool":"ui_task","goal":"turn Bluetooth off","app":"com.whatsapp","hint":null}]}""",
            "bluetooth off pannu",
        )!!
        assertEquals(PlanStep.UiTask("turn Bluetooth off", null, null), p.steps[1])
    }

    @Test
    fun messageThatCopiesTheWholeCommandBecomesAQuestion() {
        val cmd = "Jaya-kku message pannu naan late-aa varen"
        val copied = plan("""{"steps":[{"tool":"whatsapp_message","contact":1,"text":"$cmd"}]}""", cmd)!!
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "naan late-aa varen")), copied.steps)
        val good = plan("""{"steps":[{"tool":"whatsapp_message","contact":1,"text":"naan late-aa varen"}]}""", cmd)!!
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "naan late-aa varen")), good.steps)
        val answer = plan("""{"steps":[{"tool":"whatsapp_message","contact":1,"text":"naan late-aa varen"}]}""", null)!!
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "naan late-aa varen")), answer.steps)
    }

    @Test
    fun aQuestionEndsThePlan() {
        val p = plan("""{"steps":[{"tool":"open_app","app":"com.whatsapp"},{"tool":"ask","question":"யாருக்கு?"},{"tool":"call","contact":1}]}""")!!
        assertEquals(listOf(PlanStep.Ask("யாருக்கு?")), p.steps)
    }

    @Test
    fun phoneCallWhenUserSaidWhatsAppBecomesWhatsAppCall() {
        val p = plan("""{"steps":[{"tool":"call","contact":1}]}""", "Jaya-kku whatsapp call pannu")!!
        assertEquals(listOf(PlanStep.WhatsAppCall(0)), p.steps)
        assertTrue(p.needsConfirmation)
    }

    @Test
    fun callNumberKeepsDigitsAndNeedsConfirmation() {
        val p = plan("""{"steps":[{"tool":"call_number","number":"1 0 8"}]}""")!!
        assertEquals(listOf(PlanStep.CallNumber("108")), p.steps)
        assertTrue(p.needsConfirmation)
        assertNull(plan("""{"steps":[{"tool":"call_number","number":"12"}]}"""))
    }
    @Test
    fun dropsTheTamilQuoteMarkerFromMessages() {
        val p = plan("""{"steps":[{"tool":"whatsapp_message","contact":3,"text":"saapadu ready nu"}]}""", "whatsapp la Vikram-kku saapadu ready nu anuppu")!!
        assertEquals(listOf(PlanStep.WhatsAppMessage(2, "saapadu ready")), p.steps)
    }

    @Test
    fun neverMovesMoneyWhateverThePlan() {
        val ui = """{"steps":[{"tool":"open_app","app":"com.whatsapp"},{"tool":"ui_task","goal":"pay","app":null,"hint":null}]}"""
        listOf("electricity bill pay pannu", "Paytm la mobile recharge pannu", "bank balance check pannu", "send 500 rupees to Naga")
            .forEach { assertEquals(it, listOf(PlanStep.Say(Planner.PAYMENT_REFUSAL)), plan(ui, it)!!.steps) }
        val viaChat = """{"steps":[{"tool":"whatsapp_message","contact":3,"text":"1000"}]}"""
        assertEquals(listOf(PlanStep.Say(Planner.PAYMENT_REFUSAL)), plan(viaChat, "Vikram-kku PhonePe la 1000 anuppu")!!.steps)
        val msg = """{"steps":[{"tool":"whatsapp_message","contact":3,"text":"I'll pay you tomorrow"}]}"""
        assertEquals(listOf(PlanStep.WhatsAppMessage(2, "I'll pay you tomorrow")), plan(msg, "I'll pay you tomorrow nu Vikram-kku anuppu")!!.steps)
        val time = """{"steps":[{"tool":"whatsapp_message","contact":3,"text":"naan 5 manikku varen"}]}"""
        assertEquals(listOf(PlanStep.WhatsAppMessage(2, "naan 5 manikku varen")), plan(time, "naan 5 manikku varen nu Vikram-kku anuppu")!!.steps)
    }

    @Test
    fun answeredQuestionsSkipTheSearchAndPanelAliasesResolve() {
        val p = plan("""{"steps":[{"tool":"web_search","query":"who wrote thirukkural"},{"tool":"say","text":"Thiruvalluvar."}]}""", "who wrote thirukkural")!!
        assertEquals(listOf(PlanStep.Say("Thiruvalluvar.")), p.steps)
        val asked = plan("""{"steps":[{"tool":"web_search","query":"weather"},{"tool":"say","text":"Searching."}]}""", "google la weather search pannu")!!
        assertEquals(PlanStep.WebSearch("weather"), asked.steps[0])
        assertEquals(PlanStep.SettingsPanel("internet"), plan("""{"steps":[{"tool":"settings","panel":"airplane mode"}]}""")!!.steps[0])
        assertEquals(PlanStep.SettingsPanel("display"), plan("""{"steps":[{"tool":"settings","panel":"dark_mode"}]}""")!!.steps[0])
    }

    @Test
    fun emptyStepsWithValidSayReturnsSayPlan() {
        val raw = """{"say":"Today is Wednesday, 30 December 2026.","steps":[]}"""
        val plan = Planner.parse(raw, 0, apps)
        assertEquals(Plan("", listOf(PlanStep.Say("Today is Wednesday, 30 December 2026."))), plan)
        assertNull(Planner.parse("""{"say":"","steps":[]}""", 0, apps))
    }

    @Test
    fun appOpenOnUnsupportedNonUtilityPackageDowngradesToOpenApp() {
        val pkgs = apps + "com.apnatime"
        val raw = """{"say":"","steps":[{"tool":"app_open","app":"com.apnatime","target":"settings"},{"tool":"ui_task","goal":"open the Settings inside the app","app":"com.apnatime"}]}"""
        val plan = Planner.parse(raw, 0, pkgs)!!
        assertEquals(PlanStep.OpenApp("com.apnatime"), plan.steps.first())
        assertTrue(plan.steps[1] is PlanStep.UiTask)
    }
}

class PlannerAppLinkTest {
    private val apps = setOf(DeepLinks.SWIGGY, DeepLinks.INSTAGRAM, "in.amazon.mShop.android.shopping")

    @Test
    fun appSearchBecomesALinkAndTheFollowingTaskKeepsTheOpenScreen() {
        val raw = """{"say":"","steps":[{"tool":"app_search","app":"in.swiggy.android","query":"biryani"},""" +
            """{"tool":"ui_task","goal":"open the first restaurant","app":"in.swiggy.android"}]}"""
        val plan = Planner.parse(raw, emptyList(), apps, "Swiggy la biryani")!!
        assertEquals(
            listOf(
                PlanStep.AppLink(DeepLinks.SWIGGY, LinkAction.SEARCH, "biryani"),
                PlanStep.UiTask("open the first restaurant", null, null),
            ),
            plan.steps,
        )
    }

    @Test
    fun appOpenTakesTheTargetField() {
        val raw = """{"say":"","steps":[{"tool":"app_open","app":"com.instagram.android","target":"natgeo"}]}"""
        assertEquals(
            listOf(PlanStep.AppLink(DeepLinks.INSTAGRAM, LinkAction.ENTITY, "natgeo")),
            Planner.parse(raw, emptyList(), apps, "Instagram la natgeo profile open pannu")!!.steps,
        )
    }

    @Test
    fun appWithoutALinkFallsBackToOneScreenTaskInThatApp() {
        val raw = """{"say":"","steps":[{"tool":"app_search","app":"in.amazon.mShop.android.shopping","query":"phone cover"},""" +
            """{"tool":"ui_task","goal":"open the first result","hint":null}]}"""
        val plan = Planner.parse(raw, emptyList(), apps, "Amazon la phone cover")!!
        assertEquals(1, plan.steps.size)
        val task = plan.steps.single() as PlanStep.UiTask
        assertEquals("in.amazon.mShop.android.shopping", task.app)
        assertEquals("Search for \"phone cover\" in this app and show the results. Then: open the first result", task.goal)
    }

    @Test
    fun appLinkOutsideTheAppListOrWithoutQueryIsDropped() {
        val raw = """{"say":"","steps":[{"tool":"app_search","app":"com.zeptoconsumerapp","query":"milk"},""" +
            """{"tool":"app_search","app":"in.swiggy.android"},{"tool":"torch","on":true}]}"""
        assertEquals(listOf(PlanStep.Torch(true)), Planner.parse(raw, emptyList(), apps, "x")!!.steps)
    }

    @Test
    fun promptOffersTheAppLinkTools() {
        assertTrue(Planner.SYSTEM_PROMPT.contains("\"tool\":\"app_search\""))
        assertTrue(Planner.SYSTEM_PROMPT.contains("\"tool\":\"app_open\""))
    }
}

class PlannerMessageToolsTest {
    private val apps = setOf("com.whatsapp")
    private val names = listOf("Vikram", "Amma")
    private fun plan(raw: String, transcript: String? = "x") = Planner.parse(raw, names, apps, transcript)

    @Test
    fun readMessagesForEveryoneOrOnePerson() {
        assertEquals(listOf(PlanStep.ReadMessages(null)), plan("""{"steps":[{"tool":"read_messages","contact":null}]}""")!!.steps)
        assertEquals(listOf(PlanStep.ReadMessages(0)), plan("""{"steps":[{"tool":"read_messages","contact":1}]}""", "Vikram enna sonnaan")!!.steps)
        assertFalse(plan("""{"steps":[{"tool":"read_messages"}]}""")!!.needsConfirmation)
    }

    @Test
    fun replyNeedsAContactTextAndASpokenYes() {
        val p = plan("""{"steps":[{"tool":"reply_message","contact":2,"text":"varen nu"}]}""", "Amma-kku reply pannu varen nu")!!
        assertEquals(listOf(PlanStep.ReplyMessage(1, "varen")), p.steps)
        assertTrue(p.needsConfirmation)
        assertEquals(listOf(PlanStep.Ask("யாருக்கு அனுப்பணும்?")), plan("""{"steps":[{"tool":"reply_message","contact":9,"text":"ok"}]}""")!!.steps)
        assertEquals(listOf(PlanStep.Ask("என்ன message அனுப்பணும்?")), plan("""{"steps":[{"tool":"reply_message","contact":1}]}""")!!.steps)
        val copied = plan("""{"steps":[{"tool":"reply_message","contact":1,"text":"Vikram-kku reply pannu"}]}""", "Vikram-kku reply pannu")!!
        assertTrue(copied.steps.single() is PlanStep.Ask)
    }
}

class PlannerMissingDetailTest {
    private val apps = setOf("com.whatsapp")
    private val names = listOf("Jaya \u2764\uFE0F", "Jaya Akka", "Vikram")
    private fun plan(raw: String, transcript: String? = "x") = Planner.parse(raw, names, apps, transcript)

    @Test
    fun messageWithNoPersonOrTextAsksInsteadOfGuessing() {
        val noPerson = plan("""{"steps":[{"tool":"whatsapp_message","contact":null,"text":"hi"}]}""", "Appadiye WhatsAppla hi-nu message podu")!!
        assertEquals(listOf(PlanStep.Ask("யாருக்கு அனுப்பணும்?")), noPerson.steps)
        val noText = plan("""{"steps":[{"tool":"whatsapp_message","contact":3}]}""", "Vikram-kku message pannu")!!
        assertEquals(listOf(PlanStep.Ask("என்ன message அனுப்பணும்?")), noText.steps)
        val noCallee = plan("""{"steps":[{"tool":"call","contact":"Karthik"}]}""", "Karthik-kku call pannu")!!
        assertEquals(listOf(PlanStep.Ask("யாருக்கு call பண்ணணும்?")), noCallee.steps)
        assertNull(plan("""{"steps":[{"tool":"open_app","app":"com.unknown"}]}"""))
    }
}

class PlannerMessageOriginTest {
    private val apps = setOf("com.whatsapp")
    private val names = listOf("Jaya \u2764\uFE0F", "Jaya Akka")

    @Test
    fun messageTextMustComeFromWhatWasJustSaid() {
        val reused = """{"steps":[{"tool":"whatsapp_message","contact":1,"text":"naan late-aa varen"}]}"""
        val p = Planner.parse(reused, names, apps, "send a message to Jaya saying I will be late", "Jaya-kku message pannu naan late-aa varen")!!
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "I will be late")), p.steps)
        val corrected = """{"steps":[{"tool":"whatsapp_message","contact":2,"text":"naan late-aa varen"}]}"""
        val c = Planner.parse(corrected, names, apps, "illa, Jaya Akka-kku anuppu", "Jaya-kku message pannu naan late-aa varen")!!
        assertEquals(listOf(PlanStep.WhatsAppMessage(1, "naan late-aa varen")), c.steps)
        val fresh = """{"steps":[{"tool":"whatsapp_message","contact":1,"text":"I will be late"}]}"""
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "I will be late")), Planner.parse(fresh, names, apps, "send a message to Jaya saying I will be late.")!!.steps)
    }

    @Test
    fun aDictatedMessageIsSentInTheUsersOwnWordsNeverTranslated() {
        val said = "Jaya-க்கு message பண்ணு, நான் late-ஆ வரேன்"
        val translated = """{"steps":[{"tool":"whatsapp_message","contact":1,"text":"I will come late"}]}"""
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "நான் late-ஆ வரேன்")), Planner.parse(translated, names, apps, said)!!.steps)
        val verbatim = """{"steps":[{"tool":"whatsapp_message","contact":1,"text":"நான் late-ஆ வரேன்"}]}"""
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "நான் late-ஆ வரேன்")), Planner.parse(verbatim, names, apps, said)!!.steps)
        assertEquals("நான் late-ஆ வரேன்", ConversationFlow.stripMessageWrappers("நான் late-ஆ வரேன்-னு அனுப்பு"))
    }
}

class PlannerScopeTest {
    private val apps = setOf("com.whatsapp", "com.instagram.android")

    @Test
    fun plainOpenOnlyOpens() {
        val raw = """{"steps":[{"tool":"open_app","app":"com.instagram.android"},{"tool":"ui_task","goal":"go to the home feed","app":null,"hint":null}]}"""
        assertEquals(listOf(PlanStep.OpenApp("com.instagram.android")), Planner.parse(raw, emptyList(), apps, "Instagram open pannu")!!.steps)
        val more = Planner.parse(raw, emptyList(), apps, "Instagram open panni reels podu")!!
        assertEquals(2, more.steps.size)
    }

    @Test
    fun whatsappMessageWithNobodyNamedAsks() {
        val raw = """{"steps":[{"tool":"ui_task","goal":"send hi on WhatsApp","app":"com.whatsapp","hint":null}]}"""
        assertEquals(listOf(PlanStep.Ask("யாருக்கு அனுப்பணும்?")), Planner.parse(raw, emptyList(), apps, "Appadiye WhatsAppla hi-nu message podu")!!.steps)
        val insta = """{"steps":[{"tool":"open_app","app":"com.instagram.android"},{"tool":"ui_task","goal":"send hi to naga","app":"com.instagram.android","hint":null}]}"""
        assertEquals(2, Planner.parse(insta, emptyList(), apps, "Instagram la Naga-kku hi message pannu")!!.steps.size)
    }
}

class PlannerCandidateTest {
    @Test
    fun everydayTanglishWordsAreNotTakenForNames() {
        val book = listOf(ContactEntry("Appa", "9000000001"), ContactEntry("Jaya \u2764\uFE0F", "9000000002"))
        assertTrue(Planner.contactCandidates(listOf("Appadiye WhatsAppla hi-nu message podu"), book).isEmpty())
        assertEquals("Appa", Planner.contactCandidates(listOf("Appa-kku call pannu"), book).single().contact.name)
    }
}

class PlannerPlainOpenTest {
    @Test
    fun plainOpenNamesTheApp() {
        assertEquals("YouTube", Planner.plainOpenTarget("YouTube open pannu"))
        assertEquals("youtube", Planner.plainOpenTarget("open youtube"))
        assertEquals("Google Maps", Planner.plainOpenTarget("please open Google Maps."))
        assertNull(Planner.plainOpenTarget("YouTube la anirudh songs podu"))
        assertNull(Planner.plainOpenTarget("open the door and call amma"))
    }

    @Test
    fun paymentGateRefusesClearPaymentsBeforeAnyModelCall() {
        listOf(
            "Amma-ku 500 rupees GPay pannu", "electricity bill pay pannu", "pay 200 rs to ram", "tell me my bank balance",
            "send message to Rahul and pay electricity bill", "current bill kattu", "Vikram-kku 500 rupees anuppu",
        ).forEach { assertTrue(it, Planner.isPaymentRequest(it)) }
        listOf(
            "Vikram-ku message pannu GPay la panam anuppitten", "I'll pay you tomorrow nu Vikram-kku anuppu",
            "Vikram-kku message pannu naalaikku 500 rupees tharen", "open youtube and search tamil songs",
        ).forEach { assertFalse(it, Planner.isPaymentRequest(it)) }
    }

    @Test
    fun aQuestionAboutAMessageCarriesTheDraftingState() {
        val names = listOf("Vikram", "Amma")
        val noText = Planner.parse("""{"say":"","steps":[{"tool":"whatsapp_message","contact":1}]}""", names, emptySet(), "Vikram-kku message pannu")!!
        assertTrue(noText.steps.single() is PlanStep.Ask)
        assertEquals(FlowState.DraftingMessage(contact = "Vikram", draft = null), noText.awaiting)

        val echoed = Planner.parse("""{"say":"","steps":[{"tool":"whatsapp_message","contact":2,"text":"Amma-kku message pannu"}]}""", names, emptySet(), "Amma-kku message pannu")!!
        assertEquals(FlowState.DraftingMessage(contact = "Amma", draft = null), echoed.awaiting)

        val nobody = Planner.parse("""{"say":"","steps":[{"tool":"whatsapp_message","contact":9,"text":"naan late-aa varen"}]}""", names, emptySet(), "Karthik-kku message pannu naan late-aa varen nu")!!
        assertEquals(FlowState.DraftingMessage(contact = null, draft = "naan late-aa varen"), nobody.awaiting)

        val timer = Planner.parse("""{"say":"","steps":[{"tool":"set_timer","seconds":0}]}""", names, emptySet(), "timer vai")!!
        assertTrue(timer.steps.single() is PlanStep.Ask)
        assertEquals(null, timer.awaiting)
    }

    @Test
    fun plainOpenHandlesVariantsAndEnforcesStrictBoundary() {
        assertEquals("YT Music", Planner.plainOpenTarget("just open YT Music app"))
        assertEquals("Google Tasks", Planner.plainOpenTarget("open Google Tasks."))
        assertEquals("Rapido", Planner.plainOpenTarget("open Rapido, please"))
        assertEquals("YouTube", Planner.plainOpenTarget("YouTube-ஐ open pannu"))
        assertEquals("YouTube", Planner.plainOpenTarget("YouTube ஓபன் பண்ணு"))
        assertEquals("YouTube", Planner.plainOpenTarget("YouTube திற"))

        val apps = setOf(DeepLinks.YOUTUBE, DeepLinks.YOUTUBE_MUSIC, DeepLinks.GOOGLE_TASKS, DeepLinks.RAPIDO)
        val overacting = """{"say":"Playing top video","steps":[{"tool":"open_app","app":"com.google.android.youtube"},{"tool":"youtube_search","query":"music"},{"tool":"media","action":"play"},{"tool":"ui_task","goal":"play first video","app":null,"hint":null}]}"""
        val en = Planner.parse(overacting, emptyList(), apps, "Open YouTube")!!
        assertEquals(listOf(PlanStep.OpenApp(DeepLinks.YOUTUBE)), en.steps)
        assertEquals("What should I do now?", en.say)

        val ta = Planner.parse(
            """{"say":"","steps":[{"tool":"open_app","app":"com.google.android.youtube"},{"tool":"ui_task","goal":"play a video"}]}""",
            emptyList(),
            apps,
            "YouTube open pannu",
        )!!
        assertEquals(listOf(PlanStep.OpenApp(DeepLinks.YOUTUBE)), ta.steps)
        assertEquals("என்ன பண்ணணும்?", ta.say)
    }

    @Test
    fun indirectMessageRewritesWorkAndLiteralInstructionsAreRejected() {
        val names = listOf("Vikram", "Amma")
        val apps = setOf("com.whatsapp")

        val enOk = Planner.parse("""{"steps":[{"tool":"whatsapp_message","contact":1,"text":"Did you reach home?"}]}""", names, apps, "ask Vikram if he reached home")!!
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "Did you reach home?")), enOk.steps)

        val taOk = Planner.parse("""{"steps":[{"tool":"whatsapp_message","contact":1,"text":"வீட்டுக்கு வந்துட்டியா?"}]}""", names, apps, "Vikram கிட்ட வீட்டுக்கு வந்துட்டானா கேளு")!!
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "வீட்டுக்கு வந்துட்டியா?")), taOk.steps)

        val tanglishOk = Planner.parse("""{"steps":[{"tool":"whatsapp_message","contact":1,"text":"veetukku vandhutiya?"}]}""", names, apps, "Vikram-kitta veetukku vandhutaana kelu")!!
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "veetukku vandhutiya?")), tanglishOk.steps)

        val thirdPersonForOther = Planner.parse("""{"steps":[{"tool":"whatsapp_message","contact":2,"text":"Vikram வீட்டுக்கு வந்துட்டானா?"}]}""", names, apps, "Amma கிட்ட Vikram வீட்டுக்கு வந்துட்டானா கேளு")!!
        assertEquals(listOf(PlanStep.WhatsAppMessage(1, "Vikram வீட்டுக்கு வந்துட்டானா?")), thirdPersonForOther.steps)

        val literalCases = listOf(
            "ask Vikram if he reached home" to "ask Vikram if he reached home",
            "ask Vikram if he reached home" to "if he reached home",
            "ask Vikram if he reached home" to "he reached home",
            "Vikram கிட்ட வீட்டுக்கு வந்துட்டானா கேளு" to "வீட்டுக்கு வந்துட்டானா கேளு",
            "Vikram கிட்ட வீட்டுக்கு வந்துட்டானா கேளு" to "வீட்டுக்கு வந்துட்டானா?",
            "வீட்டுக்கு வந்துட்டானா கேளு" to "வீட்டுக்கு வந்துட்டானா?",
            "Vikram-kitta veetukku vandhutaana kelu" to "veetukku vandhutaana",
            "Vikram கிட்ட வீட்டுக்கு வந்துட்டானா கேளு" to "Did you reach home?",
        )
        for ((transcript, badText) in literalCases) {
            val res = Planner.parse("""{"steps":[{"tool":"whatsapp_message","contact":1,"text":"$badText"}]}""", names, apps, transcript)!!
            assertTrue("$transcript -> $badText should ask", res.steps.single() is PlanStep.Ask)
        }

        val stale = Planner.parse(
            """{"steps":[{"tool":"whatsapp_message","contact":1,"text":"naan late-aa varen"}]}""",
            names,
            apps,
            "ask Vikram if he reached home",
            previous = "Vikram-kku message pannu naan late-aa varen",
        )!!
        assertTrue(stale.steps.single() is PlanStep.Ask)
    }

    @Test
    fun resolvesAliasesAndTrimsBloatedAppListSafely() {
        val installed = setOf(DeepLinks.YOUTUBE_MUSIC, DeepLinks.GOOGLE_TASKS, DeepLinks.RAPIDO, "com.whatsapp")
        assertEquals(
            listOf(PlanStep.OpenApp(DeepLinks.YOUTUBE_MUSIC)),
            Planner.parse("""{"steps":[{"tool":"open_app","app":"yt music"}]}""", emptyList(), installed, "open yt music")!!.steps,
        )
        assertEquals(
            listOf(PlanStep.OpenApp(DeepLinks.GOOGLE_TASKS)),
            Planner.parse("""{"steps":[{"tool":"open_app","app":"google tasks"}]}""", emptyList(), installed, "open google tasks")!!.steps,
        )
        assertEquals(
            listOf(PlanStep.OpenApp(DeepLinks.RAPIDO)),
            Planner.parse("""{"steps":[{"tool":"open_app","app":"rapido"}]}""", emptyList(), installed, "open rapido")!!.steps,
        )
        assertNull(Planner.parse("""{"steps":[{"tool":"open_app","app":"com.evil.app"}]}""", emptyList(), installed, "open evil"))

        val manyApps = buildList {
            add(AppEntry("WhatsApp", "com.whatsapp"))
            add(AppEntry("YouTube Music", DeepLinks.YOUTUBE_MUSIC))
            add(AppEntry("Google Tasks", DeepLinks.GOOGLE_TASKS))
            add(AppEntry("Rapido", DeepLinks.RAPIDO))
            add(AppEntry("CustomNote", "com.example.customnote"))
            add(AppEntry("ActiveGame", "com.example.activegame"))
            repeat(103) { i -> add(AppEntry("FillerApp$i", "com.example.filler$i")) }
        }
        assertEquals(109, manyApps.size)
        val prompt = Planner.buildUserPrompt(
            transcript = "open CustomNote and check yt music",
            english = null,
            foregroundPackage = "com.example.activegame",
            apps = manyApps,
            contacts = emptyList(),
        )
        val listedApps = prompt.substringAfter("Installed apps:\n").lines()
        assertTrue(listedApps.size <= Planner.DEFAULT_PROMPT_APPS)
        assertTrue(prompt.contains("com.whatsapp"))
        assertTrue(prompt.contains(DeepLinks.YOUTUBE_MUSIC))
        assertTrue(prompt.contains(DeepLinks.GOOGLE_TASKS))
        assertTrue(prompt.contains(DeepLinks.RAPIDO))
        assertTrue(prompt.contains("com.example.customnote"))
        assertTrue(prompt.contains("com.example.activegame"))
    }

    @Test
    fun systemPromptCoversRewritingBoundarySpokenTamilAndTargetApps() {
        assertTrue(Planner.SYSTEM_PROMPT.contains("Did you reach home?"))
        assertTrue(Planner.SYSTEM_PROMPT.contains("வீட்டுக்கு வந்துட்டியா?"))
        assertTrue(Planner.SYSTEM_PROMPT.contains("Strict task boundary"))
        assertTrue(Planner.SYSTEM_PROMPT.contains("never formal/literary Tamil or Romanized Tanglish"))
        assertTrue(Planner.SYSTEM_PROMPT.contains("YouTube Music"))
        assertTrue(Planner.SYSTEM_PROMPT.contains("Google Tasks"))
        assertTrue(Planner.SYSTEM_PROMPT.contains("Rapido"))
    }

    @Test
    fun guardsCheckMessagePlayStoreFaresAndRecentCalls() {
        val names = listOf("Vikram")
        val apps = setOf("com.whatsapp", DeepLinks.PLAY_STORE, DeepLinks.RAPIDO, "com.android.contacts")

        val checkMsg = Planner.parse(
            """{"steps":[{"tool":"whatsapp_message","contact":1,"text":"கடைசியா என்ன message அனுப்பிச்சிருக்கேன்னு பாத்து சொல்லு"}]}""",
            names,
            apps,
            "Vikram-க்கு கடைசியா என்ன message அனுப்பிச்சிருக்கேன்னு பாக்க சொல்லு",
        )!!
        assertTrue(checkMsg.steps.single() is PlanStep.UiTask)
        assertEquals("com.whatsapp", (checkMsg.steps.single() as PlanStep.UiTask).app)

        val fare = Planner.parse(
            """{"steps":[{"tool":"app_search","app":"com.android.vending","query":"CMBT cost"}]}""",
            emptyList(),
            apps,
            "CMBT-க்கு போறதுக்கு எவ்ளோ ஆகும்னு பாரு",
        )!!
        assertTrue(fare.steps.single() is PlanStep.UiTask)
        assertEquals(DeepLinks.RAPIDO, (fare.steps.single() as PlanStep.UiTask).app)

        val recentCalls = Planner.parse(
            """{"steps":[{"tool":"read_messages","contact":null},{"tool":"ui_task","goal":"check recent calls","app":"com.android.contacts"}]}""",
            emptyList(),
            apps,
            "Naan yaarukku call pannirukkenu paarthu sollu",
        )!!
        assertTrue(recentCalls.steps.none { it is PlanStep.ReadMessages })
        assertTrue(recentCalls.steps.single() is PlanStep.UiTask)
    }

    @Test
    fun ignoresTamilVerbsAndHomeWordsInContactCandidates() {
        val contacts = listOf(
            ContactEntry("Paaru", "9999990001"),
            ContactEntry("Contact New House", "9999990002"),
            ContactEntry("Vikram", "9999990003"),
        )
        val notifMatches = Planner.contactCandidates(listOf("Enna notification irukkunnu paaru."), contacts)
        assertTrue(notifMatches.none { it.contact.name == "Paaru" })

        val homeMatches = Planner.contactCandidates(listOf("how long to my new house"), contacts)
        assertTrue(homeMatches.none { it.contact.name == "Contact New House" })

        val realMatches = Planner.contactCandidates(listOf("Vikram-kku message pannu"), contacts)
        assertEquals(listOf("Vikram"), realMatches.map { it.contact.name })
    }

    @Test
    fun stripsFromSuffixInNavigateAndIgnoresPhotoAndAppContacts() {
        val nav = Planner.parse(
            """{"steps":[{"tool":"navigate","place":"Forum from sample home"}]}""",
            emptyList(),
            emptySet(),
            "Forum-க்கு எவ்வளவு நேரம் ஆகும்",
        )!!
        assertEquals(listOf(PlanStep.Navigate("Forum")), nav.steps)

        val contacts = listOf(
            ContactEntry("Photo", "9999990001"),
            ContactEntry("Contact Appa", "9999990002"),
        )
        assertTrue(Planner.contactCandidates(listOf("take a photo in app"), contacts).isEmpty())
    }

    @Test
    fun rejectsCalculatorAppOpenAndAsksInstead() {
        val raw = """{"say":"சரி, புரிஞ்சுகிட்டேன்.","steps":[{"tool":"app_open","app":"com.oneplus.calculator","target":"Snooker Arcade Gaming Center"}]}"""
        val apps = setOf("com.oneplus.calculator", DeepLinks.YOUTUBE_MUSIC_MORPHE)
        val plan = Planner.parse(raw, emptyList(), apps, "Playing center-ல பண்ணேன்.")!!
        assertEquals(1, plan.steps.size)
        assertTrue(plan.steps.single() is PlanStep.Ask)
    }

    @Test
    fun blocksHomeLabelNavigateWithoutHomeWordAndAllowsExplicitHome() {
        val raw = """{"say":"சரி, பாத்து சொல்றேன்.","steps":[{"tool":"navigate","place":"sample home"}]}"""
        val blocked = Planner.parse(
            raw,
            emptyList(),
            emptySet(),
            "போற route போக எவ்ளோ distance எடுக்குன்னு பாரு.",
            homePlaces = setOf("sample home"),
        )!!
        assertEquals(listOf(PlanStep.Ask("எந்த இடத்துக்கு போகணும்?")), blocked.steps)

        val allowed = Planner.parse(
            raw,
            emptyList(),
            emptySet(),
            "என் வீட்டுக்கு வழி காட்டு",
            homePlaces = setOf("sample home"),
        )!!
        assertEquals(listOf(PlanStep.Navigate("sample home")), allowed.steps)
    }

    @Test
    fun rewritesPastTenseAddTaskToCreateTask() {
        val raw = """{"steps":[{"tool":"open_app","app":"com.google.android.apps.tasks"},{"tool":"ui_task","goal":"check the recent tasks and tell me what the last new task added was","app":"com.google.android.apps.tasks"}]}"""
        val transcript = "Tasks app-இல் Google Tasks-இல் என்ன பண்ணேன் ஒரு new task add பண்ணேன் இந்த மாதிரி வந்து போயிட்டு dress எடுக்கணும் dress வாங்கணும்."
        val plan = Planner.parse(raw, emptyList(), setOf(DeepLinks.GOOGLE_TASKS), transcript)!!
        val task = plan.steps[1] as PlanStep.UiTask
        assertTrue(task.goal.contains("#tasks_fab"))
    }

    @Test
    fun ignoresCenterAndGoogleWordsInContactCandidates() {
        val contacts = listOf(
            ContactEntry("Snooker Arcade Gaming Center", "9999990001"),
            ContactEntry("Google Friend Narayan", "9999990002"),
            ContactEntry("Vikram", "9999990003"),
        )
        assertTrue(Planner.contactCandidates(listOf("Playing center-ல பண்ணேன்."), contacts).isEmpty())
        assertTrue(Planner.contactCandidates(listOf("Google Tasks open"), contacts).isEmpty())
        assertEquals(listOf("Vikram"), Planner.contactCandidates(listOf("Vikram-kku call"), contacts).map { it.contact.name })
    }

    @Test
    fun ignoresMisheardBarePayInMediaCommandsWhileStillBlockingRealPayments() {
        assertFalse(Planner.isPaymentRequest("YouTube open பண்ணி imagine targets pay பண்ணு."))
        assertTrue(Planner.isPaymentRequest("YouTube Premium bill pay pannu"))
        assertTrue(Planner.isPaymentRequest("pay 200 rs to ram"))
        val raw = """{"say":"சரி, play பண்ணிடுறேன்.","steps":[{"tool":"open_app","app":"app.morphe.android.youtube"}]}"""
        val plan = Planner.parse(
            raw,
            emptyList(),
            setOf(DeepLinks.YOUTUBE_MORPHE),
            "YouTube open பண்ணி imagine targets pay பண்ணு.",
        )!!
        assertEquals(listOf(PlanStep.OpenApp(DeepLinks.YOUTUBE_MORPHE)), plan.steps)
    }

    @Test
    fun reroutesReelRequestFromWhatsAppToInstagramWhenInstalled() {
        val raw = """{"steps":[{"tool":"open_app","app":"com.whatsapp"},{"tool":"ui_task","goal":"open reels","app":"com.whatsapp"}]}"""
        val withInsta = Planner.parse(raw, emptyList(), setOf("com.whatsapp", DeepLinks.INSTAGRAM), "reels podu")!!
        assertEquals(PlanStep.OpenApp(DeepLinks.INSTAGRAM), withInsta.steps[0])
        assertEquals(PlanStep.UiTask("open reels", null, null), withInsta.steps[1])

        val uiOnlyRaw = """{"steps":[{"tool":"ui_task","goal":"open reels","app":"com.whatsapp"}]}"""
        val uiOnly = Planner.parse(uiOnlyRaw, emptyList(), setOf("com.whatsapp", DeepLinks.INSTAGRAM), "reels kaattu")!!
        assertEquals(DeepLinks.INSTAGRAM, (uiOnly.steps.single() as PlanStep.UiTask).app)

        val withoutInsta = Planner.parse(raw, emptyList(), setOf("com.whatsapp"), "reel podu")!!
        assertEquals(PlanStep.OpenApp("com.whatsapp"), withoutInsta.steps[0])
    }

    @Test
    fun routesInstamartRequestToOpenAppAndInstamartUiTask() {
        val raw = """{"steps":[{"tool":"app_search","app":"in.swiggy.android","query":"washing powder"}]}"""
        val plan = Planner.parse(raw, emptyList(), setOf(DeepLinks.SWIGGY), "Instamart la washing powder order pannu")!!
        assertEquals(2, plan.steps.size)
        assertEquals(PlanStep.OpenApp(DeepLinks.SWIGGY), plan.steps[0])
        val task = plan.steps[1] as PlanStep.UiTask
        assertTrue(task.goal.contains("Instamart"))
        assertTrue(task.goal.contains("washing powder"))
    }

    @Test
    fun dropsHallucinatedBookRideAlongsideNavigateForPureEtaCommand() {
        val raw = """{"steps":[{"tool":"navigate","place":"Airport"},{"tool":"book_ride","app":"com.ubercab","to":"Airport","only_fares":true}]}"""
        val eta = Planner.parse(raw, emptyList(), setOf(DeepLinks.MAPS, DeepLinks.UBER), "Airport-க்கு எவ்வளவு நேரம் ஆகும்")!!
        assertEquals(listOf(PlanStep.Navigate("Airport")), eta.steps)

        val explicitRide = Planner.parse(raw, emptyList(), setOf(DeepLinks.MAPS, DeepLinks.UBER), "Airport cab fare check pannu")!!
        assertEquals(2, explicitRide.steps.size)
        assertTrue(explicitRide.steps[1] is PlanStep.AppTask)
    }

    @Test
    fun clearsInventedEtasAndPrematurePastTenseSay() {
        val etaRaw = """{"say":"It will take 30 to 40 minutes.","steps":[{"tool":"navigate","place":"Airport"},{"tool":"say","text":"About 35 minutes"}]}"""
        val etaPlan = Planner.parse(etaRaw, emptyList(), setOf(DeepLinks.MAPS), "Airport route kaattu")!!
        assertEquals("", etaPlan.say)
        assertEquals(listOf(PlanStep.Navigate("Airport")), etaPlan.steps)

        val rangeOnly = """{"say":"30 to 40 minutes ஆகும்.","steps":[{"tool":"open_app","app":"com.google.android.apps.maps"}]}"""
        assertEquals("", Planner.parse(rangeOnly, emptyList(), setOf(DeepLinks.MAPS), "Maps open")!!.say)

        val pastRaw = """{"say":"Done, added it.","steps":[{"tool":"open_app","app":"com.google.android.apps.tasks"},{"tool":"ui_task","goal":"create a task","app":"com.google.android.apps.tasks"}]}"""
        assertEquals("", Planner.parse(pastRaw, emptyList(), setOf(DeepLinks.GOOGLE_TASKS), "add milk task")!!.say)

        val pastTamil = """{"say":"சரி, பண்ணிட்டேன்.","steps":[{"tool":"ui_task","goal":"toggle wifi","app":null}]}"""
        assertEquals("", Planner.parse(pastTamil, emptyList(), emptySet(), "wifi on pannu")!!.say)
    }

    @Test
    fun replyMessageWithNullContactAsksInsteadOfKeepingOnlyReadMessages() {
        val raw = """{"say":"","steps":[{"tool":"read_messages","contact":null},{"tool":"reply_message","contact":null,"text":"ok"}]}"""
        val plan = Planner.parse(raw, listOf("Vikram"), setOf("com.whatsapp"), "reply ok")!!
        assertEquals(listOf(PlanStep.Ask("யாருக்கு அனுப்பணும்?")), plan.steps)
    }

    @Test
    fun systemPromptHandlesPhaticUtterances() {
        assertTrue(Planner.SYSTEM_PROMPT.contains("okay da"))
        assertTrue(Planner.SYSTEM_PROMPT.contains("kekudha"))
    }

    @Test
    fun parsesVolumePercentAndDropsStraySoundSettingsUiTask() {
        val raw = """{"say":"Volume set","steps":[{"tool":"volume","direction":"set","percent":50},{"tool":"settings","panel":"sound"},{"tool":"ui_task","goal":"set the volume to 50%","app":"com.android.settings"}]}"""
        val plan = Planner.parse(raw, emptyList(), setOf("com.android.settings"), "my volume down to 50%")!!
        assertEquals(listOf(PlanStep.Volume("set", 50)), plan.steps)

        val inferredDir = Planner.parse("""{"steps":[{"tool":"volume","percent":30}]}""", emptyList(), emptySet(), "volume 30%")!!
        assertEquals(listOf(PlanStep.Volume("set", 30)), inferredDir.steps)
    }

    @Test
    fun keepsForegroundMusicAppWhenUserDoesNotNameAnother() {
        val musicApps = setOf(DeepLinks.YOUTUBE_MUSIC_MORPHE, DeepLinks.SPOTIFY)
        val raw = """{"steps":[{"tool":"app_open","app":"com.spotify.music","target":"Romancinga"},{"tool":"ui_task","goal":"add Romancinga to queue","app":"com.spotify.music"}]}"""
        val kept = Planner.parse(
            raw = raw,
            contactNames = emptyList(),
            appPackages = musicApps,
            transcript = "Add Romancinga to the queue to play next.",
            foregroundPackage = DeepLinks.YOUTUBE_MUSIC_MORPHE,
        )!!
        assertEquals(listOf(PlanStep.UiTask("add Romancinga to queue", DeepLinks.YOUTUBE_MUSIC_MORPHE, null)), kept.steps)

        val explicit = Planner.parse(
            raw = raw,
            contactNames = emptyList(),
            appPackages = musicApps,
            transcript = "Add Romancinga to the queue on Spotify.",
            foregroundPackage = DeepLinks.YOUTUBE_MUSIC_MORPHE,
        )!!
        assertEquals(listOf(PlanStep.UiTask("add Romancinga to queue", DeepLinks.SPOTIFY, null)), explicit.steps)

        val searchKept = Planner.parse(
            raw = """{"steps":[{"tool":"app_search","app":"com.spotify.music","query":"Romancinga"}]}""",
            contactNames = emptyList(),
            appPackages = musicApps,
            transcript = "Play Romancinga",
            foregroundPackage = DeepLinks.YOUTUBE_MUSIC_MORPHE,
        )!!
        assertEquals(listOf(PlanStep.AppLink(DeepLinks.YOUTUBE_MUSIC_MORPHE, LinkAction.SEARCH, "Romancinga")), searchKept.steps)
    }

    @Test
    fun buildUserPromptIncludesCurrentTimeWhenProvided() {
        val prompt = Planner.buildUserPrompt(
            transcript = "ippo time enna",
            english = null,
            foregroundPackage = "com.android.launcher",
            apps = emptyList(),
            contacts = emptyList(),
            nowLabel = "Tuesday, 29 Dec 2026, 6:48 PM",
        )
        assertTrue(prompt.contains("Current time: Tuesday, 29 Dec 2026, 6:48 PM"))
    }

    @Test
    fun convertsMapsSearchIntentToAppLinkAndDropsDuplicateMapsSteps() {
        val raw = """{"steps":[{"tool":"navigate","place":"petrol bunk near me"},{"tool":"open_app","app":"com.google.android.apps.maps"},{"tool":"ui_task","goal":"search for the petrol bunk and show the results on the map","app":"com.google.android.apps.maps"}]}"""
        val search = Planner.parse(raw, emptyList(), setOf(DeepLinks.MAPS), "search for petrol bunk near me on Google Maps")!!
        assertEquals(listOf(PlanStep.AppLink(DeepLinks.MAPS, LinkAction.SEARCH, "petrol bunk near me")), search.steps)

        val navRaw = """{"steps":[{"tool":"navigate","place":"CMBT metro"},{"tool":"open_app","app":"com.google.android.apps.maps"}]}"""
        val nav = Planner.parse(navRaw, emptyList(), setOf(DeepLinks.MAPS), "navigate to CMBT metro")!!
        assertEquals(listOf(PlanStep.Navigate("CMBT metro")), nav.steps)
    }

    @Test
    fun routesSwiggyGroceryItemsToInstamartTabInsteadOfFoodSearch() {
        val washingRaw = """{"steps":[{"tool":"app_search","app":"in.swiggy.android","query":"washing powder"}]}"""
        val washingPlan = Planner.parse(washingRaw, emptyList(), setOf(DeepLinks.SWIGGY), "washing powder on Swiggy")!!
        assertEquals(2, washingPlan.steps.size)
        assertEquals(PlanStep.OpenApp(DeepLinks.SWIGGY), washingPlan.steps[0])
        val washingTask = washingPlan.steps[1] as PlanStep.UiTask
        assertTrue(washingTask.goal.contains("Instamart"))
        assertTrue(washingTask.goal.contains("washing powder"))
        assertTrue(washingTask.goal.contains("without placing the order"))
        assertTrue(washingTask.hint.orEmpty().contains("never search in Swiggy Food"))

        val soapRaw = """{"steps":[{"tool":"app_search","app":"in.swiggy.android","query":"10 soaps"}]}"""
        val soapPlan = Planner.parse(soapRaw, emptyList(), setOf(DeepLinks.SWIGGY), "10 soaps on Swiggy")!!
        assertEquals(2, soapPlan.steps.size)
        assertEquals(PlanStep.OpenApp(DeepLinks.SWIGGY), soapPlan.steps[0])
        val soapTask = soapPlan.steps[1] as PlanStep.UiTask
        assertTrue(soapTask.goal.contains("Instamart"))
        assertTrue(soapTask.goal.contains("10 soaps"))
        assertTrue(soapTask.goal.contains("COD"))
        assertTrue(Planner.SYSTEM_PROMPT.contains("For price/ETA questions on Swiggy or Instamart"))
    }

    @Test
    fun routesWhatsAppPollRequestsToUiTaskAndDocumentsPromptRule() {
        assertTrue(Planner.SYSTEM_PROMPT.contains("#input_attach_button"))
        assertTrue(Planner.SYSTEM_PROMPT.contains("Never use whatsapp_message or read_messages to create a poll"))

        val apps = setOf("com.whatsapp")
        val names = listOf("Trip Group", "Vikram")

        val pollUiRaw = """{"steps":[{"tool":"ui_task","goal":"create a poll in Trip Group asking departure time","app":"com.whatsapp","hint":"tap #input_attach_button then 'Poll'"},{"tool":"call","contact":2}]}"""
        val pollUi = Planner.parse(pollUiRaw, names, apps, "put a poll message in the trip WhatsApp group asking when to leave, then call Vikram")!!
        assertEquals(2, pollUi.steps.size)
        val task = pollUi.steps[0] as PlanStep.UiTask
        assertEquals("com.whatsapp", task.app)
        assertTrue(pollUi.steps[1] is PlanStep.Call)
        assertTrue(pollUi.needsConfirmation)

        val msgMistake = Planner.parse(
            """{"steps":[{"tool":"whatsapp_message","contact":1,"text":"When should we leave?"}]}""",
            names,
            apps,
            "trip group-ல poll போடு when should we leave",
        )!!
        assertTrue(msgMistake.steps.none { it is PlanStep.WhatsAppMessage })
        val converted = msgMistake.steps.single() as PlanStep.UiTask
        assertEquals("com.whatsapp", converted.app)
        assertTrue(converted.goal.contains("Trip Group"))
        assertTrue(converted.goal.contains("Send poll"))

        val readMistake = Planner.parse(
            """{"steps":[{"tool":"read_messages","contact":null}]}""",
            names,
            apps,
            "put a poll in the trip WhatsApp group asking who hasn't responded",
        )!!
        assertTrue(readMistake.steps.none { it is PlanStep.ReadMessages })
        assertTrue(readMistake.steps.single() is PlanStep.UiTask)
        assertEquals("com.whatsapp", (readMistake.steps.single() as PlanStep.UiTask).app)
    }

    @Test
    fun dropsHallucinatedCallLogStepOnPollRequest() {
        assertTrue(Planner.SYSTEM_PROMPT.contains("munnar porom"))
        assertTrue(Planner.SYSTEM_PROMPT.contains("do NOT add a call step"))
        assertTrue(Planner.SYSTEM_PROMPT.contains("do NOT emit ask"))
        assertTrue(Planner.SYSTEM_PROMPT.contains("do NOT check the recent call log"))
        val raw = """{"steps":[{"tool":"ui_task","goal":"open munnar porom group and create a poll","app":"com.whatsapp"},{"tool":"ui_task","goal":"check the recent call log and tell me who I called last","app":"com.android.contacts"}]}"""
        val plan = Planner.parse(
            raw,
            emptyList(),
            setOf("com.whatsapp", "com.android.contacts"),
            "put a poll in the munnar porom WhatsApp group and call those who don't respond",
        )!!
        assertEquals(1, plan.steps.size)
        val task = plan.steps.single() as PlanStep.UiTask
        assertEquals("com.whatsapp", task.app)
    }

    @Test
    fun pollOnlyRequestStripsCallAndAskSteps() {
        val apps = setOf("com.whatsapp", "com.android.contacts")
        val names = listOf("munnar porom", "Vikram")
        val pollWithHallucinatedCalls = """{"steps":[{"tool":"ui_task","goal":"open munnar porom and create a poll","app":"com.whatsapp"},{"tool":"call","contact":2},{"tool":"whatsapp_call","contact":2},{"tool":"call_number","number":"9876543210"},{"tool":"ask","question":"Who should I call?"}]}"""
        val pollOnly = Planner.parse(
            pollWithHallucinatedCalls,
            names,
            apps,
            "put a poll in the munnar porom WhatsApp group asking when to leave",
        )!!
        assertEquals(1, pollOnly.steps.size)
        val task = pollOnly.steps.single() as PlanStep.UiTask
        assertEquals("com.whatsapp", task.app)
        assertTrue(pollOnly.steps.none { it is PlanStep.Call || it is PlanStep.WhatsAppCall || it is PlanStep.CallNumber || it is PlanStep.Ask })
        assertFalse(pollOnly.needsConfirmation)
    }

    @Test
    fun pollRequestNeverAbortsWithAskOrDropsPollForCallLog() {
        val apps = setOf("com.whatsapp", "com.android.contacts")
        val names = listOf("munnar porom")

        val askBeforePoll = Planner.parse(
            """{"steps":[{"tool":"ask","question":"Who should I call?"},{"tool":"ui_task","goal":"open munnar porom group and create a poll","app":"com.whatsapp"}]}""",
            names,
            apps,
            "put a poll in the munnar porom WhatsApp group and call those who don't respond",
        )!!
        assertEquals(1, askBeforePoll.steps.size)
        assertTrue(askBeforePoll.steps.none { it is PlanStep.Ask })
        assertEquals("com.whatsapp", (askBeforePoll.steps.single() as PlanStep.UiTask).app)

        val askOnly = Planner.parse(
            """{"steps":[{"tool":"ask","question":"Who should I call?"}]}""",
            names,
            apps,
            "put a poll in the munnar porom WhatsApp group and call those who don't respond",
        )!!
        assertEquals(1, askOnly.steps.size)
        assertTrue(askOnly.steps.none { it is PlanStep.Ask })
        val fallbackPoll = askOnly.steps.single() as PlanStep.UiTask
        assertEquals("com.whatsapp", fallbackPoll.app)
        assertTrue(fallbackPoll.goal.contains("#input_attach_button"))

        val unknownCallOnly = Planner.parse(
            """{"steps":[{"tool":"call","contact":"Naga"}]}""",
            names,
            apps,
            "put a poll in the munnar porom WhatsApp group and call those who don't respond",
        )!!
        assertEquals(1, unknownCallOnly.steps.size)
        assertTrue(unknownCallOnly.steps.none { it is PlanStep.Ask || it is PlanStep.Call })
        assertEquals("com.whatsapp", (unknownCallOnly.steps.single() as PlanStep.UiTask).app)

        val callLogAndAsk = Planner.parse(
            """{"steps":[{"tool":"ui_task","goal":"check the recent call log and tell me who I called last","app":"com.android.contacts"},{"tool":"ask","question":"Who should I call?"}]}""",
            names,
            apps,
            "put a poll in the munnar porom WhatsApp group asking departure time",
        )!!
        assertEquals(1, callLogAndAsk.steps.size)
        assertTrue(callLogAndAsk.steps.none { it is PlanStep.Ask })
        assertEquals("com.whatsapp", (callLogAndAsk.steps.single() as PlanStep.UiTask).app)
    }

    @Test
    fun catchesHindiWithEnglishReminderAndClearsPrematurePastSay() {
        val raw = """{"say":"ठीक है, reminder लगा दिया।","steps":[{"tool":"ui_task","goal":"create reminder","app":"com.google.android.apps.tasks"}]}"""
        val plan = Planner.parse(
            raw,
            emptyList(),
            setOf(DeepLinks.GOOGLE_TASKS),
            "अरे Maya, ये तो रोज़ भूल जाता है। हर रोज़ सुबह मुझे call करने का reminder लगा दो ना।",
        )!!
        assertEquals("", plan.say)
        assertEquals(1, plan.steps.size)
        val task = plan.steps[0] as PlanStep.UiTask
        assertEquals(DeepLinks.GOOGLE_TASKS, task.app)
        assertTrue(task.hint.orEmpty().contains("#add_task_pick_due_date"))
        assertTrue(task.hint.orEmpty().contains("'Repeat' -> 'Daily'"))
        assertTrue(task.hint.orEmpty().contains("#add_task_done"))

        val casualRaw = """{"say":"ठीक है","steps":[{"tool":"say","text":"ok"}]}"""
        val casual = Planner.parse(
            casualRaw,
            emptyList(),
            setOf(DeepLinks.GOOGLE_TASKS),
            "मैं रोज़ ये भूल जाता हूँ",
        )!!
        assertEquals(listOf(PlanStep.Say("ok")), casual.steps)

        val enReminder = Planner.parse(
            """{"say":"Done, set it.","steps":[{"tool":"ui_task","goal":"add task","app":"com.google.android.apps.tasks"}]}""",
            emptyList(),
            setOf(DeepLinks.GOOGLE_TASKS),
            "set a daily reminder to drink water",
        )!!
        assertEquals("", enReminder.say)
        assertTrue(enReminder.steps.any { it is PlanStep.UiTask && it.app == DeepLinks.GOOGLE_TASKS })
    }

    @Test
    fun stripsHallucinatedRapidoCancelOnKannadaRideDeclineAndReplacesCancelSay() {
        val raw = """{"say":"ಸರಿ, Rapido cancel ಮಾಡ್ತೀನಿ.","steps":[{"tool":"app_search","app":"com.rapido.passenger","query":"Cancel ride"},{"tool":"ui_task","goal":"cancel the current ride","app":"com.rapido.passenger"}]}"""
        val plan = Planner.parse(
            raw,
            emptyList(),
            setOf(DeepLinks.RAPIDO),
            "ಅರೇ, Rapido ಯಾಕೆ book ಮಾಡ್ತೀಯಾ? ನಾನೇ ನನ್ನ car-ನಲ್ಲಿ drop ಮಾಡ್ತೀನಿ ಬಿಡು.",
        )!!
        assertEquals("", plan.say)
        assertEquals(listOf(PlanStep.Say("ಸರಿ, Rapido book ಮಾಡಲ್ಲ.")), plan.steps)

        val explicitCancel = Planner.parse(
            raw,
            emptyList(),
            setOf(DeepLinks.RAPIDO),
            "cancel my Rapido ride",
        )!!
        assertTrue(explicitCancel.steps.any { it is PlanStep.AppLink || it is PlanStep.UiTask })
    }

    @Test
    fun preservesNavigateOriginWhenUserSaysFrom() {
        val withOrigin = Planner.parse(
            """{"steps":[{"tool":"navigate","place":"Koyambedu Metro parking from Sample Home","mode":"car"}]}""",
            emptyList(),
            setOf(DeepLinks.MAPS),
            "Koyambedu Metro parking from Sample Home",
        )!!
        assertEquals(
            listOf(PlanStep.Navigate("Koyambedu Metro parking", "d", "Sample Home")),
            withOrigin.steps,
        )

        val homeCheck = Planner.parse(
            """{"steps":[{"tool":"navigate","place":"Koyambedu from home"}]}""",
            emptyList(),
            setOf(DeepLinks.MAPS),
            "distance to Koyambedu from home",
            homePlaces = setOf("sample home"),
        )!!
        assertEquals(listOf(PlanStep.Navigate("Koyambedu", null, "home")), homeCheck.steps)
    }

    @Test
    fun replyLanguageRuleIncludesEnglish() {
        assertEquals(
            "Reply language: English. Write \"say\", \"ask\" and spoken answers in English.",
            Planner.replyLanguageRule(ReplyLanguages.ENGLISH),
        )
        assertNull(Planner.replyLanguageRule(ReplyLanguages.TAMIL))
        assertNull(Planner.replyLanguageRule(null))
    }

    @Test
    fun parsesSnoozeAndDismissClockTools() {
        val snooze = Planner.parse("""{"say":"","steps":[{"tool":"snooze_alarm","minutes":10}]}""", 0, emptySet())!!
        assertEquals(listOf(PlanStep.SnoozeAlarm(10)), snooze.steps)

        val snoozeDefault = Planner.parse("""{"say":"","steps":[{"tool":"snooze_alarm","minutes":999}]}""", 0, emptySet())!!
        assertEquals(listOf(PlanStep.SnoozeAlarm(null)), snoozeDefault.steps)

        val dismissAlarm = Planner.parse("""{"say":"","steps":[{"tool":"dismiss_alarm"}]}""", 0, emptySet())!!
        assertEquals(listOf(PlanStep.DismissAlarm), dismissAlarm.steps)

        val dismissTimer = Planner.parse("""{"say":"","steps":[{"tool":"dismiss_timer"}]}""", 0, emptySet())!!
        assertEquals(listOf(PlanStep.DismissTimer), dismissTimer.steps)
    }

    @Test
    fun clearsPrematurePastSayWhenStepDroppedOrPending() {
        val dropped = Planner.parse(
            """{"say":"சரி, message அனுப்பிட்டேன்.","steps":[{"tool":"open_app","app":"com.android.settings"},{"tool":"whatsapp_message","contact":"ask","text":"hi"}]}""",
            contactNames = emptyList(),
            appPackages = setOf("com.android.settings"),
            transcript = "settings open panni hi message anuppu",
            contactsPermissionGranted = true,
        )!!
        assertEquals("", dropped.say)

        val appSearch = Planner.parse(
            """{"say":"சரி, play பண்ணிட்டேன்.","steps":[{"tool":"app_search","app":"com.google.android.youtube","query":"test"}]}""",
            contactNames = emptyList(),
            appPackages = setOf("com.google.android.youtube"),
            transcript = "youtube la test search pannu",
        )!!
        assertEquals("", appSearch.say)

        val alarm = Planner.parse(
            """{"say":"சரி, alarm வச்சிட்டேன்.","steps":[{"tool":"alarm_in","minutes":10}]}""",
            contactNames = emptyList(),
            appPackages = emptySet(),
            transcript = "10 nimishathula alarm vai",
        )!!
        assertEquals("சரி, alarm வச்சிட்டேன்.", alarm.say)
    }

    @Test
    fun stripQuoteMarkerRemovesTrailingWrappersOnly() {
        assertEquals("வணக்கம்", Planner.stripQuoteMarker("வணக்கம் சொல்லும்மா."))
        assertEquals("உங்க mummy கேக்குறாங்க", Planner.stripQuoteMarker("உங்க mummy கேக்குறாங்க சொல்லி அனுப்புமா message."))
        assertEquals("saapadu ready", Planner.stripQuoteMarker("saapadu ready nu"))
        assertEquals("சொல்லும்மா வரேன்", Planner.stripQuoteMarker("சொல்லும்மா வரேன்"))
    }

    @Test
    fun ignoresCommonEnglishVerbsAndWordsInContactCandidates() {
        val book = listOf(
            ContactEntry("Dinesh Prank Call", "9999990001"),
            ContactEntry("Maddy 2nd Year", "9999990002"),
            ContactEntry("Senthil", "9999990003"),
            ContactEntry("hari off", "9999990004"),
            ContactEntry("Saravanan Pg No", "9999990005"),
            ContactEntry("Amma", "9999990006"),
            ContactEntry("Appa", "9999990007"),
            ContactEntry("Vikram", "9999990008"),
            ContactEntry("Shrikha", "9999990009"),
            ContactEntry("Naga", "9999990010"),
        )
        assertTrue(Planner.contactCandidates(listOf("Tomato? I called."), book).isEmpty())
        assertTrue(Planner.contactCandidates(listOf("They sent a message saying Happy New Year."), book).isEmpty())
        assertTrue(Planner.contactCandidates(listOf("Imagine Romance Okay No YouTube Music."), book).isEmpty())
        assertTrue(Planner.contactCandidates(listOf("turn off the timer"), book).isEmpty())

        assertEquals(listOf("Amma"), Planner.contactCandidates(listOf("Amma-kku call pannu"), book).map { it.contact.name })
        assertEquals(listOf("Appa"), Planner.contactCandidates(listOf("Appa-kku message pannu"), book).map { it.contact.name })
        assertEquals(listOf("Vikram"), Planner.contactCandidates(listOf("Vikram-kku send message"), book).map { it.contact.name })
        assertEquals(listOf("Shrikha"), Planner.contactCandidates(listOf("call Shrikha"), book).map { it.contact.name })
        assertEquals(listOf("Naga"), Planner.contactCandidates(listOf("Naga-க்கு message பண்ணு"), book).map { it.contact.name })
        assertEquals(listOf("Senthil"), Planner.contactCandidates(listOf("call Senthil"), book).map { it.contact.name })
    }

    @Test
    fun timerCancelAndReplacePrependsDismissTimerAndDropsCancelledDuration() {
        val raw = """{"say":"சரி, timer-அ மாத்திட்டேன்.","steps":[{"tool":"set_timer","seconds":180},{"tool":"set_timer","seconds":900}]}"""
        val taTranscript = "3 நிமிஷத்துக்கு வச்ச timer-அ off பண்ணிட்டு, 15 நிமிஷத்துக்கு வச்ச ஒரு timer."
        val taPlan = Planner.parse(raw, emptyList(), emptySet(), taTranscript)!!
        assertEquals(listOf(PlanStep.DismissTimer, PlanStep.SetTimer(900)), taPlan.steps)

        val enTranscript = "stop the 3 minute timer and set a 15 minute timer"
        val enPlan = Planner.parse(raw, emptyList(), emptySet(), enTranscript)!!
        assertEquals(listOf(PlanStep.DismissTimer, PlanStep.SetTimer(900)), enPlan.steps)

        val noDurTranscript = "மூணு நிமிஷம் timer stop பண்ணிட்டு புது timer வை"
        val noDurPlan = Planner.parse(raw, emptyList(), emptySet(), noDurTranscript)!!
        assertEquals(PlanStep.DismissTimer, noDurPlan.steps.first())
        assertEquals(3, noDurPlan.steps.size)

        val multiSetTranscript = "set a 3 minute timer and a 15 minute timer"
        val multiSetPlan = Planner.parse(raw, emptyList(), emptySet(), multiSetTranscript)!!
        assertEquals(listOf(PlanStep.SetTimer(180), PlanStep.SetTimer(900)), multiSetPlan.steps)

        val stoveTranscript = "set a 3 min timer for tea and 15 min timer for rice, don't forget to turn off the stove"
        val stovePlan = Planner.parse(raw, emptyList(), emptySet(), stoveTranscript)!!
        assertEquals(listOf(PlanStep.SetTimer(180), PlanStep.SetTimer(900)), stovePlan.steps)
        assertFalse(Planner.isTimerCancelTranscript(stoveTranscript))
        assertFalse(Planner.isTimerCancelTranscript("set a 5 mango timer"))
    }

    @Test
    fun acceptsTamilFusedThirdPersonIndirectWhatsappDrafts() {
        val names = listOf("Naga")
        val apps = setOf("com.whatsapp")
        val raw = """{"steps":[{"tool":"whatsapp_message","contact":1,"text":"வீட்டுக்கு வந்துட்டாயா?"}]}"""

        listOf(
            "Naga-க்கு message பண்ணி வீட்டுக்கு வந்துட்டான்னு சொல்லு.",
            "Naga-க்கு message பண்ணி வீட்டுக்கு வந்துட்டானான்னு சொல்லு.",
            "Naga-க்கு message பண்ணி வீட்டுக்கு வந்துட்டாளான்னு சொல்லு.",
            "Naga-க்கு message பண்ணி வீட்டுக்கு வந்துட்டாங்களான்னு சொல்லு.",
            "Naga-க்கு message பண்ணி வீட்டுக்கு வந்தனான்னு சொல்லு.",
            "Naga-க்கு message பண்ணி வீட்டுக்கு வந்தனாளான்னு சொல்லு.",
            "Naga-க்கு message பண்ணி வீட்டுக்கு வந்துட்டாங்கன்னு சொல்லு.",
        ).forEach { transcript ->
            val p = Planner.parse(raw, names, apps, transcript)!!
            assertEquals(transcript, listOf(PlanStep.WhatsAppMessage(0, "வீட்டுக்கு வந்துட்டாயா?")), p.steps)
        }

        val fabricated = Planner.parse(
            """{"steps":[{"tool":"whatsapp_message","contact":1,"text":"நான் நாளைக்கு வருவேன்"}]}""",
            names,
            apps,
            "Naga-க்கு message பண்ணி சாப்பிட்டியா சொல்லு",
        )!!
        assertTrue(fabricated.steps.single() is PlanStep.Ask)

        val literalEcho = Planner.parse(
            """{"steps":[{"tool":"whatsapp_message","contact":1,"text":"வீட்டுக்கு வந்துட்டான்னு சொல்லு"}]}""",
            names,
            apps,
            "Naga-க்கு message பண்ணி வீட்டுக்கு வந்துட்டான்னு சொல்லு.",
        )!!
        assertTrue(literalEcho.steps.single() is PlanStep.Ask)
    }
}
