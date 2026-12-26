package app.maya.stubs.core

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/**
 * Serves [EventLog] records to the test runner over `adb shell content`, protected by DUMP so
 * only the shell and the system can use it:
 *
 *   adb shell content query  --uri content://com.whatsapp.stub.events/events
 *   adb shell content delete --uri content://com.whatsapp.stub.events/events
 *
 * Each row has `seq`, `type` and `json` (the whole record). `--where "type=sent"` (or
 * `type='sent'`) keeps one type; `--where "seq>3"` keeps later records. Anything else is ignored
 * and every row is returned.
 */
class EventProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val ctx = context ?: return MatrixCursor(COLUMNS)
        val filter = EventFilter.parse(selection)
        val cursor = MatrixCursor(COLUMNS)
        for (line in EventLog.readAll(ctx)) {
            val seq = EventFilter.field(line, "seq")?.toLongOrNull() ?: continue
            val type = EventFilter.field(line, "type").orEmpty()
            if (filter.matches(seq, type)) cursor.addRow(arrayOf<Any>(seq, type, line))
        }
        return cursor
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        context?.let { EventLog.clear(it) } ?: 0

    /** `content insert --uri .../events --bind type:s:note --bind note:s:"scenario 3"` adds a marker record. */
    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        val ctx = context ?: return null
        val type = values?.getAsString("type")?.takeIf { it.isNotBlank() } ?: "marker"
        val fields = values?.keySet()?.filter { it != "type" }?.associateWith { values.getAsString(it) } ?: emptyMap()
        EventLog.record(ctx, type, fields)
        return uri
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.dir/vnd.app.maya.stub.event"

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private companion object {
        val COLUMNS = arrayOf("seq", "type", "json")
    }
}

/** The small `--where` language the provider understands; pure Kotlin so it is unit tested. */
data class EventFilter(val type: String?, val afterSeq: Long?) {
    fun matches(seq: Long, eventType: String): Boolean =
        (type == null || type == eventType) && (afterSeq == null || seq > afterSeq)

    companion object {
        private val TYPE = Regex("""type\s*=\s*['"]?([A-Za-z0-9_.-]+)['"]?""")
        private val SEQ = Regex("""seq\s*>\s*(\d+)""")

        fun parse(selection: String?): EventFilter {
            if (selection.isNullOrBlank()) return EventFilter(null, null)
            return EventFilter(
                TYPE.find(selection)?.groupValues?.get(1),
                SEQ.find(selection)?.groupValues?.get(1)?.toLongOrNull(),
            )
        }

        /** Reads a top-level string or number field from a record written by [Json]. */
        fun field(json: String, name: String): String? {
            val m = Regex("\"" + Regex.escape(name) + "\":(\"((?:[^\"\\\\]|\\\\.)*)\"|-?[0-9][0-9.eE+-]*)").find(json) ?: return null
            return m.groupValues[2].ifEmpty { m.groupValues[1].trim('"') }
        }
    }
}
