package app.maya.agent.task

/**
 * What a task flow says, in the turn's language: English, Tamil, Hindi, Telugu, Kannada or
 * Malayalam. Short, spoken lines; place names stay as the app shows them.
 */
class TaskPhrases(private val lang: String) {
    private val code = lang.substringBefore('-').lowercase()

    private fun pick(en: String, ta: String, hi: String, te: String, kn: String, ml: String): String = when (code) {
        "ta" -> ta
        "hi" -> hi
        "te" -> te
        "kn" -> kn
        "ml" -> ml
        else -> en
    }

    private fun rupees(n: Int?): String = n?.let { pick("$it rupees", "$it ரூபாய்", "$it रुपये", "$it రూపాయలు", "$it ರೂಪಾಯಿ", "$it രൂപ") } ?: ""
    private fun mins(n: Int?): String = n?.let { pick("$it min", "$it நிமிஷம்", "$it मिनट", "$it నిమిషాలు", "$it ನಿಮಿಷ", "$it മിനിറ്റ്") } ?: ""

    fun choicesLine(choices: List<Choice>): String =
        choices.joinToString(". ") { c -> listOf(c.name, rupees(c.fare), mins(c.etaMinutes)).filter { it.isNotEmpty() }.joinToString(", ") }

    fun whichRide(choices: List<Choice>, surge: Boolean): String {
        val surgeNote = if (surge) pick(
            "Fares are higher right now. ",
            "இப்போ fare கொஞ்சம் அதிகம். ",
            "अभी किराया ज़्यादा है। ",
            "ఇప్పుడు fare కొంచెం ఎక్కువ ఉంది. ",
            "ಈಗ fare ಸ್ವಲ್ಪ ಜಾಸ್ತಿ ಇದೆ. ",
            "ഇപ്പോൾ fare കുറച്ച് കൂടുതലാണ്. ",
        ) else ""
        return surgeNote + choicesLine(choices) + ". " + pick(
            "Which one?",
            "எது வேணும்?",
            "कौन सा चाहिए?",
            "ఏది కావాలి?",
            "ಯಾವುದು ಬೇಕು?",
            "ഏതാണ് വേണ്ടത്?",
        )
    }

    fun whichPlace(names: List<String>): String =
        names.joinToString(", ") + ". " + pick(
            "Which one?",
            "இதுல எது?",
            "इनमें से कौन सा?",
            "వీటిలో ఏది?",
            "ಇದರಲ್ಲಿ ಯಾವುದು?",
            "ഇതിൽ ഏതാണ്?",
        )

    fun faresOnly(choices: List<Choice>, surge: Boolean): String {
        val surgeNote = if (surge) pick(
            " Fares are higher right now.",
            " இப்போ fare கொஞ்சம் அதிகம்.",
            " अभी किराया ज़्यादा है।",
            " ఇప్పుడు fare కొంచెం ఎక్కువ ఉంది.",
            " ಈಗ fare ಸ್ವಲ್ಪ ಜಾಸ್ತಿ ಇದೆ.",
            " ഇപ്പോൾ fare കുറച്ച് കൂടുതലാണ്.",
        ) else ""
        return choicesLine(choices) + "." + surgeNote
    }

    fun notUnderstood(): String = pick(
        "Sorry, which one?",
        "புரியல, எது வேணும்?",
        "समझ नहीं आया, कौन सा?",
        "అర్థం కాలేదు, ఏది కావాలి?",
        "ಅರ್ಥ ಆಗಲಿಲ್ಲ, ಯಾವುದು ಬೇಕು?",
        "മനസ്സിലായില്ല, ഏതാണ് വേണ്ടത്?",
    )

    fun confirmRide(choice: Choice, drop: String, pickup: String?, payment: String): String {
        val from = pickup?.let { pick(" from $it", " $it-ல இருந்து", " $it से", " $it నుండి", " $it ಇಂದ", " $it-ൽ നിന്ന്") } ?: ""
        return pick(
            "Book ${choice.name}$from to $drop, ${rupees(choice.fare)}, $payment?",
            "${choice.name}$from $drop-க்கு, ${rupees(choice.fare)}, $payment. Book பண்ணட்டுமா?",
            "${choice.name}$from $drop तक, ${rupees(choice.fare)}, $payment. बुक करूँ?",
            "${choice.name}$from $drop కి, ${rupees(choice.fare)}, $payment. Book చేయాలా?",
            "${choice.name}$from $drop ಗೆ, ${rupees(choice.fare)}, $payment. Book ಮಾಡಲಾ?",
            "${choice.name}$from $drop-ലേക്ക്, ${rupees(choice.fare)}, $payment. Book ചെയ്യട്ടെ?",
        )
    }

    fun booked(choice: Choice, captain: String?, vehicle: String?, otp: String?, eta: Int?, codeName: String = "OTP"): String {
        val who = listOfNotNull(captain, vehicle).joinToString(", ")
        val parts = listOfNotNull(
            pick(
                "${choice.name} booked",
                "${choice.name} book ஆயிடுச்சு",
                "${choice.name} बुक हो गया",
                "${choice.name} book అయింది",
                "${choice.name} book ಆಯ್ತು",
                "${choice.name} book ആയി",
            ),
            who.takeIf { it.isNotEmpty() },
            otp?.let { "$codeName $it" },
            eta?.let {
                pick(
                    "arriving in $it min",
                    "$it நிமிஷத்துல வருவாங்க",
                    "$it मिनट में पहुँचेंगे",
                    "$it నిమిషాల్లో వస్తారు",
                    "$it ನಿಮಿಷದಲ್ಲಿ ಬರುತ್ತಾರೆ",
                    "$it മിനിറ്റിൽ എത്തും",
                )
            },
        )
        return parts.joinToString(". ") + "."
    }

    fun searchingCaptain(choice: Choice): String = pick(
        "${choice.name} booked. Looking for a captain now.",
        "${choice.name} book பண்ணிட்டேன். Captain தேடிட்டு இருக்கு.",
        "${choice.name} बुक किया। कैप्टन ढूँढ रहे हैं।",
        "${choice.name} book చేశాను. Captain కోసం చూస్తున్నాను.",
        "${choice.name} book ಮಾಡಿದೆ. Captain ಹುಡುಕುತ್ತಿದ್ದೇನೆ.",
        "${choice.name} book ചെയ്തു. Captain-നെ തിരയുകയാണ്.",
    )

    fun noCaptains(): String = pick(
        "No captains are available right now.",
        "இப்போ captain யாரும் இல்ல.",
        "अभी कोई कैप्टन उपलब्ध नहीं है।",
        "ఇప్పుడు captain ఎవరూ అందుబాటులో లేరు.",
        "ಈಗ captain ಯಾರೂ ಇಲ್ಲ.",
        "ഇപ്പോൾ captain ആരും ഇല്ല.",
    )

    fun cashUnavailable(choice: Choice): String = pick(
        "Cash isn't available for ${choice.name}. Please choose the payment yourself; I've stopped here.",
        "${choice.name}-க்கு Cash இல்ல. Payment நீங்களே select பண்ணுங்க, நான் இங்கயே நிறுத்திட்டேன்.",
        "${choice.name} के लिए कैश नहीं है। पेमेंट आप खुद चुनें, मैं यहीं रुक गई।",
        "${choice.name} కి Cash లేదు. Payment మీరే ఎంచుకోండి, నేను ఇక్కడే ఆపాను.",
        "${choice.name} ಗೆ Cash ಇಲ್ಲ. Payment ನೀವೇ ಆಯ್ಕೆ ಮಾಡಿ, ನಾನು ಇಲ್ಲೇ ನಿಲ್ಲಿಸಿದೆ.",
        "${choice.name}-ന് Cash ഇല്ല. Payment നിങ്ങൾ തന്നെ തിരഞ്ഞെടുക്കൂ, ഞാൻ ഇവിടെ നിർത്തി.",
    )

    fun notBooked(): String = pick(
        "Okay, not booked.",
        "சரி, book பண்ணல.",
        "ठीक है, बुक नहीं किया।",
        "సరే, book చేయలేదు.",
        "ಸರಿ, book ಮಾಡಲಿಲ್ಲ.",
        "ശരി, book ചെയ്തില്ല.",
    )

    fun placeNotFound(place: String): String = pick(
        "I couldn't find $place in the app.",
        "$place app-ல கிடைக்கல.",
        "$place ऐप में नहीं मिला।",
        "$place app లో దొరకలేదు.",
        "$place app ನಲ್ಲಿ ಸಿಗಲಿಲ್ಲ.",
        "$place app-ൽ കിട്ടിയില്ല.",
    )

    fun needDestination(): String = pick(
        "Where to?",
        "எங்க போகணும்?",
        "कहाँ जाना है?",
        "ఎక్కడికి వెళ్లాలి?",
        "ಎಲ್ಲಿಗೆ ಹೋಗಬೇಕು?",
        "എവിടേക്കാണ് പോകേണ്ടത്?",
    )

    fun notInstalled(app: String): String = pick(
        "$app isn't installed.",
        "$app install பண்ணல.",
        "$app इंस्टॉल नहीं है।",
        "$app install కాలేదు.",
        "$app install ಆಗಿಲ್ಲ.",
        "$app install ചെയ്തിട്ടില്ല.",
    )

    fun stuck(app: String): String = pick(
        "I couldn't finish this in $app.",
        "$app-ல இதை முடிக்க முடியல.",
        "$app में यह पूरा नहीं हो पाया।",
        "$app లో ఇది పూర్తి చేయలేకపోయాను.",
        "$app ನಲ್ಲಿ ಇದನ್ನು ಮುಗಿಸಲು ಆಗಲಿಲ್ಲ.",
        "$app-ൽ ഇത് പൂർത്തിയാക്കാൻ കഴിഞ്ഞില്ല.",
    )

    fun needStations(): String = pick(
        "From which station to which station?",
        "எந்த station-ல இருந்து எந்த station-க்கு?",
        "किस स्टेशन से किस स्टेशन तक?",
        "ఏ station నుండి ఏ station కి?",
        "ಯಾವ station ಇಂದ ಯಾವ station ಗೆ?",
        "ഏത് station-ൽ നിന്ന് ഏത് station-ലേക്ക്?",
    )

    fun confirmMetro(from: String, to: String, returnTrip: Boolean, tickets: Int, fare: Int?): String {
        val kind = if (returnTrip) pick("return", "return", "रिटर्न", "return", "return", "return") else pick("single", "single", "सिंगल", "single", "single", "single")
        return pick(
            "Metro $from to $to, $kind, $tickets ticket${if (tickets > 1) "s" else ""}, ${rupees(fare)}. Go to payment?",
            "Metro $from-ல இருந்து $to-க்கு, $kind, $tickets ticket, ${rupees(fare)}. Payment-க்கு போகட்டுமா?",
            "मेट्रो $from से $to, $kind, $tickets टिकट, ${rupees(fare)}। पेमेंट पर जाऊँ?",
            "Metro $from నుండి $to కి, $kind, $tickets ticket, ${rupees(fare)}. Payment కి వెళ్లాలా?",
            "Metro $from ಇಂದ $to ಗೆ, $kind, $tickets ticket, ${rupees(fare)}. Payment ಗೆ ಹೋಗಲಾ?",
            "Metro $from-ൽ നിന്ന് $to-ലേക്ക്, $kind, $tickets ticket, ${rupees(fare)}. Payment-ലേക്ക് പോകട്ടെ?",
        )
    }

    fun metroHandover(fare: Int?): String = pick(
        "The payment screen is open. Please pay ${rupees(fare)} with your UPI app; I won't pay for you.",
        "Payment screen open ஆயிடுச்சு. ${rupees(fare)} உங்க UPI app-ல நீங்களே pay பண்ணுங்க.",
        "पेमेंट स्क्रीन खुल गई। ${rupees(fare)} अपने UPI ऐप से खुद पे करें।",
        "Payment screen open అయింది. ${rupees(fare)} మీ UPI app తో మీరే pay చేయండి.",
        "Payment screen open ಆಗಿದೆ. ${rupees(fare)} ನಿಮ್ಮ UPI app ನಲ್ಲಿ ನೀವೇ pay ಮಾಡಿ.",
        "Payment screen open ആയി. ${rupees(fare)} നിങ്ങളുടെ UPI app വഴി സ്വയം pay ചെയ്യൂ.",
    )

    fun notPaid(): String = pick(
        "Okay, I stopped before payment.",
        "சரி, payment-க்கு முன்னாடியே நிறுத்திட்டேன்.",
        "ठीक है, पेमेंट से पहले रुक गई।",
        "సరే, payment కి ముందే ఆపాను.",
        "ಸರಿ, payment ಗಿಂತ ಮೊದಲೇ ನಿಲ್ಲಿಸಿದೆ.",
        "ശരി, payment-ന് മുന്നേ നിർത്തി.",
    )
}
