# apps/ios

Swift + SwiftUI app with a Share Extension (role A). Spec: [07-ios-app.md](../../docs/07-ios-app.md). Builds only on macOS with Xcode.

Skeleton: `HyperMind/HyperMindApp.swift` and `HyperMind/ContentView.swift` (one screen). There is no Xcode project yet: a hand-written `.pbxproj` from Windows cannot be checked. On the Mac: Xcode > New Project > iOS App, name `HyperMind`, interface SwiftUI, save in `apps/ios`, then replace the generated Swift files with these two. Minimum iOS version is decision D5.
