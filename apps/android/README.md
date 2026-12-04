# apps/android

Kotlin + Jetpack Compose app with a share intent (role B). Spec: [08-android-app.md](../../docs/08-android-app.md).

The app currently has email/password sign-in, a team picker, a library, a save form, text/link share-sheet capture, and polling for queued items. It opens on the Library screen behind a floating glass tab bar (Library, Search, Save, Collections, Map) and shows sample items until you sign in. The API client calls the Rust API only; it does not connect to Neon or Qdrant directly. Image and file shares await the backend upload flow. Versions (Google Maven / Maven Central, 2026-12-03): AGP 9.5.3, Gradle 9.9.3 (wrapper, checksum pinned), Kotlin/Compose compiler 2.5.0, Compose BOM 2026.12.00, activity-compose 1.13.0, compileSdk 37.2, targetSdk 37, minSdk 26 (D5). AGP 9 has built-in Kotlin, so `org.jetbrains.kotlin.android` is not applied.

Open this folder in Android Studio and let it sync (it downloads Gradle and dependencies), then run the `app` configuration. In PowerShell from this folder, build with `./gradlew.bat :app:assembleDebug`. Needs JDK 17+ (Android Studio's bundled JDK works). Gradle installs SDK platform 37.2 automatically if missing.

## Connect to the development API

- Start the Rust API using the backend developer's local setup and use an account provisioned for sign-in. Do not commit or paste credentials into source files or issues; the API session token is encrypted with Android Keystore and restored after relaunch, while queued saves keep a temporary encrypted copy until they finish.
- Android emulator API address: `http://10.0.2.2:8080` (the app detects emulators and uses this by default).
- USB-connected phone: run `adb reverse tcp:8080 tcp:8080`; the app detects a physical phone and defaults to `http://127.0.0.1:8080`.
- Tap the profile button (top right of the Library) and choose **Sign in**, then enter the API address, email, and password. Sign-in exchanges the credentials for a session token, which is stored securely and restored on app launch. A queued WorkManager save keeps its request and token encrypted with an Android Keystore key until it succeeds or fails permanently; completed job data is removed.
- The app loads teams from `GET /v1/me`, then sends the selected team in `X-Team-Id` for team routes. It lists items and queues one URL or text note with optional note/tags in WorkManager. Pending saves retry after temporary network/server errors, and the app reports **Saved** or **Already saved in this team** when complete. It refreshes every 3 seconds while an item is queued or processing.
- Share a link or plain text from another app and choose HyperMind. The shared URL/text opens prefilled in the save form; review it and tap **Save to team**. Images and files are not accepted until the backend upload flow is ready; do not call `/v1/uploads` yet.

## Map tab (3D map from the web app)

The Map tab shows the web app's 3D map (`/embed/map`) in a WebView, so phone and web look the same. It loads from port 3000 on the API host: on a USB phone also run `adb reverse tcp:3000 tcp:3000`; the emulator reaches it at `10.0.2.2:3000`. If the page cannot load, the tab shows the simple built-in map and says why.

Sign in with the same email and password as the web app (`POST /v1/auth/login`).
