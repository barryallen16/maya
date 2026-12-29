package app.maya.stubs.core

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object EventLog {
    const val FILE_NAME = "stub-events.jsonl"
    private const val TAG = "StubEvents"
    private val lock = Any()
    private var nextSeq = -1L

    fun file(context: Context): File = File(context.applicationContext.filesDir, FILE_NAME)

    fun record(context: Context, type: String, fields: Map<String, Any?> = emptyMap()): String = synchronized(lock) {
        val f = file(context)
        if (nextSeq < 0) nextSeq = countLines(f) + 1
        val now = System.currentTimeMillis()
        val event = LinkedHashMap<String, Any?>()
        event["seq"] = nextSeq++
        event["time"] = now
        event["iso"] = iso(now)
        event["pkg"] = context.packageName
        event["type"] = type
        for ((k, v) in fields) if (k !in event) event[k] = v
        val line = Json.write(event)
        f.parentFile?.mkdirs()
        f.appendText(line + "\n", Charsets.UTF_8)
        Log.i(TAG, line)
        line
    }

    fun recordIntent(context: Context, activity: String, intent: Intent?, delivery: String, referrer: String?): String {
        val fields = LinkedHashMap<String, Any?>()
        fields["activity"] = activity
        fields["delivery"] = delivery
        fields["action"] = intent?.action
        fields["data"] = intent?.dataString
        fields["mime"] = intent?.type
        fields["categories"] = intent?.categories?.sorted() ?: emptyList<String>()
        fields["extras"] = intent?.extras?.let { bundleToMap(it) } ?: emptyMap<String, Any?>()
        fields["flags"] = intent?.flags?.let { "0x" + Integer.toHexString(it) }
        fields["referrer"] = referrer
        return record(context, "intent", fields)
    }

    fun readAll(context: Context): List<String> = synchronized(lock) {
        val f = file(context)
        if (!f.exists()) emptyList() else f.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
    }

    fun clear(context: Context): Int = synchronized(lock) {
        val f = file(context)
        val n = if (f.exists()) countLines(f).toInt() else 0
        f.delete()
        nextSeq = 1
        n
    }

    private fun countLines(f: File): Long =
        if (!f.exists()) 0 else f.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.count { it.isNotBlank() }.toLong() }

    private fun iso(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }
        .format(Date(ms))

    @Suppress("DEPRECATION")
    private fun bundleToMap(b: Bundle): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for (key in b.keySet().sorted()) {
            val v = runCatching { b.get(key) }.getOrElse { "<unreadable ${it.javaClass.simpleName}>" }
            out[key] = when (v) {
                null, is String, is Boolean, is Number -> v
                is CharSequence -> v.toString()
                is Bundle -> bundleToMap(v)
                is Array<*> -> v.map { it?.toString() }
                is IntArray -> v.toList()
                is LongArray -> v.toList()
                is BooleanArray -> v.toList()
                is Iterable<*> -> v.map { it?.toString() }
                else -> v.toString()
            }
        }
        return out
    }
}
