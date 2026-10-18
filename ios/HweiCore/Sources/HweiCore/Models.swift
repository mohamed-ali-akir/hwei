import Foundation

// Miroir des réponses de l'API Hwei (records Java du backend).

public struct Conversation: Codable, Identifiable, Equatable, Sendable {
    public let id: UUID
    public let title: String
    public let createdAt: Date
    public let updatedAt: Date
}

public enum Role: String, Codable, Sendable {
    case user = "USER"
    case assistant = "ASSISTANT"
}

public struct Message: Codable, Identifiable, Equatable, Sendable {
    public let id: UUID
    public let role: Role
    public let content: String
    public let agent: String?
    public let createdAt: Date

    public init(id: UUID, role: Role, content: String, agent: String?, createdAt: Date) {
        self.id = id
        self.role = role
        self.content = content
        self.agent = agent
        self.createdAt = createdAt
    }
}

public enum ActionStatus: String, Codable, Sendable {
    case pending = "PENDING"
    case approved = "APPROVED"
    case rejected = "REJECTED"
    case executed = "EXECUTED"
    case failed = "FAILED"
    case expired = "EXPIRED"

    public var label: String {
        switch self {
        case .pending: return "En attente de ta décision"
        case .approved: return "Confirmée, en cours…"
        case .rejected: return "Refusée"
        case .executed: return "Effectuée"
        case .failed: return "Échec"
        case .expired: return "Expirée"
        }
    }
}

public struct PendingAction: Codable, Identifiable, Equatable, Sendable {
    public let id: UUID
    public let conversationId: UUID?
    public let kind: String
    public let executor: String
    public let summary: String
    public let payload: [String: JSONValue]
    public let status: ActionStatus
    public let result: String?
    public let createdAt: Date
    public let decidedAt: Date?

    /// Une action PC confirmée depuis l'iPhone est exécutée par l'appli PC dès qu'elle est connectée.
    public var runsOnDesktop: Bool { executor == "DESKTOP" }
}

public struct HweiTask: Codable, Identifiable, Equatable, Sendable {
    public let id: UUID
    public let title: String
    public let notes: String?
    public let dueAt: Date?
    public let remindAt: Date?
    public let doneAt: Date?
    public let createdAt: Date
    public let updatedAt: Date

    public var isDone: Bool { doneAt != nil }
}

public struct TaskDraft: Codable, Equatable, Sendable {
    public var title: String
    public var notes: String?
    public var dueAt: Date?
    public var remindAt: Date?

    public init(title: String, notes: String? = nil, dueAt: Date? = nil, remindAt: Date? = nil) {
        self.title = title
        self.notes = notes
        self.dueAt = dueAt
        self.remindAt = remindAt
    }
}

public struct MonthlyUsage: Codable, Equatable, Sendable {
    public let costUsd: Double
    public let budgetUsd: Double
    public let requests: Int
}

/// Événements du flux SSE d'une réponse de chat.
public enum ChatEvent: Equatable, Sendable {
    case conversation(Conversation)
    case progress(agent: String, detail: String)
    case action(PendingAction)
    case message(Message)
    case error(String)
    case done
    /// Événement inconnu (version plus récente du backend) : ignoré sans planter.
    case unknown(String)

    private struct Progress: Decodable { let agent: String; let detail: String }
    private struct ErrorBody: Decodable { let message: String }

    public static func decode(event: String, data: String) throws -> ChatEvent {
        let bytes = Data(data.utf8)
        let decoder = HweiDate.decoder
        switch event {
        case "conversation": return .conversation(try decoder.decode(Conversation.self, from: bytes))
        case "progress":
            let progress = try decoder.decode(Progress.self, from: bytes)
            return .progress(agent: progress.agent, detail: progress.detail)
        case "action": return .action(try decoder.decode(PendingAction.self, from: bytes))
        case "message": return .message(try decoder.decode(Message.self, from: bytes))
        case "error": return .error(try decoder.decode(ErrorBody.self, from: bytes).message)
        case "done": return .done
        default: return .unknown(event)
        }
    }
}
