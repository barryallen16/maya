plugins {
    id("com.android.application")
}

android {
    // The namespace is the real package so view ids read com.google.android.youtube:id/<name>.
    namespace = "com.google.android.youtube"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.google.android.youtube"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        // For checking the stub on an image that ships the real app: ./gradlew -PstubIdSuffix=.check
        // A suffixed build gets its own label so Maya never confuses it with the real app.
        val suffix = providers.gradleProperty("stubIdSuffix").orNull
        suffix?.let { applicationIdSuffix = it }
        manifestPlaceholders["stubLabel"] = if (suffix == null) "YouTube" else "YouTube stub check"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core"))
}
