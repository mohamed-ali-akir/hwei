import SwiftUI

@main
struct HweiApp: App {
    @State private var model = AppModel.shared
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .task {
                    await Reminders.requestPermission()
                    await model.refreshConnection()
                }
                .onChange(of: scenePhase) { _, phase in
                    if phase == .active {
                        Task { await model.refreshConnection() }
                    }
                }
        }
    }
}

struct RootView: View {
    @Environment(AppModel.self) private var model
    @State private var tab = 0

    var body: some View {
        TabView(selection: $tab) {
            ChatScreen()
                .tabItem { Label("Discussion", systemImage: "bubble.left.and.bubble.right") }
                .tag(0)
            TasksScreen()
                .tabItem { Label("Tâches", systemImage: "checklist") }
                .tag(1)
            SettingsScreen()
                .tabItem { Label("Réglages", systemImage: "gearshape") }
                .tag(2)
        }
        .tint(.purple)
        .onAppear {
            // Les réglages enregistrés, pas l'état de connexion : il vaut encore .notConfigured
            // tant que refreshConnection() n'a pas tourné, et ouvrirait les réglages à chaque lancement.
            if HweiClient.fromSettings() == nil {
                tab = 2
            }
        }
        .onChange(of: model.startListeningRequested) { _, requested in
            if requested {
                tab = 0
            }
        }
    }
}
