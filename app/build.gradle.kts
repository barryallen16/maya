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
        versionCode = 10
        versionName = "0.3.8"
        ndk {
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
        val dotEnv = mutableMapOf<String, String>()
        val envFile = rootProject.file(".env")
        if (envFile.isFile) {
            envFile.readLines(Charsets.UTF_8).forEach { rawLine ->
                val line = rawLine.removePrefix("\uFEFF").trim()
                if (line.isEmpty() || line.startsWith("#")) return@forEach
                val idx = line.indexOf('=')
                if (idx > 0) {
                    val k = line.substring(0, idx).trim()
                    val v = line.substring(idx + 1).trim().trim('"').trim('\'')
                    dotEnv[k] = v
                }
            }
        }
        fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")

        getByName("debug") {
            val mockUrl = providers.gradleProperty("maya.sarvamBaseUrl").orNull.orEmpty()
                .filter { it.isLetterOrDigit() || it in ":/._-" }
            buildConfigField("String", "DEBUG_SARVAM_BASE_URL", "\"$mockUrl\"")
            buildConfigField("String", "DEBUG_SARVAM_API_KEY", "\"${esc(dotEnv["SARVAM_API_KEY"].orEmpty())}\"")
            buildConfigField("String", "DEBUG_SARVAM_VOICE_ID", "\"${esc(dotEnv["SARVAM_VOICE_ID"].orEmpty())}\"")
            buildConfigField("String", "DEBUG_LOGS_UPLOAD_URL", "\"${esc(dotEnv["LOGS_UPLOAD_URL"].orEmpty())}\"")
            buildConfigField("String", "DEBUG_LOGS_UPLOAD_TOKEN", "\"${esc(dotEnv["LOGS_UPLOAD_TOKEN"].orEmpty())}\"")
        }
        release {
            isMinifyEnabled = false
            buildConfigField("String", "DEBUG_SARVAM_API_KEY", "\"\"")
            buildConfigField("String", "DEBUG_SARVAM_VOICE_ID", "\"\"")
            buildConfigField("String", "DEBUG_LOGS_UPLOAD_URL", "\"\"")
            buildConfigField("String", "DEBUG_LOGS_UPLOAD_TOKEN", "\"\"")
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
