plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "app.maya.agent"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.maya.agent"
        minSdk = 30
        targetSdk = 35
        versionCode = 6
        versionName = "0.3.3"
        ndk {
            // Releases ship arm64-v8a only. CI emulators are x86_64, so the E2E workflow adds
            // that ABI with -Pmaya.abis=arm64-v8a,x86_64 (the onnxruntime AAR ships both).
            abiFilters += (providers.gradleProperty("maya.abis").orNull ?: "arm64-v8a").split(",").map { it.trim() }
        }
    }

    signingConfigs {
        getByName("debug") {
            val shared = rootProject.file("maya-debug.keystore")
            if (shared.exists()) {
                storeFile = shared
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        getByName("debug") {
            // Debug builds only: start pointed at the host's Sarvam mock, e.g.
            // ./gradlew assembleDebug -Pmaya.sarvamBaseUrl=http://10.0.2.2:8787 (see testing/sarvam-mock).
            val mockUrl = providers.gradleProperty("maya.sarvamBaseUrl").orNull.orEmpty()
                .filter { it.isLetterOrDigit() || it in ":/._-" }
            buildConfigField("String", "DEBUG_SARVAM_BASE_URL", "\"$mockUrl\"")
        }
        release {
            isMinifyEnabled = false
            val shared = rootProject.file("maya-debug.keystore")
            if (shared.exists()) {
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")

    implementation(project(":core:contracts"))
    implementation(project(":core:testkit"))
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
    implementation(project(":core:orchestrator"))

    implementation(project(":platform:sarvam"))
    implementation(project(":platform:audio"))
    implementation(project(":platform:screen"))
    implementation(project(":platform:store"))
    implementation(project(":platform:noui"))
    implementation(project(":platform:flowexec"))

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
