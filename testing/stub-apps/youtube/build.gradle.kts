plugins {
    id("com.android.application")
}

android {
    namespace = "com.google.android.youtube"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.google.android.youtube"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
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
