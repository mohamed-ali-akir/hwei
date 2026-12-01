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
            // Ce qui sera vraiment exécuté (notes d'une tâche, lieu d'un événement, adresse exacte…),
            // pas seulement le résumé : on ne confirme pas ce qu'on ne voit pas.
            ForEach(action.details, id: \.label) { row in
                if row.long {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(row.label).font(.caption.bold()).foregroundStyle(.secondary)
                        Text(row.value).font(.callout).padding(8)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(Color(.tertiarySystemBackground), in: RoundedRectangle(cornerRadius: 8))
                    }
                } else {
                    details(label: row.label, value: row.value)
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
