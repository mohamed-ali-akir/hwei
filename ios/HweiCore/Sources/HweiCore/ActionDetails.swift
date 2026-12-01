import Foundation

/// Une ligne à relire avant de confirmer une action ; `long` pour un texte affiché en entier sur plusieurs lignes.
public struct ActionDetail: Equatable, Sendable {
    public let label: String
    public let value: String
    public let long: Bool

    public init(label: String, value: String, long: Bool = false) {
        self.label = label
        self.value = value
        self.long = long
    }
}

extension PendingAction {

    /// Ce qui sera vraiment exécuté, lu dans le contenu de l'action et non dans le résumé : le résumé est
    /// écrit pour être court (500 caractères au plus), et seul le contenu dit par exemple les notes d'une
    /// tâche ou le lieu d'un événement. Mêmes règles que l'appli PC (`desktop/src/lib/actionDetails.ts`).
    public var details: [ActionDetail] {
        let rows: [ActionDetail]
        switch kind {
        case "mail.send":
            rows = [
                ActionDetail(label: "À", value: text("to")),
                ActionDetail(label: "Objet", value: text("subject")),
                ActionDetail(label: "Texte", value: text("body"), long: true),
            ]
        case "calendar.create_event":
            rows = [
                ActionDetail(label: "Lieu", value: text("location")),
                ActionDetail(label: "Description", value: text("description"), long: true),
            ]
        case "memory.remember":
            let category = text("category")
            rows = [
                ActionDetail(label: "Souvenir", value: text("fact"), long: true),
                ActionDetail(label: "Catégorie", value: Self.categoryLabels[category] ?? category),
            ]
        case "task.create", "task.update":
            rows = [
                ActionDetail(label: "Titre", value: text("title")),
                ActionDetail(label: "Échéance", value: Self.displayDate(text("dueAt"))),
                ActionDetail(label: "Rappel", value: Self.displayDate(text("remindAt"))),
                ActionDetail(label: "Notes", value: text("notes"), long: true),
            ]
        case "pc.open_project":
            rows = [ActionDetail(label: "Projet", value: text("project"))]
        case "pc.run_profile":
            rows = [ActionDetail(label: "Profil", value: text("profile"))]
        case "pc.open_url":
            let url = text("url")
            rows = [
                ActionDetail(label: "Site", value: URLComponents(string: url)?.host ?? ""),
                ActionDetail(label: "Adresse", value: url, long: true),
            ]
        default:
            // memory.forget, task.complete, calendar.delete_event : le résumé nomme déjà l'élément visé.
            rows = []
        }
        return rows.filter { !$0.value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
    }

    private func text(_ key: String) -> String {
        payload[key]?.text ?? ""
    }

    private static let categoryLabels = [
        "PREFERENCE": "Préférence",
        "PERSONNE": "Personne",
        "PROJET": "Projet",
        "ETUDES": "Études",
        "AUTRE": "Autre",
    ]

    /// Date de l'API (ISO 8601) en clair, à l'heure de l'iPhone ; une valeur illisible est montrée telle quelle.
    static func displayDate(_ raw: String) -> String {
        guard !raw.isEmpty, let date = HweiDate.parse(raw) else {
            return raw
        }
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "fr_FR")
        formatter.dateStyle = .medium
        formatter.timeStyle = .short
        return formatter.string(from: date)
    }
}
