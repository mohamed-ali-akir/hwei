import AppIntents
import Foundation

/// « Dis Siri, demande à Hwei » : pose une question et lit la réponse, sans ouvrir l'appli.
struct AskHweiIntent: AppIntent {
    static var title: LocalizedStringResource = "Demander à Hwei"
    static var description = IntentDescription("Pose une question à ton assistant Hwei et écoute sa réponse.")
    static var openAppWhenRun = false

    @Parameter(title: "Question", requestValueDialog: "Que veux-tu demander à Hwei ?")
    var question: String

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog & ReturnsValue<String> {
        guard let client = HweiClient.fromSettings() else {
            throw HweiIntentError.notConfigured
        }
        let answer = try await client.ask(question)
        return .result(value: answer, dialog: IntentDialog(stringLiteral: Speaker.speakable(answer)))
    }
}

/// Ouvre Hwei directement en dictée : idéal pour le bouton Action de l'iPhone.
struct TalkToHweiIntent: AppIntent {
    static var title: LocalizedStringResource = "Parler à Hwei"
    static var description = IntentDescription("Ouvre Hwei et commence à t'écouter.")
    static var openAppWhenRun = true

    @MainActor
    func perform() async throws -> some IntentResult {
        AppModel.shared.startListeningRequested = true
        return .result()
    }
}

enum HweiIntentError: Error, CustomLocalizedStringResourceConvertible {
    case notConfigured

    var localizedStringResource: LocalizedStringResource {
        "Ouvre Hwei et renseigne l'adresse du serveur et le jeton dans les réglages."
    }
}

struct HweiShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: AskHweiIntent(),
            phrases: ["Demande à \(.applicationName)", "Pose une question à \(.applicationName)"],
            shortTitle: "Demander à Hwei",
            systemImageName: "bubble.left.and.text.bubble.right"
        )
        AppShortcut(
            intent: TalkToHweiIntent(),
            phrases: ["Parle à \(.applicationName)", "Ouvre \(.applicationName) en vocal"],
            shortTitle: "Parler à Hwei",
            systemImageName: "mic.fill"
        )
    }
}
