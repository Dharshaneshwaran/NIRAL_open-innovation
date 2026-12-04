import Foundation
import Security

/// Stores values in the Keychain access group shared by the app and the Share Extension.
/// Holds the sign-in token and, as a copy, the API address and team id, so the Share Extension
/// can still save when the App Group container is not available to it.
enum TokenStore {
    private static let service = "com.hariprasath.niral.hypermind"
    static let tokenAccount = "session"
    static let apiBaseURLAccount = "apiBaseURL"
    static let teamIDAccount = "teamID"

    private static var accessGroup: String? {
        Bundle.main.object(forInfoDictionaryKey: "SharedKeychainGroup") as? String
    }

    static func read() -> String? { read(account: tokenAccount) }

    static func save(_ token: String?) throws { try save(token, account: tokenAccount) }

    static func read(account: String) -> String? {
        var query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        if let accessGroup { query[kSecAttrAccessGroup as String] = accessGroup }
        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    static func save(_ value: String?, account: String) throws {
        var query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        if let accessGroup { query[kSecAttrAccessGroup as String] = accessGroup }
        SecItemDelete(query as CFDictionary)
        guard let value, !value.isEmpty else { return }
        query[kSecValueData as String] = Data(value.utf8)
        let status = SecItemAdd(query as CFDictionary, nil)
        guard status == errSecSuccess else {
            throw APIError(message: "Could not securely save the sign-in token (Keychain error \(status)).")
        }
    }
}

/// API address and team id shared by the app and the Share Extension.
/// Read from the App Group first, then from the shared Keychain copy.
enum SharedSettings {
    private static var groupDefaults: UserDefaults? { UserDefaults(suiteName: SharedConfiguration.appGroup) }

    static var appGroupAvailable: Bool {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: SharedConfiguration.appGroup) != nil
    }

    static func apiBaseURL() -> String? {
        nonEmpty(groupDefaults?.string(forKey: "apiBaseURL")) ?? nonEmpty(TokenStore.read(account: TokenStore.apiBaseURLAccount))
    }

    static func teamID() -> String? {
        nonEmpty(groupDefaults?.string(forKey: "teamID")) ?? nonEmpty(TokenStore.read(account: TokenStore.teamIDAccount))
    }

    /// Writes the Keychain copy. Errors are ignored: the App Group copy may still work.
    static func mirror(apiBaseURL: String?, teamID: String?) {
        try? TokenStore.save(apiBaseURL, account: TokenStore.apiBaseURLAccount)
        try? TokenStore.save(teamID, account: TokenStore.teamIDAccount)
    }

    private static func nonEmpty(_ value: String?) -> String? {
        guard let value, !value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        return value
    }
}
