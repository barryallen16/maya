package app.maya.agent.service

import android.content.Context
import android.util.Log
import app.maya.agent.BuildConfig
import app.maya.agent.MainActivity
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object RawLog {
    private const val TAG = "Maya"
    private const val FILE_NAME = "maya_raw.log"
    private const val PREV_FILE_NAME = "maya_raw.prev.log"
    private const val VOICE_DIR_NAME = "voice_logs"
    internal const val EXPORT_DIR_NAME = "log_exports"
    const val KEY_DEBUG_LOGGING = "debug_logging_enabled"
    private const val MAX_BYTES = 10L * 1024L * 1024L
    private const val MAX_VOICE_FILES = 60
    private const val LOGCAT_CHUNK = 3500

    private val lock = Any()
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val fileFmt = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)

    @Volatile
    var debugLoggingEnabled: Boolean = false

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var voiceDir: File? = null

    fun isEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_DEBUG_LOGGING, BuildConfig.DEBUG)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DEBUG_LOGGING, enabled)
            .apply()
        init(context, enabled)
    }

    fun init(context: Context, debugEnabled: Boolean = isEnabled(context)) {
        synchronized(lock) {
            debugLoggingEnabled = debugEnabled
            logFile = File(context.filesDir, FILE_NAME)
            voiceDir = File(context.filesDir, VOICE_DIR_NAME).apply { mkdirs() }
        }
    }

    fun clear(context: Context) {
        synchronized(lock) {
            File(context.filesDir, FILE_NAME).delete()
            File(context.filesDir, PREV_FILE_NAME).delete()
            File(context.filesDir, VOICE_DIR_NAME).listFiles()?.forEach { it.delete() }
            File(context.cacheDir, EXPORT_DIR_NAME).listFiles()?.forEach { it.delete() }
        }
    }

    internal fun writeLogsZip(filesDir: File, outFile: File): Int {
        var count = 0
        outFile.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            listOf(FILE_NAME, PREV_FILE_NAME).forEach { name ->
                val f = File(filesDir, name)
                if (f.isFile) {
                    zip.putNextEntry(ZipEntry(name))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                    count++
                }
            }
            val voiceFiles = File(filesDir, VOICE_DIR_NAME)
                .listFiles { f -> f.isFile && f.name.endsWith(".wav") }
                ?.sortedBy { it.name }
                .orEmpty()
            for (vf in voiceFiles) {
                zip.putNextEntry(ZipEntry("$VOICE_DIR_NAME/${vf.name}"))
                vf.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                count++
            }
        }
        if (count == 0) outFile.delete()
        return count
    }

    fun exportZip(context: Context): File? {
        return synchronized(lock) {
            val exportDir = File(context.cacheDir, EXPORT_DIR_NAME).apply { mkdirs() }
            exportDir.listFiles()?.forEach { it.delete() }
            val outFile = File(exportDir, "maya_logs_${fileFmt.format(Date())}.zip")
            runCatching {
                if (writeLogsZip(context.filesDir, outFile) > 0) outFile else null
            }.getOrElse {
                outFile.delete()
                null
            }
        }
    }

    fun saveVoiceAudio(label: String, wav: ByteArray): String? {
        if (!debugLoggingEnabled) return null
        if (wav.isEmpty()) return null
        val dir = voiceDir ?: return null
        val safeLabel = label.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24).ifEmpty { "clip" }
        return synchronized(lock) {
            runCatching {
                dir.mkdirs()
                val file = File(dir, "${fileFmt.format(Date())}_$safeLabel.wav")
                file.writeBytes(wav)
                val existing = dir.listFiles()?.sortedBy { it.lastModified() }.orEmpty()
                if (existing.size > MAX_VOICE_FILES) {
                    existing.take(existing.size - MAX_VOICE_FILES).forEach { it.delete() }
                }
                file.absolutePath
            }.getOrNull()
        }
    }

    fun log(stage: String, detail: String) {
        if (!debugLoggingEnabled) return
        val compact = detail.replace(Regex("[\\r\\n]+"), " | ")
        var offset = 0
        while (offset < compact.length || (offset == 0 && compact.isEmpty())) {
            val end = (offset + LOGCAT_CHUNK).coerceAtMost(compact.length)
            val prefix = if (offset == 0) "[$stage] " else "[$stage+] "
            Log.d(TAG, prefix + compact.substring(offset, end))
            if (end >= compact.length) break
            offset = end
        }
        val target = logFile ?: return
        val stamp = synchronized(lock) { fmt.format(Date()) }
        val entry = "$stamp [$stage] $compact\n"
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
