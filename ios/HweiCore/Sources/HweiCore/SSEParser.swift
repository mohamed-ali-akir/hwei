import Foundation

public struct SSEMessage: Equatable, Sendable {
    public let event: String
    public let data: String

    public init(event: String, data: String) {
        self.event = event
        self.data = data
    }
}

/// Lecteur Server-Sent Events alimenté ligne par ligne, lignes vides comprises : `HweiClient` découpe les octets
/// lui-même, car `URLSession.AsyncBytes.lines` saute les lignes vides qui terminent un événement.
/// Gère les lignes `data:` multiples, les commentaires de maintien (`: ping`) et un dernier
/// événement non suivi d'une ligne vide.
public struct SSEParser: Sendable {
    private var event = "message"
    private var data: [String] = []

    public init() {}

    /// - Returns: un événement complet quand la ligne vide qui le termine arrive.
    public mutating func feed(line rawLine: String) -> SSEMessage? {
        let line = rawLine.hasSuffix("\r") ? String(rawLine.dropLast()) : rawLine
        if line.isEmpty {
            return dispatch()
        }
        if line.hasPrefix(":") {
            return nil
        }
        let field: Substring
        var value: Substring
        if let colon = line.firstIndex(of: ":") {
            field = line[..<colon]
            value = line[line.index(after: colon)...]
            if value.hasPrefix(" ") {
                value = value.dropFirst()
            }
        } else {
            field = Substring(line)
            value = ""
        }
        switch field {
        case "event": event = value.isEmpty ? "message" : String(value)
        case "data": data.append(String(value))
        default: break
        }
        return nil
    }

    /// À appeler en fin de flux.
    public mutating func finish() -> SSEMessage? {
        dispatch()
    }

    private mutating func dispatch() -> SSEMessage? {
        defer {
            event = "message"
            data = []
        }
        return data.isEmpty ? nil : SSEMessage(event: event, data: data.joined(separator: "\n"))
    }
}
