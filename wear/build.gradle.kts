plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.myrgic.stage.wear"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        // The phone app's own id: a watch only pairs up two apps that share it, and the key that signed them.
        applicationId = "com.myrgic.stage"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        // Beside a signed one on the same watch, rather than instead of it.
        debug { applicationIdSuffix = ".debug" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(project(":core"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
