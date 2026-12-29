package app.maya.stubs.core

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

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

        fun field(json: String, name: String): String? {
            val m = Regex("\"" + Regex.escape(name) + "\":(\"((?:[^\"\\\\]|\\\\.)*)\"|-?[0-9][0-9.eE+-]*)").find(json) ?: return null
            return m.groupValues[2].ifEmpty { m.groupValues[1].trim('"') }
        }
    }
}
