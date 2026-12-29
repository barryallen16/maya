package app.maya.probe

import android.content.Context
import java.io.File
import java.io.FileOutputStream

internal object ProbeFiles {

    fun dumpsDir(ctx: Context): File = File(ctx.filesDir, "dumps").apply { mkdirs() }

    fun resultsDir(ctx: Context): File = File(ctx.filesDir, "results").apply { mkdirs() }

    fun safeName(raw: String?): String {
        val cleaned = (raw ?: "").filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(64)
        return cleaned.ifBlank { "out" }
    }

    fun dumpFile(ctx: Context, name: String): File = File(dumpsDir(ctx), safeName(name) + ".json")

    fun resultFile(ctx: Context, name: String): File = File(resultsDir(ctx), safeName(name) + ".json")

    fun writeTextAtomic(file: File, text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            if (!tmp.renameTo(file)) {
                file.delete()
                if (!tmp.renameTo(file)) throw IllegalStateException("rename failed for " + file.name)
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    fun writeResult(ctx: Context, name: String, json: String) {
        writeTextAtomic(resultFile(ctx, name), json)
    }
}
