plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The watch's half (2026-12-26): the wallet number for the watch face, and a small screen behind it.
android {
    namespace = "com.edsolano.tracker.wear"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.edsolano.tracker"   // the same as the phone's, and signed the same, or the two can't talk
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("debug") }
    }

    sourceSets["main"].java.srcDir(rootProject.file("shared"))

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
    implementation("androidx.wear.watchface:watchface-complications-data-source:1.2.1")
}
