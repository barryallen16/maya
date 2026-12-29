package app.maya.buildlogic.codegen

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Gradle task that runs [ContractCodegen] over the policy registry files. */
abstract class GenerateContractsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val intentsFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val settingsPagesFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val files = ContractCodegen.generate(
            intentsJson = intentsFile.get().asFile.readText(),
            settingsPagesJson = settingsPagesFile.get().asFile.readText(),
        )
        ContractCodegen.write(outputDir.get().asFile, files)
    }
}
