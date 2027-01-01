package app.maya.agent.core

enum class CapabilityCategory(val label: String, val spokenTa: String, val spokenHi: String) {
    MESSAGING("messaging", "WhatsApp message", "WhatsApp message"),
    VIDEO("video", "YouTube", "YouTube"),
    MUSIC("music", "music", "music"),
    FOOD("food", "food delivery", "food delivery"),
    GROCERIES("groceries", "groceries", "groceries"),
    RIDES("rides", "rides", "rides"),
    METRO("metro", "Chennai metro", "Chennai metro"),
    TASKS("tasks", "tasks", "tasks"),
    MAPS("maps", "Maps", "Maps"),
    SOCIAL("social", "Instagram", "Instagram"),
    EMAIL("email", "email", "email"),
    SHOPPING("shopping", "shopping", "shopping"),
}

data class AppCapability(
    val id: String,
    val label: String,
    val packages: Set<String>,
    val storePackage: String,
    val category: CapabilityCategory,
    val summary: String,
    val triggers: List<String> = emptyList(),
    val regionNote: String? = null,
)

data class CapabilitySnapshot(
    val builtIn: List<String>,
    val ready: List<AppCapability>,
    val unlock: List<AppCapability>,
    val otherRideApps: List<AppCapability>,
)

object AppCapabilities {
    const val MAX_SPOKEN_CATEGORIES = 4

    val BUILT_IN: List<String> = listOf(
        "Timers, alarms, and reminders",
        "Torch, volume, and media controls",
        "Time, date, and quick math",
        "Phone calls and system settings",
    )

    val ALL: List<AppCapability> = listOf(
        AppCapability(
            id = "whatsapp",
            label = "WhatsApp",
            packages = setOf("com.whatsapp", "com.whatsapp.w4b"),
            storePackage = "com.whatsapp",
            category = CapabilityCategory.MESSAGING,
            summary = "Send messages, read alerts, reply, make calls, and draft group polls",
            triggers = listOf("whatsapp", "group poll"),
        ),
        AppCapability(
            id = "youtube",
            label = "YouTube",
            packages = setOf(DeepLinks.YOUTUBE, DeepLinks.YOUTUBE_MORPHE),
            storePackage = DeepLinks.YOUTUBE,
            category = CapabilityCategory.VIDEO,
            summary = "Search and play videos or open a channel's latest upload",
            triggers = listOf("youtube", "yt"),
        ),
        AppCapability(
            id = "youtube_music",
            label = "YouTube Music",
            packages = setOf(DeepLinks.YOUTUBE_MUSIC, DeepLinks.YOUTUBE_MUSIC_MORPHE),
            storePackage = DeepLinks.YOUTUBE_MUSIC,
            category = CapabilityCategory.MUSIC,
            summary = "Search and play songs, albums, and playlists",
            triggers = listOf("youtube music", "yt music", "ytmusic"),
        ),
        AppCapability(
            id = "spotify",
            label = "Spotify",
            packages = setOf(DeepLinks.SPOTIFY),
            storePackage = DeepLinks.SPOTIFY,
            category = CapabilityCategory.MUSIC,
            summary = "Search and play songs and playlists",
            triggers = listOf("spotify"),
        ),
        AppCapability(
            id = "swiggy",
            label = "Swiggy",
            packages = setOf(DeepLinks.SWIGGY),
            storePackage = DeepLinks.SWIGGY,
            category = CapabilityCategory.FOOD,
            summary = "Search food and Instamart groceries up to checkout",
            triggers = listOf("swiggy", "instamart"),
        ),
        AppCapability(
            id = "zomato",
            label = "Zomato",
            packages = setOf(DeepLinks.ZOMATO),
            storePackage = DeepLinks.ZOMATO,
            category = CapabilityCategory.FOOD,
            summary = "Search restaurants and dishes up to checkout",
            triggers = listOf("zomato"),
        ),
        AppCapability(
            id = "blinkit",
            label = "Blinkit",
            packages = setOf(DeepLinks.BLINKIT),
            storePackage = DeepLinks.BLINKIT,
            category = CapabilityCategory.GROCERIES,
            summary = "Search groceries and daily essentials",
            triggers = listOf("blinkit"),
        ),
        AppCapability(
            id = "rapido",
            label = "Rapido",
            packages = setOf(DeepLinks.RAPIDO),
            storePackage = DeepLinks.RAPIDO,
            category = CapabilityCategory.RIDES,
            summary = "Check fares and book bike, auto, or cab rides",
            triggers = listOf("rapido"),
        ),
        AppCapability(
            id = "uber",
            label = "Uber",
            packages = setOf(DeepLinks.UBER),
            storePackage = DeepLinks.UBER,
            category = CapabilityCategory.RIDES,
            summary = "Check fares and book auto or cab rides",
            triggers = listOf("uber"),
        ),
        AppCapability(
            id = "ola",
            label = "Ola",
            packages = setOf("com.olacabs.customer"),
            storePackage = "com.olacabs.customer",
            category = CapabilityCategory.RIDES,
            summary = "Check fares and book auto or cab rides",
            triggers = listOf("ola"),
        ),
        AppCapability(
            id = "namma_yatri",
            label = "Namma Yatri",
            packages = setOf(DeepLinks.NAMMA_YATRI),
            storePackage = DeepLinks.NAMMA_YATRI,
            category = CapabilityCategory.RIDES,
            summary = "Check fares and book auto or cab rides",
            triggers = listOf("namma yatri", "nammayatri"),
        ),
        AppCapability(
            id = "chennai_one",
            label = "Chennai One",
            packages = setOf("in.mobility.cumta"),
            storePackage = "in.mobility.cumta",
            category = CapabilityCategory.METRO,
            summary = "Look up fares and prepare Chennai metro tickets",
            triggers = listOf("chennai one", "metro ticket"),
            regionNote = "Chennai metro tickets",
        ),
        AppCapability(
            id = "google_tasks",
            label = "Google Tasks",
            packages = setOf(DeepLinks.GOOGLE_TASKS),
            storePackage = DeepLinks.GOOGLE_TASKS,
            category = CapabilityCategory.TASKS,
            summary = "Read checklists, add new tasks, and check off confirmed items",
            triggers = listOf("google tasks", "gtasks"),
        ),
        AppCapability(
            id = "maps",
            label = "Google Maps",
            packages = setOf(DeepLinks.MAPS),
            storePackage = DeepLinks.MAPS,
            category = CapabilityCategory.MAPS,
            summary = "Start navigation, check routes, and search nearby places",
            triggers = listOf("google maps", "gmaps"),
        ),
        AppCapability(
            id = "netflix",
            label = "Netflix",
            packages = setOf(DeepLinks.NETFLIX),
            storePackage = DeepLinks.NETFLIX,
            category = CapabilityCategory.VIDEO,
            summary = "Search movies and shows",
            triggers = listOf("netflix"),
        ),
        AppCapability(
            id = "instagram",
            label = "Instagram",
            packages = setOf(DeepLinks.INSTAGRAM),
            storePackage = DeepLinks.INSTAGRAM,
            category = CapabilityCategory.SOCIAL,
            summary = "Open profiles and DMs",
            triggers = listOf("instagram", "insta"),
        ),
        AppCapability(
            id = "telegram",
            label = "Telegram",
            packages = setOf(DeepLinks.TELEGRAM),
            storePackage = DeepLinks.TELEGRAM,
            category = CapabilityCategory.MESSAGING,
            summary = "Open chats by username",
            triggers = listOf("telegram"),
        ),
        AppCapability(
            id = "gmail",
            label = "Gmail",
            packages = setOf(DeepLinks.GMAIL),
            storePackage = DeepLinks.GMAIL,
            category = CapabilityCategory.EMAIL,
            summary = "Open compose drafts to an email address",
            triggers = listOf("gmail"),
        ),
        AppCapability(
            id = "amazon",
            label = "Amazon",
            packages = setOf("in.amazon.mShop.android.shopping"),
            storePackage = "in.amazon.mShop.android.shopping",
            category = CapabilityCategory.SHOPPING,
            summary = "Open Amazon and search products",
            triggers = listOf("amazon"),
        ),
        AppCapability(
            id = "flipkart",
            label = "Flipkart",
            packages = setOf("com.flipkart.android"),
            storePackage = "com.flipkart.android",
            category = CapabilityCategory.SHOPPING,
            summary = "Open Flipkart and search products",
            triggers = listOf("flipkart"),
        ),
    )

    private val BY_PACKAGE: Map<String, AppCapability> = buildMap {
        for (cap in ALL) {
            put(cap.storePackage, cap)
            for (pkg in cap.packages) put(pkg, cap)
        }
    }

    private val BLOCKED_PAYMENT_PACKAGES: Set<String> = setOf(
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
    )

    private val CAPABILITY_QUERY_REGEX = Regex(
        "^(?:(?:hey|hi|ok|okay)\\s+maya[,\\s]*)?" +
            "(?:what(?: all)? can you do|what apps (?:do you support|work)|which apps work|show (?:me )?your (?:features|capabilities|apps)" +
            "|what can maya do|help me with what you can do|list (?:supported )?apps" +
            "|enna(?: ellam)? panna mudiyum|endha apps work aagum|maya enna panna mudiyum" +
            "|என்ன(?: எல்லாம்)? பண்ண முடியும்|எந்த apps work ஆகும்|kya kar sakti ho|tum kya kar sakte ho|kaunse apps chalte hai)$",
        RegexOption.IGNORE_CASE,
    )

    fun isCapabilityQuery(utterance: String): Boolean =
        CAPABILITY_QUERY_REGEX.matches(utterance.trim().trimEnd('?', '.', '!').trim())

    fun findByPackage(packageName: String?): AppCapability? {
        val clean = packageName?.trim().orEmpty()
        if (clean.isEmpty() || clean in BLOCKED_PAYMENT_PACKAGES) return null
        return BY_PACKAGE[clean]
    }

    fun isInstalled(cap: AppCapability, installedPackages: Set<String>): Boolean =
        cap.packages.any { it in installedPackages }

    fun snapshot(installedPackages: Set<String>): CapabilitySnapshot {
        val ready = ALL.filter { isInstalled(it, installedPackages) }
        val hasRideApp = ready.any { it.category == CapabilityCategory.RIDES }
        val missing = ALL.filterNot { isInstalled(it, installedPackages) }
        val otherRideApps = if (hasRideApp) missing.filter { it.category == CapabilityCategory.RIDES } else emptyList()
        val unlock = if (hasRideApp) missing.filterNot { it.category == CapabilityCategory.RIDES } else missing
        return CapabilitySnapshot(
            builtIn = BUILT_IN,
            ready = ready,
            unlock = unlock,
            otherRideApps = otherRideApps,
        )
    }

    fun storeIntent(storePackage: String): IntentSpec? {
        if (storePackage in BLOCKED_PAYMENT_PACKAGES) return null
        return DeepLinks.build(DeepLinks.PLAY_STORE, LinkAction.ENTITY, storePackage)
    }

    fun missingPromptLines(installedPackages: Set<String>): String {
        val missing = snapshot(installedPackages).unlock
        if (missing.isEmpty()) return ""
        return missing.joinToString("\n") { cap ->
            val region = cap.regionNote?.let { " [$it]" }.orEmpty()
            "- ${cap.label} (${cap.storePackage}): ${cap.category.label}$region - ${cap.summary}"
        }
    }

    fun missingPackages(installedPackages: Set<String>): Set<String> =
        snapshot(installedPackages).let { snap ->
            (snap.unlock + snap.otherRideApps).map { it.storePackage }.toSet()
        }

    fun findMissingMention(utterance: String, installedPackages: Set<String>): AppCapability? {
        val norm = " " + ContactResolver.normalize(utterance) + " "
        if (norm.isBlank()) return null
        return snapshot(installedPackages).unlock.firstOrNull { cap ->
            cap.triggers.any { t ->
                val cleaned = ContactResolver.normalize(t)
                cleaned.length >= 2 && norm.contains(" $cleaned ")
            }
        }
    }

    fun spokenSummary(snapshot: CapabilitySnapshot, lang: ReplyLanguage): String {
        val topCategories = snapshot.ready
            .map { it.category }
            .distinct()
            .take(MAX_SPOKEN_CATEGORIES)
        val firstUnlock = snapshot.unlock.firstOrNull { it.regionNote == null } ?: snapshot.unlock.firstOrNull()
        val listEn = topCategories.joinToString(", ") { it.label }
        val listTa = topCategories.joinToString(", ") { it.spokenTa }
        val listHi = topCategories.joinToString(", ") { it.spokenHi }
        return when (lang) {
            ReplyLanguages.TAMIL -> {
                val base = if (topCategories.isEmpty()) {
                    "Timer, alarm, call, settings மாதிரியான basic actions பண்ணலாம்."
                } else {
                    "இப்போ $listTa, அப்புறம் timer, alarm, call பண்ணலாம்."
                }
                val extra = firstUnlock?.let { " ${it.label} install பண்ணா இன்னும் use பண்ணலாம்." }.orEmpty()
                "$base$extra Full list Maya Settings-ல பாருங்க."
            }
            ReplyLanguages.HINDI -> {
                val base = if (topCategories.isEmpty()) {
                    "अभी timer, alarm, call और settings जैसे काम कर सकती हूँ।"
                } else {
                    "अभी $listHi, और timer, alarm, call कर सकती हूँ।"
                }
                val extra = firstUnlock?.let { " ${it.label} install करने से और काम खुलेंगे।" }.orEmpty()
                "$base$extra पूरी list Maya Settings में देखें।"
            }
            else -> {
                val base = if (topCategories.isEmpty()) {
                    "Right now I can handle timers, alarms, calls, and settings."
                } else {
                    "Right now I can help with $listEn, plus timers, alarms, and calls."
                }
                val extra = firstUnlock?.let { " Install ${it.label} to unlock more." }.orEmpty()
                "$base$extra Check Maya Settings for the full list."
            }
        }
    }

    fun missingAppQuestion(cap: AppCapability, action: String?, lang: ReplyLanguage): String {
        val act = action?.trim()?.take(80).orEmpty()
        return when (lang) {
            ReplyLanguages.TAMIL -> {
                val why = if (act.isNotEmpty()) " $act பண்ண" else ""
                "${cap.label} install பண்ணல.$why Play Store-ல ${cap.label} open பண்ணட்டுமா?"
            }
            ReplyLanguages.HINDI -> {
                val why = if (act.isNotEmpty()) " $act के लिए" else ""
                "${cap.label} install नहीं है।$why Play Store में ${cap.label} खोलूँ?"
            }
            else -> {
                val why = if (act.isNotEmpty()) " so I can $act" else ""
                "${cap.label} isn't installed$why. Open Play Store to install ${cap.label}?"
            }
        }
    }
}
