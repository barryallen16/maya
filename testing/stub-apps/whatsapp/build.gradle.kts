plugins {
    id("com.android.application")
}

android {
    // The namespace is the real package so view ids read com.whatsapp:id/<name>, as Maya expects.
    namespace = "com.whatsapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.whatsapp"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        // For checking the stub on an image that ships the real app: ./gradlew -PstubIdSuffix=.check
        // A suffixed build gets its own label so Maya never confuses it with the real app.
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
