package app.maya.agent.task

/** One choice read off the screen, for example a ride category with its fare and pickup time. */
data class Choice(
    val name: String,
    val fare: Int?,
    val etaMinutes: Int?,
    val nodeId: Int,
)

/**
 * Turns the user's answer to "which one?" into one of the choices without a model call when the
 * answer names, numbers or ranks one: "auto", "the second one", "rendavathu", "cheapest",
 * "seekiram varra", "बाइक". Returns null when the answer does not pick exactly one.
 */
object ChoiceResolver {
    private val ALIASES = listOf(
        Regex("ஆட்டோ|ऑटो|rickshaw|ரிக்ஷா") to "auto",
        Regex("பைக்|बाइक|bike|motorbike|two ?wheeler|scooty") to "bike",
        Regex("கார்|டாக்ஸி|டாக்சி|कैब|टैक्सी|कार|\\bcar\\b|taxi") to "cab",
    )
    private val ORDINALS = listOf(
        Regex("\\b(first|1st|number one|onnu|ondru|mudhal|modhal|pehla|pehli)\\b|முதல்|பர்ஸ்ட்|पहला|पहली") to 0,
        Regex("\\b(second|2nd|two|rendu|rendavathu|randavathu|doosra|dusra|doosri)\\b|இரண்டாவது|ரெண்டாவது|दूसरा|दूसरी") to 1,
        Regex("\\b(third|3rd|three|moonu|moonavathu|teesra|tisra)\\b|மூணாவது|மூன்றாவது|तीसरा|तीसरी") to 2,
        Regex("\\b(fourth|4th|four|naalu|naalavathu|chautha)\\b|நாலாவது|चौथा") to 3,
    )
    private val LAST = Regex("\\b(last|kadaisi)\\b|கடைசி|आखिरी")
    private val CHEAPEST = Regex("\\b(cheap|cheapest|cheaper|lowest|low price|less|kammi|kammiya|kam|sasta|sasti)\\b|கம்மி|குறைவா|சீப்|सस्ता|सस्ती|कम")
    private val FASTEST = Regex("\\b(fast|fastest|quick|quickest|soon|soonest|seekiram|sikkiram|jaldi)\\b|சீக்கிரம்|ஜல்தி|जल्दी")

    fun resolve(answer: String, choices: List<Choice>): Int? {
        if (choices.isEmpty()) return null
        if (choices.size == 1 && isYes(answer)) return 0
        val text = answer.lowercase()
        val canon = ALIASES.fold(text) { acc, (re, word) -> re.replace(acc, " $word ") }
        // A named category wins: most of its words said, then fewest unsaid words ("bike" is Bike, not
        // Bike Lite); a true tie ("cab" with Cab Economy and Cab Premium) goes to the cheaper one.
        val said = ScreenQuery.words(canon).toSet()
        val named = choices.indices
            .map { i -> Triple(i, ScreenQuery.words(choices[i].name), 0) }
            .filter { (_, ws, _) -> ws.isNotEmpty() && ws.first() in said }
            .map { (i, ws, _) -> Triple(i, ws.count { it in said }, ws.count { it !in said }) }
        if (named.isNotEmpty()) {
            val bestHits = named.maxOf { it.second }
            val fewestExtra = named.filter { it.second == bestHits }.minOf { it.third }
            return named.filter { it.second == bestHits && it.third == fewestExtra }
                .minByOrNull { choices[it.first].fare ?: Int.MAX_VALUE }?.first
        }
        if (CHEAPEST.containsMatchIn(text)) return choices.indices.minByOrNull { choices[it].fare ?: Int.MAX_VALUE }
        if (FASTEST.containsMatchIn(text)) return choices.indices.minByOrNull { choices[it].etaMinutes ?: Int.MAX_VALUE }
        if (LAST.containsMatchIn(text)) return choices.lastIndex
        ORDINALS.firstOrNull { (re, _) -> re.containsMatchIn(text) }?.let { (_, i) -> if (i < choices.size) return i }
        return null
    }

    private val YES = Regex("^(yes|yeah|yep|ok|okay|sure|seri|sari|aama|aamaa|haan|ha|ji|theek hai|book|book it|போடு|சரி|ஆமா|हाँ|हां|ठीक है)\\b", RegexOption.IGNORE_CASE)
    private val NO = Regex("^(no|nope|nah|vendam|venda|illa|nahi|mat|cancel|stop|வேண்டாம்|வேணாம்|இல்ல|नहीं|मत)\\b", RegexOption.IGNORE_CASE)

    fun isYes(answer: String): Boolean = YES.containsMatchIn(answer.trim())

    fun isNo(answer: String): Boolean = NO.containsMatchIn(answer.trim())
}
