package app.maya.contracts

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NoAndroidImportsTest {
    @Test
    fun contractSourcesHaveNoAndroidOrOrgJsonImports() {
        val roots = listOf(
            File(repoRoot(), "core/contracts/src/main/kotlin"),
            File(repoRoot(), "build-logic/codegen/src/main/kotlin"),
        )
        val violations = roots
            .filter { it.isDirectory }
            .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    val trimmed = line.trimStart()
                    if (trimmed.startsWith("import android.") || trimmed.startsWith("import org.json")) {
                        "${file.relativeTo(repoRoot())}:${index + 1}: $trimmed"
                    } else {
                        null
                    }
                }
            }
        assertTrue("disallowed imports in core sources:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    @Test
    fun contractTestSourcesHaveNoAndroidImports() {
        val root = File(repoRoot(), "core/contracts/src/test/kotlin")
        val violations = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    val trimmed = line.trimStart()
                    if (trimmed.startsWith("import android.")) {
                        "${file.relativeTo(repoRoot())}:${index + 1}: $trimmed"
                    } else {
                        null
                    }
                }
            }
            .toList()
        assertTrue("disallowed android imports in contract tests:\n${violations.joinToString("\n")}", violations.isEmpty())
    }
}
