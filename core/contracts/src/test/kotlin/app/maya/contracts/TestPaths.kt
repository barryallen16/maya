package app.maya.contracts

import java.io.File

internal fun repoRoot(): File {
    var dir: File? = File("").absoluteFile
    while (dir != null) {
        if (File(dir, "policy/intents.json").isFile) return dir
        dir = dir.parentFile
    }
    error("cannot locate Maya repository root from ${File("").absolutePath}")
}
