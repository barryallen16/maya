package app.maya.platform.store

import java.io.File
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

object AtomicFiles {
    fun writeTextAtomically(file: File, text: String) {
        val dir = file.parentFile ?: error("target has no parent directory")
        if (!dir.exists() && !dir.mkdirs()) error("cannot create directory")
        val temp = File.createTempFile(".tmp", null, dir)
        try {
            temp.outputStream().use { out ->
                out.write(text.toByteArray(StandardCharsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            moveFile(temp.toPath(), file.toPath())
            syncDirectory(dir)
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    internal var moveFile: (Path, Path) -> Unit = ::defaultMove

    private fun defaultMove(source: Path, target: Path) {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun syncDirectory(dir: File) {
        try {
            FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (_: Exception) {
        }
    }
}
