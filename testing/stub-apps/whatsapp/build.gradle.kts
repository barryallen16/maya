plugins {
    id("com.android.application")
}

android {
    namespace = "com.whatsapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.whatsapp"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        val suffix = providers.gradleProperty("stubIdSuffix").orNull
        suffix?.let { applicationIdSuffix = it }
        manifestPlaceholders["stubLabel"] = if (suffix == null) "WhatsApp" else "WhatsApp stub check"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core"))
}
