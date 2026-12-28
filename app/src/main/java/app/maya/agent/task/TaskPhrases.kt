package app.maya.agent.task

/**
 * What a task flow says, in the turn's language: English, Tamil or Hindi. Short, spoken lines;
 * place names stay as the app shows them.
 */
class TaskPhrases(private val lang: String) {
    private fun pick(en: String, ta: String, hi: String): String = when (lang) {
        "ta" -> ta
        "hi" -> hi
        else -> en
    }

    private fun rupees(n: Int?): String = n?.let { pick("$it rupees", "$it ரூபாய்", "$it रुपये") } ?: ""
    private fun mins(n: Int?): String = n?.let { pick("$it min", "$it நிமிஷம்", "$it मिनट") } ?: ""

    fun choicesLine(choices: List<Choice>): String =
        choices.joinToString(". ") { c -> listOf(c.name, rupees(c.fare), mins(c.etaMinutes)).filter { it.isNotEmpty() }.joinToString(", ") }

    fun whichRide(choices: List<Choice>, surge: Boolean): String {
        val surgeNote = if (surge) pick("Fares are higher right now. ", "இப்போ fare கொஞ்சம் அதிகம். ", "अभी किराया ज़्यादा है। ") else ""
        return surgeNote + choicesLine(choices) + ". " + pick("Which one?", "எது வேணும்?", "कौन सा चाहिए?")
    }

    fun whichPlace(names: List<String>): String =
        names.joinToString(", ") + ". " + pick("Which one?", "இதுல எது?", "इनमें से कौन सा?")

    fun faresOnly(choices: List<Choice>, surge: Boolean): String {
        val surgeNote = if (surge) pick(" Fares are higher right now.", " இப்போ fare கொஞ்சம் அதிகம்.", " अभी किराया ज़्यादा है।") else ""
        return choicesLine(choices) + "." + surgeNote
    }

    fun notUnderstood(): String = pick("Sorry, which one?", "புரியல, எது வேணும்?", "समझ नहीं आया, कौन सा?")

    fun confirmRide(choice: Choice, drop: String, pickup: String?, payment: String): String {
        val from = pickup?.let { pick(" from $it", " $it-ல இருந்து", " $it से") } ?: ""
        return pick(
            "Book ${choice.name}$from to $drop, ${rupees(choice.fare)}, $payment?",
            "${choice.name}$from $drop-க்கு, ${rupees(choice.fare)}, $payment. Book பண்ணட்டுமா?",
            "${choice.name}$from $drop तक, ${rupees(choice.fare)}, $payment. बुक करूँ?",
        )
    }

    fun booked(choice: Choice, captain: String?, vehicle: String?, otp: String?, eta: Int?, codeName: String = "OTP"): String {
        val who = listOfNotNull(captain, vehicle).joinToString(", ")
        val parts = listOfNotNull(
            pick("${choice.name} booked", "${choice.name} book ஆயிடுச்சு", "${choice.name} बुक हो गया"),
            who.takeIf { it.isNotEmpty() },
            otp?.let { "$codeName $it" },
            eta?.let { pick("arriving in $it min", "$it நிமிஷத்துல வருவாங்க", "$it मिनट में पहुँचेंगे") },
        )
        return parts.joinToString(". ") + "."
    }

    fun searchingCaptain(choice: Choice): String =
        pick("${choice.name} booked. Looking for a captain now.", "${choice.name} book பண்ணிட்டேன். Captain தேடிட்டு இருக்கு.", "${choice.name} बुक किया। कैप्टन ढूँढ रहे हैं।")

    fun noCaptains(): String = pick("No captains are available right now.", "இப்போ captain யாரும் இல்ல.", "अभी कोई कैप्टन उपलब्ध नहीं है।")

    fun cashUnavailable(choice: Choice): String = pick(
        "Cash isn't available for ${choice.name}. Please choose the payment yourself; I've stopped here.",
        "${choice.name}-க்கு Cash இல்ல. Payment நீங்களே select பண்ணுங்க, நான் இங்கயே நிறுத்திட்டேன்.",
        "${choice.name} के लिए कैश नहीं है। पेमेंट आप खुद चुनें, मैं यहीं रुक गई।",
    )

    fun notBooked(): String = pick("Okay, not booked.", "சரி, book பண்ணல.", "ठीक है, बुक नहीं किया।")

    fun placeNotFound(place: String): String =
        pick("I couldn't find $place in the app.", "$place app-ல கிடைக்கல.", "$place ऐप में नहीं मिला।")

    fun needDestination(): String = pick("Where to?", "எங்க போகணும்?", "कहाँ जाना है?")

    fun notInstalled(app: String): String = pick("$app isn't installed.", "$app install பண்ணல.", "$app इंस्टॉल नहीं है।")

    fun stuck(app: String): String = pick("I couldn't finish this in $app.", "$app-ல இதை முடிக்க முடியல.", "$app में यह पूरा नहीं हो पाया।")

    fun needStations(): String = pick("From which station to which station?", "எந்த station-ல இருந்து எந்த station-க்கு?", "किस स्टेशन से किस स्टेशन तक?")

    fun confirmMetro(from: String, to: String, returnTrip: Boolean, tickets: Int, fare: Int?): String {
        val kind = if (returnTrip) pick("return", "return", "रिटर्न") else pick("single", "single", "सिंगल")
        return pick(
            "Metro $from to $to, $kind, $tickets ticket${if (tickets > 1) "s" else ""}, ${rupees(fare)}. Go to payment?",
            "Metro $from-ல இருந்து $to-க்கு, $kind, $tickets ticket, ${rupees(fare)}. Payment-க்கு போகட்டுமா?",
            "मेट्रो $from से $to, $kind, $tickets टिकट, ${rupees(fare)}। पेमेंट पर जाऊँ?",
        )
    }

    fun metroHandover(fare: Int?): String = pick(
        "The payment screen is open. Please pay ${rupees(fare)} with your UPI app; I won't pay for you.",
        "Payment screen open ஆயிடுச்சு. ${rupees(fare)} உங்க UPI app-ல நீங்களே pay பண்ணுங்க.",
        "पेमेंट स्क्रीन खुल गई। ${rupees(fare)} अपने UPI ऐप से खुद पे करें।",
    )

    fun notPaid(): String = pick("Okay, I stopped before payment.", "சரி, payment-க்கு முன்னாடியே நிறுத்திட்டேன்.", "ठीक है, पेमेंट से पहले रुक गई।")
}
