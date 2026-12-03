import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

private let itemTypes = ["All", "reel", "video", "social_post", "article", "docs", "skill", "ui_reference", "repo", "document", "page", "unknown"]

struct RootView: View {
    @EnvironmentObject private var session: SessionStore

    var body: some View {
        Group {
            if !session.connected {
                ConnectView()
            } else if session.user?.teams.isEmpty ?? true {
                TeamSetupView()
            } else {
                MainTabsView()
            }

        }
        .animation(.easeInOut, value: session.connected)
    }
}

private struct ConnectView: View {
    @EnvironmentObject private var session: SessionStore
    @State private var apiURL = ""
    @State private var token = ""
    @State private var connecting = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Label("HyperMind", systemImage: "sparkles")
                        .font(.largeTitle.bold())
                        .padding(.vertical, 12)
                    Text("Connect to your HyperMind API using its local network address and a development API token.")
                        .foregroundStyle(.secondary)
                }
                Section("Connection") {
                    TextField("http://Mac-IP-address:8080", text: $apiURL)
                        .textInputAutocapitalization(.never)
                        .keyboardType(.URL)
                        .autocorrectionDisabled()
                    SecureField("Development API token", text: $token)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                }
                if let error {
                    Section { Text(error).foregroundStyle(.red) }
                }
                Section {
                    Button {
                        Task {
                            connecting = true
                            defer { connecting = false }
                            do { try await session.connect(apiURL: apiURL, token: token) }
                            catch { self.error = error.localizedDescription }
                        }
                    } label: {
                        HStack {
                            Spacer()
                            if connecting { ProgressView() } else { Text("Connect") }
                            Spacer()
                        }
                    }
                    .disabled(connecting || apiURL.isEmpty || token.isEmpty)
                }
            }
            .navigationTitle("Welcome")
            .onAppear { apiURL = session.apiBaseURL }
        }
    }
}

private struct TeamSetupView: View {
    @EnvironmentObject private var session: SessionStore
    @State private var teamName = ""
    @State private var inviteCode = ""
    @State private var busy = false

    var body: some View {
        NavigationStack {
            Form {
                Section("Create a team") {
                    TextField("Team name", text: $teamName)
                    Button("Create team") {
                        run {
                            try await session.createTeam(name: teamName)
                            teamName = ""
                        }
                    }
                    .disabled(teamName.trimmingCharacters(in: .whitespaces).isEmpty || busy)
                }
                Section("Join a team") {
                    TextField("Invite code", text: $inviteCode)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    Button("Join team") {
                        run {
                            try await session.acceptInvite(code: inviteCode)
                            inviteCode = ""
                        }
                    }
                    .disabled(inviteCode.isEmpty || busy)
                }
                if let error = session.errorMessage {
                    Section { Text(error).foregroundStyle(.red) }
                }
            }
            .navigationTitle("Your team")
        }
    }

    private func run(_ action: @escaping () async throws -> Void) {
        Task {
            busy = true
            defer { busy = false }
            do { try await action() }
            catch { session.errorMessage = error.localizedDescription }
        }
    }
}

private struct MainTabsView: View {
    var body: some View {
        TabView {
            LibraryView()
                .tabItem { Label("Library", systemImage: "square.grid.2x2") }
            SearchView()
                .tabItem { Label("Search", systemImage: "magnifyingglass") }
            SaveView()
                .tabItem { Label("Save", systemImage: "plus.circle") }
            CollectionsView()
                .tabItem { Label("Collections", systemImage: "folder") }
            MapView()
                .tabItem { Label("Map", systemImage: "point.3.connected.trianglepath.dotted") }
        }
    }
}

private struct LibraryView: View {
    @EnvironmentObject private var session: SessionStore
    @State private var selectedType = "All"

    var body: some View {
        NavigationStack {
            Group {
                if session.loading && session.items.isEmpty {
                    ProgressView("Loading library…")
                } else if session.items.isEmpty {
                    EmptyStateView(title: "Your library is empty", icon: "tray", message: "Save a link, document, or image to get started.")
                } else {
                    List {
                        ForEach(session.items) { item in
                            NavigationLink {
                                ItemDetailView(id: item.id)
                            } label: {
                                ItemRow(item: item)
                            }
                            .listRowSeparator(.hidden)
                            .task(id: item.id) {
                                if item.id == session.items.last?.id {
                                    await session.loadMore(type: selectedType == "All" ? nil : selectedType)
                                }
                            }
                        }
                    }
                    .listStyle(.plain)
                    .refreshable { await session.refreshItems(type: selectedType == "All" ? nil : selectedType) }
                }
            }
            .navigationTitle("Library")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Menu {
                        ForEach(itemTypes, id: \.self) { type in
                            Button(type.replacingOccurrences(of: "_", with: " ").capitalized) {
                                selectedType = type
                                Task { await session.refreshItems(type: type == "All" ? nil : type) }
                            }
                        }
                    } label: {
                        Label("Filter", systemImage: "line.3.horizontal.decrease")
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    NavigationLink { SettingsView() } label: { Image(systemName: "person.crop.circle") }
                }
            }
            .task {
                if session.items.isEmpty { await session.refreshItems() }
                await session.startEventStream()
            }
            .safeAreaInset(edge: .bottom) {
                if let message = session.errorMessage { ErrorBanner(message: message) }
            }
        }
    }
}

private struct ItemRow: View {
    let item: Item

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            AsyncImage(url: URL(string: item.thumbnailUrl ?? "")) { image in
                image.resizable().scaledToFill()
            } placeholder: {
                RoundedRectangle(cornerRadius: 12).fill(Color.secondary.opacity(0.12))
                    .overlay { Image(systemName: icon).foregroundStyle(.secondary) }
            }
            .frame(width: 72, height: 72)
            .clipShape(RoundedRectangle(cornerRadius: 12))

            VStack(alignment: .leading, spacing: 5) {
                Text(item.title ?? item.url ?? "Untitled item")
                    .font(.headline)
                    .lineLimit(2)
                Text(item.summary ?? item.sourceDomain ?? item.type.replacingOccurrences(of: "_", with: " ").capitalized)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .lineLimit(2)
                HStack(spacing: 7) {
                    StatusBadge(text: item.extractionStatus == "partial" ? "Partial" : item.status)
                    Text(item.savedBy.displayName)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(.vertical, 5)
        .contentShape(Rectangle())
    }

    private var icon: String {
        switch item.type {
        case "reel", "video": "play.rectangle"
        case "skill", "docs", "document": "doc.text"
        case "ui_reference": "paintpalette"
        default: "link"
        }
    }
}

private struct StatusBadge: View {
    let text: String

    private var color: Color {
        switch text.lowercased() {
        case "ready", "full": .green
        case "failed": .red
        case "partial": .orange
        default: .blue
        }
    }

    var body: some View {
        Text(text.replacingOccurrences(of: "_", with: " ").capitalized)
            .font(.caption2.weight(.semibold))
            .padding(.horizontal, 8)
            .padding(.vertical, 4)
            .foregroundStyle(color)
            .background(color.opacity(0.12), in: Capsule())
    }
}

private struct SearchView: View {
    @EnvironmentObject private var session: SessionStore
    @State private var query = ""
    @State private var results: [SearchResult] = []
    @State private var error: String?
    @State private var searching = false

    var body: some View {
        NavigationStack {
            List {
                if searching { ProgressView("Searching…") }
                if let error { Text(error).foregroundStyle(.red) }
                ForEach(results) { result in
                    NavigationLink {
                        ItemDetailView(id: result.item.id)
                    } label: {
                        VStack(alignment: .leading, spacing: 6) {
                            Text(result.item.title ?? result.item.url ?? "Untitled")
                                .font(.headline)
                            Text(result.match.snippet)
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                                .lineLimit(3)
                            Text(result.match.kind.replacingOccurrences(of: "_", with: " ").capitalized)
                                .font(.caption)
                                .foregroundStyle(.tint)
                        }
                        .padding(.vertical, 4)
                    }
                }
            }
            .overlay {
                if !searching && results.isEmpty && error == nil {
                    EmptyStateView(title: "Search your memory", icon: "magnifyingglass", message: "Search saved links, transcripts, documents, and notes.")
                }
            }
            .navigationTitle("Search")
            .searchable(text: $query, prompt: "Search items")
            .onSubmit(of: .search, performSearch)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Search", systemImage: "magnifyingglass", action: performSearch)
                        .disabled(query.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
        }
    }

    private func performSearch() {
        let value = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !value.isEmpty else { return }
        Task {
            searching = true
            error = nil
            defer { searching = false }
            do { results = try await session.search(value) }
            catch { self.error = error.localizedDescription }
        }
    }
}

private struct SaveView: View {
    @EnvironmentObject private var session: SessionStore
    @State private var url = ""
    @State private var text = ""
    @State private var note = ""
    @State private var tags = ""
    @State private var typeHint = "unknown"
    @State private var pickedPhoto: PhotosPickerItem?
    @State private var showingImporter = false
    @State private var saving = false
    @State private var status: String?

    var body: some View {
        NavigationStack {
            Form {
                Section("Link or text") {
                    TextField("Paste a URL", text: $url)
                        .textInputAutocapitalization(.never)
                        .keyboardType(.URL)
                        .autocorrectionDisabled()
                    TextField("Or paste text", text: $text, axis: .vertical)
                        .lineLimit(3...7)
                }
                Section("Details") {
                    TextField("Note (optional)", text: $note, axis: .vertical)
                    TextField("Tags, separated by commas", text: $tags)
                    Picker("Type hint", selection: $typeHint) {
                        ForEach(itemTypes.dropFirst(), id: \.self) { type in
                            Text(type.replacingOccurrences(of: "_", with: " ").capitalized).tag(type)
                        }
                    }
                }
                Section("Files and images") {
                    Button { showingImporter = true } label: {
                        Label("Choose a PDF or Markdown file", systemImage: "doc")
                    }
                    PhotosPicker(selection: $pickedPhoto, matching: .images) {
                        Label("Choose an image", systemImage: "photo")
                    }
                }
                if let status {
                    Section { Text(status).foregroundStyle(status.hasPrefix("Saved") ? .green : .red) }
                }
                Section {
                    Button {
                        Task { await saveLinkOrText() }
                    } label: {
                        HStack {
                            Spacer()
                            if saving { ProgressView() } else { Text("Save to HyperMind") }
                            Spacer()
                        }
                    }
                    .disabled(saving || (url.isEmpty && text.isEmpty))
                }
            }
            .navigationTitle("Save")
            .fileImporter(
                isPresented: $showingImporter,
                allowedContentTypes: [.pdf, .plainText, UTType(filenameExtension: "md") ?? .plainText],
                allowsMultipleSelection: false,
                onCompletion: handleFiles
            )
            .onChange(of: pickedPhoto) { photo in
                guard let photo else { return }
                Task {
                    do {
                        guard let data = try await photo.loadTransferable(type: Data.self) else {
                            throw APIError(message: "Could not read the selected image.")
                        }
                        try await upload(ImageProcessing.optimizedJPEG(data), filename: "image.jpg", contentType: "image/jpeg")
                    } catch { status = error.localizedDescription }
                    pickedPhoto = nil
                }
            }
        }
    }

    private var parsedTags: [String] {
        tags.split(separator: ",").map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
    }

    private func saveLinkOrText() async {
        saving = true
        defer { saving = false }
        do {
            let trimmedURL = url.trimmingCharacters(in: .whitespacesAndNewlines)
            let normalizedURL = trimmedURL.isEmpty ? nil : trimmedURL
            let trimmedText = text.trimmingCharacters(in: .whitespacesAndNewlines)
            try await session.saveTextOrURL(
                url: normalizedURL,
                text: normalizedURL == nil ? trimmedText : nil,
                note: note,
                tags: parsedTags,
                typeHint: typeHint == "unknown" ? nil : typeHint
            )
            status = "Saved to your library."
            url = ""
            text = ""
            note = ""
            tags = ""
        } catch { status = error.localizedDescription }
    }

    private func handleFiles(_ result: Result<[URL], Error>) {
        do {
            guard let file = try result.get().first else { return }
            let access = file.startAccessingSecurityScopedResource()
            defer { if access { file.stopAccessingSecurityScopedResource() } }
            let data = try Data(contentsOf: file)
            let ext = file.pathExtension.lowercased()
            let contentType: String
            switch ext {
            case "pdf": contentType = "application/pdf"
            case "md", "markdown": contentType = "text/markdown"
            case "txt": contentType = "text/plain"
            default: throw APIError(message: "Choose a PDF, Markdown, or plain-text file.")
            }
            Task {
                do { try await upload(data, filename: file.lastPathComponent, contentType: contentType) }
                catch { status = error.localizedDescription }
            }
        } catch { status = error.localizedDescription }
    }

    private func upload(_ data: Data, filename: String, contentType: String) async throws {
        guard data.count <= 25 * 1024 * 1024 else { throw APIError(message: "Files must be 25 MB or smaller.") }
        saving = true
        defer { saving = false }
        try await session.upload(
            data: data, filename: filename, contentType: contentType,
            note: note, tags: parsedTags, typeHint: typeHint == "unknown" ? nil : typeHint
        )
        status = "Saved \(filename) to your library."
    }
}

private struct CollectionsView: View {
    @EnvironmentObject private var session: SessionStore
    @State private var showingCreate = false
    @State private var name = ""
    @State private var error: String?

    var body: some View {
        NavigationStack {
            List {
                ForEach(session.collections) { collection in
                    NavigationLink {
                        CollectionItemsView(collection: collection)
                    } label: {
                        Label(collection.name, systemImage: "folder")
                    }
                }
            }
            .overlay {
                if session.collections.isEmpty {
                    EmptyStateView(title: "No collections yet", icon: "folder", message: "Create a collection to organize saved items.")
                }
            }
            .navigationTitle("Collections")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Add", systemImage: "plus") { showingCreate = true }
                }
            }
            .task { await session.refreshCollections() }
            .alert("New collection", isPresented: $showingCreate) {
                TextField("Name", text: $name)
                Button("Cancel", role: .cancel) {}
                Button("Create") {
                    Task {
                        do {
                            try await session.createCollection(name: name)
                            name = ""
                        } catch { self.error = error.localizedDescription }
                    }
                }
            }
            .alert("Could not create collection", isPresented: Binding(
                get: { error != nil },
                set: { if !$0 { error = nil } }
            )) {
                Button("OK", role: .cancel) {}
            } message: { Text(error ?? "") }
        }
    }
}

private struct CollectionItemsView: View {
    @EnvironmentObject private var session: SessionStore
    let collection: Collection

    var body: some View {
        List(session.items) { item in
            NavigationLink { ItemDetailView(id: item.id) } label: { ItemRow(item: item) }
        }
        .navigationTitle(collection.name)
        .task { await session.refreshItems(collectionID: collection.id) }
        .refreshable { await session.refreshItems(collectionID: collection.id) }
    }
}

private struct MapView: View {
    @EnvironmentObject private var session: SessionStore
    @State private var map: MapEnvelope?
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Group {
                if let map {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("\(map.points.count) mapped items · \(map.pendingCount) waiting")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                        Canvas { context, size in
                            guard !map.points.isEmpty else { return }
                            let xs = map.points.map(\.x)
                            let ys = map.points.map(\.y)
                            let minX = xs.min() ?? 0, maxX = xs.max() ?? 1
                            let minY = ys.min() ?? 0, maxY = ys.max() ?? 1
                            for point in map.points {
                                let x = 20 + (point.x - minX) / max(maxX - minX, 0.0001) * (size.width - 40)
                                let y = 20 + (point.y - minY) / max(maxY - minY, 0.0001) * (size.height - 40)
                                let rect = CGRect(x: x - 5, y: y - 5, width: 10, height: 10)
                                context.fill(Path(ellipseIn: rect), with: .color(.indigo.opacity(0.8)))
                            }
                        }
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(.secondary.opacity(0.07), in: RoundedRectangle(cornerRadius: 16))
                        if !map.clusters.isEmpty {
                            List(map.clusters) { cluster in
                                VStack(alignment: .leading) {
                                    Text(cluster.label).font(.headline)
                                    Text("\(cluster.size) items · \(cluster.keywords.joined(separator: ", "))")
                                        .font(.caption).foregroundStyle(.secondary)
                                }
                            }
                            .listStyle(.plain)
                        }
                    }
                    .padding()
                } else if let error {
                    EmptyStateView(title: "Map unavailable", icon: "map", message: error)
                } else {
                    ProgressView("Loading map…")
                }
            }
            .navigationTitle("Map")
            .task { await loadMap() }
            .refreshable { await loadMap() }
        }
    }

    private func loadMap() async {
        do { map = try await session.map() }
        catch { self.error = error.localizedDescription }
    }
}

private struct ItemDetailView: View {
    @EnvironmentObject private var session: SessionStore
    let id: String
    @State private var item: ItemDetail?
    @State private var note = ""
    @State private var tags = ""
    @State private var error: String?
    @State private var saving = false

    var body: some View {
        Group {
            if let item {
                List {
                    Section {
                        Text(item.summary ?? "No summary available yet.")
                        if let url = item.url, let destination = URL(string: url) {
                            Link("Open original", destination: destination)
                        }
                        LabeledContent("Type", value: item.type.replacingOccurrences(of: "_", with: " ").capitalized)
                        LabeledContent("Status", value: item.extractionStatus ?? item.status)
                        LabeledContent("Saved by", value: item.savedBy.displayName)
                        if let author = item.author { LabeledContent("Author", value: author) }
                    }
                    if let errorText = item.error {
                        Section("Processing error") { Text(errorText).foregroundStyle(.red) }
                    }
                    Section("Your note and tags") {
                        TextField("Note", text: $note, axis: .vertical)
                        TextField("Tags, separated by commas", text: $tags)
                        Button("Save changes") {
                            Task {
                                saving = true
                                defer { saving = false }
                                do {
                                    let values = tags.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }
                                    try await session.updateItem(id: id, note: note, tags: values)
                                } catch { self.error = error.localizedDescription }
                            }
                        }
                        .disabled(saving)
                    }
                    if let collections = item.collections, !collections.isEmpty {
                        Section("Collections") {
                            ForEach(collections) { Text($0.name) }
                        }
                    }
                    if let images = item.images, !images.isEmpty {
                        Section("Images and frames") {
                            ForEach(images) { image in
                                VStack(alignment: .leading) {
                                    AsyncImage(url: URL(string: image.url)) { $0.resizable().scaledToFit() } placeholder: { ProgressView() }
                                    if let text = image.ocrText { Text(text).font(.caption) }
                                    if let description = image.description { Text(description).font(.caption).foregroundStyle(.secondary) }
                                }
                            }
                        }
                    }
                    if let chunks = item.chunks, !chunks.isEmpty {
                        Section("Transcript and content") {
                            ForEach(chunks) { chunk in
                                VStack(alignment: .leading, spacing: 5) {
                                    if let heading = chunk.heading { Text(heading).font(.headline) }
                                    Text(chunk.content)
                                    if let start = chunk.startMs {
                                        Text(timestamp(start)).font(.caption).foregroundStyle(.secondary)
                                    }
                                }
                                .padding(.vertical, 4)
                            }
                        }
                    }
                    if item.status == "failed" {
                        Section {
                            Button("Retry processing") {
                                Task {
                                    do { try await session.retryItem(id: id); self.item = try await session.item(id: id) }
                                    catch { self.error = error.localizedDescription }
                                }
                            }
                        }
                    }
                    if let error { Section { Text(error).foregroundStyle(.red) } }
                }
                .navigationTitle(item.title ?? "Item")
                .navigationBarTitleDisplayMode(.inline)
            } else {
                ProgressView("Loading item…")
            }
        }
        .task {
            do {
                item = try await session.item(id: id)
                note = item?.note ?? ""
                tags = item?.tags.joined(separator: ", ") ?? ""
            } catch { self.error = error.localizedDescription }
        }
    }

    private func timestamp(_ milliseconds: Int) -> String {
        let seconds = milliseconds / 1000
        return String(format: "%d:%02d", seconds / 60, seconds % 60)
    }
}

private struct SettingsView: View {
    @EnvironmentObject private var session: SessionStore
    @State private var inviteCode: String?
    @State private var error: String?
    @State private var showingSignOut = false

    var body: some View {
        Form {
            Section("Account") {
                LabeledContent("Signed in as", value: session.user?.displayName ?? "Unknown")
                if let teams = session.user?.teams {
                    Picker("Active team", selection: Binding(
                        get: { session.selectedTeamID ?? "" },
                        set: { value in if let team = teams.first(where: { $0.id == value }) { session.selectTeam(team) } }
                    )) {
                        ForEach(teams) { team in Text(team.name).tag(team.id) }
                    }
                }
                Button("Create invite code") {
                    Task {
                        do { inviteCode = try await session.createInvite().code }
                        catch { self.error = error.localizedDescription }
                    }
                }
                if let inviteCode { LabeledContent("Invite code", value: inviteCode) }
            }
            Section("API") {
                LabeledContent("Base URL", value: session.apiBaseURL)
                    .lineLimit(2)
                Text("The API host is configured by your team; no live host is included in this repository.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            if let error { Section { Text(error).foregroundStyle(.red) } }
            Section {
                Button("Sign out", role: .destructive) { showingSignOut = true }
            }
        }
        .navigationTitle("Settings")
        .confirmationDialog("Sign out of HyperMind?", isPresented: $showingSignOut) {
            Button("Sign out", role: .destructive) { session.signOut() }
            Button("Cancel", role: .cancel) {}
        }
    }
}

private struct ErrorBanner: View {
    let message: String

    var body: some View {
        Text(message)
            .font(.footnote)
            .foregroundStyle(.white)
            .frame(maxWidth: .infinity)
            .padding(10)
            .background(.red)
    }
}

private struct EmptyStateView: View {
    let title: String
    let icon: String
    let message: String

    var body: some View {
        VStack(spacing: 10) {
            Image(systemName: icon)
                .font(.system(size: 34))
                .foregroundStyle(.secondary)
            Text(title).font(.headline)
            Text(message)
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
        }
        .padding(24)
    }
}
