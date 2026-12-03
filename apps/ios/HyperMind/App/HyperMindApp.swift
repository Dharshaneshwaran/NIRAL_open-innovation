import SwiftUI

@main
struct HyperMindApp: App {
    @StateObject private var session = SessionStore()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(session)
                .tint(Color(red: 0.30, green: 0.34, blue: 0.94))
        }
    }
}
