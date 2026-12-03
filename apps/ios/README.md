# apps/ios

Swift + SwiftUI app with a Share Extension (role A). Spec: [07-ios-app.md](../../docs/07-ios-app.md). Builds only on macOS with Xcode.

Skeleton: `HyperMind/*.swift` (one screen), `Info.plist` and `BUILD.bazel` (`swift_library` + `ios_application` + `xcodeproj`, from the rules_apple 5.4.0 and rules_xcodeproj 4.1.0 examples). Minimum iOS 17.0 (D5). Targets are tagged `manual` so `bazel build //...` skips them on Windows/Linux. Bazel loads the targets on Windows; they have not been built yet.

On the Mac (with Xcode):

```sh
bun x bazelisk build //apps/ios:HyperMind
bun x bazelisk run //apps/ios:xcodeproj     # writes apps/ios/HyperMind.xcodeproj (git-ignored), open it in Xcode
```

The Share Extension, App Group and signing are added in the app phase (V16, D4).
