plugins {
    id("com.android.application")
}

android {
    namespace = "com.google.android.apps.maps"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.google.android.apps.maps"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        val suffix = providers.gradleProperty("stubIdSuffix").orNull
        suffix?.let { applicationIdSuffix = it }
        manifestPlaceholders["stubLabel"] = if (suffix == null) "Maps" else "Maps stub check"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core"))
}
