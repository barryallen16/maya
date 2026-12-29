package app.maya.agent.core

data class ReplyLanguage(
    val code: String,
    val englishName: String,
    val nativeName: String,
    val speaker: String,
    val script: CharRange?,
)

object ReplyLanguages {
    const val AUTO = "auto"

    val TAMIL = ReplyLanguage("ta-IN", "Tamil", "தமிழ்", "gokul_ta_narration", '\u0B80'..'\u0BFF')
    val ENGLISH = ReplyLanguage("en-IN", "English", "English", "shubh_hi_customer", null)
    val HINDI = ReplyLanguage("hi-IN", "Hindi", "हिन्दी", "shubh_hi_customer", '\u0900'..'\u097F')
    val TELUGU = ReplyLanguage("te-IN", "Telugu", "తెలుగు", "tarun_te_narration", '\u0C00'..'\u0C7F')
    val KANNADA = ReplyLanguage("kn-IN", "Kannada", "ಕನ್ನಡ", "tarun_te_narration", '\u0C80'..'\u0CFF')
    val MALAYALAM = ReplyLanguage("ml-IN", "Malayalam", "മലയാളം", "sreejith_ml_customer", '\u0D00'..'\u0D7F')
    val BENGALI = ReplyLanguage("bn-IN", "Bengali", "বাংলা", "shubh_hi_customer", '\u0980'..'\u09FF')
    val MARATHI = ReplyLanguage("mr-IN", "Marathi", "मराठी", "soham_mr_narration", '\u0900'..'\u097F')
    val GUJARATI = ReplyLanguage("gu-IN", "Gujarati", "ગુજરાતી", "pooja_gu_conversational", '\u0A80'..'\u0AFF')
    val PUNJABI = ReplyLanguage("pa-IN", "Punjabi", "ਪੰਜਾਬੀ", "anand_pa_customer", '\u0A00'..'\u0A7F')
    val ODIA = ReplyLanguage("od-IN", "Odia", "ଓଡ଼ିଆ", "ipsita_or_customer", '\u0B00'..'\u0B7F')

    val ALL: List<ReplyLanguage> = listOf(
        TAMIL, ENGLISH, HINDI, TELUGU, KANNADA, MALAYALAM, BENGALI, MARATHI, GUJARATI, PUNJABI, ODIA,
    )

    val DEFAULT: ReplyLanguage = TAMIL

    val DEFAULT_AUTO_LANGUAGES: Set<ReplyLanguage> = ALL.toSet()

    val WRITTEN: Set<ReplyLanguage> = setOf(TAMIL, ENGLISH, HINDI)

    fun byCode(code: String?): ReplyLanguage? {
        val base = code?.trim()?.lowercase()?.replace('_', '-')?.substringBefore('-').orEmpty()
        if (base.isEmpty()) return null
        val wanted = if (base == "or") "od" else base
        return ALL.firstOrNull { it.code.substringBefore('-') == wanted }
    }

    fun pinned(pref: String?): ReplyLanguage? = pref?.takeIf { !it.equals(AUTO, ignoreCase = true) }?.let(::byCode)

    fun resolve(
        pref: String?,
        text: String,
        sttCode: String?,
        previous: ReplyLanguage?,
        allowedAuto: Set<ReplyLanguage> = ALL.toSet(),
    ): ReplyLanguage =
        pinned(pref) ?: detect(text, sttCode, previous, allowedAuto)

    fun detect(
        text: String,
        sttCode: String?,
        previous: ReplyLanguage?,
        allowedAuto: Set<ReplyLanguage> = ALL.toSet(),
    ): ReplyLanguage {
        val stt = byCode(sttCode)
        scriptLanguage(text, stt)?.takeIf { it in allowedAuto }?.let { return it }
        romanizedLanguage(text, previous)?.takeIf { it in allowedAuto }?.let { return it }
        if (stt != null && stt != ENGLISH && stt in allowedAuto) return stt
        if (isEnglishSentence(text) && ENGLISH in allowedAuto) return ENGLISH
        return previous?.takeIf { it in allowedAuto } ?: DEFAULT
    }

    fun isUnexpectedAutoLanguage(
        text: String,
        sttCode: String?,
        allowedAuto: Set<ReplyLanguage> = DEFAULT_AUTO_LANGUAGES,
    ): Boolean {
        val stt = byCode(sttCode)
        val script = scriptLanguage(text, stt)
        if (script != null && script !in allowedAuto) return true
        return stt != null && stt != ENGLISH && stt !in allowedAuto
    }

    fun scriptLanguage(text: String, stt: ReplyLanguage? = null): ReplyLanguage? {
        val counts = HashMap<ReplyLanguage, Int>()
        for (ch in text) {
            if (ch.code < 0x0900 || ch.code > 0x0DFF) continue
            val lang = SCRIPT_OWNERS.firstOrNull { ch in it.script!! } ?: continue
            counts[lang] = (counts[lang] ?: 0) + 1
        }
        val best = counts.maxByOrNull { it.value }?.key ?: return null
        return if (best == HINDI && stt == MARATHI) MARATHI else best
    }

    fun romanizedLanguage(text: String, previous: ReplyLanguage? = null): ReplyLanguage? {
        val lower = text.lowercase()
        val words = WORD.findAll(lower).map { it.value }.toList()
        if (words.isEmpty()) return null
        val scores = mapOf(
            TAMIL to words.count { it in TAMIL_WORDS } + TAMIL_ENDING.findAll(lower).count(),
            HINDI to words.count { it in HINDI_WORDS },
            TELUGU to words.count { it in TELUGU_WORDS },
        ).filterValues { it > 0 }
        if (scores.isEmpty()) return null
        val top = scores.values.max()
        val leaders = scores.filterValues { it == top }.keys
        return when {
            leaders.size == 1 -> leaders.first()
            previous != null && previous in leaders -> previous
            TAMIL in leaders -> TAMIL
            else -> leaders.first()
        }
    }

    fun isEnglishSentence(text: String): Boolean {
        if (text.any { it.code in 0x0900..0x0DFF }) return false
        val words = WORD.findAll(text.lowercase()).map { it.value }.toList()
        return words.size >= 2 && words.any { it in ENGLISH_WORDS }
    }

    private val SCRIPT_OWNERS = listOf(TAMIL, HINDI, TELUGU, KANNADA, MALAYALAM, BENGALI, GUJARATI, PUNJABI, ODIA)

    private val WORD = Regex("[a-z]+(?:'[a-z]+)?")

    private val TAMIL_ENDING = Regex("\\b[a-z]{2,}(?:kku|ukku|kitta|kitte)\\b|\\b[a-z]+-(?:kku|ukku|ku|la|le|aa|ah|nu|oda|kitta)\\b")

    private val TAMIL_WORDS = setOf(
        "pannu", "pannunga", "panni", "pannidu", "pannalam", "pannanum", "pannitten", "panren", "pannren", "pannuven",
        "sollu", "sollunga", "sollidu", "solla", "sonnaan", "sonnaa", "sonna", "solli", "sollittu",
        "anuppu", "anuppunga", "anuppidu", "anuppanum", "anuppitten", "anupu",
        "vendam", "vendaam", "venam", "venaam", "venda", "aama", "aamaa", "aamam", "illa", "illai", "illaye",
        "enna", "ennachu", "epdi", "eppadi", "eppo", "enga", "yaaru", "yaarukku", "yaar",
        "naan", "nee", "neenga", "unga", "enakku", "enaku", "ungalukku",
        "varen", "varuven", "poren", "poiten", "irukku", "iruku", "irukken", "irukkiya",
        "podu", "poodu", "paaru", "kelu", "koopdu", "kooptu", "vai", "vachidu", "vechidu", "vaikkanum",
        "nimisham", "nimishathula", "manikku", "theriyuma", "theriyum", "seri", "romba", "konjam",
        "paatu", "paattu", "adutha", "munthaiya", "kaattu", "kaatu", "niruthu", "nirutthu", "saapadu", "saaptiya",
        "veetukku", "veettukku", "veedu", "pakkathula", "ippo", "inniku", "innaiku", "naalaiku", "kaalai",
        "saayangalam", "raathiri", "onnu", "rendu", "moonu", "naalu", "anju", "onbadhu", "pathu", "thirumba",
        "puriyala", "kekkala", "mudiyala", "vandhuttaen", "vandhuten", "pogalam", "edu", "eduthu", "vachudu",
    )

    private val HINDI_WORDS = setOf(
        "karo", "karna", "karni", "karke", "kariye", "kijiye", "kijie", "kardo", "ko", "hai", "hain", "kya", "kaise",
        "kaisa", "kitna", "kitne", "kab", "kahan", "kaun", "kyun", "nahi", "nahin", "haan", "bhejo", "bhejna", "bhej",
        "batao", "bataiye", "bolo", "boliye", "kholo", "kholiye", "chalao", "chalaiye", "lagao", "lagaiye", "bajao",
        "mujhe", "mera", "meri", "mere", "humko", "aap", "aapka", "tum", "tumhara", "abhi", "aaj", "baje", "ghante",
        "ghanta", "wala", "wali", "ruko", "rukiye", "chalu", "accha", "achha", "theek", "thik", "hatao", "dikhao",
        "sunao", "gaana", "gana", "rupaye", "rakh", "rakhdo", "uthao", "phir", "aur", "mein", "liye", "se",
    )

    private val TELUGU_WORDS = setOf(
        "cheyyi", "cheyyandi", "cheyandi", "cheyu", "cheppu", "cheppandi", "cheppi", "pampu", "pampandi",
        "pampinchu", "pampinchandi", "enti", "endi", "ledu", "levu", "avunu", "kaadu", "vaddu", "chesi",
        "chesa", "chesanu", "chudu", "choodu", "chupinchu", "pettu", "pettandi", "petti", "ivvu", "ivvandi",
        "unnav", "unnaru", "nenu", "meeru", "nuvvu", "naaku", "neeku", "ippudu", "repu", "ninna", "nimishalu",
    )

    private val ENGLISH_WORDS = setOf(
        "the", "a", "an", "to", "for", "me", "my", "is", "it", "its", "what", "whats", "what's", "set", "call",
        "message", "send", "open", "play", "turn", "on", "off", "please", "show", "tell", "read", "reply", "search",
        "find", "navigate", "directions", "how", "when", "where", "who", "can", "you", "i", "will", "be", "at", "in",
        "of", "and", "timer", "alarm", "minutes", "minute", "hours", "hour", "time", "date", "today", "tomorrow",
        "volume", "up", "down", "mute", "unmute", "torch", "flashlight", "settings", "next", "previous", "pause",
        "saying", "that", "this", "video", "song", "music", "remind", "reminder", "wake", "late", "am", "pm",
        "take", "go", "home", "way", "near", "nearest", "any", "new", "messages", "with", "from", "about", "start",
        "stop", "do", "does", "are", "was", "there", "here", "now", "your", "our", "lights", "light", "battery",
    )
}
