package app.maya.stubs.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Locale

/**
 * One test switch: its [name] and allowed [values], the first being the default. A [numeric]
 * switch takes a whole number of at least 0 instead (for example a delay in milliseconds), with
 * [numericDefault] when unset.
 */
data class Switch(val name: String, val values: List<String> = ON_OFF, val numeric: Boolean = false, val numericDefault: Long = 0) {
    val default: String get() = if (numeric) numericDefault.toString() else values.first()

    /** The stored form of [raw], or null when it is not allowed. "true", "1" and "yes" mean "on". */
    fun normalize(raw: String): String? {
        val v = raw.trim().lowercase(Locale.ROOT)
        if (numeric) return v.toLongOrNull()?.takeIf { it >= 0 }?.toString()
        val mapped = if ("on" in values && "off" in values) {
            when (v) {
                "true", "1", "yes" -> "on"
                "false", "0", "no" -> "off"
                else -> v
            }
        } else v
        return mapped.takeIf { it in values }
    }

    companion object {
        val ON_OFF = listOf("off", "on")
    }
}

/**
 * The switches and one-shot actions a stub accepts, and the parsing rules for a config broadcast,
 * free of Android classes so they are unit tested. `reset` clears every switch first.
 */
class ConfigSpec(val switches: List<Switch>, val actions: Set<String> = emptySet()) {
    data class Update(val set: Map<String, String>, val reset: Boolean, val actions: List<String>, val errors: List<String>)

    private val byName = switches.associateBy { it.name }

    fun switch(name: String): Switch? = byName[name]

    /** Parses broadcast extras; the update applies nothing when [Update.errors] is not empty. */
    fun parse(extras: Map<String, Any?>): Update {
        val set = LinkedHashMap<String, String>()
        val actionsRun = ArrayList<String>()
        val errors = ArrayList<String>()
        var reset = false
        for ((key, value) in extras) {
            val text = value?.toString().orEmpty()
            when {
                key == RESET -> reset = Switch(RESET).normalize(text) == "on" || text.equals("all", ignoreCase = true)
                key in actions -> if (Switch(key).normalize(text) == "on") actionsRun.add(key)
                else -> {
                    val sw = byName[key]
                    val v = sw?.normalize(text)
                    when {
                        sw == null -> errors.add("unknown switch $key (known: ${switches.joinToString(", ") { it.name }})")
                        v == null -> errors.add("bad value $key=$text (allowed: ${if (sw.numeric) "a whole number" else sw.values.joinToString("|")})")
                        else -> set[key] = v
                    }
                }
            }
        }
        return Update(set, reset, actionsRun, errors)
    }

    /** The switches that differ from their defaults, in declaration order. */
    fun nonDefault(stored: Map<String, String>): Map<String, String> =
        switches.mapNotNull { sw -> stored[sw.name]?.takeIf { it != sw.default }?.let { sw.name to it } }.toMap(LinkedHashMap())

    companion object {
        const val RESET = "reset"
    }
}

/**
 * Test switches, stored per app until a `reset`, so they survive `am force-stop`. Screens read
 * them when they open. Set them with the app's [ConfigReceiver]; see the README.
 */
object StubConfig {
    private const val PREFS = "stub-config"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(context: Context, sw: Switch): String = prefs(context).getString(sw.name, null) ?: sw.default

    fun isOn(context: Context, sw: Switch): Boolean = get(context, sw) == "on"

    fun number(context: Context, sw: Switch): Long = get(context, sw).toLongOrNull() ?: sw.numericDefault

    fun stored(context: Context): Map<String, String> =
        prefs(context).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    /** Writes synchronously, so a force-stop right after the broadcast keeps the values. */
    fun apply(context: Context, update: ConfigSpec.Update) {
        val edit = prefs(context).edit()
        if (update.reset) edit.clear()
        for ((k, v) in update.set) edit.putString(k, v)
        edit.commit()
    }
}

/**
 * Receives `<package>.stub.CONFIG`. The manifest entry requires android.permission.DUMP, which
 * only the shell and the system hold, and it acts only on an emulator:
 *
 *   adb shell am broadcast -a com.rapido.passenger.stub.CONFIG -p com.rapido.passenger \
 *       --include-stopped-packages --es promo on --es surge on
 *
 * The reply is `result=1` and the switches that differ from their defaults as JSON, or
 * `result=2` and the reason when nothing was applied. Each applied broadcast is also recorded
 * as a `config` event.
 */
abstract class ConfigReceiver : BroadcastReceiver() {
    abstract val spec: ConfigSpec

    /** Runs a one-shot action such as `mark_paid` and returns a short outcome for the reply. */
    protected open fun runAction(context: Context, action: String): String = "unsupported"

    override fun onReceive(context: Context, intent: Intent) {
        if (!Emulator.isEmulator()) {
            reply(2, "refused: not an emulator")
            return
        }
        @Suppress("DEPRECATION")
        val extras = intent.extras?.let { b -> b.keySet().sorted().associateWith { b.get(it) } } ?: emptyMap()
        val update = spec.parse(extras)
        if (update.errors.isNotEmpty()) {
            reply(2, "rejected: " + update.errors.joinToString("; "))
            return
        }
        StubConfig.apply(context, update)
        val outcomes = LinkedHashMap<String, String>()
        for (action in update.actions) outcomes[action] = runAction(context, action)
        val now = spec.nonDefault(StubConfig.stored(context))
        EventLog.record(context, "config", linkedMapOf("set" to update.set, "reset" to update.reset, "actions" to outcomes, "config" to now))
        val reply = LinkedHashMap<String, Any?>()
        reply["config"] = now
        if (outcomes.isNotEmpty()) reply["actions"] = outcomes
        reply(1, Json.write(reply))
    }

    private fun reply(code: Int, data: String) {
        if (isOrderedBroadcast) setResult(code, data, null)
    }
}

/** True only on the Android emulator, so test switches never act on a real phone. */
object Emulator {
    fun isEmulator(): Boolean = looksLikeEmulator(Build.HARDWARE, Build.PRODUCT, Build.FINGERPRINT, Build.MODEL)

    fun looksLikeEmulator(hardware: String?, product: String?, fingerprint: String?, model: String?): Boolean {
        val h = hardware.orEmpty().lowercase(Locale.ROOT)
        val p = product.orEmpty().lowercase(Locale.ROOT)
        val f = fingerprint.orEmpty().lowercase(Locale.ROOT)
        val m = model.orEmpty().lowercase(Locale.ROOT)
        return h == "ranchu" || h == "goldfish" ||
            p.startsWith("sdk_") || p.startsWith("sdk_gphone") || p.contains("emulator") ||
            f.startsWith("generic") || f.contains("/sdk_gphone") || f.contains(":emulator") ||
            m.startsWith("sdk_gphone") || m.contains("android sdk built for")
    }
}
