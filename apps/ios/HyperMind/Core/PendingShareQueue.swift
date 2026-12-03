import Foundation

enum SharedConfiguration {
    static let appGroup = "group.com.hariprasath.niral.hypermind"
}

enum PendingShareQueue {
    static func enqueue(_ share: PendingShare) throws {
        guard let container = FileManager.default.containerURL(
            forSecurityApplicationGroupIdentifier: SharedConfiguration.appGroup
        ) else {
            throw APIError(message: "The shared app-group container is unavailable.")
        }
        let file = container.appendingPathComponent("pending-shares.json")
        let existing: [PendingShare]
        if let data = try? Data(contentsOf: file) {
            existing = try JSONDecoder().decode([PendingShare].self, from: data)
        } else {
            existing = []
        }
        let updated = try JSONEncoder().encode(existing + [share])
        try updated.write(to: file, options: .atomic)
    }
}
