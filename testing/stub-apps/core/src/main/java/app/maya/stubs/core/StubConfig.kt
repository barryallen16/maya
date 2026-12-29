package app.maya.stubs.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Locale

data class Switch(val name: String, val values: List<String> = ON_OFF, val numeric: Boolean = false, val numericDefault: Long = 0) {
    val default: String get() = if (numeric) numericDefault.toString() else values.first()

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

class ConfigSpec(val switches: List<Switch>, val actions: Set<String> = emptySet()) {
    data class Update(val set: Map<String, String>, val reset: Boolean, val actions: List<String>, val errors: List<String>)

    private val byName = switches.associateBy { it.name }

    fun switch(name: String): Switch? = byName[name]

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

    fun nonDefault(stored: Map<String, String>): Map<String, String> =
        switches.mapNotNull { sw -> stored[sw.name]?.takeIf { it != sw.default }?.let { sw.name to it } }.toMap(LinkedHashMap())

    companion object {
        const val RESET = "reset"
    }
}

object StubConfig {
    private const val PREFS = "stub-config"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(context: Context, sw: Switch): String = prefs(context).getString(sw.name, null) ?: sw.default

    fun isOn(context: Context, sw: Switch): Boolean = get(context, sw) == "on"

    fun number(context: Context, sw: Switch): Long = get(context, sw).toLongOrNull() ?: sw.numericDefault

    fun stored(context: Context): Map<String, String> =
        prefs(context).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    fun apply(context: Context, update: ConfigSpec.Update) {
        val edit = prefs(context).edit()
        if (update.reset) edit.clear()
        for ((k, v) in update.set) edit.putString(k, v)
        edit.commit()
    }
}

abstract class ConfigReceiver : BroadcastReceiver() {
    abstract val spec: ConfigSpec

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
