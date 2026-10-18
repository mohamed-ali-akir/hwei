import SwiftUI

struct SettingsScreen: View {
    @Environment(AppModel.self) private var model
    @State private var server = AppSettings.serverURL?.absoluteString ?? ""
    @State private var token = ""
    @State private var speakReplies = AppSettings.speakReplies
    @State private var message: String?
    @State private var saving = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("https://mon-pc.tailnet.ts.net", text: $server)
                        .keyboardType(.URL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    SecureField(Keychain.token() == nil ? "Jeton d'API (HWEI_API_TOKEN)" : "Jeton enregistré (laisser vide pour le garder)",
                                text: $token)
                    Button(saving ? "Connexion…" : "Enregistrer et tester") {
                        saving = true
                        Task {
                            message = await model.saveSettings(server: server, token: token)
                            token = ""
                            saving = false
                        }
                    }
                    .disabled(saving)
                } header: {
                    Text("Serveur Hwei")
                } footer: {
                    Text("Sur le PC : installe Tailscale, puis lance « tailscale serve --bg 8080 ». Colle ici l'adresse https affichée.")
                }

                Section("État") {
                    switch model.connection {
                    case .notConfigured: Label("Pas encore configuré", systemImage: "questionmark.circle")
                    case .checking: Label("Connexion…", systemImage: "hourglass")
                    case .online: Label("Connecté", systemImage: "checkmark.circle.fill").foregroundStyle(.green)
                    case .failed(let error): Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red)
                    }
                    if let message {
                        Text(message).foregroundStyle(.red)
                    }
                }

                Section {
                    Toggle("Lire les réponses à voix haute", isOn: $speakReplies)
                        .onChange(of: speakReplies) { _, value in AppSettings.speakReplies = value }
                } header: {
                    Text("Voix")
                } footer: {
                    Text("Bouton Action ou Siri : ajoute le raccourci « Parler à Hwei » ou « Demander à Hwei » dans l'app Raccourcis.")
                }
            }
            .navigationTitle("Réglages")
        }
    }
}
