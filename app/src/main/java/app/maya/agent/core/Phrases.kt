package app.maya.agent.core

/** One piece of a spoken line. */
sealed class SpokenPart {
    /** Final text, spoken as written: Maya's words in the reply language, or the user's own words. */
    data class Text(val text: String) : SpokenPart()

    /**
     * Maya's own words, translated by Mayura from [source] into the reply language before speaking.
     * [fixed]: a fixed phrase with nothing of the user's in it, so its translation may be kept on disk.
     */
    data class Translate(
        val text: String,
        val source: String = ReplyLanguages.ENGLISH.code,
        val fixed: Boolean = false,
    ) : SpokenPart()
}

/** A line to speak. Names and message text always sit in [SpokenPart.Text] parts, so they are never translated. */
data class Spoken(val parts: List<SpokenPart>) {
    constructor(text: String) : this(listOf(SpokenPart.Text(text)))

    val needsTranslation: Boolean get() = parts.any { it is SpokenPart.Translate }

    /** The line with each part translated by [translate]; a part it cannot translate stays as written. */
    fun render(translate: (SpokenPart.Translate) -> String?): String = parts.joinToString("") { part ->
        when (part) {
            is SpokenPart.Text -> part.text
            is SpokenPart.Translate -> translate(part)?.takeIf { it.isNotBlank() } ?: part.text
        }
    }

    /** The line as written, for languages that need no translation or when translation fails. */
    fun plain(): String = render { null }
}

/**
 * Maya's spoken replies in the user's language. Every fixed phrase is written in Tamil (Maya's
 * original voice, unchanged), English and Hindi; the other languages get the English line
 * translated by Mayura, with names and message text left exactly as the user said them.
 *
 * The service speaks Tamil text everywhere; [say] turns a known Tamil line into the reply language,
 * so the call sites stay the same and Tamil speakers hear exactly what they heard before.
 */
object Phrases {
    private class Line(val ta: String, val en: String, val hi: String)

    /** The spoken outcome of a finished task, in Tamil. */
    fun tamilOutcome(summary: String): String {
        val s = summary.trim()
        return when {
            s.equals("Message sent", ignoreCase = true) -> "Message அனுப்பியாச்சு."
            s.equals("Cancelled", ignoreCase = true) -> "Cancel பண்ணிட்டேன்."
            s.equals("Stopped", ignoreCase = true) -> "நிறுத்தியாச்சு."
            s.equals("Paused on sensitive app", ignoreCase = true) -> "Sensitive app, pause பண்ணிட்டேன்."
            s.equals("Paused on password field", ignoreCase = true) -> "Password field, pause பண்ணிட்டேன்."
            s.equals("Unlock your phone first", ignoreCase = true) -> "Phone lock-ல இருக்கு, unlock பண்ணுங்க."
            s.equals("Screen did not change", ignoreCase = true) -> "Screen மாறல."
            s.equals("Action failed", ignoreCase = true) -> "முடியல, error வந்துச்சு."
            s.equals("No internet connection", ignoreCase = true) -> "Internet இல்ல."
            s.equals("Unrecognized action", ignoreCase = true) -> "புரியல, திரும்ப சொல்லுங்க."
            s.equals("Screen unreadable", ignoreCase = true) -> "Screen படிக்க முடியல."
            s.equals("Vision unavailable", ignoreCase = true) -> "Screen பார்க்க முடியல."
            s.startsWith("Sarvam API ", ignoreCase = true) -> "API error, திரும்ப try பண்ணுங்க."
            s.startsWith("Stopped after ", ignoreCase = true) -> "Steps முடிஞ்சிடுச்சு, நிறுத்தியாச்சு."
            s.startsWith("Timer set for ", ignoreCase = true) -> "${s.removePrefix("Timer set for ")}-க்கு timer வச்சிட்டேன்."
            s.startsWith("Alarm set for ", ignoreCase = true) -> "${s.removePrefix("Alarm set for ")}-க்கு alarm வச்சிட்டேன்."
            s.startsWith("Reminder set for ", ignoreCase = true) -> "${s.removePrefix("Reminder set for ")}-க்கு reminder வச்சிட்டேன்."
            s.startsWith("Timer requested for ", ignoreCase = true) -> "${s.removePrefix("Timer requested for ")}-க்கு timer open பண்ணிட்டேன்."
            s.startsWith("Alarm requested for ", ignoreCase = true) -> "${s.removePrefix("Alarm requested for ")}-க்கு alarm open பண்ணிட்டேன்."
            s.startsWith("Choose ", ignoreCase = true) -> s
            s.startsWith("Opened ", ignoreCase = true) -> "${s.removePrefix("Opened ")} open பண்ணிட்டேன்."
            s.equals("Done", ignoreCase = true) -> "முடிஞ்சிடுச்சு."
            s.equals("Playback did not start", ignoreCase = true) -> "Play ஆகல, திரும்ப சொல்லுங்க."
            ReplyLanguages.scriptLanguage(s) != null -> s
            else -> "$s, முடிஞ்சிடுச்சு."
        }
    }

    /**
     * [text] in [lang]. Tamil text is returned as it is. A known Tamil line becomes its written
     * English or Hindi form, or its English form for Mayura to translate. Any other Tamil-script
     * text is Maya's own (a planner answer, for example) and is translated whole; text already in
     * another script or in Latin letters is kept.
     */
    fun say(text: String, lang: ReplyLanguage): Spoken {
        val clean = text.trim()
        if (clean.isEmpty()) return Spoken(clean)
        if (lang == ReplyLanguages.TAMIL) {
            SPOKEN_TAMIL_OVERRIDES[clean]?.let { return Spoken(it) }
            if (clean.startsWith("Endha contact?")) {
                return Spoken("எந்த contact?" + clean.removePrefix("Endha contact?"))
            }
            return Spoken(clean)
        }
        FIXED[clean]?.let { return line(it, lang) }
        for (template in TEMPLATES) {
            val m = template.pattern.matchEntire(clean) ?: continue
            return template.render(m.groupValues, lang)
        }
        return if (clean.any { it in '\u0B80'..'\u0BFF' }) {
            Spoken(listOf(SpokenPart.Translate(clean, source = ReplyLanguages.TAMIL.code)))
        } else {
            Spoken(clean)
        }
    }

    /** The question to repeat when an answer was not a clear yes or no. */
    const val YES_OR_NO = "Yes-ஆ, no-வா?"

    private fun line(l: Line, lang: ReplyLanguage): Spoken = when (lang) {
        ReplyLanguages.TAMIL -> Spoken(l.ta)
        ReplyLanguages.ENGLISH -> Spoken(l.en)
        ReplyLanguages.HINDI -> Spoken(l.hi)
        else -> Spoken(listOf(SpokenPart.Translate(l.en, fixed = true)))
    }

    /**
     * A sentence of Maya's in English or Hindi as written, or English for Mayura to translate.
     * [fixed]: the sentence holds nothing of the user's (no name, place or time they said).
     */
    private fun written(en: String, hi: String, lang: ReplyLanguage, fixed: Boolean = false): Spoken = when (lang) {
        ReplyLanguages.ENGLISH -> Spoken(en)
        ReplyLanguages.HINDI -> Spoken(hi)
        else -> Spoken(listOf(SpokenPart.Translate(en, fixed = fixed)))
    }

    /** User words ([verbatim]) kept as said, followed by a fixed sentence of Maya's. */
    private fun withUserWords(
        verbatim: String,
        en: String,
        hi: String,
        lang: ReplyLanguage,
        hiVerbatim: String = verbatim,
        fixed: Boolean = true,
    ): Spoken = when (lang) {
        ReplyLanguages.ENGLISH -> Spoken(verbatim + en)
        ReplyLanguages.HINDI -> Spoken(hiVerbatim + hi)
        else -> Spoken(listOfNotNull(SpokenPart.Text(verbatim).takeIf { verbatim.isNotEmpty() }, SpokenPart.Translate(en.trim(), fixed = fixed)))
    }

    private class Template(val pattern: Regex, val render: (List<String>, ReplyLanguage) -> Spoken)

    private fun template(pattern: String, render: (List<String>, ReplyLanguage) -> Spoken) = Template(Regex(pattern), render)

    private const val SEND_CHOICES_TA = "Send இல்ல cancel?"
    private const val REVISE_CHOICES_TA = "Send, cancel, change?"

    private fun choicesEn(ta: String) = if (ta == REVISE_CHOICES_TA) "Send, cancel, or change?" else "Send or cancel?"
    private fun choicesHi(ta: String) = if (ta == REVISE_CHOICES_TA) "Send, cancel, या change?" else "Send या cancel?"

    private val CHOICES = "(${Regex.escape(SEND_CHOICES_TA)}|${Regex.escape(REVISE_CHOICES_TA)})"

    // The longest, most specific shapes come first.
    private val TEMPLATES: List<Template> = listOf(
        // A planned or flow message, read back before the spoken yes. The text is the user's own.
        template("^(.+?)-க்கு reply, (.*), அனுப்பட்டுமா\\?$") { g, lang ->
            withUserWords("${g[1]}: ${g[2]}. ", "Shall I send this reply?", "भेजूँ?", lang, hiVerbatim = "${g[1]} को reply, ${g[2]}, ")
        },
        template("^(.+?)-க்கு, (.*), அனுப்பட்டுமா\\?$") { g, lang ->
            withUserWords("${g[1]}: ${g[2]}. ", "Shall I send it?", "भेजूँ?", lang, hiVerbatim = "${g[1]} को, ${g[2]}, ")
        },
        template("^(.+?)-க்கு WhatsApp call பண்ணட்டுமா\\?$") { g, lang ->
            written("Shall I WhatsApp call ${g[1]}?", "${g[1]} को WhatsApp call करूँ?", lang)
        },
        template("^(.+?)-க்கு call பண்ணட்டுமா\\?$") { g, lang ->
            written("Shall I call ${g[1]}?", "${g[1]} को call करूँ?", lang)
        },
        // The send card's spoken preview: recipient, body and the choices.
        template("^(.+?)-க்கு: (.*?)(\\. | )$CHOICES$") { g, lang ->
            val en = choicesEn(g[4])
            when (lang) {
                ReplyLanguages.ENGLISH -> Spoken("To ${g[1]}: ${g[2]}${g[3]}$en")
                ReplyLanguages.HINDI -> Spoken("${g[1]} को: ${g[2]}${g[3]}${choicesHi(g[4])}")
                else -> Spoken(listOf(SpokenPart.Text("${g[1]}: ${g[2]}${g[3]}"), SpokenPart.Translate(en, fixed = true)))
            }
        },
        template("^(.+?)-க்கு send\\?$") { g, lang -> written("Send to ${g[1]}?", "${g[1]} को send करूँ?", lang) },
        template("^(.*?)(\\. | )$CHOICES$") { g, lang ->
            withUserWords("${g[1]}${g[2]}", choicesEn(g[3]), choicesHi(g[3]), lang)
        },
        template("^$CHOICES$") { g, lang -> written(choicesEn(g[1]), choicesHi(g[1]), lang, fixed = true) },
        // A screen-agent confirmation: the action described in English, then the choice.
        template("^(.*) Allow இல்ல cancel\\?$") { g, lang -> withUserWords("${g[1]} ", "Allow or cancel?", "Allow या cancel?", lang) },
        template("^(.+?)-கிட்ட இருந்து புது message இல்ல\\.$") { g, lang ->
            written("No new message from ${g[1]}.", "${g[1]} से कोई नया message नहीं है।", lang)
        },
        template("^(.+?)-க்கு timer வச்சிட்டேன்\\.$") { g, lang -> written("Timer set for ${g[1]}.", "${g[1]} का timer लगा दिया।", lang) },
        template("^(.+?)-க்கு alarm வச்சிட்டேன்\\.$") { g, lang -> written("Alarm set for ${g[1]}.", "${g[1]} का alarm लगा दिया।", lang) },
        template("^(.+?)-க்கு reminder வச்சிட்டேன்\\.$") { g, lang ->
            written("Reminder set for ${g[1]}.", "${g[1]} का reminder लगा दिया।", lang)
        },
        template("^(.+?)-க்கு timer open பண்ணிட்டேன்\\.$") { g, lang ->
            written("Opened a timer for ${g[1]}.", "${g[1]} का timer खोल दिया।", lang)
        },
        template("^(.+?)-க்கு alarm open பண்ணிட்டேன்\\.$") { g, lang ->
            written("Opened an alarm for ${g[1]}.", "${g[1]} का alarm खोल दिया।", lang)
        },
        template("^(.+?)-க்கு வழி காட்டுறேன்\\.$") { g, lang ->
            written("Showing the way to ${g[1]}.", "${g[1]} का रास्ता दिखा रहे हैं।", lang)
        },
        template("^(.+) open பண்ணிட்டேன்\\. என்ன பண்ணணும்\\?$") { g, lang ->
            written("Opened ${g[1]}. What should I do now?", "${g[1]} खोल दिया। अब क्या करना है?", lang)
        },
        template("^(.+) open பண்ணிட்டேன்\\.$") { g, lang -> written("Opened ${g[1]}.", "${g[1]} खोल दिया।", lang) },
        template("^இன்னைக்கு (.+)\\.$") { g, lang -> written("Today is ${g[1]}.", "आज ${g[1]} है।", lang) },
        template("^இப்போ மணி (.+)\\.$") { g, lang -> written("It's ${g[1]} now.", "अभी समय ${g[1]} है।", lang) },
        template("^(.+), விடை (.+)\\.$") { g, lang -> written("${g[1]} is ${g[2]}.", "${g[1]}, जवाब ${g[2]}।", lang) },
        template("^(\\d+) messages இருக்கு\\.$") { g, lang -> written("You have ${g[1]} messages.", "${g[1]} messages हैं।", lang) },
        template("^சரி, உங்க (.+?) (.+)-னு ஞாபகம் வச்சுக்கிறேன்\\.$") { g, lang ->
            written("Okay, I'll remember that your ${g[1]} is ${g[2]}.", "ठीक है, याद रहेगा: आपका ${g[1]}, ${g[2]}।", lang)
        },
        template("^சரி, (.+?) உங்க (.+)-னு ஞாபகம் வச்சுக்கிறேன்\\.$") { g, lang ->
            written("Okay, I'll remember that your ${g[1]} is ${g[2]}.", "ठीक है, याद रहेगा: आपके ${g[1]}, ${g[2]}।", lang)
        },
        template("^Endha contact\\?(.*)$") { g, lang ->
            withUserWords("", "Which contact?${g[1]}", "कौन सा contact?${g[1]}", lang, fixed = g[1].isBlank())
        },
        // Any other finished task, described in English.
        template("^(.+), முடிஞ்சிடுச்சு\\.$") { g, lang ->
            val en = if (g[1].endsWith(".")) g[1] else "${g[1]}."
            written(en, "${g[1]}, हो गया।", lang)
        },
    )

    private val FIXED: Map<String, Line> = listOf(
        Line("Maya-ல Sarvam key save பண்ணுங்க.", "Please save your Sarvam key in Maya.", "Maya में Sarvam key save कीजिए।"),
        Line("கேக்கல, திரும்ப சொல்லுங்க.", "I didn't hear that. Please say it again.", "सुनाई नहीं दिया, फिर से बोलिए।"),
        Line("Voice error வந்துச்சு.", "There was a voice error.", "Voice error आ गया।"),
        Line("Internet இல்ல, இல்ல mic error.", "No internet, or a mic error.", "Internet नहीं है, या mic error है।"),
        Line("புரியல, திரும்ப சொல்லுங்க.", "I didn't understand. Please say it again.", "समझ नहीं आया, फिर से बोलिए।"),
        Line("சரி, பண்றேன்.", "Okay, on it.", "ठीक है, अभी करते हैं।"),
        Line("சரி, வழி காட்டுறேன்.", "Okay, showing the way.", "ठीक है, रास्ता दिखा रहे हैं।"),
        Line("சரி, பாத்து சொல்றேன்.", "Okay, checking.", "ठीक है, देखकर बताते हैं।"),
        Line("என்ன பண்ணணும்?", "What should I do now?", "अब क्या करना है?"),
        Line("சரி, cancel பண்ணிட்டேன்.", "Okay, cancelled.", "ठीक है, cancel कर दिया।"),
        Line("Message அனுப்பியாச்சு.", "Message sent.", "Message भेज दिया।"),
        Line("அது முடியல.", "That didn't work.", "वो नहीं हो पाया।"),
        Line("அந்த contact கிடைக்கல.", "I couldn't find that contact.", "वो contact नहीं मिला।"),
        Line("எல்லாத்தையும் மறக்கட்டுமா?", "Shall I forget everything?", "सब कुछ भूल जाऊँ?"),
        Line(YES_OR_NO, "Yes or no?", "Yes या no?"),
        Line("Message அனுப்ப முடியல.", "I couldn't send the message.", "Message नहीं भेजा जा सका।"),
        Line("WhatsApp call பண்ண முடியல.", "I couldn't make the WhatsApp call.", "WhatsApp call नहीं हो सका।"),
        Line("இந்த screen-ஐ படிக்க முடியல.", "I can't read this screen.", "यह screen पढ़ी नहीं जा सकी।"),
        Line("Call-ஐ control பண்ண முடியல.", "I couldn't control the call.", "Call control नहीं हो सका।"),
        Line(
            "Messages படிக்க notification access வேணும். Settings open பண்றேன்.",
            "I need notification access to read messages. Opening Settings.",
            "Messages पढ़ने के लिए notification access चाहिए। Settings खोल रहे हैं।",
        ),
        Line("Reply அனுப்பியாச்சு.", "Reply sent.", "Reply भेज दिया।"),
        Line("Reply பண்ண notification access வேணும்.", "I need notification access to reply.", "Reply करने के लिए notification access चाहिए।"),
        Line("இந்த message-க்கு direct reply பண்ண முடியல.", "This message can't be replied to directly.", "इस message का direct reply नहीं हो सकता।"),
        Line("அடுத்த பாட்டு.", "Next song.", "अगला गाना।"),
        Line("முந்தைய பாட்டு.", "Previous song.", "पिछला गाना।"),
        Line("Pause பண்ணிட்டேன்.", "Paused.", "Pause कर दिया।"),
        Line("நிறுத்திட்டேன்.", "Stopped.", "रोक दिया।"),
        Line("Play பண்றேன்.", "Playing.", "Play कर रहे हैं।"),
        Line("Volume கூட்டிட்டேன்.", "Volume up.", "Volume बढ़ा दिया।"),
        Line("Volume குறைச்சிட்டேன்.", "Volume down.", "Volume कम कर दिया।"),
        Line("Mute பண்ணிட்டேன்.", "Muted.", "Mute कर दिया।"),
        Line("Unmute பண்ணிட்டேன்.", "Unmuted.", "Unmute कर दिया।"),
        Line("Full volume வச்சிட்டேன்.", "Volume is at full.", "Full volume कर दिया।"),
        Line("Torch on பண்ணிட்டேன்.", "Torch on.", "Torch on कर दिया।"),
        Line("Torch off பண்ணிட்டேன்.", "Torch off.", "Torch off कर दिया।"),
        Line("சொல்லுங்க?", "Yes?", "बोलिए?"),
        Line("மன்னிக்கவும், payment Maya பண்ணாது.", "Sorry, Maya doesn't make payments.", "माफ़ कीजिए, Maya payment नहीं करती।"),
        Line("என்ன message அனுப்பணும்?", "What message should I send?", "क्या message भेजना है?"),
        Line("என்ன reply அனுப்பணும்?", "What reply should I send?", "क्या reply भेजना है?"),
        Line("யாருக்கு அனுப்பணும்?", "Who should I send it to?", "किसको भेजना है?"),
        Line("யாருக்கு call பண்ணணும்?", "Who should I call?", "किसको call करना है?"),
        Line("எவ்வளவு நேரத்துக்கு timer வைக்கணும்?", "How long should the timer be?", "Timer कितनी देर का लगाना है?"),
        Line("எத்தனை மணிக்கு alarm வைக்கணும்?", "What time should the alarm be for?", "Alarm कितने बजे का लगाना है?"),
        Line("எத்தனை மணிக்கு remind பண்ணணும்?", "What time should I remind you?", "कितने बजे याद दिलाना है?"),
        Line("என்ன பண்ணணும்?", "What should I do now?", "अब क्या करना है?"),
        Line("என்ன பண்ணணும்? திரும்ப சொல்லுங்க.", "What should I do? Please say it again.", "क्या करना है? फिर से बोलिए।"),
        Line("Enna maathanum?", "What should I change?", "क्या बदलना है?"),
        Line("Puriyala, message-ah thirumba sollunga.", "I didn't get that. Please say the message again.", "समझ नहीं आया, message फिर से बोलिए।"),
        Line("Yaarukku anuppanum?", "Who should I send it to?", "किसको भेजना है?"),
        Line("Enna message anuppanum?", "What message should I send?", "क्या message भेजना है?"),
        Line("Puriyala, enna message anuppanum?", "I didn't get that. What message should I send?", "समझ नहीं आया, क्या message भेजना है?"),
        Line("Call வருது. Answer இல்ல decline?", "A call is coming in. Answer or decline?", "Call आ रहा है। Answer या decline?"),
        Line("Call-ல இருக்கீங்க. End call இல்ல speaker சொல்லுங்க.", "You're on a call. Say end call or speaker.", "आप call पर हैं। End call या speaker बोलिए।"),
        Line("இப்போ call எதுவும் இல்ல.", "There's no call right now.", "अभी कोई call नहीं है।"),
        Line("புது messages எதுவும் இல்ல.", "No new messages.", "कोई नया message नहीं है।"),
        Line("சரி, மறந்துட்டேன்.", "Okay, I've forgotten it.", "ठीक है, भुला दिया।"),
        Line("அதைப் பத்தி எதுவும் save ஆகல.", "Nothing was saved about that.", "उसके बारे में कुछ save नहीं था।"),
        Line("சரி, எல்லாத்தையும் மறந்துட்டேன்.", "Okay, I've forgotten everything.", "ठीक है, सब कुछ भुला दिया।"),
        Line("சரி.", "Okay.", "ठीक है।"),
        Line("Cancel பண்ணிட்டேன்.", "Cancelled.", "Cancel कर दिया।"),
        Line("நிறுத்தியாச்சு.", "Stopped.", "रोक दिया।"),
        Line("Sensitive app, pause பண்ணிட்டேன்.", "This is a sensitive app, so I paused.", "Sensitive app है, pause कर दिया।"),
        Line("Password field, pause பண்ணிட்டேன்.", "This is a password field, so I paused.", "Password field है, pause कर दिया।"),
        Line("Phone lock-ல இருக்கு, unlock பண்ணுங்க.", "Your phone is locked. Please unlock it.", "Phone lock है, unlock कीजिए।"),
        Line("Screen மாறல.", "The screen didn't change.", "Screen नहीं बदली।"),
        Line("முடியல, error வந்துச்சு.", "That failed with an error.", "नहीं हुआ, error आ गया।"),
        Line("Internet இல்ல.", "No internet connection.", "Internet नहीं है।"),
        Line("Screen படிக்க முடியல.", "I can't read the screen.", "Screen पढ़ी नहीं जा सकी।"),
        Line("Screen பார்க்க முடியல.", "I can't see the screen.", "Screen देखी नहीं जा सकी।"),
        Line("API error, திரும்ப try பண்ணுங்க.", "API error. Please try again.", "API error, फिर से try कीजिए।"),
        Line("Steps முடிஞ்சிடுச்சு, நிறுத்தியாச்சு.", "I ran out of steps, so I stopped.", "Steps खत्म हो गए, रोक दिया।"),
        Line("முடிஞ்சிடுச்சு.", "Done.", "हो गया।"),
        Line("Play ஆகல, திரும்ப சொல்லுங்க.", "It didn't start playing. Please say it again.", "Play नहीं हुआ, फिर से बोलिए।"),
        Line("Reminder நேரம் ஆச்சு.", "It's time for your reminder.", "Reminder का समय हो गया।"),
    ).associateBy { it.ta }

    private val SPOKEN_TAMIL_OVERRIDES: Map<String, String> = mapOf(
        "Enna maathanum?" to "என்ன மாத்தணும்?",
        "Puriyala, message-ah thirumba sollunga." to "புரியல, message-அ திரும்ப சொல்லுங்க.",
        "Yaarukku anuppanum?" to "யாருக்கு அனுப்பணும்?",
        "Enna message anuppanum?" to "என்ன message அனுப்பணும்?",
        "Puriyala, enna message anuppanum?" to "புரியல, என்ன message அனுப்பணும்?",
        "Internet இல்ல, இல்ல mic error." to "Internet இல்ல, இல்லனா mic error.",
    )

    internal val fixedTamilLines: Set<String> get() = FIXED.keys
}
