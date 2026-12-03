import SwiftUI

struct ContentView: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("HyperMind").font(.largeTitle).bold()
            Text("Shared team memory. Screens from docs/07-ios-app.md are added next.")
        }
        .padding()
    }
}

#Preview {
    ContentView()
}
