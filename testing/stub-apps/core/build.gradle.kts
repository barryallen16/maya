plugins {
    id("com.android.library")
}

android {
    namespace = "app.maya.stubs.core"
    compileSdk = 35

    defaultConfig {
        minSdk = 30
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
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
