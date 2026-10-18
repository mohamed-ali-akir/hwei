import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Construction des requêtes de l'API Hwei, séparée de leur envoi pour être testée sans réseau.
public struct Endpoint: Equatable, Sendable {
    public let method: String
    public let path: String
    public let query: [URLQueryItem]
    public let body: Data?
    public let streaming: Bool

    public init(method: String, path: String, query: [URLQueryItem] = [], body: Data? = nil, streaming: Bool = false) {
        self.method = method
        self.path = path
        self.query = query
        self.body = body
        self.streaming = streaming
    }

    public func request(baseURL: URL, token: String, timeout: TimeInterval = 30) -> URLRequest? {
        guard var components = URLComponents(url: baseURL, resolvingAgainstBaseURL: false) else { return nil }
        let basePath = components.path.hasSuffix("/") ? String(components.path.dropLast()) : components.path
        components.path = basePath + path
        components.queryItems = query.isEmpty ? nil : query
        guard let url = components.url else { return nil }
        var request = URLRequest(url: url, timeoutInterval: streaming ? 600 : timeout)
        request.httpMethod = method
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.setValue(streaming ? "text/event-stream" : "application/json", forHTTPHeaderField: "Accept")
        if let body {
            request.httpBody = body
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        return request
    }

    // MARK: - Points d'accès

    private static func json<T: Encodable>(_ value: T) -> Data? {
        try? HweiDate.encoder.encode(value)
    }

    private struct ChatBody: Encodable {
        let conversationId: UUID?
        let message: String
    }

    public static func chat(conversationId: UUID?, message: String) -> Endpoint {
        Endpoint(method: "POST", path: "/api/v1/chat",
                 body: json(ChatBody(conversationId: conversationId, message: message)), streaming: true)
    }

    public static let conversations = Endpoint(method: "GET", path: "/api/v1/conversations",
                                               query: [URLQueryItem(name: "limit", value: "50")])

    public static func messages(_ id: UUID) -> Endpoint {
        Endpoint(method: "GET", path: "/api/v1/conversations/\(id.uuidString.lowercased())/messages")
    }

    public static let openActions = Endpoint(method: "GET", path: "/api/v1/actions")

    public static func approve(_ id: UUID) -> Endpoint {
        Endpoint(method: "POST", path: "/api/v1/actions/\(id.uuidString.lowercased())/approve")
    }

    public static func reject(_ id: UUID) -> Endpoint {
        Endpoint(method: "POST", path: "/api/v1/actions/\(id.uuidString.lowercased())/reject")
    }

    public static func tasks(done: Bool) -> Endpoint {
        Endpoint(method: "GET", path: "/api/v1/tasks", query: [URLQueryItem(name: "filter", value: done ? "DONE" : "OPEN")])
    }

    public static func createTask(_ draft: TaskDraft) -> Endpoint {
        Endpoint(method: "POST", path: "/api/v1/tasks", body: json(draft))
    }

    public static func completeTask(_ id: UUID) -> Endpoint {
        Endpoint(method: "POST", path: "/api/v1/tasks/\(id.uuidString.lowercased())/complete")
    }

    public static func reopenTask(_ id: UUID) -> Endpoint {
        Endpoint(method: "POST", path: "/api/v1/tasks/\(id.uuidString.lowercased())/reopen")
    }

    public static func deleteTask(_ id: UUID) -> Endpoint {
        Endpoint(method: "DELETE", path: "/api/v1/tasks/\(id.uuidString.lowercased())")
    }

    public static let usage = Endpoint(method: "GET", path: "/api/v1/usage")
}
