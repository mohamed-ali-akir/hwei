import HweiCore
import SwiftUI

struct ChatScreen: View {
    @Environment(AppModel.self) private var model
    @State private var input = ""
    @State private var speech = SpeechInput()
    @State private var showConversations = false

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                ScrollViewReader { proxy in
                    ScrollView {
                        LazyVStack(alignment: .leading, spacing: 10) {
                            if model.bubbles.isEmpty && model.actions.isEmpty {
                                EmptyChat()
                            }
                            ForEach(timeline) { item in
                                switch item.content {
                                case .bubble(let bubble): BubbleView(bubble: bubble)
                                case .action(let action): ActionCard(action: action)
                                }
                            }
                            if let progress = model.progress {
                                Text(progress).font(.footnote).italic().foregroundStyle(.secondary)
                            }
                            Color.clear.frame(height: 1).id("fin")
                        }
                        .padding()
                    }
                    .onChange(of: timeline.count) { _, _ in
                        withAnimation { proxy.scrollTo("fin", anchor: .bottom) }
                    }
                }
                Divider()
                composer
            }
            .navigationTitle("Hwei")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button { showConversations = true } label: { Image(systemName: "list.bullet") }
                        .accessibilityLabel("Conversations")
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button { Task { await model.open(nil) } } label: { Image(systemName: "square.and.pencil") }
                        .accessibilityLabel("Nouvelle discussion")
                }
            }
            .sheet(isPresented: $showConversations) {
                ConversationList { conversation in
                    showConversations = false
                    Task { await model.open(conversation) }
                }
            }
            // initial: true : lancée à froid par le bouton Action, l'appli a déjà la demande avant d'afficher la vue.
            .onChange(of: model.startListeningRequested, initial: true) { _, requested in
                if requested {
                    model.startListeningRequested = false
                    Task { await speech.start() }
                }
            }
        }
    }

    private var composer: some View {
        VStack(spacing: 6) {
            if case .unavailable(let reason) = speech.state {
                Text(reason).font(.footnote).foregroundStyle(.red)
            }
            if speech.state == .listening {
                Text(speech.transcript.isEmpty ? "Je t'écoute…" : speech.transcript)
                    .font(.callout).foregroundStyle(.purple)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            HStack(alignment: .bottom, spacing: 8) {
                TextField("Demande quelque chose à Hwei…", text: $input, axis: .vertical)
                    .lineLimit(1...5)
                    .textFieldStyle(.roundedBorder)
                    .submitLabel(.send)
                    .onSubmit(sendTyped)
                Button(action: toggleDictation) {
                    Image(systemName: speech.state == .listening ? "stop.circle.fill" : "mic.circle.fill")
                        .font(.system(size: 30))
                }
                .accessibilityLabel(speech.state == .listening ? "Arrêter et envoyer" : "Dicter")
                Button(action: sendTyped) {
                    Image(systemName: "arrow.up.circle.fill").font(.system(size: 30))
                }
                .disabled(input.trimmingCharacters(in: .whitespaces).isEmpty || model.sending)
                .accessibilityLabel("Envoyer")
            }
        }
        .padding(.horizontal)
        .padding(.vertical, 8)
    }

    private func sendTyped() {
        // La touche Envoyer du clavier n'est pas désactivée comme le bouton : pendant une réponse, le texte reste
        // dans le champ au lieu d'être effacé puis ignoré par le modèle.
        let text = input.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty, !model.sending else { return }
        input = ""
        Task { await model.send(text) }
    }

    private func toggleDictation() {
        if speech.state == .listening {
            let text = speech.stop()
            if !text.isEmpty {
                Task { await model.send(text, spoken: true) }
            }
        } else {
            Speaker.shared.stop()
            Task { await speech.start() }
        }
    }

    // MARK: - Fil chronologique des messages et des actions

    private struct Item: Identifiable {
        enum Content { case bubble(AppModel.Bubble), action(PendingAction) }
        let id: UUID
        let date: Date
        let content: Content
    }

    private var timeline: [Item] {
        (model.bubbles.map { Item(id: $0.id, date: $0.date, content: .bubble($0)) }
            + model.actions.map { Item(id: $0.id, date: $0.createdAt, content: .action($0)) })
            .sorted { $0.date < $1.date }
    }
}

private struct EmptyChat: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Bonjour 👋").font(.title2.bold())
            Text("Écris ou dicte une demande : « Qu'est-ce que j'ai demain ? », « Rappelle-moi de rendre le TP mardi à 18 h »…")
                .foregroundStyle(.secondary)
        }
        .padding(.vertical, 40)
    }
}

private struct BubbleView: View {
    let bubble: AppModel.Bubble

    var body: some View {
        HStack {
            if bubble.kind == .user { Spacer(minLength: 40) }
            Text(bubble.text)
                .textSelection(.enabled)
                .padding(10)
                .background(background, in: RoundedRectangle(cornerRadius: 14))
                .foregroundStyle(bubble.kind == .error ? .red : .primary)
            if bubble.kind != .user { Spacer(minLength: 40) }
        }
    }

    private var background: Color {
        switch bubble.kind {
        case .user: return Color.purple.opacity(0.18)
        case .hwei: return Color(.secondarySystemBackground)
        case .error: return Color.red.opacity(0.08)
        }
    }
}

private struct ConversationList: View {
    @Environment(AppModel.self) private var model
    let onSelect: (Conversation?) -> Void

    var body: some View {
        NavigationStack {
            List {
                Button("Nouvelle discussion") { onSelect(nil) }
                ForEach(model.conversations) { conversation in
                    Button {
                        onSelect(conversation)
                    } label: {
                        VStack(alignment: .leading) {
                            Text(conversation.title).lineLimit(1)
                            Text(conversation.updatedAt, style: .relative).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .navigationTitle("Conversations")
            .task { await model.loadConversations() }
        }
    }
}
