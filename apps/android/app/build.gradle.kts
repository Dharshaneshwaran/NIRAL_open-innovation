plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "dev.hypermind.app"
    // Compose 1.13.1 requires compiling against API 37.1+ (AAR metadata check). 37.2 is the latest
    // stable platform in Google's SDK repository (2026-12-03). Syntax: Android 16 QPR2 setup docs.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "dev.hypermind.app"
        // D5 (docs/15-open-decisions.md): Compose 1.13 libraries need >= 24; 26 adds java.time
        // without desugaring and covers 99.1 % of devices (Android Studio distribution data, 2026-12-03).
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.work.runtime)
}
