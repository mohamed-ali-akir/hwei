import Foundation

/// Conversation à laquelle appartient une réponse en cours. Si l'utilisateur en ouvre une autre
/// pendant la réponse, la suite du flux ne doit ni s'afficher dans celle-ci ni l'y ramener.
public struct StreamTarget: Equatable, Sendable {
    public private(set) var conversation: UUID?

    /// - Parameter conversation: la conversation ouverte au moment de l'envoi (nil pour une nouvelle discussion).
    public init(conversation: UUID?) {
        self.conversation = conversation
    }

    /// La suite du flux s'affiche-t-elle dans la conversation ouverte ?
    public func isVisible(current: UUID?) -> Bool {
        current == conversation
    }

    /// Le serveur donne l'identifiant de la conversation du flux (celui d'une nouvelle discussion).
    /// Rend la conversation à ouvrir, ou nil si l'utilisateur est passé à une autre entre-temps.
    public mutating func adopt(_ id: UUID, current: UUID?) -> UUID? {
        let visible = isVisible(current: current)
        conversation = id
        return visible ? id : nil
    }
}
