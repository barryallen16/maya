plugins {
    id("com.android.application")
}

android {
    namespace = "in.mobility.cumta"
    compileSdk = 35

    defaultConfig {
        applicationId = "in.mobility.cumta"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        val suffix = providers.gradleProperty("stubIdSuffix").orNull
        suffix?.let { applicationIdSuffix = it }
        manifestPlaceholders["stubLabel"] = if (suffix == null) "Chennai One" else "Chennai One stub check"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core"))
}
