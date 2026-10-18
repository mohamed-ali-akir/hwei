import Foundation

/// Erreur de l'API, avec un message lisible tiré du ProblemDetail (RFC 9457) renvoyé par le backend.
public struct HweiError: Error, LocalizedError, Equatable, Sendable {
    public let status: Int
    public let message: String

    public init(status: Int, message: String) {
        self.status = status
        self.message = message
    }

    public var errorDescription: String? { message }

    public static let offline = HweiError(status: 0, message: "Impossible de joindre le serveur Hwei. Tailscale est-il connecté ?")
    public static let notConfigured = HweiError(status: 0, message: "Renseigne l'adresse du serveur et le jeton dans les réglages.")

    private struct Problem: Decodable {
        let title: String?
        let detail: String?
    }

    /// Traduit une réponse en erreur lisible.
    public static func from(status: Int, body: Data) -> HweiError {
        if status == 401 {
            return HweiError(status: 401, message: "Jeton d'API refusé : vérifie-le dans les réglages.")
        }
        if let problem = try? JSONDecoder().decode(Problem.self, from: body) {
            if let detail = problem.detail, !detail.isEmpty {
                return HweiError(status: status, message: detail)
            }
            if let title = problem.title, !title.isEmpty {
                return HweiError(status: status, message: title)
            }
        }
        return HweiError(status: status, message: "Le serveur Hwei a répondu \(status)")
    }
}
