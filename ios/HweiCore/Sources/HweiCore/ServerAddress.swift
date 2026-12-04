import Foundation

/// Adresse du serveur saisie dans les réglages. Dans le cœur pour que la règle et son message d'erreur soient testés
/// ensemble sur Linux : le message disait « https:// » seulement alors que http est accepté sur le réseau local (H19).
public enum ServerAddress {
    public static let invalidMessage =
        "Adresse invalide : elle doit commencer par https:// (ou http:// sur le réseau local), sans identifiant (ex. https://mon-pc.tailnet.ts.net)."

    /// http(s) avec un hôte, sans identifiants intégrés ; nil sinon.
    public static func parse(_ text: String) -> URL? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let url = URL(string: trimmed), let scheme = url.scheme?.lowercased(),
              scheme == "https" || scheme == "http", url.host != nil, url.user == nil else { return nil }
        return url
    }
}
