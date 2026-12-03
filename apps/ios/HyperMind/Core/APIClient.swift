import Foundation

struct APIClient {
    let baseURL: URL
    let token: String
    let teamID: String?

    private var decoder: JSONDecoder {
        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase
        return decoder
    }

    private func endpoint(_ path: String, query: [URLQueryItem] = []) throws -> URL {
        guard var components = URLComponents(url: baseURL, resolvingAgainstBaseURL: false) else {
            throw APIError(message: "The API address is invalid.")
        }
        let prefix = components.path.hasSuffix("/") ? String(components.path.dropLast()) : components.path
        components.path = prefix + path
        components.queryItems = query.isEmpty ? nil : query
        guard let url = components.url else { throw APIError(message: "The API address is invalid.") }
        return url
    }

    private func makeRequest(
        _ path: String,
        method: String = "GET",
        query: [URLQueryItem] = [],
        body: Data? = nil,
        requiresTeam: Bool = true
    ) throws -> URLRequest {
        var request = URLRequest(url: try endpoint(path, query: query))
        request.httpMethod = method
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if requiresTeam {
            guard let teamID, !teamID.isEmpty else { throw APIError(message: "Select a team first.") }
            request.setValue(teamID, forHTTPHeaderField: "X-Team-Id")
        }
        if let body {
            request.httpBody = body
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        return request
    }

    private func send<T: Decodable>(
        _ path: String,
        method: String = "GET",
        query: [URLQueryItem] = [],
        body: Data? = nil,
        requiresTeam: Bool = true
    ) async throws -> T {
        let request = try makeRequest(path, method: method, query: query, body: body, requiresTeam: requiresTeam)
        let (data, response) = try await URLSession.shared.data(for: request)
        try validate(response, data: data)
        do {
            return try decoder.decode(T.self, from: data)
        } catch {
            throw APIError(message: "The API returned data in an unexpected format: \(error.localizedDescription)")
        }
    }

    private func sendVoid(
        _ path: String,
        method: String,
        body: Data? = nil,
        requiresTeam: Bool = true
    ) async throws {
        let request = try makeRequest(path, method: method, body: body, requiresTeam: requiresTeam)
        let (data, response) = try await URLSession.shared.data(for: request)
        try validate(response, data: data)
    }

    private func validate(_ response: URLResponse, data: Data) throws {
        guard let response = response as? HTTPURLResponse else {
            throw APIError(message: "The server returned an invalid response.")
        }
        guard (200..<300).contains(response.statusCode) else {
            let message = (try? decoder.decode(APIErrorEnvelope.self, from: data).error.message)
                ?? "The server returned HTTP \(response.statusCode)."
            throw APIError(message: message, statusCode: response.statusCode)
        }
    }

    private func encoded<T: Encodable>(_ value: T) throws -> Data {
        let encoder = JSONEncoder()
        encoder.keyEncodingStrategy = .convertToSnakeCase
        return try encoder.encode(value)
    }

    func me() async throws -> MeResponse {
        try await send("/v1/me", requiresTeam: false)
    }

    func createTeam(name: String, displayName: String) async throws -> Team {
        let response: TeamEnvelope = try await send(
            "/v1/teams",
            method: "POST",
            body: encoded(TeamCreateBody(name: name, displayName: displayName)),
            requiresTeam: false
        )
        return response.team
    }

    func acceptInvite(code: String, displayName: String) async throws -> Team {
        let escapedCode = code.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? code
        let response: TeamEnvelope = try await send(
            "/v1/invites/\(escapedCode)/accept",
            method: "POST",
            body: encoded(InviteAcceptBody(displayName: displayName)),
            requiresTeam: false
        )
        return response.team
    }

    func createInvite() async throws -> InviteEnvelope {
        try await send("/v1/teams/\(teamID ?? "")/invites", method: "POST", body: Data("{}".utf8))
    }

    func listItems(cursor: String? = nil, type: String? = nil, collectionID: String? = nil) async throws -> ItemsEnvelope {
        var query = [URLQueryItem(name: "limit", value: "30")]
        if let cursor { query.append(URLQueryItem(name: "cursor", value: cursor)) }
        if let type, type != "All" { query.append(URLQueryItem(name: "types", value: type)) }
        if let collectionID { query.append(URLQueryItem(name: "collection_id", value: collectionID)) }
        return try await send("/v1/items", query: query)
    }

    func item(id: String) async throws -> ItemDetail {
        let envelope: ItemDetailEnvelope = try await send("/v1/items/\(id)")
        return envelope.item
    }

    func createItem(_ body: CreateItemBody) async throws -> Item {
        let envelope: ItemEnvelope = try await send(
            "/v1/items",
            method: "POST",
            body: encoded(body)
        )
        return envelope.item
    }

    func updateItem(id: String, note: String, tags: [String]) async throws {
        try await sendVoid(
            "/v1/items/\(id)",
            method: "PATCH",
            body: encoded(NoteTagsBody(note: note, tags: tags))
        )
    }

    func retryItem(id: String) async throws {
        try await sendVoid("/v1/items/\(id)/retry", method: "POST")
    }

    func search(_ text: String) async throws -> SearchEnvelope {
        try await send(
            "/v1/search",
            query: [URLQueryItem(name: "q", value: text), URLQueryItem(name: "limit", value: "20")]
        )
    }

    func collections() async throws -> CollectionsEnvelope {
        try await send("/v1/collections")
    }

    func createCollection(name: String) async throws -> Collection {
        try await send("/v1/collections", method: "POST", body: encoded(CollectionCreateBody(name: name)))
    }

    func addItem(_ itemID: String, to collectionID: String) async throws {
        try await sendVoid(
            "/v1/collections/\(collectionID)/items",
            method: "POST",
            body: encoded(CollectionItemBody(itemId: itemID))
        )
    }

    func map() async throws -> MapEnvelope {
        try await send("/v1/map")
    }

    func upload(data: Data, filename: String, contentType: String, note: String, tags: [String], typeHint: String?) async throws -> Item {
        let upload: UploadEnvelope = try await send(
            "/v1/uploads",
            method: "POST",
            body: encoded(UploadCreateBody(filename: filename, contentType: contentType, sizeBytes: data.count))
        )
        var request = URLRequest(url: upload.uploadUrl)
        request.httpMethod = "PUT"
        request.httpBody = data
        for (key, value) in upload.headers { request.setValue(value, forHTTPHeaderField: key) }
        if request.value(forHTTPHeaderField: "Content-Type") == nil {
            request.setValue(contentType, forHTTPHeaderField: "Content-Type")
        }
        let (_, response) = try await URLSession.shared.data(for: request)
        guard let response = response as? HTTPURLResponse, (200..<300).contains(response.statusCode) else {
            throw APIError(message: "The file upload failed.")
        }
        try await sendVoid("/v1/uploads/\(upload.uploadId)/complete", method: "POST")
        return try await createItem(CreateItemBody(
            url: nil, uploadId: upload.uploadId, text: nil, sharedText: nil,
            note: note.isEmpty ? nil : note, tags: tags, typeHint: typeHint, collectionId: nil
        ))
    }

    func streamEvents(lastEventID: String?, onEvent: @escaping @Sendable (String?) async -> Void) async throws {
        var request = try makeRequest("/v1/events")
        request.setValue("text/event-stream", forHTTPHeaderField: "Accept")
        if let lastEventID { request.setValue(lastEventID, forHTTPHeaderField: "Last-Event-ID") }
        let (bytes, response) = try await URLSession.shared.bytes(for: request)
        try validate(response, data: Data())
        var eventName = ""
        var dataLines: [String] = []
        var eventID: String?
        for try await line in bytes.lines {
            if line.isEmpty {
                if eventName == "item.created" || eventName == "item.updated" || eventName == "item.deleted" {
                    await onEvent(eventID)
                }
                eventName = ""
                dataLines = []
                eventID = nil
                continue
            }
            if line.hasPrefix("event:") { eventName = String(line.dropFirst(6)).trimmingCharacters(in: .whitespaces) }
            if line.hasPrefix("data:") { dataLines.append(String(line.dropFirst(5)).trimmingCharacters(in: .whitespaces)) }
            if line.hasPrefix("id:") { eventID = String(line.dropFirst(3)).trimmingCharacters(in: .whitespaces) }
        }
    }
}

struct APIError: LocalizedError {
    let message: String
    let statusCode: Int?
    init(message: String, statusCode: Int? = nil) {
        self.message = message
        self.statusCode = statusCode
    }
    var errorDescription: String? { message }
}
