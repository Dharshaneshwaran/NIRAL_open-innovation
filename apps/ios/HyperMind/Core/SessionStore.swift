import Combine
import Foundation

@MainActor
final class SessionStore: ObservableObject {
    static let appGroup = SharedConfiguration.appGroup

    @Published var connected = false
    @Published var user: MeResponse?
    @Published var selectedTeamID: String?
    @Published var items: [Item] = []
    @Published var collections: [Collection] = []
    @Published var loading = false
    @Published var errorMessage: String?
    @Published var apiBaseURL: String
    @Published var lastEventID: String?

    private let defaults = UserDefaults(suiteName: appGroup) ?? .standard
    private var token: String?
    private var cursor: String?

    init() {
        apiBaseURL = defaults.string(forKey: "apiBaseURL") ?? ""
        selectedTeamID = defaults.string(forKey: "teamID")
        token = TokenStore.read()
        // Copy existing settings to the shared Keychain so the Share Extension can read them
        // even when the App Group is not available to it.
        if token != nil && !apiBaseURL.isEmpty {
            SharedSettings.mirror(apiBaseURL: apiBaseURL, teamID: selectedTeamID)
        }
        if token != nil && !apiBaseURL.isEmpty {
            Task { await restoreSession() }
        }
    }

    private func makeClient(teamID: String? = nil) throws -> APIClient {
        guard let token, !token.isEmpty else { throw APIError(message: "Connect with a valid sign-in token first.") }
        guard let url = URL(string: apiBaseURL), ["http", "https"].contains(url.scheme?.lowercased() ?? ""), url.host != nil else {
            throw APIError(message: "Enter a valid API base URL, including https://.")
        }
        return APIClient(baseURL: url, token: token, teamID: teamID ?? selectedTeamID)
    }

    private func restoreSession() async {
        do {
            let me = try await makeClient(teamID: nil).me()
            user = me
            if selectedTeamID == nil { selectedTeamID = me.teams.first?.id }
            if let selectedTeamID { defaults.set(selectedTeamID, forKey: "teamID") }
            SharedSettings.mirror(apiBaseURL: apiBaseURL, teamID: selectedTeamID)
            connected = true
            await syncPendingShares()
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    func connect(apiURL: String, token: String) async throws {
        let oldURL = apiBaseURL
        apiBaseURL = apiURL.trimmingCharacters(in: .whitespacesAndNewlines).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let oldToken = self.token
        self.token = token.trimmingCharacters(in: .whitespacesAndNewlines)
        do {
            let me = try await makeClient(teamID: nil).me()
            try TokenStore.save(self.token)
            user = me
            defaults.set(apiBaseURL, forKey: "apiBaseURL")
            if selectedTeamID == nil || !me.teams.contains(where: { $0.id == selectedTeamID }) {
                selectedTeamID = me.teams.first?.id
            }
            if let selectedTeamID { defaults.set(selectedTeamID, forKey: "teamID") }
            SharedSettings.mirror(apiBaseURL: apiBaseURL, teamID: selectedTeamID)
            connected = true
            errorMessage = nil
            await syncPendingShares()
        } catch {
            apiBaseURL = oldURL
            self.token = oldToken
            throw error
        }
    }

    func selectTeam(_ team: Team) {
        selectedTeamID = team.id
        defaults.set(team.id, forKey: "teamID")
        SharedSettings.mirror(apiBaseURL: apiBaseURL, teamID: team.id)
        Task {
            await refreshItems()
            await refreshCollections()
        }
    }

    func signOut() {
        do { try TokenStore.save(nil) }
        catch { errorMessage = error.localizedDescription }
        token = nil
        connected = false
        user = nil
        selectedTeamID = nil
        items = []
        defaults.removeObject(forKey: "teamID")
        SharedSettings.mirror(apiBaseURL: nil, teamID: nil)
    }

    func createTeam(name: String) async throws {
        guard let user else { throw APIError(message: "Connect first.") }
        let team = try await makeClient(teamID: nil).createTeam(name: name, displayName: user.displayName)
        self.user = MeResponse(userId: user.userId, displayName: user.displayName, teams: user.teams + [team])
        selectTeam(team)
    }

    func acceptInvite(code: String) async throws {
        guard let user else { throw APIError(message: "Connect first.") }
        let team = try await makeClient(teamID: nil).acceptInvite(code: code, displayName: user.displayName)
        self.user = MeResponse(userId: user.userId, displayName: user.displayName, teams: user.teams + [team])
        selectTeam(team)
    }

    func refreshItems(type: String? = nil, collectionID: String? = nil) async {
        guard connected, selectedTeamID != nil else { return }
        loading = true
        defer { loading = false }
        do {
            let response = try await makeClient().listItems(type: type, collectionID: collectionID)
            items = response.items
            cursor = response.nextCursor
            errorMessage = nil
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    func loadMore(type: String? = nil, collectionID: String? = nil) async {
        guard let cursor, !loading else { return }
        loading = true
        defer { loading = false }
        do {
            let response = try await makeClient().listItems(cursor: cursor, type: type, collectionID: collectionID)
            items.append(contentsOf: response.items)
            self.cursor = response.nextCursor
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    func refreshCollections() async {
        do { collections = try await makeClient().collections().collections }
        catch { errorMessage = error.localizedDescription }
    }

    func saveTextOrURL(url: String?, text: String?, note: String, tags: [String], typeHint: String?) async throws {
        _ = try await makeClient().createItem(CreateItemBody(
            url: url, uploadId: nil, text: text,
            sharedText: nil, note: note.isEmpty ? nil : note,
            tags: tags, typeHint: typeHint, collectionId: nil
        ))
        await refreshItems()
    }

    func upload(data: Data, filename: String, contentType: String, note: String, tags: [String], typeHint: String?) async throws {
        _ = try await makeClient().upload(
            data: data, filename: filename, contentType: contentType,
            note: note, tags: tags, typeHint: typeHint
        )
        await refreshItems()
    }

    func search(_ text: String) async throws -> [SearchResult] {
        try await makeClient().search(text).results
    }

    func item(id: String) async throws -> ItemDetail { try await makeClient().item(id: id) }

    func updateItem(id: String, note: String, tags: [String]) async throws {
        try await makeClient().updateItem(id: id, note: note, tags: tags)
    }

    func retryItem(id: String) async throws {
        try await makeClient().retryItem(id: id)
    }

    func createCollection(name: String) async throws {
        _ = try await makeClient().createCollection(name: name)
        await refreshCollections()
    }

    func map() async throws -> MapEnvelope { try await makeClient().map() }

    func createInvite() async throws -> InviteEnvelope { try await makeClient().createInvite() }

    func startEventStream() async {
        guard connected, selectedTeamID != nil else { return }
        do {
            try await makeClient().streamEvents(lastEventID: lastEventID) { [weak self] eventID in
                await self?.handleServerEvent(id: eventID)
            }
        } catch {
            guard !Task.isCancelled else { return }
            try? await Task.sleep(for: .seconds(3))
            await startEventStream()
        }
    }

    private func handleServerEvent(id: String?) async {
        if let id { lastEventID = id }
        await refreshItems()
    }

    private func syncPendingShares() async {
        guard let container = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: Self.appGroup) else { return }
        let file = container.appendingPathComponent("pending-shares.json")
        guard let data = try? Data(contentsOf: file),
              let pending = try? JSONDecoder().decode([PendingShare].self, from: data),
              !pending.isEmpty else { return }
        var remaining: [PendingShare] = []
        for share in pending {
            do {
                if let data = share.attachmentData {
                    _ = try await makeClient().upload(
                        data: data,
                        filename: share.filename ?? "shared-file",
                        contentType: share.contentType ?? "application/octet-stream",
                        note: share.note,
                        tags: share.tags,
                        typeHint: share.typeHint
                    )
                } else {
                    _ = try await makeClient().createItem(CreateItemBody(
                        url: share.url, uploadId: nil, text: share.text,
                        sharedText: nil, note: share.note.isEmpty ? nil : share.note,
                        tags: share.tags, typeHint: share.typeHint, collectionId: nil
                    ))
                }
            } catch {
                remaining.append(share)
            }
        }
        do {
            let updated = try JSONEncoder().encode(remaining)
            try updated.write(to: file, options: .atomic)
        } catch {
            errorMessage = "Could not update the pending share queue: \(error.localizedDescription)"
        }
    }
}
