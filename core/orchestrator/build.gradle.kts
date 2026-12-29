import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(project(":core:contracts"))
    implementation(project(":core:text"))
    implementation(project(":core:telemetry"))
    implementation(project(":core:understand"))
    implementation(project(":core:resolve"))
    implementation(project(":core:dialogue"))
    implementation(project(":core:policy"))
    implementation(project(":core:screen"))
    implementation(project(":core:appmodels"))
    implementation(project(":core:flow"))
    implementation(project(":core:speech"))
    implementation(project(":core:memory"))
    testImplementation("junit:junit:4.13.2")
}
