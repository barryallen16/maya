package app.maya.buildlogic.codegen

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty

/** Configuration for the `maya.codegen` plugin. */
abstract class MayaCodegenExtension {
    abstract val intentsFile: RegularFileProperty
    abstract val settingsPagesFile: RegularFileProperty
    abstract val outputDir: DirectoryProperty
}

/** Registers `generateContracts` and makes Kotlin compilation depend on it. */
class CodegenPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("mayaCodegen", MayaCodegenExtension::class.java)
        val generateContracts = project.tasks.register("generateContracts", GenerateContractsTask::class.java) { task ->
            task.intentsFile.set(extension.intentsFile)
            task.settingsPagesFile.set(extension.settingsPagesFile)
            task.outputDir.set(extension.outputDir)
        }
        project.tasks.matching { it.name == "compileKotlin" }.configureEach { it.dependsOn(generateContracts) }
    }
}
