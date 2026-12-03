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

`AndroidManifest.xml` declares `ShareActivity` with intent filters:

```xml
<activity android:name=".share.ShareActivity"
          android:exported="true"
          android:theme="@style/Theme.HyperMind.Translucent">
  <intent-filter>
    <action android:name="android.intent.action.SEND" />
    <category android:name="android.intent.category.DEFAULT" />
    <data android:mimeType="text/plain" />
  </intent-filter>
  <intent-filter>
    <action android:name="android.intent.action.SEND" />
    <action android:name="android.intent.action.SEND_MULTIPLE" />
    <category android:name="android.intent.category.DEFAULT" />
    <data android:mimeType="image/*" />
  </intent-filter>
  <intent-filter>
    <action android:name="android.intent.action.SEND" />
    <category android:name="android.intent.category.DEFAULT" />
    <data android:mimeType="application/pdf" />
    <data android:mimeType="text/markdown" />
    <data android:mimeType="application/octet-stream" />
  </intent-filter>
</activity>
```

Behaviour:
1. Read `Intent.EXTRA_TEXT` (often "post text + URL" from social apps), `EXTRA_SUBJECT`,
   and `EXTRA_STREAM` (URIs for images/files).
2. Extract the first URL from the text; send the rest as `shared_text`.
3. Show a bottom sheet: preview, note, tags, "This is a skill" toggle, Save.
4. Send in a `WorkManager` job so saving survives the activity closing and retries when
   offline [OPEN: WorkManager vs simple coroutine — WorkManager recommended].
5. Toast "Saved" / "Already saved by X".

Markdown files are often shared as `application/octet-stream` or `text/plain`; the file
name extension decides.

## 3. Screens

Same as iOS (07-ios-app.md §3): Sign in, Team, Library, Filters, Item detail, Search,
Save, Collections, Map (only if time — Compose `Canvas`).

## 4. Development backend connection

Backend implementation notes (from repository issue #1):

- Development authentication uses `Authorization: Bearer <HYPERMIND_DEV_TOKEN>`. Real email/password sign-in and token refresh are not implemented yet. The token is a secret: request it privately and never commit it.
- Use `http://10.0.2.2:8080` from the Android emulator. For a USB phone, run `adb reverse tcp:8080 tcp:8080` and use `http://127.0.0.1:8080`. The app selects the default address based on emulator vs physical device.
- Call `GET /v1/me` without `X-Team-Id`, then let the user select one of `teams[]`. Send the chosen UUID in `X-Team-Id` on team routes.
- `GET /v1/items?limit=30` lists the selected team's library. Poll every 3 seconds while any item is `queued` or `processing`; SSE is not implemented yet.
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
