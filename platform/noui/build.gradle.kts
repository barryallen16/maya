plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.maya.platform.noui"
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
    implementation(project(":core:policy"))
    implementation(project(":core:orchestrator"))
    testImplementation("junit:junit:4.13.2")
}
