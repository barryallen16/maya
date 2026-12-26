package app.maya.agent.service

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object RawLog {
    private const val TAG = "Maya"
    private const val FILE_NAME = "maya_raw.log"
    private const val PREV_FILE_NAME = "maya_raw.prev.log"
    private const val MAX_BYTES = 10L * 1024L * 1024L

    private val lock = Any()
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    @Volatile
    private var logFile: File? = null

    fun init(context: Context) {
        synchronized(lock) {
            logFile = File(context.filesDir, FILE_NAME)
        }
    }

    fun clear() {
        val target = logFile ?: return
        synchronized(lock) {
            runCatching {
                val prev = File(target.parentFile, PREV_FILE_NAME)
                if (prev.exists()) prev.delete()
                if (target.exists()) target.delete()
            }
        }
    }

    fun log(stage: String, detail: String) {
        val compact = detail.replace(Regex("[\\r\\n]+"), " | ").take(400)
        Log.d(TAG, "[$stage] $compact")
        val target = logFile ?: return
        val stamp = synchronized(lock) { fmt.format(Date()) }
        val entry = "$stamp [$stage] $detail\n"
        synchronized(lock) {
            runCatching {
                if (target.exists() && target.length() > MAX_BYTES) {
                    val prev = File(target.parentFile, PREV_FILE_NAME)
                    if (prev.exists()) prev.delete()
                    target.renameTo(prev)
                }
                target.appendText(entry)
            }
        }
    }
}
