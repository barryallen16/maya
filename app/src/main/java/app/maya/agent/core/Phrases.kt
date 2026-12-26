package app.maya.agent.core

data class LanguageProfile(
    val code: String,
    val ttsLanguageCode: String,
    val speaker: String,
    val messageStyle: String,
)

object Phrases {
    const val AUTO = "auto"
    const val TAMIL = "ta-IN"
    const val HINDI = "hi-IN"
    const val TELUGU = "te-IN"
    const val ENGLISH = "en-IN"
    const val DEFAULT_LANGUAGE = TAMIL

    const val CUE_ON_IT = "on_it"
    const val CUE_MISSING_KEY = "missing_key"
    const val CUE_NO_AUDIO = "no_audio"
    const val CUE_STT_ERROR = "stt_error"
    const val CUE_OFFLINE_MIC = "offline_mic"
    const val CUE_NO_HEAR = "no_hear"

    val supportedCodes: List<String> = listOf(TAMIL, HINDI, TELUGU, ENGLISH)

    private val profiles: Map<String, LanguageProfile> = mapOf(
        TAMIL to LanguageProfile(
            code = TAMIL,
            ttsLanguageCode = "ta-IN",
            speaker = "gokul_ta_narration",
            messageStyle = "Write casual chat message replies and bodies you type in natural Tanglish (conversational Tamil in English letters, like 'Eppo ezhundha?' or 'Saaptiya?'), unless an exact English word or phrase (like 'Hi') is requested.",
        ),
        HINDI to LanguageProfile(
            code = HINDI,
            ttsLanguageCode = "hi-IN",
            // shortcut: Hindi Bulbul v4 speaker unverified (U5), confirm against Sarvam TTS docs on device
            speaker = "ananya_hi_narration",
            messageStyle = "Write casual chat message replies and bodies you type in natural Hinglish (conversational Hindi in English letters, like 'Kya kar rahe ho?' or 'Khana kha liya?'), unless an exact English word or phrase (like 'Hi') is requested.",
        ),
        TELUGU to LanguageProfile(
            code = TELUGU,
            ttsLanguageCode = "te-IN",
            // shortcut: Telugu Bulbul v4 speaker unverified (U5), confirm against Sarvam TTS docs on device
            speaker = "arya_te_narration",
            messageStyle = "Write casual chat message replies and bodies you type in natural Tenglish (conversational Telugu in English letters, like 'Elanti unnav?' or 'Tiffin ayyinda?'), unless an exact English word or phrase (like 'Hi') is requested.",
        ),
        ENGLISH to LanguageProfile(
            code = ENGLISH,
            ttsLanguageCode = "en-IN",
            // shortcut: English Bulbul v4 speaker unverified (U5), confirm against Sarvam TTS docs on device
            speaker = "roopa_en_conversational",
            messageStyle = "Write casual chat message replies and bodies you type in plain English (like 'How are you?' or 'Did you eat?'), unless an exact word or phrase is requested.",
        ),
    )

    fun normalize(languageCode: String?): String? {
        val base = languageCode?.trim()?.lowercase()?.substringBefore('-').orEmpty()
        if (base.isEmpty()) return null
        return supportedCodes.firstOrNull { it.substringBefore('-').lowercase() == base }
    }

    fun resolve(prefValue: String?, sttLanguageCode: String?): String =
        normalize(prefValue) ?: normalize(sttLanguageCode) ?: DEFAULT_LANGUAGE

    fun profile(lang: String?): LanguageProfile =
        profiles[normalize(lang)] ?: profiles.getValue(DEFAULT_LANGUAGE)

    fun spoken(summary: String, lang: String = DEFAULT_LANGUAGE): String {
        val code = profile(lang).code
        val s = summary.trim()
        return when {
            s.equals("Message sent", ignoreCase = true) -> localized(
                code, "Message அனுப்பியாச்சு.", "Message bhej diya.", "Message pampesa.", "Message sent.",
            )
            s.equals("Cancelled", ignoreCase = true) -> localized(
                code, "Cancel பண்ணிட்டேன்.", "Cancel kar diya.", "Cancel chesa.", "Cancelled.",
            )
            s.equals("Stopped", ignoreCase = true) -> localized(
                code, "நிறுத்தியாச்சு.", "Stop kar diya.", "Apestundi.", "Stopped.",
            )
            s.equals("Paused on sensitive app", ignoreCase = true) -> localized(
                code, "Sensitive app, pause பண்ணிட்டேன்.", "Sensitive app hai, pause kar diya.", "Sensitive app, pause chesa.", "Sensitive app, paused.",
            )
            s.equals("Paused on password field", ignoreCase = true) -> localized(
                code, "Password field, pause பண்ணிட்டேன்.", "Password field hai, pause kar diya.", "Password field, pause chesa.", "Password field, paused.",
            )
            s.equals("Screen did not change", ignoreCase = true) -> localized(
                code, "Screen மாறல.", "Screen badla nahi.", "Screen maraledu.", "Screen did not change.",
            )
            s.equals("Action failed", ignoreCase = true) -> localized(
                code, "முடியல, error வந்துச்சு.", "Nahi hua, error aaya.", "Kaledu, error vachindi.", "Action failed with an error.",
            )
            s.equals("No internet connection", ignoreCase = true) -> localized(
                code, "Internet இல்ல.", "Internet nahi hai.", "Internet ledu.", "No internet connection.",
            )
            s.equals("Unrecognized action", ignoreCase = true) -> localized(
                code, "புரியல, திரும்ப சொல்லுங்க.", "Samajh nahi aaya, phir se boliye.", "Artham kaledu, malli cheppandi.", "Could not understand, please say again.",
            )
            s.equals("Screen unreadable", ignoreCase = true) -> localized(
                code, "Screen படிக்க முடியல.", "Screen padh nahi pa raha.", "Screen chadavagataledu.", "Cannot read the screen.",
            )
            s.equals("Vision unavailable", ignoreCase = true) -> localized(
                code, "Screen பார்க்க முடியல.", "Screen dekh nahi pa raha.", "Screen chudagataledu.", "Cannot see the screen.",
            )
            s.startsWith("Sarvam API ", ignoreCase = true) -> localized(
                code, "API error, திரும்ப try பண்ணுங்க.", "API error, phir se try kijiye.", "API error, malli try cheyandi.", "API error, please try again.",
            )
            s.startsWith("Stopped after ", ignoreCase = true) -> localized(
                code, "Steps முடிஞ்சிடுச்சு, நிறுத்தியாச்சு.", "Steps poori ho gayi, stop kar diya.", "Steps ayyipoyayi, apestundi.", "Ran out of steps, stopped.",
            )
            s.startsWith("Timer set for ", ignoreCase = true) -> {
                val rest = s.removePrefix("Timer set for ")
                when (code) {
                    TAMIL -> "$rest-க்கு timer வச்சிட்டேன்."
                    HINDI -> "$rest ka timer laga diya."
                    TELUGU -> "$rest ki timer pettesa."
                    else -> "Timer set for $rest."
                }
            }
            s.startsWith("Alarm set for ", ignoreCase = true) -> {
                val rest = s.removePrefix("Alarm set for ")
                when (code) {
                    TAMIL -> "$rest-க்கு alarm வச்சிட்டேன்."
                    HINDI -> "$rest ka alarm laga diya."
                    TELUGU -> "$rest ki alarm pettesa."
                    else -> "Alarm set for $rest."
                }
            }
            s.startsWith("Reminder set for ", ignoreCase = true) -> {
                val rest = s.removePrefix("Reminder set for ")
                when (code) {
                    TAMIL -> "$rest-க்கு reminder வச்சிட்டேன்."
                    HINDI -> "$rest ka reminder laga diya."
                    TELUGU -> "$rest ki reminder pettesa."
                    else -> "Reminder set for $rest."
                }
            }
            s.startsWith("Opened ", ignoreCase = true) -> {
                val rest = s.removePrefix("Opened ")
                when (code) {
                    TAMIL -> "$rest open பண்ணிட்டேன்."
                    HINDI -> "$rest khol diya."
                    TELUGU -> "$rest open chesa."
                    else -> "Opened $rest."
                }
            }
            s.equals("Done", ignoreCase = true) -> localized(
                code, "முடிஞ்சிடுச்சு.", "Ho gaya.", "Ayyipoyindi.", "Done.",
            )
            code == TAMIL && s.any { it in '\u0B80'..'\u0BFF' } -> s
            code == HINDI && s.any { it in '\u0900'..'\u097F' } -> s
            code == TELUGU && s.any { it in '\u0C00'..'\u0C7F' } -> s
            code == ENGLISH && s.any { it.code > 127 } -> s
            else -> when (code) {
                TAMIL -> "$s, முடிஞ்சிடுச்சு."
                HINDI -> "$s, ho gaya."
                TELUGU -> "$s, ayyipoyindi."
                else -> "$s."
            }
        }
    }

    fun cue(key: String, lang: String): String {
        val code = profile(lang).code
        return when (key) {
            CUE_ON_IT -> localized(
                code, "சரி, பண்றேன்.", "Theek hai, kar raha hoon.", "Sare, chestunnanu.", "Okay, doing it.",
            )
            CUE_MISSING_KEY -> localized(
                code, "Maya-ல Sarvam key save பண்ணுங்க.", "Maya mein Sarvam key save kijiye.", "Maya lo Sarvam key save cheyandi.", "Save the Sarvam key in Maya.",
            )
            CUE_NO_AUDIO -> localized(
                code, "கேக்கல, திரும்ப சொல்லுங்க.", "Sunai nahi diya, phir se boliye.", "Vinapadaledu, malli cheppandi.", "Did not hear that, please say again.",
            )
            CUE_STT_ERROR -> localized(
                code, "Voice error வந்துச்சு.", "Voice error aaya.", "Voice error vachindi.", "Voice error.",
            )
            CUE_OFFLINE_MIC -> localized(
                code, "Internet இல்ல, இல்ல mic error.", "Internet nahi hai ya mic error.", "Internet ledu leda mic error.", "No internet or mic error.",
            )
            CUE_NO_HEAR -> localized(
                code, "புரியல, திரும்ப சொல்லுங்க.", "Samajh nahi aaya, phir se boliye.", "Artham kaledu, malli cheppandi.", "Could not understand, please say again.",
            )
            else -> ""
        }
    }

    fun confirmSuffix(lang: String): String = when (profile(lang).code) {
        TAMIL -> "Allow இல்ல cancel tap பண்ணுங்க."
        HINDI -> "Allow ya cancel tap kijiye."
        TELUGU -> "Allow leda cancel tap cheyandi."
        else -> "Tap Allow or cancel."
    }

    fun messagePreview(recipient: String?, body: String?, lang: String): String {
        val r = recipient?.takeIf { it.isNotBlank() }
        val b = body?.takeIf { it.isNotBlank() }
        return when (profile(lang).code) {
            TAMIL -> when {
                r != null && b != null -> "$r-க்கு, $b, message அனுப்புறேன். Cancel-ன்னா இல்ல சொல்லுங்க."
                r != null -> "$r-க்கு message அனுப்புறேன். Cancel-ன்னா இல்ல சொல்லுங்க."
                b != null -> "$b, இந்த message அனுப்புறேன். Cancel-ன்னா இல்ல சொல்லுங்க."
                else -> "இந்த message அனுப்புறேன். Cancel-ன்னா இல்ல சொல்லுங்க."
            }
            HINDI -> when {
                r != null && b != null -> "$r ko, $b, message bhej raha hoon. Cancel na ho to nahi boliye."
                r != null -> "$r ko message bhej raha hoon. Cancel na ho to nahi boliye."
                b != null -> "$b, yeh message bhej raha hoon. Cancel na ho to nahi boliye."
                else -> "Yeh message bhej raha hoon. Cancel na ho to nahi boliye."
            }
            TELUGU -> when {
                r != null && b != null -> "$r ki, $b, message pampistunnanu. Cancel kakapote leda cheppandi."
                r != null -> "$r ki message pampistunnanu. Cancel kakapote leda cheppandi."
                b != null -> "$b, ee message pampistunnanu. Cancel kakapote leda cheppandi."
                else -> "Ee message pampistunnanu. Cancel kakapote leda cheppandi."
            }
            else -> when {
                r != null && b != null -> "Sending $b to $r. Say no to cancel."
                r != null -> "Sending a message to $r. Say no to cancel."
                b != null -> "Sending this message: $b. Say no to cancel."
                else -> "Sending this message. Say no to cancel."
            }
        }
    }

    private fun localized(code: String, ta: String, hi: String, te: String, en: String): String = when (code) {
        TAMIL -> ta
        HINDI -> hi
        TELUGU -> te
        else -> en
    }
}
