package app.maya.memory.prefs

import app.maya.contracts.AccountPrefsData
import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.Lang
import app.maya.contracts.MessageChannel
import app.maya.contracts.SimChoice
import app.maya.contracts.TwinChoice
import app.maya.contracts.WakeMode
import app.maya.contracts.canonical

/**
 * Canonical JSON codec for [AccountPrefsData]. Base design §3.2 (core JSON helper), §7.
 * Every declared field is encoded; missing fields decode to the contracts defaults.
 */
internal object AccountPrefsCodec {

    /** Encodes [data] as canonical JSON (sorted keys, no whitespace, NFC strings). */
    fun encode(data: AccountPrefsData): String = JsonValue.Obj(
        linkedMapOf<String, JsonValue>(
            "whatsappAccount" to JsonValue.Str(data.whatsappAccount.name),
            "defaultSim" to JsonValue.Obj(
                mapOf("phoneAccountId" to data.defaultSim.phoneAccountId.strOrNull()),
            ),
            "clockPackage" to data.clockPackage.strOrNull(),
            "ridePayment" to JsonValue.Str(data.ridePayment),
            "rideSavedPickup" to data.rideSavedPickup.strOrNull(),
            "savedHome" to data.savedHome.strOrNull(),
            "savedWork" to data.savedWork.strOrNull(),
            "messageChannelByContact" to JsonValue.Obj(
                data.messageChannelByContact.entries.associate { (id, ch) -> id.toString() to JsonValue.Str(ch.name) },
            ),
            "languages" to JsonValue.Arr(data.languages.map { JsonValue.Str(it.name) }),
            "wakeMode" to JsonValue.Str(data.wakeMode.name),
            "caregivers" to JsonValue.Arr(data.caregivers.map { JsonValue.int(it) }),
            "pasteOptIn" to JsonValue.bool(data.pasteOptIn),
            "instagramAccount" to data.instagramAccount.strOrNull(),
        ),
    ).canonical()

    /** Decodes canonical JSON written by [encode]; malformed input returns null. */
    fun decode(blob: String): AccountPrefsData? {
        val tree = try {
            Json.parse(blob)
        } catch (e: IllegalArgumentException) {
            return null
        }
        if (tree !is JsonValue.Obj) return null
        val defaults = AccountPrefsData()
        return AccountPrefsData(
            whatsappAccount = tree.str("whatsappAccount")?.let { TwinChoice.valueOf(it) } ?: defaults.whatsappAccount,
            defaultSim = tree.obj("defaultSim")?.str("phoneAccountId")?.let { SimChoice(it) } ?: defaults.defaultSim,
            clockPackage = tree.str("clockPackage"),
            ridePayment = tree.str("ridePayment") ?: defaults.ridePayment,
            rideSavedPickup = tree.str("rideSavedPickup"),
            savedHome = tree.str("savedHome"),
            savedWork = tree.str("savedWork"),
            messageChannelByContact = tree.obj("messageChannelByContact")?.entries?.mapNotNull { (id, ch) ->
                val key = id.toLongOrNull() ?: return@mapNotNull null
                val channel = runCatching { MessageChannel.valueOf((ch as JsonValue.Str).value) }.getOrNull()
                    ?: return@mapNotNull null
                key to channel
            }?.toMap() ?: defaults.messageChannelByContact,
            languages = tree.arr("languages")?.items?.mapNotNull { (it as? JsonValue.Str)?.value }
                ?.mapNotNull { runCatching { Lang.valueOf(it) }.getOrNull() }?.toSet()
                ?: defaults.languages,
            wakeMode = tree.str("wakeMode")?.let { runCatching { WakeMode.valueOf(it) }.getOrNull() }
                ?: defaults.wakeMode,
            caregivers = tree.arr("caregivers")?.items?.mapNotNull {
                (it as? JsonValue.IntNum)?.value?.toLong()
            }?.map { it } ?: defaults.caregivers,
            pasteOptIn = (tree.entries["pasteOptIn"] as? JsonValue.Bool)?.value ?: defaults.pasteOptIn,
            instagramAccount = tree.str("instagramAccount"),
        )
    }

    private fun String?.strOrNull(): JsonValue = this?.let { JsonValue.Str(it) } ?: JsonValue.Null

    private fun JsonValue.Obj.str(key: String): String? = (entries[key] as? JsonValue.Str)?.value

    private fun JsonValue.Obj.obj(key: String): JsonValue.Obj? = entries[key] as? JsonValue.Obj

    private fun JsonValue.Obj.arr(key: String): JsonValue.Arr? = entries[key] as? JsonValue.Arr
}
