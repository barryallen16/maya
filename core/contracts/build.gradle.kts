import app.maya.buildlogic.codegen.MayaCodegenExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    id("maya.codegen")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
    sourceSets {
        main {
            kotlin.srcDir(layout.buildDirectory.dir("generated/source/codegen/kotlin"))
        }
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

extensions.configure<MayaCodegenExtension>("mayaCodegen") {
    intentsFile.set(rootProject.layout.projectDirectory.file("policy/intents.json"))
    settingsPagesFile.set(rootProject.layout.projectDirectory.file("policy/settings_pages.json"))
    outputDir.set(layout.buildDirectory.dir("generated/source/codegen/kotlin"))
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
