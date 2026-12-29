package app.maya.contracts

/** App-private account and preference state; never logged and never sent to the LLM. Base design §5.6 (`AccountPrefsData`). */
data class AccountPrefsData(
    val whatsappAccount: TwinChoice = TwinChoice.ASK,
    val defaultSim: SimChoice = SimChoice(null),
    val clockPackage: String? = null,
    val ridePayment: String = "Cash",
    val rideSavedPickup: String? = null,
    val savedHome: String? = null,
    val savedWork: String? = null,
    val messageChannelByContact: Map<Long, MessageChannel> = emptyMap(),
    val languages: Set<Lang> = setOf(Lang.TA, Lang.EN),
    val wakeMode: WakeMode = WakeMode.OFF,
    val caregivers: List<Long> = emptyList(),
    val pasteOptIn: Boolean = false,
    val instagramAccount: String? = null,
)
