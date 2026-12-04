import Foundation
import HweiCore

/// Réglages non secrets (le jeton est dans le trousseau).
enum AppSettings {
    private static let serverKey = "serverURL"
    private static let speakKey = "speakReplies"

    /// Adresse du serveur, typiquement l'URL `https://<pc>.<tailnet>.ts.net` donnée par `tailscale serve`.
    static var serverURL: URL? {
        get {
            guard let text = UserDefaults.standard.string(forKey: serverKey) else { return nil }
            return URL(string: text)
        }
        set { UserDefaults.standard.set(newValue?.absoluteString, forKey: serverKey) }
    }

    static var speakReplies: Bool {
        get { UserDefaults.standard.object(forKey: speakKey) as? Bool ?? true }
        set { UserDefaults.standard.set(newValue, forKey: speakKey) }
    }

    /// Valide une adresse saisie : http(s) avec un hôte, sans identifiants intégrés (règle testée dans HweiCore).
    static func parseServer(_ text: String) -> URL? {
        ServerAddress.parse(text)
    }
}
