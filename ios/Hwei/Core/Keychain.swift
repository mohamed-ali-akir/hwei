import Foundation
import Security

/// Jeton d'API rangé dans le trousseau iOS, lisible après le premier déverrouillage
/// (nécessaire pour que Siri et les Raccourcis fonctionnent écran verrouillé).
enum Keychain {
    private static let service = "dev.hwei.ios"
    private static let account = "api-token"

    private static var baseQuery: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: service,
         kSecAttrAccount as String: account]
    }

    static func token() -> String? {
        var query = baseQuery
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess, let data = item as? Data else {
            return nil
        }
        return String(data: data, encoding: .utf8)
    }

    /// Remplace le jeton sur place : l'ancien n'est jamais supprimé avant que le nouveau soit écrit,
    /// pour qu'un échec d'écriture ne laisse pas l'appli sans aucun jeton.
    @discardableResult
    static func save(token: String) -> Bool {
        let attributes: [String: Any] = [
            kSecValueData as String: Data(token.utf8),
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let updated = SecItemUpdate(baseQuery as CFDictionary, attributes as CFDictionary)
        if updated != errSecItemNotFound {
            return updated == errSecSuccess
        }
        var query = baseQuery
        query.merge(attributes) { _, new in new }
        return SecItemAdd(query as CFDictionary, nil) == errSecSuccess
    }
}
