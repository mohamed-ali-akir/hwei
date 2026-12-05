import Foundation
import HweiCore

/// État de l'appli : discussion, actions à confirmer et tâches. Une seule instance, sur l'acteur principal.
@MainActor
@Observable
final class AppModel {
    static let shared = AppModel()

    enum Connection: Equatable {
        case notConfigured
        case checking
        case online
        case failed(String)
    }

    struct Bubble: Identifiable, Equatable {
        enum Kind: Equatable { case user, hwei, error }
        let id: UUID
        let kind: Kind
        let text: String
        let date: Date
    }

    private(set) var connection: Connection = .notConfigured
    private(set) var conversations: [Conversation] = []
    private(set) var currentConversation: UUID?
    private(set) var bubbles: [Bubble] = []
    private(set) var actions: [PendingAction] = []
    private(set) var progress: String?
    private(set) var sending = false
    private(set) var tasks: [HweiTask] = []
    private(set) var tasksError: String?

    /// Demande d'écoute venue d'un raccourci (bouton Action) : la vue de discussion démarre la dictée.
    var startListeningRequested = false

    private var client: HweiClient? { HweiClient.fromSettings() }

    // MARK: - Connexion

    func refreshConnection() async {
        guard let client else {
            connection = .notConfigured
            return
        }
        connection = .checking
        do {
            _ = try await client.send(.usage, as: MonthlyUsage.self)
            connection = .online
            await loadConversations()
            await loadTasks()
        } catch {
            connection = .failed(error.localizedDescription)
        }
    }

    func saveSettings(server: String, token: String) async -> String? {
        guard let url = AppSettings.parseServer(server) else {
            return ServerAddress.invalidMessage
        }
        // Tout est vérifié avant d'enregistrer : un jeton refusé ne laisse pas l'adresse changée à moitié.
        let trimmed = token.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty {
            guard trimmed.count >= 32 else { return "Le jeton doit faire au moins 32 caractères." }
            guard Keychain.save(token: trimmed) else { return "Impossible d'enregistrer le jeton dans le trousseau." }
        }
        AppSettings.serverURL = url
        await refreshConnection()
        if case .failed(let message) = connection {
            return message
        }
        return nil
    }

    // MARK: - Discussion

    func loadConversations() async {
        guard let client else { return }
        conversations = (try? await client.send(.conversations, as: [Conversation].self)) ?? conversations
    }

    func open(_ conversation: Conversation?) async {
        currentConversation = conversation?.id
        bubbles = []
        actions = []
        progress = nil
        guard let client, let id = conversation?.id else { return }
        do {
            let messages = try await client.send(.messages(id), as: [Message].self)
            let open = try await client.send(.openActions, as: [PendingAction].self)
            guard currentConversation == id else { return } // changement de conversation entre-temps
            bubbles = messages.map(Self.bubble)
            actions = open.filter { $0.conversationId == id }
        } catch {
            bubbles = [Bubble(id: UUID(), kind: .error, text: error.localizedDescription, date: Date())]
        }
    }

    /// - Parameter spoken: la question a été dictée ; la réponse sera lue si le réglage est actif.
    func send(_ text: String, spoken: Bool = false) async {
        let message = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !message.isEmpty, !sending else { return }
        guard let client else {
            bubbles.append(Bubble(id: UUID(), kind: .error, text: HweiError.notConfigured.message, date: Date()))
            return
        }
        sending = true
        progress = "Hwei réfléchit…"
        bubbles.append(Bubble(id: UUID(), kind: .user, text: message, date: Date()))
        defer {
            sending = false
            progress = nil
        }
        // Si l'utilisateur ouvre une autre conversation pendant la réponse, la suite ne s'affiche pas chez elle.
        var target = StreamTarget(conversation: currentConversation)
        do {
            try await client.chat(conversationId: currentConversation, message: message) { [weak self] event in
                guard let self else { return }
                let visible = target.isVisible(current: self.currentConversation)
                switch event {
                case .conversation(let conversation):
                    if let opened = target.adopt(conversation.id, current: self.currentConversation) {
                        self.currentConversation = opened
                    }
                case .progress(let agent, let detail):
                    if visible {
                        self.progress = "\(agent) : \(detail)"
                    }
                case .action(let action):
                    if visible {
                        self.upsert(action)
                    }
                case .message(let reply):
                    if visible {
                        self.bubbles.append(Self.bubble(reply))
                    }
                    if spoken && AppSettings.speakReplies {
                        Speaker.shared.speak(reply.content)
                    }
                case .error(let text):
                    if visible {
                        self.bubbles.append(Bubble(id: UUID(), kind: .error, text: text, date: Date()))
                    }
                case .done, .unknown:
                    break
                }
            }
        } catch {
            if target.isVisible(current: currentConversation) {
                bubbles.append(Bubble(id: UUID(), kind: .error, text: error.localizedDescription, date: Date()))
            }
        }
        await loadConversations()
    }

    func decide(_ action: PendingAction, approve: Bool) async -> String? {
        guard let client else { return HweiError.notConfigured.message }
        do {
            let updated = try await client.send(approve ? .approve(action.id) : .reject(action.id), as: PendingAction.self)
            // L'utilisateur a pu changer de conversation pendant l'attente : la carte ne s'affiche que chez elle.
            actions = ActionList.upsert(updated, into: actions, current: currentConversation)
            if updated.status == .executed || updated.status == .failed,
               let id = currentConversation, updated.conversationId == id {
                // Le backend a ajouté un compte rendu dans la conversation.
                // Et vérifier de nouveau après l'attente : une autre conversation a pu être ouverte entre-temps.
                if let messages = try? await client.send(.messages(id), as: [Message].self),
                   currentConversation == id {
                    bubbles = messages.map(Self.bubble)
                }
            }
            return nil
        } catch {
            return error.localizedDescription
        }
    }

    private func upsert(_ action: PendingAction) {
        if let index = actions.firstIndex(where: { $0.id == action.id }) {
            actions[index] = action
        } else {
            actions.append(action)
        }
    }

    private static func bubble(_ message: Message) -> Bubble {
        Bubble(id: message.id, kind: message.role == .user ? .user : .hwei, text: message.content, date: message.createdAt)
    }

    // MARK: - Tâches

    func loadTasks() async {
        guard let client else { return }
        do {
            tasks = try await client.send(.tasks(done: false), as: [HweiTask].self)
            tasksError = nil
            await Reminders.sync(tasks)
        } catch {
            tasksError = error.localizedDescription
        }
    }

    func addTask(title: String, due: Date?, remind: Date?) async {
        await perform(.createTask(TaskDraft(title: title, dueAt: due, remindAt: remind)))
    }

    func toggle(_ task: HweiTask) async {
        await perform(task.isDone ? .reopenTask(task.id) : .completeTask(task.id))
    }

    func delete(_ task: HweiTask) async {
        await perform(.deleteTask(task.id))
    }

    private func perform(_ endpoint: Endpoint) async {
        guard let client else { return }
        do {
            try await client.send(endpoint)
            await loadTasks()
        } catch {
            tasksError = error.localizedDescription
        }
    }
}
