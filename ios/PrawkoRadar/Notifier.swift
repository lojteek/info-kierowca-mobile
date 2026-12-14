import Foundation
import IKCore
import UserNotifications

/// Local notifications: found slots, expired session, session about to end.
enum Notifier {
    static let slotId = "slot"
    static let authId = "auth"
    static let sessionId = "session-expiry"
    static let limitId = "rate-limit"
    static let poolId = "pool"

    static func requestAuthorization() async -> Bool {
        (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])) ?? false
    }

    static func isAuthorized() async -> Bool {
        let settings = await UNUserNotificationCenter.current().notificationSettings()
        return settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional
    }

    private static func post(id: String, title: String, body: String, route: String, after seconds: TimeInterval? = nil) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        content.userInfo = ["route": route]
        let trigger = seconds.map { UNTimeIntervalNotificationTrigger(timeInterval: max(1, $0), repeats: false) }
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: id, content: content, trigger: trigger))
    }

    static func slotFound(best: Slot, all: [Slot], current: LocalDay?) async -> Bool {
        let title = best.gain(current).map { Access.daysLabel($0) + " wcześniej" } ?? "Wolny termin"
        var lines = all.prefix(5).map(\.describe).joined(separator: "\n")
        if all.count > 5 { lines += "\n… i \(all.count - 5) więcej" }
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = lines + "\nDotknij, aby otworzyć rezerwację."
        content.userInfo = ["route": "reservation"]
        content.sound = .default
        do {
            try await UNUserNotificationCenter.current().add(
                UNNotificationRequest(identifier: slotId, content: content, trigger: nil))
            return true
        } catch { return false }
    }

    /// A slot reported by another user via the shared pool — not verified on this account.
    static func poolSlot(best: Slot, all: [Slot], current: LocalDay?) {
        let title = best.gain(current).map { Access.daysLabel($0) + " wcześniej" } ?? "Wolny termin"
        var lines = all.prefix(5).map(\.describe).joined(separator: "\n")
        if all.count > 5 { lines += "\n… i \(all.count - 5) więcej" }
        post(id: poolId, title: "Z puli · " + title,
             body: "Zgłoszone przez innego użytkownika — niezweryfikowane.\n" + lines + "\nDotknij, aby otworzyć rezerwację i potwierdzić.", route: "reservation")
    }

    static func rateLimited(until: Date) {
        let f = DateFormatter(); f.dateFormat = "HH:mm"
        post(id: limitId, title: "info-kierowca.pl wstrzymał wyszukiwanie",
             body: "Osiągnięto godzinny limit. Radar wznowi sam o \(f.string(from: until)).", route: "monitoring")
    }

    static func sessionExpired() {
        post(id: authId, title: "Sesja info-kierowca.pl wygasła",
             body: "Dotknij, aby zalogować się ponownie — sprawdzanie ruszy samo.", route: "login")
    }

    static func accessEnded() {
        post(id: authId, title: "Radar zatrzymany",
             body: "Twój dostęp wygasł. Kup kolejne \(Access.days) dni w zakładce Profil.", route: "konto")
    }

    /// Reminds to log in again shortly before the ~1 h session ceiling.
    static func scheduleSessionReminder(capturedAt: Date) {
        let fireAt = capturedAt.addingTimeInterval(Api.sessionLifetime - Api.sessionWarningLead)
        cancel(sessionId)
        guard fireAt > Date() else { return }
        post(id: sessionId, title: "Sesja wygasa za kilka minut",
             body: "Dotknij, aby się zalogować ponownie i nie przegapić terminu.", route: "login",
             after: fireAt.timeIntervalSinceNow)
    }

    static func cancel(_ ids: String...) {
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: ids)
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: ids)
    }
}
