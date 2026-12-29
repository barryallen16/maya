import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.2.10"
    `java-gradle-plugin`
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

gradlePlugin {
    plugins {
        create("mayaCodegen") {
            id = "maya.codegen"
            implementationClass = "app.maya.buildlogic.codegen.CodegenPlugin"
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
