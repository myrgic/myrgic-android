plugins {
    alias(libs.plugins.android.application)
    // Only so that Android compiles this with the same Kotlin as :core, not with its own older one.
    alias(libs.plugins.kotlin.jvm) apply false
}

android {
    namespace = "com.myrgic.stage.wear"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        // The phone app's own id: a watch only pairs up two apps that share it, and the key that signed them.
        applicationId = "com.myrgic.stage"
        minSdk = 30
        // From 36 on, Wear OS 6 keeps an app running and visible while the watch is dimmed. This one can just stop.
        targetSdk = 35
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
    // OkHttp would bring the permission to use the internet with it, and nothing here goes online.
    implementation(project(":core")) { exclude(group = "com.squareup.okhttp3") }
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
