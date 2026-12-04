# 08 — Android App (Kotlin + Jetpack Compose)

Built with Bazel (`rules_android`, `rules_kotlin`). rules_kotlin ships a Jetpack Compose
example and supports `bazel mobile-install` [VERIFY against the pinned versions]. The
Android SDK must be installed and `ANDROID_HOME` set on every machine that builds the app.
Min/target SDK [OPEN: decide].

## 1. Targets

| Target | Kind | Contents |
|--------|------|----------|
| `//apps/android:app` | `android_binary` | APK |
| `//apps/android/core` | `kt_android_library` | API client, models, token storage, SSE |
| `//apps/android/ui` | `kt_android_library` | Compose screens |
| `//apps/android/share` | `kt_android_library` | `ShareActivity` |

## 2. Share target

`AndroidManifest.xml` declares the launcher `MainActivity` as a text share target for `ACTION_SEND` and `ACTION_SEND_MULTIPLE` (`text/plain`). It runs as `singleTop` so new shares are delivered through `onNewIntent` if HyperMind is already open.

```xml
<activity android:name=".MainActivity" android:exported="true" android:launchMode="singleTop">
  <intent-filter>
    <action android:name="android.intent.action.SEND" />
    <action android:name="android.intent.action.SEND_MULTIPLE" />
    <category android:name="android.intent.category.DEFAULT" />
    <data android:mimeType="text/plain" />
  </intent-filter>
</activity>
```

Behaviour:
1. Read `Intent.EXTRA_TEXT` (often "post text + URL" from social apps), `EXTRA_SUBJECT`,
   and `EXTRA_STREAM` (URIs for images/files).
2. Extract the first URL from the text; send the rest as `shared_text`.
3. Open the Save screen with the shared content prefilled for review, plus note and tags fields.
4. Queue the save in `WorkManager` so it survives the activity or process closing, runs when
   a network is available, and retries temporary connection/server failures. The pending
   request (including its session token) is encrypted with an Android Keystore AES-GCM
   key in app-private storage and deleted when the save succeeds, is already present, or
   fails permanently.
5. Show "Saved" after creation, "Already saved in this team" for the API's duplicate response,
   a pending/retrying message while queued, or a clear error after permanent failure/retries.

Images and files are not registered as share targets until the backend upload flow is available. Markdown files may arrive as `text/plain`; they can currently be saved as text, but skill classification is not yet implemented in the Android UI.

## 3. Screens

Sign in, Team, Library, Search, Item detail, Save, Collections, and a simplified team
memory map. The map reads `GET /v1/map` and draws its 2D vector projection in Compose Canvas;
tap a point to inspect its saved item. It shows a clear unavailable state when the backend
does not expose map coordinates yet. The supplied 3D illustration is a conceptual vector
space; the API contract returns 2D layout coordinates.

## 4. Development backend connection

Authentication and API notes:

- The Android app signs in with email and password using `POST /v1/auth/login`. The API returns a session token, which the app stores encrypted with Android Keystore and sends as `Authorization: Bearer <token>` on subsequent requests. Sign-out revokes it with `POST /v1/auth/logout`.
- The loopback-only development token is not part of the Android sign-in flow. Never commit or share credentials or session tokens.
- If a queued save receives `401`, the worker fails it instead of retrying and shows “Session expired. Sign in again and re-save this item.”
- Session tokens (`hs_`) last 30 days (ADR 0009); `POST /v1/auth/logout` ends the session on the server.
- Use `http://10.0.2.2:8080` from the Android emulator. For a USB phone, run `adb reverse tcp:8080 tcp:8080` and use `http://127.0.0.1:8080`. The app selects the default address based on emulator vs physical device.
- Call `GET /v1/me` without `X-Team-Id`, then let the user select one of `teams[]`. Send the chosen UUID in `X-Team-Id` on team routes.
- `GET /v1/items?limit=30` lists the selected team's library. Poll every 3 seconds while any item is `queued` or `processing`. Live updates are also available from `GET /v1/events` (SSE, bearer token); the app does not use them yet.
- `POST /v1/items` accepts exactly one of `url` or `text`, plus optional `shared_text`, `note`, and `tags`. Handle `409 duplicate` as an already-saved item.
- File uploads are not available yet. Build the upload UI later, but do not call `/v1/uploads` until the storage decision and endpoint are ready.

For local development the debug manifest permits cleartext HTTP so the app can reach the loopback API. Keep this allowance out of release builds.

## 5. Networking

- OkHttp + kotlinx.serialization (or Retrofit) [OPEN: owner decides; record in ADR].
- SSE via OkHttp `EventSource` (okhttp-sse) [VERIFY artifact availability in Bazel maven
  setup] or a manual line reader.
- Models generated or hand-written from `api/openapi.yaml`.

## 6. Definition of done (hackathon)

- [ ] Sign in, join team.
- [ ] Share from Instagram, X, Chrome, Reddit apps → item appears.
- [ ] Share screenshot(s) → `ui_reference` item(s).
- [ ] Share `.md` file → `skill` item.
- [ ] Library live-updates.
- [ ] Search works.
- [ ] Item detail shows transcript, card, and status.
