package app.maya.agent.service

import android.content.Context
import android.os.Build
import android.util.Log
import app.maya.agent.BuildConfig
import app.maya.agent.MainActivity
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private val EMAIL_REGEX = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")

internal fun redactLogPii(text: String): String = EMAIL_REGEX.replace(text, "[email]")

object RawLog {
    private const val TAG = "Maya"
    private const val FILE_NAME = "maya_raw.log"
    private const val PREV_FILE_NAME = "maya_raw.prev.log"
    private const val VOICE_DIR_NAME = "voice_logs"
    private const val SCREEN_DIR_NAME = "screen_logs"
    private const val TTS_DIR_NAME = "tts_logs"
    private const val META_FILE_NAME = "meta.json"
    internal const val EXPORT_DIR_NAME = "log_exports"
    const val KEY_DEBUG_LOGGING = "debug_logging_enabled"
    private const val KEY_DEVICE_ID = "log_device_id"
    private const val KEY_UPLOADED_OFFSET = "raw_log_uploaded_offset"
    private const val KEY_UPLOADED_FILES = "raw_log_uploaded_files"
    private const val LOGCAT_CHUNK = 3500
    private const val IO_CHUNK = 65536
    internal const val MAX_LOG_BYTES = 5L * 1024L * 1024L

    data class DeltaZipResult(
        val entries: Int,
        val newTextOffset: Long,
        val newUploadedFiles: Set<String>,
        val sentMediaFiles: List<File> = emptyList(),
    )

    sealed class UploadResult {
        data object Disabled : UploadResult()
        data object NothingNew : UploadResult()
        data object Busy : UploadResult()
        data class Uploaded(val bytes: Long, val entries: Int) : UploadResult()
        data class Failed(val reason: String) : UploadResult()
    }

    private val lock = Any()
    private val uploading = AtomicBoolean(false)
    private val uploadScheduled = AtomicBoolean(false)
    private val clearGen = AtomicLong(0L)
    private val uploadExec = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "maya-log-upload").apply { isDaemon = true }
    }
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val fileFmt = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)

    @Volatile
    var debugLoggingEnabled: Boolean = false

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var voiceDir: File? = null

    @Volatile
    private var screenDir: File? = null

    @Volatile
    private var ttsDir: File? = null

    fun isUploadConfigured(): Boolean =
        BuildConfig.DEBUG &&
            BuildConfig.DEBUG_LOGS_UPLOAD_URL.isNotBlank() &&
            BuildConfig.DEBUG_LOGS_UPLOAD_TOKEN.isNotBlank()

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
            screenDir = File(context.filesDir, SCREEN_DIR_NAME).apply { mkdirs() }
            ttsDir = File(context.filesDir, TTS_DIR_NAME).apply { mkdirs() }
        }
    }

    fun clear(context: Context) {
        synchronized(lock) {
            clearGen.incrementAndGet()
            File(context.filesDir, FILE_NAME).delete()
            File(context.filesDir, PREV_FILE_NAME).delete()
            File(context.filesDir, VOICE_DIR_NAME).listFiles()?.forEach { it.delete() }
            File(context.filesDir, SCREEN_DIR_NAME).listFiles()?.forEach { it.delete() }
            File(context.filesDir, TTS_DIR_NAME).listFiles()?.forEach { it.delete() }
            File(context.cacheDir, EXPORT_DIR_NAME).listFiles()?.forEach { it.delete() }
            context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_UPLOADED_OFFSET)
                .remove(KEY_UPLOADED_FILES)
                .apply()
        }
    }

    fun deviceId(context: Context): String {
        val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_DEVICE_ID, "").orEmpty()
        if (existing.isNotBlank()) return existing
        val brand = Build.MODEL.orEmpty().replace(Regex("[^A-Za-z0-9]"), "").take(16).ifEmpty { "android" }
        val fresh = "${brand}_${UUID.randomUUID().toString().take(8)}"
        prefs.edit().putString(KEY_DEVICE_ID, fresh).apply()
        return fresh
    }

    private fun buildMetaJson(context: Context): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return JSONObject()
            .put("deviceId", deviceId(context))
            .put("versionName", BuildConfig.VERSION_NAME)
            .put("versionCode", BuildConfig.VERSION_CODE)
            .put("buildType", BuildConfig.BUILD_TYPE)
            .put("manufacturer", Build.MANUFACTURER.orEmpty())
            .put("model", Build.MODEL.orEmpty())
            .put("android", Build.VERSION.RELEASE.orEmpty())
            .put("sdk", Build.VERSION.SDK_INT)
            .put("exportedAt", iso.format(Date()))
            .toString(2)
    }

    private fun saveMedia(dir: File?, label: String, ext: String, data: ByteArray): String? {
        if (!debugLoggingEnabled) return null
        if (data.isEmpty()) return null
        val targetDir = dir ?: return null
        val safeLabel = label.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24).ifEmpty { "clip" }
        return synchronized(lock) {
            runCatching {
                targetDir.mkdirs()
                val stamp = fileFmt.format(Date())
                val file = File(targetDir, "${stamp}_$safeLabel.$ext")
                file.writeBytes(data)
                file.absolutePath
            }.getOrNull()
        }
    }

    fun saveVoiceAudio(label: String, wav: ByteArray): String? =
        saveMedia(voiceDir, label, "wav", wav)

    fun saveScreenshot(label: String, jpeg: ByteArray): String? =
        saveMedia(screenDir, label, "jpg", jpeg)

    fun saveTtsAudio(label: String, wav: ByteArray): String? =
        saveMedia(ttsDir, label, "wav", wav)

    private fun listMediaFiles(filesDir: File): List<Pair<String, File>> {
        val specs = listOf(
            VOICE_DIR_NAME to ".wav",
            SCREEN_DIR_NAME to ".jpg",
            TTS_DIR_NAME to ".wav",
        )
        val out = mutableListOf<Pair<String, File>>()
        for ((dirName, ext) in specs) {
            val files = File(filesDir, dirName)
                .listFiles { f -> f.isFile && f.name.endsWith(ext) }
                ?.sortedBy { it.name }
                .orEmpty()
            for (f in files) out += "$dirName/${f.name}" to f
        }
        return out
    }

    internal fun writeLogsZip(filesDir: File, outFile: File, metaJson: String? = null): Int {
        var count = 0
        outFile.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            listOf(FILE_NAME, PREV_FILE_NAME).forEach { name ->
                val f = File(filesDir, name)
                if (f.isFile) {
                    zip.putNextEntry(ZipEntry(name))
                    f.inputStream().use { it.copyTo(zip, IO_CHUNK) }
                    zip.closeEntry()
                    count++
                }
            }
            for ((entryName, file) in listMediaFiles(filesDir)) {
                zip.putNextEntry(ZipEntry(entryName))
                file.inputStream().use { it.copyTo(zip, IO_CHUNK) }
                zip.closeEntry()
                count++
            }
            if (count > 0 && !metaJson.isNullOrBlank()) {
                zip.putNextEntry(ZipEntry(META_FILE_NAME))
                zip.write(metaJson.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        if (count == 0) outFile.delete()
        return count
    }

    internal fun rotateIfNeeded(target: File, maxBytes: Long = MAX_LOG_BYTES): Boolean {
        if (!target.isFile || target.length() < maxBytes) return false
        val prev = File(target.parentFile, PREV_FILE_NAME)
        prev.delete()
        return target.renameTo(prev)
    }

    internal fun writeDeltaZip(
        filesDir: File,
        outFile: File,
        metaJson: String? = null,
        lastTextOffset: Long = 0L,
        uploadedFiles: Set<String> = emptySet(),
    ): DeltaZipResult {
        var count = 0
        var newOffset = lastTextOffset
        val newUploaded = HashSet(uploadedFiles)
        val sentMedia = mutableListOf<File>()
        outFile.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            val prevFile = File(filesDir, PREV_FILE_NAME)
            val prevKey = if (prevFile.isFile) "$PREV_FILE_NAME@${prevFile.lastModified()}" else null
            if (prevKey != null && prevKey !in newUploaded && PREV_FILE_NAME !in newUploaded) {
                zip.putNextEntry(ZipEntry(PREV_FILE_NAME))
                prevFile.inputStream().use { it.copyTo(zip, IO_CHUNK) }
                zip.closeEntry()
                newUploaded.removeAll { it.startsWith("$PREV_FILE_NAME@") }
                newUploaded += prevKey
                count++
            }
            val mainFile = File(filesDir, FILE_NAME)
            if (mainFile.isFile) {
                val len = mainFile.length()
                val start = if (len < lastTextOffset) 0L else lastTextOffset
                if (len > start) {
                    zip.putNextEntry(ZipEntry(FILE_NAME))
                    FileInputStream(mainFile).use { input ->
                        var skipped = 0L
                        while (skipped < start) {
                            val s = input.skip(start - skipped)
                            if (s <= 0) break
                            skipped += s
                        }
                        val buf = ByteArray(IO_CHUNK)
                        var remaining = len - start
                        while (remaining > 0) {
                            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                            if (n <= 0) break
                            zip.write(buf, 0, n)
                            remaining -= n
                        }
                    }
                    zip.closeEntry()
                    newOffset = len
                    count++
                }
            }
            for ((entryName, file) in listMediaFiles(filesDir)) {
                if (entryName in newUploaded) continue
                zip.putNextEntry(ZipEntry(entryName))
                file.inputStream().use { it.copyTo(zip, IO_CHUNK) }
                zip.closeEntry()
                newUploaded += entryName
                sentMedia += file
                count++
            }
            if (count > 0 && !metaJson.isNullOrBlank()) {
                zip.putNextEntry(ZipEntry(META_FILE_NAME))
                zip.write(metaJson.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        if (count == 0) outFile.delete()
        return DeltaZipResult(count, newOffset, newUploaded, sentMedia)
    }

    fun exportZip(context: Context): File? {
        return synchronized(lock) {
            val exportDir = File(context.cacheDir, EXPORT_DIR_NAME).apply { mkdirs() }
            exportDir.listFiles()?.forEach { it.delete() }
            val outFile = File(exportDir, "maya_logs_${fileFmt.format(Date())}.zip")
            runCatching {
                if (writeLogsZip(context.filesDir, outFile, buildMetaJson(context)) > 0) outFile else null
            }.getOrElse {
                outFile.delete()
                null
            }
        }
    }

    fun scheduleUpload(context: Context) {
        if (!debugLoggingEnabled || !isUploadConfigured()) return
        val appCtx = context.applicationContext ?: context
        if (!uploadScheduled.compareAndSet(false, true)) return
        uploadExec.schedule({
            uploadScheduled.set(false)
            runCatching { uploadPending(appCtx) }
        }, 2L, TimeUnit.SECONDS)
    }

    fun uploadPending(context: Context): UploadResult {
        if (!isUploadConfigured()) return UploadResult.Disabled
        if (!uploading.compareAndSet(false, true)) return UploadResult.Busy
        var tempZip: File? = null
        try {
            val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            val startGen = clearGen.get()
            val delta = synchronized(lock) {
                val exportDir = File(context.cacheDir, EXPORT_DIR_NAME).apply { mkdirs() }
                val outFile = File(exportDir, "upload_${fileFmt.format(Date())}.zip")
                tempZip = outFile
                val lastOffset = prefs.getLong(KEY_UPLOADED_OFFSET, 0L)
                val uploadedSet = prefs.getStringSet(KEY_UPLOADED_FILES, emptySet()).orEmpty().toSet()
                writeDeltaZip(context.filesDir, outFile, buildMetaJson(context), lastOffset, uploadedSet)
            }
            if (delta.entries == 0) return UploadResult.NothingNew
            val file = tempZip ?: return UploadResult.NothingNew
            val size = file.length()
            val conn = (URL(BuildConfig.DEBUG_LOGS_UPLOAD_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 60_000
                setFixedLengthStreamingMode(size)
                setRequestProperty("Content-Type", "application/zip")
                setRequestProperty("X-Upload-Token", BuildConfig.DEBUG_LOGS_UPLOAD_TOKEN)
                setRequestProperty("X-Device-Id", deviceId(context))
            }
            val code = try {
                conn.outputStream.use { out ->
                    file.inputStream().use { it.copyTo(out, IO_CHUNK) }
                }
                conn.responseCode
            } finally {
                conn.disconnect()
            }
            if (code !in 200..299) return UploadResult.Failed("http_$code")
            synchronized(lock) {
                if (clearGen.get() == startGen) {
                    val deletedEntries = HashSet<String>()
                    delta.sentMediaFiles.forEach { file ->
                        val parentName = file.parentFile?.name.orEmpty()
                        if (runCatching { file.delete() }.getOrDefault(false) && parentName.isNotEmpty()) {
                            deletedEntries += "$parentName/${file.name}"
                        }
                    }
                    val trimmedUploaded = delta.newUploadedFiles.filterNot { it in deletedEntries }.toSet()
                    prefs.edit()
                        .putLong(KEY_UPLOADED_OFFSET, delta.newTextOffset)
                        .putStringSet(KEY_UPLOADED_FILES, trimmedUploaded)
                        .apply()
                }
            }
            return UploadResult.Uploaded(size, delta.entries)
        } catch (e: Exception) {
            return UploadResult.Failed(e.javaClass.simpleName)
        } finally {
            tempZip?.delete()
            uploading.set(false)
        }
    }

    fun log(stage: String, detail: String) {
        if (!debugLoggingEnabled) return
        val compact = redactLogPii(detail).replace(Regex("[\\r\\n]+"), " | ")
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
                rotateIfNeeded(target)
                target.appendText(entry)
            }
        }
    }
}
