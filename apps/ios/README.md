# iOS app

Native SwiftUI app and Share Extension for HyperMind. Product requirements are in
[docs/07-ios-app.md](../../docs/07-ios-app.md); API requests follow `api/openapi.yaml`.

## Open and build

Open `HyperMind.xcodeproj` in Xcode, select the **HyperMind** scheme, choose a connected
iPhone, and Run. Signing is automatic with bundle identifier `com.hariprasath.niral`.
The app and Share Extension require the `group.com.hariprasath.niral.hypermind` App Group
and a shared Keychain access group; the selected Apple Developer team must permit these
capabilities.

Build and run locally with:

```sh
bazelisk build //apps/ios:HyperMind
xcodebuild -project apps/ios/HyperMind.xcodeproj -scheme HyperMind \
  -destination 'platform=iOS Simulator,name=iPhone 18 Pro' build
```

Bazel 9.3.3 is pinned in the repository. The Xcode project includes the shared Keychain
entitlement; the Bazel target is simulator-oriented and uses the App Group queue if its
extension cannot read the app's Keychain token.

The app's Neon Auth native sign-in flow and production API host are still open decisions in
the architecture docs. For local development, enter the API base URL and development token. The app
and Share Extension permit HTTP only for local-network development services;
the app validates them with `GET /v1/me` and stores the token in Keychain. The development
token is sent over HTTP on the local network, so use it only on a trusted private network.
No backend URL or credentials are embedded in the project.

The Share Extension saves supported URLs, text, images, PDFs, and text files. If the API
cannot be reached, it queues the item in the shared App Group for the next app launch.
