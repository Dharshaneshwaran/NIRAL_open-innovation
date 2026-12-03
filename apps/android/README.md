# apps/android

Kotlin + Jetpack Compose app with a share intent (role B). Spec: [08-android-app.md](../../docs/08-android-app.md).

Skeleton: one Compose screen. Versions (Google Maven / Maven Central, 2026-12-03): AGP 9.5.3, Gradle 9.9.3 (wrapper, checksum pinned), Kotlin/Compose compiler 2.5.0, Compose BOM 2026.12.00, activity-compose 1.13.0, compileSdk 37.2, targetSdk 37, minSdk 26 (D5). AGP 9 has built-in Kotlin, so `org.jetbrains.kotlin.android` is not applied.

Open this folder in Android Studio and let it sync (it downloads Gradle and dependencies), then run the `app` configuration. Command line: `./gradlew :app:assembleDebug`. Needs JDK 17+ (Android Studio's bundled JDK works). Gradle installs SDK platform 37.2 automatically if missing. Built on the setup PC on 2026-12-03 with `gradlew :app:assembleDebug` (debug APK produced).
