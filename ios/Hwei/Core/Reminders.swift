import Foundation
import HweiCore
import UserNotifications

/// Rappels des tâches en notifications locales : pas besoin de notifications push (ni de compte
/// développeur payant), l'iPhone programme lui-même les rappels à chaque synchronisation.
enum Reminders {
    private static let prefix = "hwei-task-"
    private static let limit = 60 // iOS garde au plus 64 notifications programmées par appli

    static func requestPermission() async {
        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])
    }

    static func sync(_ tasks: [HweiTask]) async {
        let center = UNUserNotificationCenter.current()
        let pending = await center.pendingNotificationRequests()
        center.removePendingNotificationRequests(withIdentifiers: pending.map(\.identifier).filter { $0.hasPrefix(prefix) })
        let now = Date()
        let upcoming = tasks
            .filter { !$0.isDone }
            .compactMap { task in task.remindAt.map { (task, $0) } }
            .filter { $0.1 > now }
            .sorted { $0.1 < $1.1 }
            .prefix(limit)
        for (task, date) in upcoming {
            let content = UNMutableNotificationContent()
            content.title = "Rappel Hwei"
            content.body = task.title
            content.sound = .default
            let components = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute, .second], from: date)
            let trigger = UNCalendarNotificationTrigger(dateMatching: components, repeats: false)
            try? await center.add(UNNotificationRequest(identifier: prefix + task.id.uuidString, content: content, trigger: trigger))
        }
    }
}
