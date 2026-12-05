import Foundation
import HweiCore

/// Envoi des requêtes à l'API Hwei (adresse et jeton lus dans les réglages).
struct HweiClient: Sendable {
    let baseURL: URL
    let token: String

    private static let session: URLSession = {
        let configuration = URLSessionConfiguration.default
        configuration.waitsForConnectivity = false
        configuration.timeoutIntervalForRequest = 30
        return URLSession(configuration: configuration)
    }()

    /// Client construit depuis les réglages enregistrés, ou nil s'ils sont incomplets.
    static func fromSettings() -> HweiClient? {
        guard let url = AppSettings.serverURL, let token = Keychain.token(), !token.isEmpty else { return nil }
        return HweiClient(baseURL: url, token: token)
    }

    func send<T: Decodable>(_ endpoint: Endpoint, as type: T.Type) async throws -> T {
        let data = try await raw(endpoint)
        return try HweiDate.decoder.decode(T.self, from: data)
    }

    func send(_ endpoint: Endpoint) async throws {
        _ = try await raw(endpoint)
    }

    private func raw(_ endpoint: Endpoint) async throws -> Data {
        guard let request = endpoint.request(baseURL: baseURL, token: token) else { throw HweiError.notConfigured }
        let result: (Data, URLResponse)
        do {
            result = try await Self.session.data(for: request)
        } catch {
            throw Self.transportError(error)
        }
        let (data, response) = result
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else { throw HweiError.from(status: status, body: data) }
        return data
    }

    /// Envoie un message et transmet les événements de la réponse au fil de l'eau.
    ///
    /// Les octets sont découpés en lignes à la main : `AsyncBytes.lines` ignore les lignes vides,
    /// or c'est justement la ligne vide qui termine un événement SSE.
    func chat(conversationId: UUID?, message: String, onEvent: @MainActor (ChatEvent) -> Void) async throws {
        guard let request = Endpoint.chat(conversationId: conversationId, message: message)
            .request(baseURL: baseURL, token: token) else { throw HweiError.notConfigured }
        let opened: (URLSession.AsyncBytes, URLResponse)
        do {
            opened = try await Self.session.bytes(for: request)
        } catch {
            throw Self.transportError(error)
        }
        let (bytes, response) = opened
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else {
            var body = Data()
            for try await byte in bytes { body.append(byte) }
            throw HweiError.from(status: status, body: body)
        }
        var parser = SSEParser()
        var line: [UInt8] = []
        for try await byte in bytes {
            if byte == UInt8(ascii: "\n") {
                if let message = parser.feed(line: String(decoding: line, as: UTF8.self)) {
                    await deliver(message, onEvent)
                }
                line.removeAll(keepingCapacity: true)
            } else {
                line.append(byte)
            }
        }
        if !line.isEmpty, let message = parser.feed(line: String(decoding: line, as: UTF8.self)) {
            await deliver(message, onEvent)
        }
        if let message = parser.finish() {
            await deliver(message, onEvent)
        }
    }

    /// Une tâche annulée n'est pas une panne réseau : URLSession lève alors `URLError(.cancelled)`, pas
    /// `CancellationError`, et l'appelant ne doit pas afficher « hors ligne ».
    private static func transportError(_ error: Error) -> Error {
        if error is CancellationError || (error as? URLError)?.code == .cancelled || Task.isCancelled {
            return CancellationError()
        }
        return HweiError.offline
    }

    private func deliver(_ message: SSEMessage, _ onEvent: @MainActor (ChatEvent) -> Void) async {
        guard let event = try? ChatEvent.decode(event: message.event, data: message.data) else { return }
        await onEvent(event)
    }

    /// Envoie un message et attend la réponse finale (utilisé par Siri et les Raccourcis).
    @MainActor
    func ask(_ message: String) async throws -> String {
        var answer: String?
        var failure: String?
        try await chat(conversationId: nil, message: message) { event in
            switch event {
            case .message(let reply): answer = reply.content
            case .error(let text): failure = text
            default: break
            }
        }
        if let answer { return answer }
        throw HweiError(status: 0, message: failure ?? "Hwei n'a pas répondu.")
    }
}
