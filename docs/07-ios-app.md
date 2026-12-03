# 07 — iOS App (Swift + SwiftUI)

Built with Bazel (`rules_apple`, `rules_swift`) on the team's M5 MacBook. Xcode is
required on that machine; `rules_xcodeproj` generates an Xcode project for editing and
debugging. Minimum iOS version [OPEN: decide; must be supported by the pinned Xcode and
rules_apple].

## 1. Targets

| Target | Kind | Contents |
|--------|------|----------|
| `//apps/ios:HyperMind` | `ios_application` | Main app |
| `//apps/ios:ShareExtension` | `ios_extension` | Share sheet target; depends on a `swift_library` |
| `//apps/ios/Sources/Core:Core` | `swift_library` | API client, models, auth/token storage — shared by app and extension |
| `//apps/ios/Sources/App:App` | `swift_library` | SwiftUI screens |
| `//apps/ios/Sources/Share:Share` | `swift_library` | Extension UI and logic |

Per the rules_apple docs, `ios_extension` takes a single library dependency, and the app
lists the extension in its `extensions` attribute [VERIFY attribute names at the pinned
version].

## 2. App Group and Keychain sharing

The extension runs in a separate process. It needs:
- **Keychain access group** shared with the app, so it can read the auth token.
- **App Group** (`group.<bundle-id-prefix>.hypermind`) for a small queue file when the
  extension cannot reach the network (it stores the pending save; the app sends it on
  next launch).

Both need entitlements and matching provisioning [OPEN: Apple developer account type —
a free personal team can run on a personal device, but App Groups and distribution may
need a paid account; VERIFY with the account the team uses].

## 3. Screens

| Screen | Contents |
|--------|----------|
| Sign in | Neon Auth sign-in [VERIFY native flow — see 12-security.md] |
| Team | Create team or join with invite code; switch team |
| Library | Infinite list of item cards: thumbnail, title, type badge, saved by, time, status chip (Processing / Partial / Failed). Pull to refresh; live updates via SSE |
| Filters | Type, saved by, collection |
| Item detail | Summary, card, transcript with timestamps, images/frames, OCR text, note (editable), tags, "Open original", "Similar items", status + error |
| Search | Text field, type filter chips, results with snippet and timestamp |
| Save | Paste link / pick image / pick file (`.md`, PDF); note, tags, type hint ("This is a skill") |
| Collections | List and items in a collection |
| Map (only if time) | Simplified map from `GET /v1/map` drawn with SwiftUI `Canvas`; tap a dot to open the item |

## 4. Share Extension behaviour

1. Accepts: URLs, plain text, images (up to 5), PDFs, markdown/plain-text files.
   Activation rules in the extension `Info.plist` (`NSExtensionActivationRule`)
   [VERIFY keys].
2. Shows a small sheet: preview, note field, tags, "Save".
3. On Save:
   - URL/text → `POST /v1/items` (with `shared_text` if the host app provided text).
   - Files/images → `POST /v1/uploads` → PUT bytes → `complete` → `POST /v1/items`.
4. Shows "Saved" (or "Already saved by X" on `409`) and closes. Does not wait for
   processing.
5. If offline or the request fails: writes the pending save to the App Group container and
   shows "Will be saved when you open HyperMind".

Memory limits for extensions are lower than for apps [VERIFY current limit]; large images
are downscaled before upload.

## 5. Networking

- `APIClient` in `Core`: `async` methods per endpoint, `Codable` models matching
  `api/openapi.yaml`, `JSONDecoder.keyDecodingStrategy = .convertFromSnakeCase`.
- SSE: `URLSession.bytes(for:)` reading `text/event-stream` lines; reconnect with
  `Last-Event-ID`.
- Base URL from build configuration (dev vs demo).

## 6. Definition of done (hackathon)

- [ ] Sign in, join team.
- [ ] Share a link from Safari and from the Instagram app → item appears in Library.
- [ ] Share a screenshot → `ui_reference` item.
- [ ] Share a `.md` file from Files → `skill` item.
- [ ] Library live-updates when another member saves.
- [ ] Search returns results with snippets.
- [ ] Item detail shows transcript and partial/failed status correctly.
