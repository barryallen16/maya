plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.maya.platform.audio"
    compileSdk = 35

    defaultConfig {
        minSdk = 30
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core:contracts"))
    implementation(project(":platform:sarvam"))
    testImplementation("junit:junit:4.13.2")
}
