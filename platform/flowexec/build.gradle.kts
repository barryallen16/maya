plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.maya.platform.flowexec"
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
    implementation(project(":core:flow"))
    implementation(project(":core:appmodels"))
    implementation(project(":core:screen"))
    implementation(project(":core:orchestrator"))
    testImplementation("junit:junit:4.13.2")
}
