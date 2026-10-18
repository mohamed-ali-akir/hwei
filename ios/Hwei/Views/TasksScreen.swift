import HweiCore
import SwiftUI

struct TasksScreen: View {
    @Environment(AppModel.self) private var model
    @State private var title = ""
    @State private var hasDue = false
    @State private var due = Date().addingTimeInterval(3600)
    @State private var hasReminder = false
    @State private var remind = Date().addingTimeInterval(3600)

    var body: some View {
        NavigationStack {
            List {
                Section("Nouvelle tâche") {
                    TextField("Intitulé", text: $title)
                    Toggle("Échéance", isOn: $hasDue)
                    if hasDue {
                        DatePicker("Pour le", selection: $due)
                    }
                    Toggle("Rappel", isOn: $hasReminder)
                    if hasReminder {
                        DatePicker("Me rappeler le", selection: $remind)
                    }
                    Button("Ajouter") {
                        let text = title.trimmingCharacters(in: .whitespaces)
                        title = ""
                        Task { await model.addTask(title: text, due: hasDue ? due : nil, remind: hasReminder ? remind : nil) }
                    }
                    .disabled(title.trimmingCharacters(in: .whitespaces).isEmpty)
                }
                if let error = model.tasksError {
                    Text(error).foregroundStyle(.red)
                }
                Section("À faire") {
                    if model.tasks.isEmpty {
                        Text("Rien à faire. 🎉").foregroundStyle(.secondary)
                    }
                    ForEach(model.tasks) { task in
                        TaskRow(task: task)
                            .swipeActions {
                                Button("Supprimer", role: .destructive) { Task { await model.delete(task) } }
                            }
                    }
                }
            }
            .navigationTitle("Tâches")
            .refreshable { await model.loadTasks() }
        }
    }
}

private struct TaskRow: View {
    @Environment(AppModel.self) private var model
    let task: HweiTask

    var body: some View {
        HStack(alignment: .top) {
            Button {
                Task { await model.toggle(task) }
            } label: {
                Image(systemName: task.isDone ? "checkmark.circle.fill" : "circle").font(.title3)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(task.isDone ? "Rouvrir" : "Terminer")
            VStack(alignment: .leading, spacing: 2) {
                Text(task.title).strikethrough(task.isDone)
                if let due = task.dueAt {
                    Text("Échéance \(due.formatted(date: .abbreviated, time: .shortened))")
                        .font(.caption).foregroundStyle(due < Date() ? .red : .secondary)
                }
                if let remind = task.remindAt {
                    Text("Rappel \(remind.formatted(date: .abbreviated, time: .shortened))")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
        }
    }
}
