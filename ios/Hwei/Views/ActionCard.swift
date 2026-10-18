import HweiCore
import SwiftUI

/// Action proposée par un agent : rien n'est fait tant que l'utilisateur n'a pas confirmé.
struct ActionCard: View {
    @Environment(AppModel.self) private var model
    let action: PendingAction
    @State private var busy = false
    @State private var error: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(action.summary).font(.subheadline.bold())
            if action.kind == "mail.send" {
                details(label: "À", value: action.payload["to"]?.text)
                details(label: "Objet", value: action.payload["subject"]?.text)
                if let body = action.payload["body"]?.text {
                    Text(body).font(.callout).padding(8)
                        .background(Color(.tertiarySystemBackground), in: RoundedRectangle(cornerRadius: 8))
                }
            }
            if action.runsOnDesktop && action.status == .pending {
                Label("Sera exécutée par l'appli PC", systemImage: "desktopcomputer")
                    .font(.caption).foregroundStyle(.secondary)
            }
            if action.status == .pending {
                HStack {
                    Button("Confirmer") { decide(true) }.buttonStyle(.borderedProminent)
                    Button("Refuser", role: .destructive) { decide(false) }.buttonStyle(.bordered)
                }
                .disabled(busy)
            } else {
                Text(action.status.label + (action.result.map { " · \($0)" } ?? ""))
                    .font(.caption).foregroundStyle(.secondary)
            }
            if let error {
                Text(error).font(.caption).foregroundStyle(.red)
            }
        }
        .padding(12)
        .background(Color.purple.opacity(0.06), in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(action.status == .executed ? Color.green : Color.purple, lineWidth: 1))
    }

    @ViewBuilder
    private func details(label: String, value: String?) -> some View {
        if let value {
            Text("\(label) : ").bold().font(.callout) + Text(value).font(.callout)
        }
    }

    private func decide(_ approve: Bool) {
        busy = true
        error = nil
        Task {
            error = await model.decide(action, approve: approve)
            busy = false
        }
    }
}
