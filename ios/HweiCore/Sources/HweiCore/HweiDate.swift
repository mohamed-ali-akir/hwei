import Foundation

/// Lecture et écriture des dates de l'API (ISO 8601).
///
/// Le backend envoie des dates à la microseconde (`2026-10-18T21:31:24.160301Z`), que
/// `ISO8601DateFormatter` ne lit pas de façon fiable : on ramène la fraction à 3 chiffres avant l'analyse.
public enum HweiDate {

    public static func parse(_ text: String) -> Date? {
        var value = text
        if let dot = value.firstIndex(of: ".") {
            let fractionStart = value.index(after: dot)
            var fractionEnd = fractionStart
            while fractionEnd < value.endIndex, value[fractionEnd].isNumber {
                fractionEnd = value.index(after: fractionEnd)
            }
            var digits = String(value[fractionStart..<fractionEnd])
            if digits.count > 3 {
                digits = String(digits.prefix(3))
            }
            while digits.count < 3 {
                digits += "0"
            }
            value = String(value[..<fractionStart]) + digits + String(value[fractionEnd...])
            return formatter(fractional: true).date(from: value)
        }
        return formatter(fractional: false).date(from: value)
    }

    public static func format(_ date: Date) -> String {
        formatter(fractional: true).string(from: date)
    }

    private static func formatter(fractional: Bool) -> ISO8601DateFormatter {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = fractional ? [.withInternetDateTime, .withFractionalSeconds] : [.withInternetDateTime]
        return formatter
    }

    public static let decoder: JSONDecoder = {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .custom { container in
            let raw = try container.singleValueContainer().decode(String.self)
            if let date = parse(raw) {
                return date
            }
            throw DecodingError.dataCorrupted(.init(codingPath: container.codingPath,
                                                    debugDescription: "Date invalide : \(raw)"))
        }
        return decoder
    }()

    public static let encoder: JSONEncoder = {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .custom { date, encoder in
            var container = encoder.singleValueContainer()
            try container.encode(format(date))
        }
        return encoder
    }()
}
