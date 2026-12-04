import Foundation

/// Cartes d'action affichées dans la conversation ouverte.
public enum ActionList {
    /// Met à jour une carte déjà affichée, ou l'ajoute si elle appartient à la conversation ouverte.
    /// Une décision qui revient après un changement de conversation ne doit pas faire apparaître sa carte
    /// dans la conversation ouverte entre-temps.
    public static func upsert(_ action: PendingAction, into actions: [PendingAction], current: UUID?) -> [PendingAction] {
        var result = actions
        if let index = result.firstIndex(where: { $0.id == action.id }) {
            result[index] = action
        } else if let conversation = action.conversationId, conversation == current {
            result.append(action)
        }
        return result
    }
}
