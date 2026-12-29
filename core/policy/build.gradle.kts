import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
    sourceSets {
        main {
            resources.srcDir(rootProject.file("policy"))
        }
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(project(":core:contracts"))
    implementation(project(":core:resolve"))
    implementation(project(":core:telemetry"))
    testImplementation("junit:junit:4.13.2")
}
