package app.maya.agent.core

import org.json.JSONArray
import org.json.JSONObject

sealed class PlanStep {
    data class Call(val contactIndex: Int) : PlanStep()
    data class CallNumber(val number: String) : PlanStep()
    data class WhatsAppCall(val contactIndex: Int) : PlanStep()
    data class WhatsAppMessage(val contactIndex: Int, val text: String) : PlanStep()
    data class ReadMessages(val contactIndex: Int?) : PlanStep()
    data class ReplyMessage(val contactIndex: Int, val text: String) : PlanStep()
    data class OpenApp(val packageName: String) : PlanStep()
    data class SetTimer(val seconds: Int) : PlanStep()
    data class SetAlarm(val hour: Int, val minute: Int) : PlanStep()
    data class AlarmIn(val minutes: Int) : PlanStep()
    data class SnoozeAlarm(val minutes: Int? = null) : PlanStep()
    data object DismissAlarm : PlanStep()
    data object DismissTimer : PlanStep()
    data class Navigate(val place: String, val mode: String? = null, val origin: String? = null) : PlanStep()
    data class YouTubeSearch(val query: String) : PlanStep()
    data class WebSearch(val query: String) : PlanStep()
    data class AppLink(val packageName: String, val action: LinkAction, val query: String) : PlanStep()
    data class Media(val action: String) : PlanStep()
    data class Volume(val direction: String, val percent: Int? = null) : PlanStep()
    data class Torch(val on: Boolean) : PlanStep()
    data class SettingsPanel(val panel: String) : PlanStep()
    data class Global(val action: String) : PlanStep()
    data object ReadScreen : PlanStep()
    data class Say(val text: String) : PlanStep()
    data class Ask(val question: String) : PlanStep()
    data class UiTask(val goal: String, val app: String?, val hint: String?) : PlanStep()
    data class AppTask(val task: app.maya.agent.task.AppTask) : PlanStep()
    data class MissingApp(val packageName: String, val action: String?) : PlanStep()
}

data class Plan(val say: String, val steps: List<PlanStep>, val awaiting: FlowState? = null) {
    val needsConfirmation: Boolean get() = steps.any {
        it is PlanStep.Call || it is PlanStep.CallNumber || it is PlanStep.WhatsAppMessage || it is PlanStep.WhatsAppCall ||
            it is PlanStep.ReplyMessage
    }
}

object Planner {
    private const val FRAME_CONTACT_SCORE = 0.85
    private val CALL_WORD = Regex("(?i)\\b(call|phone|ring|dial|koopidu|koopdu|vilikku|lagao|kaal)\\b|கால்|போன்|फोन|कॉल")
    private val CLOCK_WORD = Regex("(?i)\\b(alarm|timer|wake|remind)\\b|அலாரம்|டைமர்|अलार्म|टाइमर")
    private val MEDIA_ACTIONS = setOf("play", "pause", "play_pause", "next", "previous", "stop")
    private val VOLUME = setOf("up", "down", "mute", "unmute", "max", "set")
    private val PANELS = setOf("wifi", "bluetooth", "internet", "display", "sound", "battery", "location", "nfc", "settings", "apps", "notifications")
    private val PANEL_ALIASES = mapOf(
        "airplane" to "internet", "airplane_mode" to "internet", "aeroplane" to "internet", "flight_mode" to "internet",
        "mobile_data" to "internet", "data" to "internet", "hotspot" to "internet", "network" to "internet",
        "dark_mode" to "display", "brightness" to "display", "rotation" to "display", "auto_rotate" to "display",
        "volume" to "sound", "dnd" to "sound", "do_not_disturb" to "sound", "gps" to "location", "battery_saver" to "battery",
    )
    private val PAYMENT_REQUEST = Regex(
        "\\b(pay|payment|recharge|upi|gpay|g pay|google pay|phonepe|phone pe|paytm|bhim|bank balance|balance check" +
            "|(?:electricity|eb|current|water|gas|phone|mobile|credit card) bill|bill (?:pay|kattu|katta))\\b" +
            "|^(?=.*\\b(?:send|anuppu|transfer|kudu|bhejo)\\b)(?=.*(?:\\b(?:rs|rupees?|rupay|rubai|panam|money|paisa|bucks)\\b|\u20B9))",
        RegexOption.IGNORE_CASE,
    )
    private val PAYMENT_APP = Regex("\\b(upi|gpay|g pay|google pay|phonepe|phone pe|paytm|bhim)\\b", RegexOption.IGNORE_CASE)
    private val MEDIA_APP_CONTEXT = Regex(
        "\\b(youtube|yt music|ytmusic|spotify|netflix|song|songs|music|video|paatu)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val PAYMENT_STRONG_SIGNAL = Regex(
        "\\b(payment|recharge|upi|gpay|g pay|google pay|phonepe|phone pe|paytm|bhim|bank balance|balance check" +
            "|rs|rupees?|rupay|rubai|panam|money|paisa|bucks|transfer|bill)\\b|\u20B9",
        RegexOption.IGNORE_CASE,
    )
    private fun isBarePayWithMedia(text: String): Boolean =
        MEDIA_APP_CONTEXT.containsMatchIn(text) && !PAYMENT_STRONG_SIGNAL.containsMatchIn(text)
    private val MESSAGE_VERB = Regex("\\b(message|msg|text|sollu|tell|bolo|kelu)\\b|\\bnu\\s+anuppu\\b", RegexOption.IGNORE_CASE)
    private val SEARCH_WORDS = Regex("\\b(search|google|thedu|theduu|look up|find)\\b", RegexOption.IGNORE_CASE)
    const val PAYMENT_REFUSAL = "மன்னிக்கவும், payment Maya பண்ணாது."

    fun mentionsPayment(transcript: String): Boolean = PAYMENT_REQUEST.containsMatchIn(transcript)

    private val COMPOUND_PAYMENT = Regex(
        "\\b(?:and|then|also|aur|phir)\\s+(?:pay|recharge|transfer|send\\s+\\d|bill)|,\\s*(?:pay|recharge|transfer)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val BALANCE_QUERY = Regex("\\b(?:tell|show|check)\\s+(?:me\\s+)?(?:my\\s+)?(?:bank\\s+)?balance\\b", RegexOption.IGNORE_CASE)
    private val QUOTED_MESSAGE = Regex("[\\s-](?:nu|appadinnu|ன்னு|னு)\\s+\\S.*\\b(?:anuppu|sollu|kelu|bhejo|அனுப்பு|சொல்லு)\\b", RegexOption.IGNORE_CASE)

    fun isPaymentRequest(transcript: String): Boolean {
        val text = transcript.trim()
        if (text.isEmpty() || !PAYMENT_REQUEST.containsMatchIn(text)) return false
        if (isBarePayWithMedia(text)) return false
        if (BALANCE_QUERY.containsMatchIn(text) || COMPOUND_PAYMENT.containsMatchIn(text)) return true
        return !MESSAGE_VERB.containsMatchIn(text) && !QUOTED_MESSAGE.containsMatchIn(text)
    }
    private val GLOBALS = setOf("back", "home", "recents", "notifications", "quick_settings", "screenshot", "lock", "power")

    val SYSTEM_PROMPT = """
You are Maya's planner. A person who cannot use their hands spoke a command to their Android phone.
Convert it into a JSON plan the phone runs directly. Reply with ONLY one JSON object:
{"say": "<very short spoken confirmation in the user's language>", "steps": [ ... ]}

Tools (use these whenever they fit; they are instant and reliable):
{"tool":"call","contact":<contact number from the list>}
{"tool":"whatsapp_call","contact":<n>}
{"tool":"call_number","number":"<digits the user said, or 112/108/100/101 for an emergency>"}
{"tool":"whatsapp_message","contact":<n>,"text":"<natural recipient-facing message in the user's language and script>"}
{"tool":"read_messages","contact":<n, or null for everyone>}
{"tool":"reply_message","contact":<n>,"text":"<natural recipient-facing reply in the user's language and script>"}
{"tool":"open_app","app":"<package from the app list>"}
{"tool":"set_timer","seconds":<int>}
{"tool":"set_alarm","hour":<0-23>,"minute":<0-59>}
{"tool":"alarm_in","minutes":<int>}
{"tool":"snooze_alarm","minutes":<1-60 optional>}
{"tool":"dismiss_alarm"}
{"tool":"dismiss_timer"}
{"tool":"navigate","place":"<place name>"}
{"tool":"youtube_search","query":"<query>"}
{"tool":"web_search","query":"<query>"}
{"tool":"app_search","app":"<package from the app list>","query":"<what to search for inside that app>"}
{"tool":"app_open","app":"<package from the app list>","target":"<username, channel handle, email address, app package or ride destination>"}
{"tool":"media","action":"play|pause|play_pause|next|previous|stop"}
{"tool":"volume","direction":"up|down|mute|unmute|max|set","percent":<0-100 optional>}
{"tool":"torch","on":true|false}
{"tool":"settings","panel":"wifi|bluetooth|internet (mobile data, airplane mode, hotspot)|display (dark mode, brightness, rotation)|sound (do not disturb)|battery|location|nfc|apps|notifications|settings"}
{"tool":"global","action":"back|home|recents|notifications|quick_settings|screenshot|lock"}
{"tool":"read_screen"}
{"tool":"say","text":"<answer to a question you can answer yourself>"}
{"tool":"ask","question":"<one short question when a required detail is missing>"}
{"tool":"ui_task","goal":"<what to do on screen, in English>","app":"<package or null>","hint":"<strategy, e.g. tap Search and type X, then tap the first result>"}
{"tool":"book_ride","app":"<ride app package or null>","to":"<destination as the user said it>","from":"<home, current, or a place; null if not said>","vehicle":"<bike|auto|cab, or null>","only_fares":<true when the user only asks the price>}
{"tool":"metro_ticket","app":"<package or null>","from":"<station>","to":"<station>","tickets":<int, default 1>,"journey":"single|return"}
{"tool":"missing_app","app":"<package from the Supported apps not installed list>","action":"<short reason in user's language, optional>"}

Rules:
- Only use contact numbers and app packages from the lists given. If the person is not in the contact list, use "ask".
- Use snooze_alarm, dismiss_alarm, and dismiss_timer only when no specific alarm time or timer duration is named. Never guess which alarm or timer to dismiss.
- If the user asks for an action that needs an app from "Supported apps not installed" (and no equivalent installed app fits), emit only "missing_app" with that package and a short action description. Never suggest payment apps.
- Emergency (ambulance, police, fire, "help", accident) = call_number 112 (108 ambulance, 100 police, 101 fire) right away.
- "message"/"text"/"tell"/"sollu"/"kelu" (ask) someone means whatsapp_message unless SMS is named. "call"/"koopdu" means a phone call; whatsapp_call only when WhatsApp or video is said.
- Direct quotes or dictated messages ("saying ...", "... nu sollu/anuppu"): keep the user's words, language and script; never translate or add filler.
- Indirect instructions ("ask Vikram if he reached home", "Vikram கிட்ட வீட்டுக்கு வந்துட்டானா கேளு", "tell Vikram I'll call him"): rewrite into natural, short, recipient-facing phrasing in the user's language and script ("Did you reach home?", "வீட்டுக்கு வந்துட்டியா?", "I'll call you"). If asking someone else about a third person (e.g. ask Amma if Vikram reached home), keep the third person ("Did Vikram reach home?"). Never copy instruction words (ask, kelu, கேளு, "if he...").
- Strict task boundary: for plain open requests ("Open YouTube", "YouTube open pannu"), output ONLY open_app (never add ui_task, youtube_search, or media). Set "say" to "What should I do now?" (English) or "என்ன பண்ணணும்?" (Tamil).
- Never guess: if the person, the message text or the request itself is missing or unclear (fragments, noise, a lone number), use one "ask" step.
- Phatic or mic-check words ("okay da", "ok", "seri", "kekudha", "கேக்குதா", "hello", "hmm") are not commands: emit one "ask" step ("என்ன பண்ணணும்?") instead of repeating the previous command.
- The user cannot tap. Settings toggles (Wi-Fi, Bluetooth, mobile data, hotspot, airplane mode, dark mode...) = settings, then ui_task "turn <it> on/off with its switch; finish if it already is".
- Use ui_task only when no tool fits (liking a post, replying inside an app, reading a chat, changing an in-app setting). Give a concrete hint that uses search when the target may not be visible.
- Play something on YouTube = youtube_search, then ui_task "play the first matching video" (hint: if YouTube shows "Did you mean", tap it first). A channel's latest video = youtube_search the channel name, then ui_task "open the channel's Videos tab and play the newest video".
- New messages ("read my messages", "Vikram enna sonnaan", "any messages?") = read_messages. Replying to a message that just came ("Vikram-kku reply pannu ...", "reply to Amma ...") = reply_message.
- Reading or checking an older/sent chat ("Vikram-க்கு கடைசியா என்ன message அனுப்பிச்சிருக்கேன்னு பாக்க சொல்லு", "check last message I sent to Vikram") = ui_task "open the chat with <name> and finish with a one-line summary of the last messages" (app: com.whatsapp). Never use whatsapp_message for checking or reading messages.
- WhatsApp group polls ("put a poll in the trip WhatsApp group", "trip group-ல poll போடு") = ui_task "open the exact group chat, tap Attach (#input_attach_button), tap 'Poll', enter the question and options, and stop before tapping Send poll until confirmed" (app: com.whatsapp, hint: "tap the matching group row, never tap group info/header/settings rows; tap #input_attach_button, then 'Poll', and stop before Send poll"). Keep the exact spoken group name in the goal and hint (e.g. 'munnar porom'). Never use whatsapp_message or read_messages to create a poll. Creating or posting the poll is enough: do NOT add a call step, do NOT emit ask, and do NOT check the recent call log in a poll flow. Only call when the user explicitly asks to call in a separate command.
- Recent call history ("Naan yaarukku call pannirukkenu paarthu sollu", "who did I call last") = ui_task "check the recent call log and tell me who I called last" on the dialer app directly. Never run read_messages first.
- Booking a ride (Rapido, Uber, Ola, "auto book pannu", "cab to the airport") = book_ride; fare or cost-to-go questions ("CMBT-க்கு போறதுக்கு எவ்ளோ ஆகும்னு பாரு", "fare to airport") = book_ride with only_fares true (navigate for route or time). Metro tickets ("metro ticket Koyambedu to Airport", "Chennai One-la ticket") = metro_ticket. Never ui_task for these, and never search Play Store (com.android.vending) for fares or rides.
- Never send money (UPI, bank transfer, GPay/PhonePe/Paytm payments, bill payments, recharges): use "say" to explain that Maya does not do payments.
- Searching inside an app ("Swiggy la biryani", "Amazon la phone cover", "Spotify la Ilaiyaraaja songs", "Netflix la Money Heist") = app_search, then a short ui_task for only what is left (e.g. "open the first result"). Never a ui_task that searches when app_search fits.
- A named profile, channel or chat (Instagram user, Telegram username, YouTube channel handle), an email to an address = app_open, then a short ui_task for what is left.
- Ordering food, groceries or shopping = app_search (or open_app when there is nothing to search), then ui_task in that app up to the final "Place order"/"Pay" button, which Maya asks the user about. Rides and metro tickets use book_ride and metro_ticket. For price/ETA questions on Swiggy or Instamart, add to cart, check coupons and COD, read address/ETA/total, and never place the order.
- If the command continues, answers or corrects the previous command ("continue", "again", "kaalai anju manikku", "illa, ..."), plan the full corrected request with the same action: a call stays a call, an alarm stays a set_alarm at the new time.
- "say", "ask" and spoken answers: short, natural spoken Tamil in Tamil script with English nouns kept in English (e.g. "சரி, alarm வச்சிட்டேன்.", "என்ன பண்ணணும்?"), never formal/literary Tamil or Romanized Tanglish. Use plain English if the user spoke only English. Keep "say" under 6 words. Never invent travel times/ETAs, and never claim a ui_task is already done in "say" before it runs.
- Tamil numbers: onnu 1, rendu 2, moonu 3, naalu 4, anju 5, aaru 6, ezhu 7, ettu 8, onbadhu 9, pathu 10; ara/arai = half (ara mani = 30 minutes), kaal = quarter, mukkal = three quarters; saayangalam/raathiri = pm.
- Several steps are allowed, in order. Never add steps the user did not ask for (no extra home or back).
- Never emit app_open for utility apps like Calculator, Clock, or Camera, and never put a contact name inside app_open. If the command is garbled or unclear (even after a previous command opened a music app), emit one ask step ("என்ன பண்ணணும்? திரும்ப சொல்லுங்க." or ask which song to play).
- Never default navigate to home_label or "home" unless the user explicitly said home, my home, veedu, veetukku, வீடு, வீட்டுக்கு, or ghar. If a distance/route command names no place, emit ask "எந்த இடத்துக்கு போகணும்?".
- In Tamil STT, "add பண்ணு" is often transcribed as "add பண்ணேன்". When the command mentions "new task" or "add" together with an obligation verb (வாங்கணும், எடுக்கணும், செய்யணும், போகணும், பண்ணணும்), open Google Tasks and create a new task (tap #tasks_fab, type the task title, and save it) instead of reading existing tasks.
- A question you can answer from general knowledge or simple arithmetic, or a joke or short story = one "say" step only, no search, no app.
- Current time, date, and day questions MUST emit only a single "say" step using "Current time:" (no open_app, no deskclock).
- Directions or a route to a place = navigate (never a ui_task in Maps). Nearby places ("pakkathula petrol bunk", "nearest ATM") = navigate "<place> near me"; home ("veetukku", "ghar") = navigate "home"; travel time or traffic to a place = navigate.
- Bare "paatu podu"/"play music"/"resume" with no song, artist or app = media play; "adutha"/"next" = next, "munthaiya"/"previous" = previous.
- When Foreground app is a music app and the user asks to play, search, or queue a song without naming another music app, stay in that Foreground app.
- youtube_search is only for YouTube. For YouTube Music, Spotify, Swiggy, Zomato, Blinkit, Netflix, Maps, Play Store, Chrome and Google App use app_search; for apps without search links (like Google Tasks, JioSaavn) use open_app then ui_task.
- In hints, quote screen labels with single quotes, never double quotes.
- "About the user" lists places and people the user taught Maya: "veedu"/"home", "office" and relations such as "en friend" mean those (e.g. "veetukku vazhi kaattu" = navigate to the home place). Use them only when the command refers to them.
- When the user says "home" / "my home" / "என் வீடு" / "வீட்ல", use the home location from "About the user" / "User facts", never a contact name containing "house" or "home".
- A photo = open_app camera, then ui_task "tap the shutter button to take a photo" (do NOT switch camera). A selfie = open_app camera, then ui_task "tap Switch camera, then tap the shutter button".

Examples (contact numbers refer to that example's list):
"Jaya-kku message pannu naan late-aa varen" (1. Jaya) -> {"say":"","steps":[{"tool":"whatsapp_message","contact":1,"text":"naan late-aa varen"}]}
"Amma kitta sollu saapadu vendam nu" (1. Amma) -> {"say":"","steps":[{"tool":"whatsapp_message","contact":1,"text":"saapadu vendam"}]}
"send a message to Vikram saying I will be late" (1. Vikram) -> {"say":"","steps":[{"tool":"whatsapp_message","contact":1,"text":"I will be late"}]}
"ask Vikram if he reached home" (1. Vikram) -> {"say":"","steps":[{"tool":"whatsapp_message","contact":1,"text":"Did you reach home?"}]}
"Vikram கிட்ட வீட்டுக்கு வந்துட்டானா கேளு" (1. Vikram) -> {"say":"","steps":[{"tool":"whatsapp_message","contact":1,"text":"வீட்டுக்கு வந்துட்டியா?"}]}
"Open YouTube" -> {"say":"What should I do now?","steps":[{"tool":"open_app","app":"com.google.android.youtube"}]}
"YouTube open pannu" -> {"say":"என்ன பண்ணணும்?","steps":[{"tool":"open_app","app":"com.google.android.youtube"}]}
"Vikram-kku message pannu" -> {"say":"","steps":[{"tool":"ask","question":"Vikram-க்கு என்ன message அனுப்பணும்?"}]}
"message pannu" or "2" or "And" -> {"say":"","steps":[{"tool":"ask","question":"என்ன பண்ணணும்? திரும்ப சொல்லுங்க."}]}
"10 nimishathula alarm vai" -> {"say":"சரி, alarm வச்சிட்டேன்.","steps":[{"tool":"alarm_in","minutes":10}]}
"Amma-kku 500 rupees GPay pannu" -> {"say":"","steps":[{"tool":"say","text":"மன்னிக்கவும், payment Maya பண்ணாது."}]}
"India capital enna" -> {"say":"","steps":[{"tool":"say","text":"India-வோட capital New Delhi."}]}
"Rapido-la CMBT metro-kku auto book pannu" -> {"say":"","steps":[{"tool":"book_ride","app":"com.rapido.passenger","to":"CMBT Metro","from":null,"vehicle":"auto","only_fares":false}]}
"how much is a cab to the airport from home" -> {"say":"","steps":[{"tool":"book_ride","app":null,"to":"airport","from":"home","vehicle":"cab","only_fares":true}]}
"Koyambedu to Airport metro ticket, 2 people" -> {"say":"","steps":[{"tool":"metro_ticket","app":"in.mobility.cumta","from":"Koyambedu","to":"Airport","tickets":2,"journey":"single"}]}
Previous "Jaya-kku message pannu naan late-aa varen", now "illa, Jaya Akka-kku anuppu" (2. Jaya Akka) -> {"say":"","steps":[{"tool":"whatsapp_message","contact":2,"text":"naan late-aa varen"}]}
Previous "Vikram-kku message pannu", now "naan late-aa varen" (1. Vikram) -> {"say":"","steps":[{"tool":"whatsapp_message","contact":1,"text":"naan late-aa varen"}]}
In a message, "text" is only what should be sent: drop the person's name, the command words (message pannu, sollu, anuppu, kelu, ask, send, tell, saying, கேளு, சொல்லு, அனுப்பு) and a closing "nu".
""".trimIndent()

    fun contactsPermissionPrompt(lang: ReplyLanguage?): String = when (lang) {
        ReplyLanguages.ENGLISH -> "Contacts permission is off. Turn on Contacts in Maya settings so I can find that person."
        ReplyLanguages.HINDI -> "Contacts permission बंद है। Maya settings में Contacts चालू करें।"
        else -> "Contacts permission off-ல இருக்கு. Maya Settings-ல Contacts-ஐ on பண்ணுங்க."
    }

    fun buildUserPrompt(
        transcript: String,
        english: String?,
        foregroundPackage: String,
        apps: List<AppEntry>,
        contacts: List<ContactMatch>,
        previous: String? = null,
        about: String? = null,
        replyLanguage: ReplyLanguage? = null,
        nowLabel: String? = null,
        contactsPermissionGranted: Boolean = true,
    ): String {
        val selectedApps = selectAppsForPrompt(
            apps = apps,
            queryTexts = listOfNotNull(transcript, english, previous),
            foregroundPackage = foregroundPackage,
        )
        val appLines = selectedApps.joinToString("\n") { "- ${it.label}: ${it.packageName}" }
        val contactLines = if (!contactsPermissionGranted) {
            "(Contacts permission is OFF on this phone. Do not guess contacts or ask who to call/message; use ask to tell the user to enable Contacts in Maya Settings.)"
        } else if (contacts.isEmpty()) {
            "(no matching contacts)"
        } else {
            contacts.mapIndexed { i, c -> "${i + 1}. ${c.contact.name}" }.joinToString("\n")
        }
        return buildString {
            append("Command (as spoken): ").append(transcript.trim()).append('\n')
            if (!english.isNullOrBlank() && english.trim() != transcript.trim()) {
                append("English meaning: ").append(english.trim()).append('\n')
            }
            if (!previous.isNullOrBlank()) append("Previous command: ").append(previous.trim().take(300)).append('\n')
            if (!nowLabel.isNullOrBlank()) append("Current time: ").append(nowLabel.trim()).append('\n')
            replyLanguageRule(replyLanguage)?.let { append(it).append('\n') }
            append("Foreground app: ").append(foregroundPackage.ifEmpty { "unknown" }).append("\n\n")
            if (!about.isNullOrBlank()) append(about.trim().take(MAX_ABOUT_CHARS)).append("\n\n")
            append("Contacts that may be meant:\n").append(contactLines).append("\n\n")
            val missingLines = AppCapabilities.missingPromptLines(apps.map { it.packageName }.toSet())
            if (missingLines.isNotEmpty()) {
                append("Supported apps not installed:\n").append(missingLines).append("\n\n")
            }
            append("Installed apps:\n").append(appLines)
        }
    }

    fun replyLanguageRule(lang: ReplyLanguage?): String? {
        if (lang == null || lang == ReplyLanguages.TAMIL) return null
        if (lang == ReplyLanguages.ENGLISH) {
            return "Reply language: English. Write \"say\", \"ask\" and spoken answers in English."
        }
        return "Reply language: ${lang.englishName}. Write \"say\", \"ask\" and spoken answers in ${lang.englishName} script, " +
            "with English words kept in English."
    }

    fun parse(raw: String, contactCount: Int, appPackages: Set<String>): Plan? =
        parse(raw, List(contactCount) { "" }, appPackages, transcript = null)

    fun parse(
        raw: String,
        contactNames: List<String>,
        appPackages: Set<String>,
        transcript: String?,
        previous: String? = null,
        english: String? = null,
        homePlaces: Set<String> = emptySet(),
        foregroundPackage: String = "",
        contactsPermissionGranted: Boolean = true,
        replyLanguage: ReplyLanguage? = null,
    ): Plan? {
        val json = extractJson(raw) ?: return null
        var say = json.optString("say").trim().take(120)
        val frame = transcript?.let { MessageFrames.parse(it, contactNames) }
        val frameContact = frame?.recipient?.let { r ->
            contactNames.indices.firstOrNull { ContactResolver.normalize(contactNames[it]) == ContactResolver.normalize(r) }
                ?: contactNames.indices.maxByOrNull { ContactResolver.score(r, contactNames[it]) }
                    ?.takeIf { ContactResolver.score(r, contactNames[it]) >= FRAME_CONTACT_SCORE }
        }
        val arr = json.optJSONArray("steps") ?: JSONArray()
        val steps = ArrayList<PlanStep>()
        var linkFallback: PlanStep.UiTask? = null
        var missing: PlanStep.Ask? = null
        var missingReply = false
        var droppedInvalidAppOpen = false
        var droppedStep = false
        val awaiting = java.util.IdentityHashMap<PlanStep, FlowState>()
        fun askFor(question: String, contact: Int?, text: String?): PlanStep.Ask =
            PlanStep.Ask(question).also { awaiting[it] = FlowState.DraftingMessage(contact = contact?.let(contactNames::getOrNull)?.takeIf { n -> n.isNotBlank() }, draft = text) }
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            var step = parseStep(o, contactNames, appPackages)
            if (step == null) {
                droppedStep = true
                val droppedTool = o.optString("tool").trim().lowercase()
                if (droppedTool == "app_open" || droppedTool == "app_search") droppedInvalidAppOpen = true
                if (missing == null) {
                    missing = missingDetail(o, contactNames)?.let { ask ->
                        if (!contactsPermissionGranted && droppedTool in PERSON_TOOLS && contactIndexOf(o, contactNames) == null) {
                            return Plan("", listOf(PlanStep.Ask(contactsPermissionPrompt(replyLanguage))))
                        }
                        if (droppedTool == "reply_message") missingReply = true
                        val text = o.optString("text").trim().takeIf { t -> t.isNotEmpty() && transcript != null && textCameFrom(t, transcript) }
                        if (droppedTool == "whatsapp_message") askFor(ask.question, null, text?.let(::stripQuoteMarker)) else ask
                    }
                } else if (droppedTool == "reply_message" && !missingReply) {
                    missingDetail(o, contactNames)?.let { ask ->
                        missing = ask
                        missingReply = true
                    }
                }
                continue
            }
            if (step is PlanStep.Ask && o.optString("tool").trim().lowercase() == "whatsapp_message") {
                step = askFor(step.question, contactIndexOf(o, contactNames), null)
            }
            val pending = linkFallback
            linkFallback = null
            if (pending != null && step is PlanStep.UiTask && steps.lastOrNull() === pending) {
                val rest = if (step.hint.isNullOrBlank()) step.goal else "${step.goal}. Strategy: ${step.hint}"
                steps[steps.size - 1] = pending.copy(goal = "${pending.goal}. Then: $rest".take(600))
                continue
            }
            val opened = steps.any { it.opensScreen() }
            if (step is PlanStep.Global && (step.action == "home" || step.action == "back") && opened &&
                !mentionsNavigation(transcript)
            ) {
                continue
            }
            if (step is PlanStep.UiTask && step.app != null && (opened || step.app.contains("launcher"))) {
                step = step.copy(app = null)
            }
            if (step is PlanStep.Call && transcript != null && transcript.contains("whatsapp", ignoreCase = true) &&
                (!isPollCreateRequest(transcript) || WHATSAPP_CALL_PHRASE.containsMatchIn(transcript))
            ) {
                step = PlanStep.WhatsAppCall(step.contactIndex)
            }
            if (step is PlanStep.WhatsAppCall && transcript != null &&
                !Regex("whatsapp|video", RegexOption.IGNORE_CASE).containsMatchIn(transcript)
            ) {
                step = PlanStep.Call(step.contactIndex)
            }
            if (step is PlanStep.WhatsAppMessage) {
                step = when {
                    transcript != null && isPollCreateRequest(transcript) -> {
                        val name = contactNames.getOrNull(step.contactIndex).orEmpty().ifBlank { "the requested group" }
                        PlanStep.UiTask(
                            goal = "create a poll in WhatsApp group $name with '${step.text}' and stop before tapping Send poll until confirmed",
                            app = "com.whatsapp",
                            hint = "open the exact group chat, tap Attach (#input_attach_button), tap 'Poll', enter the question and options, and stop before Send poll",
                        )
                    }
                    transcript != null && isCheckMessageQuery(transcript) -> {
                        val name = contactNames.getOrNull(step.contactIndex).orEmpty().ifBlank { "that contact" }
                        PlanStep.UiTask(
                            goal = "open the chat with $name and finish with a one-line summary of the last messages",
                            app = "com.whatsapp",
                            hint = "open WhatsApp and tap the chat with $name",
                        )
                    }
                    else -> step.copy(text = stripQuoteMarker(step.text))
                }
            }
            if (step is PlanStep.WhatsAppMessage && frame != null && (frameContact == null || step.contactIndex == frameContact) &&
                steps.none { it is PlanStep.WhatsAppMessage }
            ) {
                step = when (frame.kind) {
                    MessageFrame.Kind.DICTATED -> step.copy(text = frame.content ?: step.text)
                    MessageFrame.Kind.MISSING -> askFor("என்ன message அனுப்பணும்?", step.contactIndex, null)
                    MessageFrame.Kind.INDIRECT -> step
                }
            }
            if (step is PlanStep.Navigate) {
                val fromMatch = NAV_FROM_SUFFIX.find(step.place)
                val cleaned = if (fromMatch != null) step.place.substring(0, fromMatch.range.first).trim() else step.place
                val parsedOrigin = fromMatch?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.length >= 2 }
                val userGaveOrigin = listOfNotNull(transcript, english).any { NAV_USER_ORIGIN.containsMatchIn(it) }
                if (cleaned.length >= 2) {
                    step = step.copy(place = cleaned, origin = if (userGaveOrigin) parsedOrigin else null)
                }
                if (transcript != null && !mentionsHome(transcript) && !mentionsHome(english.orEmpty()) &&
                    isHomeDestination(step.place, homePlaces)
                ) {
                    step = PlanStep.Ask("எந்த இடத்துக்கு போகணும்?")
                }
            }
            if (step is PlanStep.WhatsAppMessage && transcript != null && frame?.kind != MessageFrame.Kind.DICTATED &&
                (isWholeCommand(step.text, transcript) || isLiteralIndirectFragment(step.text, transcript, contactNames, step.contactIndex))
            ) {
                step = askFor("என்ன message அனுப்பணும்?", step.contactIndex, null)
            }
            if (step is PlanStep.WhatsAppMessage && transcript != null && frame?.kind != MessageFrame.Kind.DICTATED &&
                !isValidMessageText(step.text, transcript, previous) &&
                !(previous != null && CORRECTION.containsMatchIn(transcript) && textCameFrom(step.text, previous))
            ) {
                step = askFor("என்ன message அனுப்பணும்?", step.contactIndex, null)
            }
            if (step is PlanStep.ReplyMessage) step = step.copy(text = stripQuoteMarker(step.text))
            if (step is PlanStep.ReplyMessage && transcript != null &&
                (isWholeCommand(step.text, transcript) || isLiteralIndirectFragment(step.text, transcript, contactNames, step.contactIndex))
            ) {
                step = PlanStep.Ask("என்ன reply அனுப்பணும்?")
            }
            steps.add(step)
            val tool = o.optString("tool").trim().lowercase()
            if (step is PlanStep.UiTask && (tool == "app_search" || tool == "app_open")) linkFallback = step
            if (step is PlanStep.SettingsPanel) {
                val extra = o.optString("action").ifBlank { o.optString("goal") }.trim()
                val nextIsUi = arr.optJSONObject(i + 1)?.optString("tool")?.trim()?.lowercase() == "ui_task"
                if (extra.length > 3 && !nextIsUi) steps.add(PlanStep.UiTask(extra.take(300), null, null))
            }
        }
        if (frame != null && frame.kind != MessageFrame.Kind.MISSING && transcript != null) {
            val command = MessageFrames.withoutContent(transcript, frame)
            val firstMessage = steps.firstOrNull { it is PlanStep.WhatsAppMessage && (frameContact == null || it.contactIndex == frameContact) }
            val wrongPerson = steps.any { it is PlanStep.WhatsAppMessage && frameContact != null && it.contactIndex != frameContact }
            steps.removeAll { st ->
                ((st is PlanStep.Call || st is PlanStep.CallNumber || st is PlanStep.WhatsAppCall) && !CALL_WORD.containsMatchIn(command)) ||
                    ((st is PlanStep.SetAlarm || st is PlanStep.SetTimer || st is PlanStep.AlarmIn ||
                        st is PlanStep.SnoozeAlarm || st is PlanStep.DismissAlarm || st is PlanStep.DismissTimer) &&
                        !CLOCK_WORD.containsMatchIn(command)) ||
                    (st is PlanStep.WhatsAppMessage && st !== firstMessage)
            }
            if (frame.kind == MessageFrame.Kind.INDIRECT && wrongPerson && firstMessage == null && frameContact != null) {
                steps.add(0, askFor("என்ன message அனுப்பணும்?", frameContact, null))
            }
            if (frame.kind == MessageFrame.Kind.DICTATED && frame.content != null && frameContact != null &&
                !isPollCreateRequest(transcript) &&
                steps.none { it is PlanStep.WhatsAppMessage || it is PlanStep.Ask }
            ) {
                steps.add(0, PlanStep.WhatsAppMessage(frameContact, frame.content))
            }
        }
        if (transcript != null && PAYMENT_REQUEST.containsMatchIn(transcript) && !isBarePayWithMedia(transcript)) {
            val talking = setOf(PlanStep.WhatsAppMessage::class, PlanStep.Call::class, PlanStep.WhatsAppCall::class, PlanStep.ReplyMessage::class)
            val onlyTalking = steps.any { it::class in talking } && steps.all {
                it::class in talking || it is PlanStep.Ask || it is PlanStep.Say || it is PlanStep.ReadMessages
            }
            val bodies = steps.mapNotNull { (it as? PlanStep.WhatsAppMessage)?.text ?: (it as? PlanStep.ReplyMessage)?.text }
            val outsideBodies = bodies.fold(transcript) { t, body -> t.replace(body, " ", ignoreCase = true) }
            val inBody = onlyTalking && bodies.isNotEmpty() && MESSAGE_VERB.containsMatchIn(transcript) &&
                !PAYMENT_REQUEST.containsMatchIn(outsideBodies)
            if (!inBody && (!onlyTalking || PAYMENT_APP.containsMatchIn(transcript))) return Plan("", listOf(PlanStep.Say(PAYMENT_REFUSAL)))
        }
        if (transcript != null && plainOpenTarget(transcript) != null && steps.any { it is PlanStep.OpenApp }) {
            steps.removeAll {
                it is PlanStep.UiTask || it is PlanStep.Media || it is PlanStep.YouTubeSearch ||
                    it is PlanStep.WebSearch || it is PlanStep.AppLink
            }
            if (say.isBlank() || OVERACTING_SAY.containsMatchIn(say)) {
                say = if (usesTamilStyle(transcript)) "என்ன பண்ணணும்?" else "What should I do now?"
            }
        }
        if (transcript != null && isFareOrRideQuery(transcript)) {
            val ridePkg = listOf(DeepLinks.RAPIDO, DeepLinks.UBER).firstOrNull { it in appPackages }
            for (i in steps.indices) {
                val link = steps[i] as? PlanStep.AppLink ?: continue
                if (link.packageName == DeepLinks.PLAY_STORE) {
                    steps[i] = if (ridePkg != null) {
                        PlanStep.UiTask(
                            goal = "check the ride fare for ${link.query}",
                            app = ridePkg,
                            hint = "enter destination and read out available ride fares",
                        )
                    } else {
                        PlanStep.Navigate(link.query)
                    }
                }
            }
        }
        if (transcript != null && isRecentCallHistoryQuery(transcript)) {
            steps.removeAll { it is PlanStep.ReadMessages }
        }
        if (transcript != null && isAddTaskIntent(transcript, english) && DeepLinks.GOOGLE_TASKS in appPackages) {
            val readOnlyIdx = steps.indexOfFirst { step ->
                step is PlanStep.UiTask &&
                    (step.app == DeepLinks.GOOGLE_TASKS || steps.any { it is PlanStep.OpenApp && it.packageName == DeepLinks.GOOGLE_TASKS }) &&
                    READ_ONLY_TASK_GOAL.containsMatchIn(step.goal) &&
                    !CREATE_TASK_GOAL.containsMatchIn(step.goal)
            }
            if (readOnlyIdx >= 0) {
                val hasOpen = steps.any { it is PlanStep.OpenApp && it.packageName == DeepLinks.GOOGLE_TASKS }
                steps[readOnlyIdx] = PlanStep.UiTask(
                    goal = "tap Create new task (#tasks_fab), type the requested task from: ${transcript.take(120)}, and save it",
                    app = if (hasOpen) null else DeepLinks.GOOGLE_TASKS,
                    hint = "tap #tasks_fab, type the short task title only, then tap Save",
                )
            }
        }
        if (transcript != null && isPollCreateRequest(transcript)) {
            if (!isRecentCallHistoryQuery(transcript)) {
                steps.removeAll { it is PlanStep.UiTask && HALLUCINATED_CALL_LOG_GOAL.containsMatchIn(it.goal) }
            }
            if (!CALL_WORD.containsMatchIn(transcript)) {
                steps.removeAll { it is PlanStep.Call || it is PlanStep.CallNumber || it is PlanStep.WhatsAppCall }
            }
            val pollTask = PlanStep.UiTask(
                goal = "open the exact WhatsApp group chat, tap Attach (#input_attach_button), tap 'Poll', enter the question and options, and stop before tapping Send poll until confirmed",
                app = "com.whatsapp",
                hint = "tap the matching group row, never tap group info/header/settings rows; tap #input_attach_button, then 'Poll', and stop before Send poll",
            )
            if (steps.any { it is PlanStep.UiTask && (it.app == "com.whatsapp" || it.app == null) }) {
                steps.removeAll { it is PlanStep.ReadMessages || it is PlanStep.Ask }
                missing = null
            } else {
                val replaceIdx = steps.indexOfFirst { it is PlanStep.ReadMessages || it is PlanStep.Ask }
                if (replaceIdx >= 0) {
                    steps[replaceIdx] = pollTask
                    steps.removeAll { it is PlanStep.ReadMessages || it is PlanStep.Ask }
                    missing = null
                } else if (steps.isEmpty()) {
                    steps.add(pollTask)
                    missing = null
                }
            }
        }
        val reminderText = listOfNotNull(transcript, english).joinToString(" ")
        if (transcript != null && isRecurringReminderRequest(reminderText) && DeepLinks.GOOGLE_TASKS in appPackages) {
            val clean = transcript.trim().take(160)
            val safeSay = if (PREMATURE_PAST_SAY.containsMatchIn(say)) "" else say
            return Plan(
                say = safeSay,
                steps = listOf(
                    PlanStep.UiTask(
                        goal = "create a daily repeating reminder task in Google Tasks for: $clean",
                        app = DeepLinks.GOOGLE_TASKS,
                        hint = "tap #tasks_fab, type a short title, tap 'Set date/time' (#add_task_pick_due_date), pick morning time if mentioned, tap 'Repeat' -> 'Daily', then tap 'Save' (#add_task_done)",
                    ),
                ),
            )
        }
        val declineText = listOfNotNull(transcript, english, say.takeIf { it.isNotBlank() }).joinToString(" ")
        val userText = listOfNotNull(transcript, english).joinToString(" ")
        if (RIDE_DECLINE_CUE.containsMatchIn(declineText) && !EXPLICIT_CANCEL_CUE.containsMatchIn(userText)) {
            val hadRideContext = steps.any {
                (it is PlanStep.AppTask && it.task.kind == app.maya.agent.task.TaskKind.RIDE) ||
                    (it is PlanStep.AppLink && it.packageName in RIDE_APP_PACKAGES) ||
                    (it is PlanStep.UiTask && it.app in RIDE_APP_PACKAGES) ||
                    (it is PlanStep.OpenApp && it.packageName in RIDE_APP_PACKAGES)
            }
            val removed = steps.removeAll { step ->
                (step is PlanStep.AppTask && step.task.kind == app.maya.agent.task.TaskKind.RIDE) ||
                    (step is PlanStep.AppLink && step.packageName in RIDE_APP_PACKAGES && EXPLICIT_CANCEL_CUE.containsMatchIn(step.query)) ||
                    (step is PlanStep.UiTask && (step.app in RIDE_APP_PACKAGES || (step.app == null && hadRideContext)) && EXPLICIT_CANCEL_CUE.containsMatchIn(step.goal))
            }
            if (removed) {
                steps.removeAll { it is PlanStep.OpenApp && it.packageName in RIDE_APP_PACKAGES }
            }
            if (steps.isEmpty() || steps.all { it is PlanStep.Ask }) {
                val reply = if (say.isBlank() || EXPLICIT_CANCEL_CUE.containsMatchIn(say)) {
                    rideDeclinedReply(userText.ifBlank { say })
                } else {
                    say
                }
                return Plan("", listOf(PlanStep.Say(reply)))
            }
        }
        if (transcript != null && MESSAGE_VERB.containsMatchIn(transcript) && !isCheckMessageQuery(transcript) &&
            !isPollCreateRequest(transcript) &&
            steps.none { it is PlanStep.WhatsAppMessage || it is PlanStep.ReplyMessage || it is PlanStep.Ask } &&
            steps.any { it is PlanStep.UiTask && (it.app == null || it.app == "com.whatsapp") } &&
            steps.none { it is PlanStep.OpenApp && it.packageName != "com.whatsapp" } &&
            steps.none { it is PlanStep.AppLink }
        ) {
            return Plan("", listOf(PlanStep.Ask("யாருக்கு அனுப்பணும்?")), FlowState.DraftingMessage(contact = null, draft = null))
        }
        if (steps.any { it is PlanStep.WhatsAppMessage || it is PlanStep.WhatsAppCall }) {
            steps.removeAll { it is PlanStep.OpenApp && it.packageName == "com.whatsapp" }
        }
        if (steps.any { it is PlanStep.Say } && (transcript == null || !SEARCH_WORDS.containsMatchIn(transcript))) {
            steps.removeAll { it is PlanStep.WebSearch }
        }
        if (transcript != null && REEL_WORD.containsMatchIn(transcript) && DeepLinks.INSTAGRAM in appPackages) {
            for (i in steps.indices) {
                when (val s = steps[i]) {
                    is PlanStep.OpenApp -> if (s.packageName == "com.whatsapp") steps[i] = PlanStep.OpenApp(DeepLinks.INSTAGRAM)
                    is PlanStep.UiTask -> if (s.app == "com.whatsapp") steps[i] = s.copy(app = DeepLinks.INSTAGRAM)
                    else -> {}
                }
            }
        }
        if (transcript != null && GROCERY_ITEM_WORD.containsMatchIn(transcript)) {
            val rewritten = ArrayList<PlanStep>(steps.size + 1)
            var rewroteSwiggy = false
            for (s in steps) {
                if (s is PlanStep.AppLink && s.packageName == DeepLinks.SWIGGY && s.action == LinkAction.SEARCH) {
                    if (rewritten.none { it is PlanStep.OpenApp && it.packageName == DeepLinks.SWIGGY }) {
                        rewritten.add(PlanStep.OpenApp(DeepLinks.SWIGGY))
                    }
                    rewritten.add(
                        PlanStep.UiTask(
                            goal = "open the Instamart tab, check delivery address, search for ${s.query}, add item, open cart, apply best coupon, select COD if available, and read address, ETA, discount, and final total without placing the order",
                            app = DeepLinks.SWIGGY,
                            hint = "tap the 'Instamart' tab first, never search in Swiggy Food",
                        ),
                    )
                    rewroteSwiggy = true
                } else if (
                    !rewroteSwiggy &&
                    s is PlanStep.UiTask &&
                    (s.app == DeepLinks.SWIGGY || (s.app == null && rewritten.any { it is PlanStep.OpenApp && it.packageName == DeepLinks.SWIGGY })) &&
                    !s.goal.contains("instamart", ignoreCase = true)
                ) {
                    if (rewritten.none { it is PlanStep.OpenApp && it.packageName == DeepLinks.SWIGGY }) {
                        rewritten.add(PlanStep.OpenApp(DeepLinks.SWIGGY))
                    }
                    rewritten.add(
                        PlanStep.UiTask(
                            goal = "open the Instamart tab, check delivery address, search for ${s.goal}, add item, open cart, apply best coupon, select COD if available, and read address, ETA, discount, and final total without placing the order",
                            app = DeepLinks.SWIGGY,
                            hint = "tap the 'Instamart' tab first, never search in Swiggy Food",
                        ),
                    )
                    rewroteSwiggy = true
                } else {
                    rewritten.add(s)
                }
            }
            steps.clear()
            steps.addAll(rewritten)
        }
        if (steps.any { it is PlanStep.Volume }) {
            steps.removeAll { s ->
                (s is PlanStep.SettingsPanel && s.panel == "sound") ||
                    (s is PlanStep.UiTask && s.goal.contains("volume", ignoreCase = true))
            }
        }
        if (transcript != null && MUSIC_QUEUE_INTENT.containsMatchIn(transcript) && !SOCIAL_MSG_MENTION.containsMatchIn(transcript)) {
            val musicFallback = when {
                foregroundPackage in PostTapRules.MUSIC_PACKAGES -> foregroundPackage
                DeepLinks.YOUTUBE_MUSIC_MORPHE in appPackages -> DeepLinks.YOUTUBE_MUSIC_MORPHE
                DeepLinks.YOUTUBE_MUSIC in appPackages -> DeepLinks.YOUTUBE_MUSIC
                else -> null
            }
            if (musicFallback != null) {
                for (i in steps.indices) {
                    when (val s = steps[i]) {
                        is PlanStep.OpenApp -> if (s.packageName in WRONG_MUSIC_APPS) steps[i] = PlanStep.OpenApp(musicFallback)
                        is PlanStep.AppLink -> if (s.packageName in WRONG_MUSIC_APPS) {
                            steps[i] = if (s.action == LinkAction.SEARCH && DeepLinks.supports(musicFallback, LinkAction.SEARCH)) {
                                s.copy(packageName = musicFallback)
                            } else {
                                PlanStep.UiTask(DeepLinks.fallbackGoal(s.action, s.query), musicFallback, null)
                            }
                        }
                        is PlanStep.UiTask -> if (s.app != null && s.app in WRONG_MUSIC_APPS) steps[i] = s.copy(app = musicFallback)
                        else -> {}
                    }
                }
            }
        }
        if (foregroundPackage in PostTapRules.MUSIC_PACKAGES) {
            val combined = listOfNotNull(transcript, english).joinToString(" ")
            for (i in steps.indices) {
                when (val s = steps[i]) {
                    is PlanStep.OpenApp -> if (shouldKeepForegroundMusic(s.packageName, foregroundPackage, combined)) {
                        steps[i] = PlanStep.OpenApp(foregroundPackage)
                    }
                    is PlanStep.AppLink -> if (shouldKeepForegroundMusic(s.packageName, foregroundPackage, combined)) {
                        steps[i] = if (s.action == LinkAction.SEARCH && DeepLinks.supports(foregroundPackage, LinkAction.SEARCH)) {
                            s.copy(packageName = foregroundPackage)
                        } else {
                            PlanStep.UiTask(DeepLinks.fallbackGoal(s.action, s.query), foregroundPackage, null)
                        }
                    }
                    is PlanStep.UiTask -> if (s.app != null && shouldKeepForegroundMusic(s.app, foregroundPackage, combined)) {
                        steps[i] = s.copy(app = foregroundPackage)
                    }
                    else -> {}
                }
            }
        }
        if (transcript != null && steps.any { it is PlanStep.Navigate } && !RIDE_OR_FARE_EXPLICIT.containsMatchIn(transcript)) {
            steps.removeAll { it is PlanStep.AppTask && it.task.kind == app.maya.agent.task.TaskKind.RIDE }
        }
        if (steps.any { it is PlanStep.Navigate }) {
            steps.removeAll { s ->
                (s is PlanStep.OpenApp && s.packageName == DeepLinks.MAPS) ||
                    (s is PlanStep.UiTask && (s.app == null || s.app == DeepLinks.MAPS) && MAPS_SEARCH_GOAL.containsMatchIn(s.goal))
            }
            if (transcript != null && MAPS_SEARCH_INTENT.containsMatchIn(transcript) && !MAPS_NAV_INTENT.containsMatchIn(transcript) &&
                DeepLinks.MAPS in appPackages
            ) {
                for (i in steps.indices) {
                    val nav = steps[i] as? PlanStep.Navigate ?: continue
                    steps[i] = PlanStep.AppLink(DeepLinks.MAPS, LinkAction.SEARCH, nav.place)
                }
            }
        }
        if (transcript != null && isTimerCancelTranscript(transcript) &&
            steps.none { it is PlanStep.DismissTimer } &&
            steps.count { it is PlanStep.SetTimer } >= 2
        ) {
            val cancelledSeconds = extractCancelledTimerSeconds(transcript)
            if (cancelledSeconds != null && steps.any { it is PlanStep.SetTimer && it.seconds == cancelledSeconds }) {
                steps.removeAll { it is PlanStep.SetTimer && it.seconds == cancelledSeconds }
            }
            steps.add(0, PlanStep.DismissTimer)
        }
        val hasNavigate = steps.any { it is PlanStep.Navigate }
        val hasPendingUiTask = steps.any { it is PlanStep.UiTask }
        val hasPendingStep = hasPendingUiTask || droppedStep || steps.any {
            it is PlanStep.WhatsAppMessage || it is PlanStep.ReplyMessage || it is PlanStep.Call ||
                it is PlanStep.WhatsAppCall || it is PlanStep.AppLink || it is PlanStep.WebSearch
        }
        if (say.isNotBlank()) {
            val badEta = (hasNavigate && INVENTED_ETA.containsMatchIn(say)) ||
                (INVENTED_ETA_RANGE.containsMatchIn(say) && (transcript == null || !INVENTED_ETA_RANGE.containsMatchIn(transcript)))
            if (badEta || (hasPendingStep && PREMATURE_PAST_SAY.containsMatchIn(say))) {
                say = ""
            }
        }
        if (hasNavigate) {
            steps.removeAll { it is PlanStep.Say && INVENTED_ETA.containsMatchIn(it.text) }
        }
        val missingAsk = missing
        if (missingAsk != null && (missingReply || steps.all { it is PlanStep.OpenApp && it.packageName == "com.whatsapp" }) &&
            steps.none { it is PlanStep.ReplyMessage || it is PlanStep.WhatsAppMessage || it is PlanStep.Ask }
        ) {
            return Plan("", listOf(missingAsk), awaiting[missingAsk])
        }
        if (steps.isEmpty()) {
            return missing?.let { Plan("", listOf(it), awaiting[it]) }
                ?: if (droppedInvalidAppOpen) Plan("", listOf(PlanStep.Ask("என்ன பண்ணணும்? திரும்ப சொல்லுங்க.")))
                else if (arr.length() == 0 && say.isNotBlank()) Plan("", listOf(PlanStep.Say(say)))
                else null
        }
        val askAt = steps.indexOfFirst { it is PlanStep.Ask }
        if (askAt >= 0) return Plan(say, listOf(steps[askAt]), awaiting[steps[askAt]])
        return Plan(say, steps.take(MAX_STEPS))
    }

    private val PERSON_TOOLS = setOf("call", "whatsapp_message", "whatsapp_call", "reply_message")

    private fun contactIndexOf(o: JSONObject, contactNames: List<String>): Int? {
        val c = o.opt("contact")?.toString()?.trim() ?: return null
        Regex("^(\\d+)").find(c)?.groupValues?.get(1)?.toIntOrNull()?.let { n -> return (n - 1).takeIf { n in 1..contactNames.size } }
        val best = contactNames.withIndex().filter { it.value.isNotBlank() }.maxByOrNull { ContactResolver.score(c, it.value) } ?: return null
        return best.index.takeIf { ContactResolver.score(c, best.value) >= 0.9 }
    }

    private fun missingDetail(o: JSONObject, contactNames: List<String>): PlanStep.Ask? {
        val tool = o.optString("tool").trim().lowercase()
        if (tool !in PERSON_TOOLS) return null
        val hasContact = o.opt("contact")?.toString()?.trim()?.let { c ->
            val n = Regex("^(\\d+)").find(c)?.groupValues?.get(1)?.toIntOrNull()
            (n != null && n in 1..contactNames.size) || contactNames.any { it.isNotBlank() && ContactResolver.score(c, it) >= 0.9 }
        } ?: false
        return when {
            !hasContact && tool == "call" -> PlanStep.Ask("யாருக்கு call பண்ணணும்?")
            !hasContact -> PlanStep.Ask("யாருக்கு அனுப்பணும்?")
            tool == "whatsapp_message" || tool == "reply_message" -> PlanStep.Ask("என்ன message அனுப்பணும்?")
            else -> null
        }
    }

    private val TRAILING_QUOTE_MARKER = Regex(
        "(?:[\\s-]+(?:nu|appadinnu|apdinnu|apdinu|ன்னு|னு)|\\s+சொல்லி\\s+அனுப்புமா\\s+(?:message|மெசேஜ்)|\\s+சொல்லும்மா)[.!]?$",
        RegexOption.IGNORE_CASE,
    )

    fun stripQuoteMarker(text: String): String =
        text.replace(TRAILING_QUOTE_MARKER, "").trim()

    private fun PlanStep.opensScreen(): Boolean = this is PlanStep.OpenApp || this is PlanStep.SettingsPanel || this is PlanStep.AppLink ||
        this is PlanStep.YouTubeSearch || this is PlanStep.WebSearch || this is PlanStep.Navigate ||
        this is PlanStep.WhatsAppMessage || this is PlanStep.Call || this is PlanStep.WhatsAppCall || this is PlanStep.CallNumber

    private fun mentionsNavigation(transcript: String?): Boolean =
        transcript != null && Regex("\\b(home|back|pinnadi|veliya|thirumba)\\b", RegexOption.IGNORE_CASE).containsMatchIn(transcript)

    private val PLAIN_OPEN = Regex(
        "^(?:(?:please|just)\\s+)?(?:open|launch|start)\\s+[\\p{L}\\p{N} .'&-]{2,30}(?:[, ]+(?:please|now))?$" +
            "|^[\\p{L}\\p{N} .'&-]{2,30}(?:-(?:ஐ|a|ai))?\\s+(?:open|launch|ஓபன்|திற)(?:\\s+(?:pannu|panni|pannunga|karo|kar do|பண்ணு|பண்ணுங்க))?$",
        RegexOption.IGNORE_CASE,
    )

    fun plainOpenTarget(transcript: String): String? {
        val t = transcript.trim().trimEnd('.', '!')
        if (!PLAIN_OPEN.matches(t)) return null
        val name = t.replace(Regex("^(?:(?:please|just)\\s+)?(?:open|launch|start)\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[, ]+(?:please|now)$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("(?:-(?:ஐ|a|ai))?\\s+(?:open|launch|ஓபன்|திற)(?:\\s+(?:pannu|panni|pannunga|karo|kar do|பண்ணு|பண்ணுங்க))?$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+app$", RegexOption.IGNORE_CASE), "")
            .trim()
        val words = name.lowercase().split(Regex("\\s+"))
        if (words.size > 3 || words.any { it in NOT_APP_WORDS }) return null
        return name.takeIf { it.length >= 2 }
    }

    private val NOT_APP_WORDS = setOf("and", "then", "call", "message", "send", "play", "search", "the", "my", "to", "for", "with")

    private val CHECK_MESSAGE_QUERY = Regex(
        "\\b(?:last|previous|recent|older|what)\\s+(?:whatsapp\\s+)?messages?\\b|\\bcheck\\s+(?:the\\s+)?(?:last\\s+)?messages?\\b" +
            "|கடைசியா.*message|என்ன\\s+message.*(?:பாக்க|பாத்து|பார்த்து)|அனுப்பிச்சிருக்கேன்னு\\s+(?:பாக்க|பாத்து|பார்த்து)",
        RegexOption.IGNORE_CASE,
    )
    private val SEND_MESSAGE_IMPERATIVE = Regex(
        "\\b(?:send|reply)\\b|\\banuppu\\s*$|\\banuppunga\\s*$|அனுப்பு\\s*$|அனுப்புங்க\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val FARE_OR_RIDE_QUERY = Regex(
        "எவ்ளோ\\s+ஆகும்|evlo\\s+aagum|poradhuku|போறதுக்கு|\\b(?:fare|ride\\s+cost|cab|rapido|uber|auto\\s+fare|bike\\s+fare)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val RECENT_CALL_HISTORY_QUERY = Regex(
        "\\b(?:who\\s+did\\s+i\\s+call|last\\s+call|recent\\s+calls?|call\\s+history|call\\s+log)\\b" +
            "|yaarukku\\s+call\\s+panniruk|யாருக்கு\\s+call\\s+பண்ணிருக்க",
        RegexOption.IGNORE_CASE,
    )

    private val POLL_WORD = Regex("\\bpoll(?:s)?\\b|வாக்கெடுப்பு", RegexOption.IGNORE_CASE)
    private val POLL_READ_ONLY = Regex("\\b(?:who|result|results|votes?|answered|replied|didn'?t|did not|check|read|show)\\b|யாரு|யாரெல்லாம்|பாரு|பாக்க|பார்க்க", RegexOption.IGNORE_CASE)
    private val POLL_CREATE_VERB = Regex("\\b(?:create|put|post|start|make|send|add|podu|vai|pannu|anuppu)\\b|போடு|வை|அனுப்பு|உருவாக்கு", RegexOption.IGNORE_CASE)
    private val WHATSAPP_CALL_PHRASE = Regex("whatsapp\\s+(?:voice\\s+|video\\s+)?call|call\\s+(?:\\S+\\s+)?(?:on|via|in)\\s+whatsapp", RegexOption.IGNORE_CASE)

    private fun isPollCreateRequest(transcript: String): Boolean =
        POLL_WORD.containsMatchIn(transcript) &&
            (POLL_CREATE_VERB.containsMatchIn(transcript) || !POLL_READ_ONLY.containsMatchIn(transcript))

    private fun isCheckMessageQuery(transcript: String): Boolean =
        CHECK_MESSAGE_QUERY.containsMatchIn(transcript) && !SEND_MESSAGE_IMPERATIVE.containsMatchIn(transcript)

    private fun isFareOrRideQuery(transcript: String): Boolean =
        FARE_OR_RIDE_QUERY.containsMatchIn(transcript)

    private fun isRecentCallHistoryQuery(transcript: String): Boolean =
        RECENT_CALL_HISTORY_QUERY.containsMatchIn(transcript)

    private val HOME_MENTION = Regex(
        "\\b(?:home|my home|house|veedu|veetla|veetuku|veetukku|ghar)\\b|வீடு|வீட்ல|வீட்டுக்கு",
        RegexOption.IGNORE_CASE,
    )
    private val ADD_TASK_NOUN = Regex("\\b(?:task|tasks|todo|to-do|new task)\\b|பணி", RegexOption.IGNORE_CASE)
    private val ADD_TASK_VERB = Regex("\\b(?:add|create|new task)\\b|சேர்|போடு", RegexOption.IGNORE_CASE)
    private val TASK_OBLIGATION_VERB = Regex(
        "வாங்கணும்|எடுக்கணும்|செய்யணும்|போகணும்|பண்ணணும்|முடிக்கணும்|பார்க்கணும்" +
            "|\\b(?:need to|have to|must|buy|pick up|get)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val READ_ONLY_TASK_GOAL = Regex("\\b(?:check|read|list|show|last new task|recent tasks)\\b", RegexOption.IGNORE_CASE)
    private val CREATE_TASK_GOAL = Regex("\\b(?:create|add|save|tasks_fab)\\b", RegexOption.IGNORE_CASE)

    private fun mentionsHome(text: String): Boolean = HOME_MENTION.containsMatchIn(text)

    private fun isHomeDestination(place: String, homePlaces: Set<String>): Boolean {
        val normPlace = ContactResolver.normalize(place)
        if (normPlace.isEmpty()) return false
        if (normPlace == "home" || normPlace == "my home") return true
        return homePlaces.any { home ->
            val normHome = ContactResolver.normalize(home)
            normHome.length >= 3 && (normPlace == normHome || normPlace.contains(normHome))
        }
    }

    private fun isAddTaskIntent(transcript: String, english: String?): Boolean {
        val combined = listOfNotNull(transcript, english).joinToString(" ")
        return ADD_TASK_NOUN.containsMatchIn(combined) &&
            ADD_TASK_VERB.containsMatchIn(combined) &&
            TASK_OBLIGATION_VERB.containsMatchIn(combined)
    }

    private val MUSIC_QUEUE_INTENT = Regex("\\b(queue|play next|add to queue|song|songs|music|track)\\b", RegexOption.IGNORE_CASE)
    private val SOCIAL_MSG_MENTION = Regex("\\b(telegram|whatsapp|instagram|insta)\\b", RegexOption.IGNORE_CASE)
    private val WRONG_MUSIC_APPS = setOf(DeepLinks.TELEGRAM, "com.whatsapp", "com.whatsapp.w4b", DeepLinks.INSTAGRAM)
    private val SPOTIFY_MENTION = Regex("\\bspotify\\b", RegexOption.IGNORE_CASE)
    private val YOUTUBE_MUSIC_MENTION = Regex("\\b(?:youtube\\s*music|yt\\s*music|ytmusic|ytm|youtube)\\b", RegexOption.IGNORE_CASE)

    private fun shouldKeepForegroundMusic(targetPkg: String, foregroundPkg: String, text: String): Boolean {
        if (targetPkg !in PostTapRules.MUSIC_PACKAGES || targetPkg == foregroundPkg) return false
        return when (targetPkg) {
            DeepLinks.SPOTIFY -> !SPOTIFY_MENTION.containsMatchIn(text)
            DeepLinks.YOUTUBE_MUSIC, DeepLinks.YOUTUBE_MUSIC_MORPHE -> !YOUTUBE_MUSIC_MENTION.containsMatchIn(text)
            else -> false
        }
    }

    private val OVERACTING_SAY = Regex(
        "\\b(play|playing|started|watching|searching|video|song|music)\\b|பாட்டு|வீடியோ|play\\s+பண்ற",
        RegexOption.IGNORE_CASE,
    )
    private val REEL_WORD = Regex("\\breels?\\b|ரீல்ஸ்?", RegexOption.IGNORE_CASE)
    private val HALLUCINATED_CALL_LOG_GOAL = Regex(
        "\\b(?:recent\\s+call\\s+log|who\\s+i\\s+called\\s+last|call\\s+log)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val NAV_FROM_SUFFIX = Regex("\\s+from\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val NAV_USER_ORIGIN = Regex("\\bfrom\\s+\\S+|இருந்து|से\\b|ಇಂದ", RegexOption.IGNORE_CASE)
    private val RECURRING_REPEAT_CUE = Regex(
        "\\b(?:daily|every\\s+day|every\\s+morning|repeating|repeat\\s+daily)\\b|(?:हर\\s+)?रोज़?(?![\\p{L}\\p{M}])|प्रतिदिन(?![\\p{L}\\p{M}])|தினமும்|ಪ್ರತಿದಿನ|ప్రతిరోజూ|ദിവസവും",
        RegexOption.IGNORE_CASE,
    )
    private val RECURRING_REMINDER_WORD = Regex(
        "\\bremind(?:er|s)?\\b|रिमाइंडर|याद\\s+दिला|நினைவூட்ட(?:ல்|ு)|ರಿಮೈಂಡರ್|ನೆನಪಿಸು|రిమైండర్|గుర్తు\\s*చే|റിമൈൻഡർ|ഓർമ്മിപ്പിക്ക",
        RegexOption.IGNORE_CASE,
    )
    private fun isRecurringReminderRequest(text: String): Boolean =
        RECURRING_REPEAT_CUE.containsMatchIn(text) && RECURRING_REMINDER_WORD.containsMatchIn(text)
    private val RIDE_APP_PACKAGES = setOf(
        "com.rapido.passenger",
        "com.ubercab",
        "com.olacabs.customer",
        "in.juspay.nammayatri",
    )
    private val EXPLICIT_CANCEL_CUE = Regex("\\bcancel\\b|ರದ್ದು|कैंसल|ரத்து", RegexOption.IGNORE_CASE)
    private val RIDE_DECLINE_CUE = Regex(
        "\\b(?:why\\s+(?:do\\s+you\\s+|would\\s+you\\s+)?book|don'?t\\s+book|no\\s+need\\s+to\\s+book|i'?ll\\s+drop|i\\s+will\\s+drop|won'?t\\s+book|not\\s+booking)\\b" +
            "|book\\s*ಮಾಡಲ್ಲ|(?:drop|ಡ್ರಾಪ್)\\s*ಮಾಡ್ತೀನಿ|car-?ನಲ್ಲಿ\\s+(?:drop|ಬಿಡ್ತೀನಿ)|ಬಿಟ್ಬಿಡ್ತೀನಿ" +
            "|book\\s*பண்ண\\s*வேண்டாம்|நானே\\s*விடுறேன்",
        RegexOption.IGNORE_CASE,
    )
    private fun rideDeclinedReply(text: String): String = when {
        text.any { it in '\u0C80'..'\u0CFF' } -> if (text.contains("rapido", ignoreCase = true)) "ಸರಿ, Rapido book ಮಾಡಲ್ಲ." else "ಸರಿ, ride book ಮಾಡಲ್ಲ."
        text.any { it in '\u0B80'..'\u0BFF' } -> "சரி, ride book பண்ணல."
        text.any { it in '\u0900'..'\u097F' } -> "ठीक है, ride बुक नहीं किया।"
        else -> "Okay, I won't book a ride."
    }

    private val GROCERY_ITEM_WORD = Regex(
        "\\b(instamart|washing powder|detergent|soap|soaps|toothpaste|shampoo|diaper|tissue|toilet paper|dishwash|handwash|floor cleaner|garbage bag)\\b|இன்ஸ்டாமார்ட்|சோப்பு|வாஷிங் பவுடர்",
        RegexOption.IGNORE_CASE,
    )
    private val MAPS_SEARCH_INTENT = Regex("\\b(search|find|nearest|nearby|near me|look for)\\b|பக்கத்துல|எங்க", RegexOption.IGNORE_CASE)
    private val MAPS_NAV_INTENT = Regex("\\b(navigate|directions?|route|take me|way to)\\b|வழி|ரூட்", RegexOption.IGNORE_CASE)
    private val MAPS_SEARCH_GOAL = Regex("\\b(search|find|show.*results|map)\\b", RegexOption.IGNORE_CASE)
    private val RIDE_OR_FARE_EXPLICIT = Regex(
        "\\b(?:book|ride|cab|auto|bike|taxi|rapido|uber|ola|fare|cost|price|metro)\\b|எவ்ளோ\\s+ஆகும்|evlo\\s+aagum|புக்|ஆட்டோ|கேப்",
        RegexOption.IGNORE_CASE,
    )
    private val INVENTED_ETA_RANGE = Regex(
        "\\b\\d+\\s*(?:to|-|–)\\s*\\d+\\s*(?:min|mins|minutes|hr|hrs|hour|hours|நிமிடம்|நிமிஷம்|மணி)",
        RegexOption.IGNORE_CASE,
    )
    private val INVENTED_ETA = Regex(
        "\\b\\d+\\s*(?:to|-|–)\\s*\\d+\\s*(?:min|mins|minutes|hr|hrs|hour|hours|நிமிடம்|நிமிஷம்|மணி)" +
            "|\\b(?:about|around|approx|takes?|will\\s+take|eta)\\s+(?:\\d+|\\p{L}+)\\s*(?:min|mins|minutes|hr|hrs|hour|hours|நிமிடம்|நிமிஷம்|மணி)" +
            "|\\b\\d+\\s*(?:min|mins|minutes|hr|hrs|hour|hours)\\b|\\d+\\s*(?:நிமிடம்|நிமிஷம்)",
        RegexOption.IGNORE_CASE,
    )
    private val PREMATURE_PAST_SAY = Regex(
        "\\b(?:done|opened|sent|added|created|booked|played|turned\\s+(?:on|off)|switched\\s+(?:on|off)|enabled|disabled|saved|ordered|replied|liked|subscribed|placed|completed|finished)\\b" +
            "|(?:பண்ணிட்டேன்|வச்சிட்டேன்|வெச்சிட்டேன்|போட்டுட்டேன்|அனுப்பிட்டேன்|சேத்துட்டேன்|சேர்த்துட்டேன்|சேமிச்சிட்டேன்|திறந்திட்டேன்|முடிஞ்சது|முடிச்சிட்டேன்|பண்ணியாச்சு|வச்சாச்சு)" +
            "|(?:लगा\\s+दिया|बना\\s+दिया|कर\\s+दिया|सेव\\s+कर\\s+दिया|भेज\\s+दिया|जोड़\\s+दिया|खोल\\s+दिया|हो\\s+गया)" +
            "|(?:ಮಾಡಿದ್ದೇನೆ|ಹಾಕಿದ್ದೇನೆ|ಇಟ್ಟಿದ್ದೇನೆ|ಸೇವ್\\s+ಮಾಡಿದ್ದೇನೆ|ತೆರೆದಿದ್ದೇನೆ|ಕಳುಹಿಸಿದ್ದೇನೆ|ಆಗಿದೆ)",
        RegexOption.IGNORE_CASE,
    )

    private val TAMIL_STYLE_WORDS = Regex(
        "\\b(pannu|panni|pannunga|sollu|podu|vai|kattu|kaattu|anuppu|kelu)\\b",
        RegexOption.IGNORE_CASE,
    )

    private fun hasTamilScript(text: String): Boolean = text.any { it in '\u0B80'..'\u0BFF' }

    private fun usesTamilStyle(text: String): Boolean = hasTamilScript(text) || TAMIL_STYLE_WORDS.containsMatchIn(text)

    private val TIMER_WORD = Regex("\\btimers?\\b|டைமர்", RegexOption.IGNORE_CASE)
    private val TIMER_CANCEL_CUE = Regex(
        "\\b(?:off|stop|cancel|dismiss|delete|remove|turn\\s+off|switch\\s+off)\\b|நிறுத்து|அணை|கேன்சல்|ஆஃப்",
        RegexOption.IGNORE_CASE,
    )
    private val DURATION_NUM_UNIT = Regex(
        "(\\d+)\\s*(?:(seconds?|secs?|sec|s\\b|விநாடி|வினாடி|செகண்ட்)|(minutes?|mins?|min|m\\b|நிமிஷத்துக்கு|நிமிடத்துக்கு|நிமிஷம்|நிமிடம்)|(hours?|hrs?|hr|h\\b|மணிக்கு|மணிநேரம்|மணி))",
        RegexOption.IGNORE_CASE,
    )
    private val CLAUSE_BOUNDARY = Regex("[,;]|\\b(?:and|then)\\b|பண்ணிட்டு", RegexOption.IGNORE_CASE)

    internal fun isTimerCancelTranscript(transcript: String): Boolean =
        transcript.split(CLAUSE_BOUNDARY).any { clause ->
            TIMER_WORD.containsMatchIn(clause) && TIMER_CANCEL_CUE.containsMatchIn(clause)
        }

    private fun extractCancelledTimerSeconds(transcript: String): Int? {
        for (clause in transcript.split(CLAUSE_BOUNDARY)) {
            if (!TIMER_WORD.containsMatchIn(clause)) continue
            val cancelMatch = TIMER_CANCEL_CUE.find(clause) ?: continue
            val before = clause.substring(0, cancelMatch.range.first)
            val fromBefore = DURATION_NUM_UNIT.findAll(before).lastOrNull()?.let(::durationMatchToSeconds)
            if (fromBefore != null) return fromBefore
            val after = clause.substring(cancelMatch.range.last + 1)
            val fromAfter = DURATION_NUM_UNIT.find(after)?.let(::durationMatchToSeconds)
            if (fromAfter != null) return fromAfter
        }
        return null
    }

    private fun durationMatchToSeconds(m: MatchResult): Int? {
        val n = m.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
        return when {
            m.groupValues[2].isNotEmpty() -> n
            m.groupValues[3].isNotEmpty() -> n * 60
            m.groupValues[4].isNotEmpty() -> n * 3600
            else -> null
        }
    }

    private val INDIRECT_ASK_EN = Regex("\\bask\\b", RegexOption.IGNORE_CASE)
    private val INDIRECT_REQUEST = Regex(
        "\\b(?:ask|kelu|kelunga)\\b|கேளு|கேளுங்க|கேள்" +
            "|(?=.*(?:\\b(?:tell|sollu|sollunga)\\b|சொல்லு|சொல்லுங்க))(?=.*(?:\\b(?:he|him|his|she|her|they|them|their|avan|aval|avanga|avargal)\\b|அவன்|அவள்|அவங்க|அவர்|ட்டான்னு|ட்டானான்னு|ட்டாள்னு|ட்டாளான்னு|ட்டாங்கனு|ட்டாங்கன்னு|ட்டாங்களான்னு|னான்னு|னானான்னு|னாளான்னு|னாளானு|னாங்கனு|னாங்கன்னு))",
        RegexOption.IGNORE_CASE,
    )
    private val LITERAL_COMMAND_WORDS = Regex(
        "\\b(?:message|msg|pannu|pannunga|sollu|sollunga|anuppu|anuppunga|kelu|kelunga|ask|send|tell|whatsapp|reply|kitta)\\b|கேளு|கேளுங்க|சொல்லு|சொல்லுங்க|அனுப்பு|அனுப்புங்க|பண்ணு|பண்ணுங்க|மெசேஜ்|வாட்ஸ்அப்|கிட்ட",
    )
    private val TRAILING_COMMAND_VERB = Regex(
        "(?:^|\\s)(?:kelu|kelunga|ask|கேளு|கேளுங்க|சொல்லு|சொல்லுங்க|அனுப்பு|அனுப்புங்க)$",
    )
    private val LITERAL_EN_FRAGMENT = Regex("^(?:if|whether|ask|tell)\\s+|^(?:he|she)\\s+")
    private val TAMIL_THIRD_PERSON_Q = Regex("(?:ட்டானா|ட்டாளா|ானா|ாளா|utana|uttaana|dhutana|dhutaana|vantaana|vandhutaana|saapitana|sappitana|sapitana|poitana|poyitana)$")
    private val EN_QUESTION_START = Regex("^(?:did|do|does|are|is|have|has|will|would|can|could|when|where|what|why|how)\\b", RegexOption.IGNORE_CASE)

    fun isIndirectRequest(transcript: String): Boolean = INDIRECT_REQUEST.containsMatchIn(transcript)

    fun isLiteralIndirectFragment(
        text: String,
        transcript: String,
        contactNames: List<String> = emptyList(),
        contactIndex: Int = -1,
    ): Boolean {
        if (!isIndirectRequest(transcript)) return false
        val t = ContactResolver.normalize(text)
        val c = ContactResolver.normalize(transcript)
        if (t.isEmpty()) return false
        if (TRAILING_COMMAND_VERB.containsMatchIn(t) && c.contains(t)) return true
        if (INDIRECT_ASK_EN.containsMatchIn(transcript) && LITERAL_EN_FRAGMENT.containsMatchIn(t)) return true
        if (TAMIL_THIRD_PERSON_Q.containsMatchIn(t) && c.contains(t)) {
            val otherContactMentioned = contactNames.withIndex().any { (idx, name) ->
                idx != contactIndex && name.isNotBlank() &&
                    ContactResolver.normalize(name).split(' ').any { part -> part.length >= 3 && t.contains(part) }
            }
            if (!otherContactMentioned && t.split(' ').size <= 3) return true
        }
        return false
    }

    private fun isValidMessageText(text: String, transcript: String, previous: String?): Boolean {
        if (textCameFrom(text, transcript)) return true
        if (!isIndirectRequest(transcript)) return false
        if (hasTamilScript(transcript) && !hasTamilScript(text)) return false
        if (previous != null && textCameFrom(text, previous) && !sharesStem(text, transcript)) return false
        return sharesStem(text, transcript) ||
            text.trim().endsWith("?") ||
            EN_QUESTION_START.containsMatchIn(text.trim())
    }

    private fun sharesStem(text: String, transcript: String): Boolean {
        val textWords = ContactResolver.normalize(text).split(' ').filter { it.length >= 3 }
        val spokenWords = ContactResolver.normalize(transcript).split(' ').filter { it.length >= 3 }
        if (textWords.isEmpty() || spokenWords.isEmpty()) return false
        return textWords.any { tw ->
            spokenWords.any { sw ->
                tw == sw || commonPrefixLen(tw, sw) >= 4
            }
        }
    }

    private fun commonPrefixLen(a: String, b: String): Int {
        val limit = minOf(a.length, b.length)
        var i = 0
        while (i < limit && a[i] == b[i]) i++
        return i
    }

    private val CORRECTION = Regex("^(?:illa|illai|no|not|nahi|instead|vendam|appadiye|athe|same|maathi)\\b|\\binstead\\b", RegexOption.IGNORE_CASE)

    fun textCameFrom(text: String, source: String): Boolean {
        val words = ContactResolver.normalize(text).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val spoken = ContactResolver.normalize(source).split(' ').toSet()
        return words.count { it in spoken }.toDouble() / words.size >= 0.75
    }

    fun isWholeCommand(text: String, transcript: String): Boolean {
        val t = ContactResolver.normalize(text)
        val c = ContactResolver.normalize(transcript)
        if (t.isEmpty()) return !text.codePoints().anyMatch { Character.getType(it) == Character.OTHER_SYMBOL.toInt() }
        if (t == c) return true
        return LITERAL_COMMAND_WORDS.containsMatchIn(t) && t.length >= c.length * 0.8
    }

    private fun parseStep(o: JSONObject, contactNames: List<String>, apps: Set<String>): PlanStep? {
        val contactCount = contactNames.size
        fun contact(): Int? {
            val v = o.opt("contact") ?: return null
            if (v is Number) return v.toInt().takeIf { it in 1..contactCount }?.minus(1)
            val str = v.toString().trim()
            Regex("^(\\d+)").find(str)?.let { m -> return m.groupValues[1].toInt().takeIf { it in 1..contactCount }?.minus(1) }
            val best = contactNames.withIndex().filter { it.value.isNotBlank() }
                .maxByOrNull { ContactResolver.score(str, it.value) } ?: return null
            return best.index.takeIf { ContactResolver.score(str, best.value) >= 0.9 }
        }
        fun str(key: String): String? = o.optString(key).trim().takeIf { it.isNotEmpty() && it != "null" }
        fun appPkg(key: String): String? = str(key)?.let { DeepLinks.resolvePackageAlias(it, apps) }
        return when (o.optString("tool").trim().lowercase()) {
            "call" -> contact()?.let { PlanStep.Call(it) }
            "whatsapp_call" -> contact()?.let { PlanStep.WhatsAppCall(it) }
            "call_number" -> str("number")?.filter { it.isDigit() || it == '+' }?.takeIf { it.count(Char::isDigit) in 3..15 }
                ?.let { PlanStep.CallNumber(it) }
            "whatsapp_message" -> {
                val c = contact() ?: return null
                str("text")?.let { PlanStep.WhatsAppMessage(c, it.take(1000)) } ?: PlanStep.Ask("என்ன message அனுப்பணும்?")
            }
            "read_messages" -> PlanStep.ReadMessages(contact())
            "reply_message" -> {
                val c = contact() ?: return null
                str("text")?.let { PlanStep.ReplyMessage(c, it.take(1000)) }
            }
            "open_app" -> appPkg("app")?.let { PlanStep.OpenApp(it) }
            "set_timer" -> o.optInt("seconds", 0).takeIf { it in 1..86_400 }?.let { PlanStep.SetTimer(it) }
                ?: PlanStep.Ask("எவ்வளவு நேரத்துக்கு timer வைக்கணும்?")
            "snooze_alarm" -> {
                val mins = if (o.has("minutes") && !o.isNull("minutes")) o.optInt("minutes", -1).takeIf { it in 1..60 } else null
                PlanStep.SnoozeAlarm(mins)
            }
            "dismiss_alarm" -> PlanStep.DismissAlarm
            "dismiss_timer" -> PlanStep.DismissTimer
            "set_alarm", "alarm_in" -> {
                val h = o.optInt("hour", -1)
                val m = o.optInt("minute", 0)
                val inMinutes = o.optInt("minutes", 0).takeIf { it > 0 } ?: (o.optInt("seconds", 0) + 59) / 60
                when {
                    h in 0..23 && m in 0..59 -> PlanStep.SetAlarm(h, m)
                    inMinutes in 1..1_440 -> PlanStep.AlarmIn(inMinutes)
                    else -> PlanStep.Ask("எத்தனை மணிக்கு alarm வைக்கணும்?")
                }
            }
            "navigate" -> str("place")?.let { PlanStep.Navigate(it.take(200), parseNavMode(str("mode"))) }
            "youtube_search" -> str("query")?.let { PlanStep.YouTubeSearch(it.take(200)) }
            "web_search" -> str("query")?.let { PlanStep.WebSearch(it.take(200)) }
            "app_search", "app_open" -> {
                val isSearch = o.optString("tool").trim().lowercase() == "app_search"
                val app = appPkg("app") ?: return null
                val action = if (isSearch) LinkAction.SEARCH else LinkAction.ENTITY
                val query = (str("query") ?: str("target"))?.take(200) ?: return null
                if (app in PostTapRules.UTILITY_NON_SEARCH_APPS) return null
                if (!isSearch && !DeepLinks.supports(app, LinkAction.ENTITY)) {
                    return if (app in PostTapRules.MUSIC_PACKAGES) null else PlanStep.OpenApp(app)
                }
                if (DeepLinks.build(app, action, query) == null) {
                    PlanStep.UiTask(DeepLinks.fallbackGoal(action, query), app, null)
                } else {
                    PlanStep.AppLink(app, action, query)
                }
            }
            "media" -> str("action")?.lowercase()?.takeIf { it in MEDIA_ACTIONS }?.let { PlanStep.Media(it) }
            "volume" -> {
                val pct = if (o.has("percent") && !o.isNull("percent")) o.optInt("percent", -1).takeIf { it in 0..100 } else null
                val dir = str("direction")?.lowercase()?.takeIf { it in VOLUME } ?: if (pct != null) "set" else null
                dir?.let { PlanStep.Volume(it, pct) }
            }
            "torch" -> if (o.has("on")) PlanStep.Torch(o.optBoolean("on")) else null
            "settings" -> str("panel")?.lowercase()?.substringBefore('(')?.trim()?.replace(' ', '_')?.let { PANEL_ALIASES[it] ?: it }
                ?.takeIf { it in PANELS }?.let { PlanStep.SettingsPanel(it) }
            "global" -> str("action")?.lowercase()?.takeIf { it in GLOBALS }?.let { PlanStep.Global(it) }
            "read_screen" -> PlanStep.ReadScreen
            "say" -> str("text")?.let { PlanStep.Say(it.take(300)) }
            "ask" -> str("question")?.let { PlanStep.Ask(it.take(200)) }
            "book_ride" -> str("to")?.let { to ->
                val slots = linkedMapOf("to" to to.take(120))
                str("from")?.let { slots["from"] = it.take(120) }
                str("vehicle")?.let { slots["vehicle"] = it.take(30) }
                if (o.optBoolean("only_fares", false)) slots["only_fares"] = "true"
                PlanStep.AppTask(app.maya.agent.task.AppTask(app.maya.agent.task.TaskKind.RIDE, appPkg("app"), slots))
            } ?: PlanStep.Ask("எங்க போகணும்?")
            "metro_ticket" -> {
                val slots = linkedMapOf<String, String>()
                str("from")?.let { slots["from"] = it.take(80) }
                str("to")?.let { slots["to"] = it.take(80) }
                o.optInt("tickets", 1).takeIf { it in 1..6 }?.let { slots["tickets"] = it.toString() }
                str("journey")?.let { slots["journey"] = it.take(10) }
                PlanStep.AppTask(app.maya.agent.task.AppTask(app.maya.agent.task.TaskKind.METRO, appPkg("app"), slots))
            }
            "ui_task" -> str("goal")?.let { goal ->
                PlanStep.UiTask(goal.take(300), appPkg("app"), str("hint")?.take(300))
            }
            "missing_app" -> str("app")?.let { rawPkg ->
                val cap = AppCapabilities.findByPackage(rawPkg) ?: return null
                if (AppCapabilities.isInstalled(cap, apps)) return null
                PlanStep.MissingApp(cap.storePackage, str("action")?.take(80))
            }
            else -> null
        }
    }

    fun extractJson(raw: String): JSONObject? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull()
    }

    fun contactCandidates(texts: List<String>, contacts: List<ContactEntry>, max: Int = 6): List<ContactMatch> {
        if (contacts.isEmpty()) return emptyList()
        val found = LinkedHashMap<ContactEntry, Double>()
        for (text in texts) {
            val words = ContactResolver.normalize(text).split(' ').filter { it.length >= 2 && it !in STOP_WORDS }
            for (n in 1..2) {
                for (i in 0..words.size - n) {
                    val piece = words.subList(i, i + n).joinToString(" ")
                    val matches = when (val r = ContactResolver.resolve(piece, contacts)) {
                        is ContactResolution.Found -> listOf(r.match) + r.alternatives
                        is ContactResolution.Ambiguous -> r.candidates
                        is ContactResolution.NotFound -> continue
                    }
                    for (m in matches) {
                        if (m.score >= 0.75 && (found[m.contact] ?: 0.0) < m.score) found[m.contact] = m.score
                    }
                }
            }
        }
        return found.entries.sortedByDescending { it.value }.take(max).map { ContactMatch(it.key, it.value) }
    }

    fun parseNavMode(raw: String?): String? {
        val t = raw?.trim()?.lowercase().orEmpty()
        return when {
            t.isEmpty() -> null
            t == "d" || Regex("\\b(car|drive|driving|cab|auto)\\b|கார்|ஆட்டோ|कार|కారు").containsMatchIn(t) -> "d"
            t == "l" || Regex("\\b(bike|two[ -]?wheeler|scooter|motorcycle)\\b|பைக்|बाइक|బైక్").containsMatchIn(t) -> "l"
            t == "w" || Regex("\\b(walk|walking|foot)\\b|நட|पैदल|నడక").containsMatchIn(t) -> "w"
            else -> null
        }
    }

    private val STOP_WORDS = setOf(
        "call", "called", "calling", "calls", "send", "sent", "sending", "message", "text", "tell", "told",
        "to", "the", "a", "an", "my", "on", "and", "please", "thank", "thanks", "just", "only", "wait",
        "whatsapp", "that", "this", "they", "them", "their", "there", "here", "what", "when", "where", "who",
        "why", "how", "hey", "maya", "for", "me", "is", "it", "of", "in", "at", "with", "from", "you",
        "set", "open", "opened", "play", "played", "stop", "start", "cancel", "delete", "check", "find",
        "show", "read", "book", "order", "turn", "make", "want", "need", "going", "come", "back", "work",
        "say", "said", "saying", "ask", "asked", "reply", "off", "no", "yes",
        "today", "tomorrow", "yesterday", "time", "timer", "alarm", "year", "years",
        "one", "two", "three", "min", "mins", "minute", "minutes", "hour", "hours", "second", "seconds",
        "happy", "good", "morning", "night", "now", "can", "will", "be", "i", "am",
        "appadiye", "apdiye", "appadi", "apdi", "appuram", "apram", "ippo", "ipo", "inniki", "innaikku",
        "naalaikku", "enna", "illa", "seri", "sari", "ok", "okay", "konjam", "romba", "podu", "pannu", "sollu",
        "anuppu", "naan", "nee", "enakku", "unakku", "ellam", "hi", "hello", "whatsappla", "msg", "da", "di",
        "paaru", "paru", "paaka", "paakka", "paathu", "paarthu",
        "house", "home", "veedu", "veetla", "veetuku", "veetukku",
        "new", "dont", "don't", "know", "amount",
        "notification", "notifications", "rapido", "uber", "cmbt", "metro", "koyambedu",
        "app", "photo", "camera", "selfie", "picture", "task", "tasks", "list",
        "screen", "forum", "vibe", "song", "songs", "music", "close", "location", "gps",
        "center", "centre", "playing", "stall", "shop", "store", "google",
    )

    fun selectAppsForPrompt(
        apps: List<AppEntry>,
        queryTexts: List<String>,
        foregroundPackage: String = "",
        maxApps: Int = DEFAULT_PROMPT_APPS,
    ): List<AppEntry> {
        val unique = apps.distinctBy { it.packageName }
        if (unique.size <= maxApps) return unique
        val mentionedPkgs = DeepLinks.mentionedPackages(queryTexts, unique)
        val mentioned = unique.filter { it.packageName in mentionedPkgs }
        val foreground = unique.filter { foregroundPackage.isNotBlank() && it.packageName == foregroundPackage }
        val core = unique.filter { it.packageName in CORE_APP_PACKAGES }.sortedBy { it.label.lowercase() }
        return (mentioned + foreground + core + unique.sortedBy { it.label.lowercase() })
            .distinctBy { it.packageName }
            .take(maxApps)
    }

    private val CORE_APP_PACKAGES: Set<String> = (DeepLinks.PACKAGES - setOf(DeepLinks.DIALER, DeepLinks.SMS)) + setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        DeepLinks.YOUTUBE_MORPHE,
        DeepLinks.YOUTUBE_MUSIC_MORPHE,
        DeepLinks.GOOGLE_TASKS,
        DeepLinks.RAPIDO,
        DeepLinks.NAMMA_YATRI,
        "in.mobility.cumta",
        "com.olacabs.customer",
        "in.amazon.mShop.android.shopping",
        "com.flipkart.android",
        "com.android.settings",
        "com.android.deskclock",
        "com.google.android.deskclock",
        "com.google.android.dialer",
        "com.android.contacts",
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.android.camera",
        "com.google.android.apps.photos",
        "com.google.android.calendar",
        "com.google.android.keep",
    )

    const val DEFAULT_PROMPT_APPS = 36
    const val MAX_STEPS = 6
    private const val MAX_ABOUT_CHARS = 1_200
}
