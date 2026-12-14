import FirebaseAuth
import FirebaseFirestore
import BackgroundTasks
import Foundation
import IKCore
import WidgetKit
import SwiftUI
import UIKit

enum Outcome: String, Codable {
    case setupIncomplete, noSession, authExpired, networkError, unexpected, rateLimited, noSlot, slotFound

    var label: String {
        switch self {
        case .setupIncomplete: return "Uzupełnij ustawienia"
        case .noSession: return "Brak sesji — zaloguj się"
        case .authExpired: return "Sesja wygasła"
        case .networkError: return "Brak połączenia"
        case .unexpected: return "Nieoczekiwana odpowiedź serwera"
        case .rateLimited: return "Limit wyszukiwań — czekam"
        case .noSlot: return "Brak wcześniejszych terminów"
        case .slotFound: return "Jest wcześniejszy termin!"
        }
    }

    var needsLogin: Bool { self == .noSession || self == .authExpired }
}

/// Everything that survives a restart, kept as one JSON blob in UserDefaults.
struct PersistedState: Codable {
    var config: MonitorConfig?
    var awaitingAlertSince: Date?
    var monitoring = false
    var sessionCapturedAt: Date?
    var lastCheckAt: Date?
    var lastSuccessAt: Date?
    var previousMatches: Set<String>?
    var ownerID: String?
    var nextCheckAt: Date?
    var outcome: Outcome?
    var message = ""
    var hits: [Slot] = []
    var searchTimes: [TimeInterval] = []
    var rateLimitUntil: TimeInterval = 0
    var lastNotifiedSignature = ""
    var authNotified = false
    var rateLimitNotified: TimeInterval = 0
    /// Signatures of pooled (unverified) slots already notified (optional for older saves).
    var poolNotified: [String]?
    /// Signatures of own earlier slots already shown in a notification (optional for older saves).
    var notifiedSlots: [String]?
    var log: [String] = []
    /// Earlier-than-booked slots seen recently, newest first (optional so older saved state still decodes).
    var caught: [CaughtSlot]?
    /// Set after the first-run setup (nil in older saves: a working config counts as done).
    var onboarded: Bool?
    /// End of paid access, cached from the store.
    var accessUntil: Date?
    var tab: String?
}

enum Sheet: Identifiable {
    case login(auto: Bool)
    case reservation

    var id: String {
        switch self {
        case .login: return "login"
        case .reservation: return "reservation"
        }
    }
}

/// Loads the WORD centers and license categories shipped with the app.
enum Catalog {
    static let centers: [WordCenter] = load("word_centers").map(StaticData.centers) ?? []
    static let categories: [LicenseCategory] = load("categories").map(StaticData.categories) ?? []

    private static func load(_ name: String) -> Data? {
        Bundle.main.url(forResource: name, withExtension: "json").flatMap { try? Data(contentsOf: $0) }
    }

    static func centerName(_ id: Int) -> String { centers.first { $0.id == id }?.name ?? "WORD #\(id)" }
}

@MainActor
final class AppModel: ObservableObject {
    static let shared = AppModel()
    static let refreshTaskId = "io.github.lojteek.prawkoradar.refresh"
    private static let defaultsKey = "state.v1"

    @Published var state: PersistedState { didSet { save() } }
    private var poolListener: ListenerRegistration?
    private var revision = 0
    private var poolVersion = 0
    private var poolDelivery: Task<Void, Never>?
    private var ownerVersion = 0
    // Keep unselected profiles only in memory for the current info-kierowca session.
    private var pkkVersion = 0
    @Published private(set) var pkkChoices: [PkkProfile] = []
    @Published private(set) var pkkMessage: String?
    @Published private(set) var fetchingPkk = false
    @Published private(set) var clearingAccount = false
    @Published var sheet: Sheet?
    @Published var tab: String = "monitoring" { didSet { if !isDemo { state.tab = tab } } }
    @Published private(set) var checking = false
    @Published private(set) var hasSession = false
    @Published private(set) var notificationsAllowed = true
    /// Sample data instead of the real account: for trying the app out, App Review and screenshots.
    @Published private(set) var isDemo = false

    /// Screen to open at launch (`-screen settings|slots|login`), used for screenshots.
    let initialScreen = UserDefaults.standard.string(forKey: "screen")
    /// "auth" or "setup" to show that screen regardless of state (screenshots, setup again).
    @Published var screenOverride: String? = {
        let s = UserDefaults.standard.string(forKey: "screen")
        return s == "auth" || s == "setup" ? s : nil
    }()

    private var timer: Timer?
    private var isActive = false

    private init() {
        if let data = UserDefaults.standard.data(forKey: Self.defaultsKey),
           let decoded = try? JSONDecoder().decode(PersistedState.self, from: data) {
            state = decoded
        } else {
            state = PersistedState()
        }
        if UserDefaults.standard.bool(forKey: "demo") || ProcessInfo.processInfo.arguments.contains("-demo") { enableDemo() }
        switch initialScreen {
        case "terminy", "monitoring", "konto": tab = initialScreen!
        case "ustawienia": tab = "konto"
        case "login": sheet = .login(auto: false)
        default: tab = state.tab == "ustawienia" ? "konto" : state.tab ?? "monitoring"
        }
    }

    /// Only a still-signed-in installation can adopt settings written by an older version.
    func bindAccount(_ uid: String?, restoring: Bool = false) {
        guard !isDemo else { return }
        if restoring, let uid, state.ownerID == nil {
            state.ownerID = uid
            return
        }
        if state.ownerID == uid && (uid != nil || !restoring) { return }
        revision += 1
        resetPkkLookup()
        ownerVersion += 1
        let version = ownerVersion
        clearingAccount = true
        stopPool()
        BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: Self.refreshTaskId)
        Notifier.cancel(Notifier.slotId, Notifier.poolId, Notifier.authId, Notifier.sessionId, Notifier.limitId)
        sheet = nil
        screenOverride = nil
        hasSession = false
        Keychain.delete()
        CookieJar.invalidate()
        var clean = PersistedState()
        clean.ownerID = uid
        state = clean
        tab = "monitoring"
        Task {
            await CookieJar.clearAccountData()
            guard version == ownerVersion else { return }
            clearingAccount = false
            if isActive { sceneBecameActive() }
        }
    }

    private func updateWidget() {
        guard !isDemo, let prefs = UserDefaults(suiteName: "group.io.github.lojteek.prawkoradar") else { return }
        let status: String
        if !state.monitoring { status = "Radar wyłączony" }
        else if state.outcome?.needsLogin == true { status = "Zaloguj ponownie" }
        else if state.outcome == .slotFound, let gain = bestSlot?.gain(state.config?.currentSlotDate) {
            status = "\(Access.daysLabel(gain)) wcześniej"
        } else { status = state.outcome?.label ?? "Radar aktywny" }
        let lastSuccess = state.lastSuccessAt ?? (confirmed ? state.lastCheckAt : nil)
        guard prefs.string(forKey: "status") != status || (prefs.object(forKey: "checked") as? Date) != lastSuccess else { return }
        prefs.set(status, forKey: "status")
        prefs.set(lastSuccess, forKey: "checked")
        WidgetCenter.shared.reloadTimelines(ofKind: "RadarWidget")
    }

    private func save() {
        guard !isDemo else { return }
        updateWidget()
        if let data = try? JSONEncoder().encode(state) { UserDefaults.standard.set(data, forKey: Self.defaultsKey) }
    }

    func log(_ line: String) {
        let f = DateFormatter()
        f.dateFormat = "dd.MM HH:mm:ss"
        state.log = Array((["\(f.string(from: Date()))  \(line)"] + state.log).prefix(60))
    }

    /// The earliest slot that beats the current booking.
    var isOnboarded: Bool { state.onboarded ?? (state.config?.problems().isEmpty ?? false) }

    /// Whether the radar may run. Without payments configured (test builds) it is free.
    var trialEnd: Date? { isDemo ? nil : Access.trialEnd(Account.shared.user?.metadata.creationDate) }
    var accessEnd: Date? { [trialEnd, state.accessUntil].compactMap { $0 }.max() }
    var hasAccess: Bool { isDemo || !Billing.configured || Access.isActive(accessEnd) }

    /// Changes the search settings; a new setup forgets the last notified slot.
    func editConfig(_ change: (inout MonitorConfig) -> Void) {
        var c = state.config ?? Self.emptyConfig
        change(&c)
        guard c != state.config else { return }
        revision += 1
        var updated = state
        if c.category != state.config?.category || c.profileNumber != state.config?.profileNumber {
            updated.caught = []
            updated.previousMatches = []
        }
        if c.profileNumber != (state.config?.profileNumber ?? "") { resetPkkLookup() }
        updated.config = c
        updated.lastNotifiedSignature = ""
        updated.poolNotified = []
        updated.notifiedSlots = []
        updated.rateLimitNotified = 0
        updated.lastCheckAt = nil
        updated.lastSuccessAt = nil
        updated.hits = []
        updated.message = ""
        updated.outcome = nil
        state = updated
        if !isDemo {
            Notifier.cancel(Notifier.slotId, Notifier.poolId)
            if state.monitoring { startPool() }
        }
    }

    static var emptyConfig: MonitorConfig {
        MonitorConfig(organizationIds: [], category: 5, profileNumber: "", examTypes: [.practice],
                      currentSlotDate: nil, searchStartDate: nil)
    }

    var confirmed: Bool { state.outcome == .slotFound || state.outcome == .noSlot }
    var available: [Slot] { confirmed ? state.hits.filter { ($0.places ?? 1) > 0 } : [] }
    var bestSlot: Slot? { available.first { $0.isBetter(than: state.config?.currentSlotDate) } }
    /// The nearest found slots the radar surfaces: earlier than the current booking
    /// (all free slots when none is set), nearest first, capped to `Api.shownSlots`.
    var foundSlots: [Slot] { Array(available.filter { $0.isBetter(than: state.config?.currentSlotDate) }.prefix(Api.shownSlots)) }

    func enableDemo() {
        resetPkkLookup()
        revision += 1
        stopPool()
        isDemo = true
        state = Self.demoState()
        hasSession = true
        notificationsAllowed = true
    }

    func disableDemo() {
        resetPkkLookup()
        revision += 1
        isDemo = false
        if let data = UserDefaults.standard.data(forKey: Self.defaultsKey),
           let decoded = try? JSONDecoder().decode(PersistedState.self, from: data) {
            state = decoded
        } else {
            state = PersistedState()
        }
        if Account.configured { bindAccount(Account.shared.user?.uid) }
        if state.monitoring { startPool() }
        Task {
            hasSession = await CookieJar.hasSession()
            notificationsAllowed = await Notifier.isAuthorized()
        }
    }

    static func demoState() -> PersistedState {
        let today = LocalDay.today()
        func slot(_ word: Int, _ name: String, _ type: ExamType, _ days: Int, _ h: Int, _ m: Int, _ places: Int) -> Slot {
            Slot(wordId: word, wordName: name, examType: type,
                 dateTime: SlotDateTime(day: today.adding(days: days), hour: h, minute: m), places: places, examId: nil)
        }
        var s = PersistedState()
        s.config = MonitorConfig(organizationIds: [26, 25], category: 5, profileNumber: "00000000000000000000",
                                 examTypes: [.practice], currentSlotDate: today.adding(days: 42),
                                 searchStartDate: nil, earliestHour: 7, latestHour: 18)
        s.monitoring = true
        s.onboarded = true
        s.accessUntil = Date().addingTimeInterval(23 * 86400)
        s.sessionCapturedAt = Date().addingTimeInterval(-14 * 60)
        s.lastCheckAt = Date().addingTimeInterval(-2 * 60)
        s.nextCheckAt = Date().addingTimeInterval(5 * 60)
        s.hits = [
            slot(26, "WORD Warszawa M/E Bemowo", .practice, 6, 10, 20, 1),
            slot(25, "WORD Warszawa M/E Odlewnicza", .practice, 11, 8, 0, 3),
            slot(26, "WORD Warszawa M/E Bemowo", .practice, 15, 13, 30, 2),
            slot(25, "WORD Warszawa M/E Odlewnicza", .practice, 48, 9, 10, 4),
        ]
        let minute: TimeInterval = 60
        s.caught = [
            CaughtSlot(slot: s.hits[0], foundAt: Date().addingTimeInterval(-2 * minute)),
            CaughtSlot(slot: s.hits[1], foundAt: Date().addingTimeInterval(-47 * minute)),
            CaughtSlot(slot: slot(25, "WORD Warszawa M/E Odlewnicza", .practice, 4, 7, 40, 1), foundAt: Date().addingTimeInterval(-180 * minute)),
            CaughtSlot(slot: s.hits[2], foundAt: Date().addingTimeInterval(-300 * minute)),
            CaughtSlot(slot: slot(26, "WORD Warszawa M/E Bemowo", .practice, 9, 12, 0, 1), foundAt: Date().addingTimeInterval(-26 * 60 * minute)),
        ]
        s.outcome = .slotFound
        s.message = s.hits[0].describe
        s.log = ["Jest wcześniejszy termin!: \(s.hits[0].describe)", "Brak wcześniejszych terminów", "Zalogowano", "Monitorowanie uruchomione"]
        return s
    }

    var sessionExpiry: Date? { state.sessionCapturedAt?.addingTimeInterval(Api.sessionLifetime) }

    // MARK: Lifecycle

    func sceneBecameActive() {
        isActive = true
        if isDemo || clearingAccount { return }
        if Account.configured {
            let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "?"
            Stats.register(appVersion: version)
            Stats.profile(state.config, monitoring: state.monitoring)
        }
        let owner = ownerVersion
        Task {
            await CookieJar.repairCookies()
            let present = await CookieJar.hasSession()
            guard owner == ownerVersion else { return }
            hasSession = present
            let allowed = await Notifier.isAuthorized()
            guard owner == ownerVersion else { return }
            let changed = notificationsAllowed != allowed
            notificationsAllowed = allowed
            if state.monitoring && (poolListener == nil || changed) { startPool() }
        }
        startTimer()
        tick()
    }

    func sceneWentToBackground() {
        isActive = false
        timer?.invalidate()
        timer = nil
        scheduleBackgroundRefresh()
    }

    private func startTimer() {
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 20, repeats: true) { _ in
            Task { @MainActor in AppModel.shared.tick() }
        }
    }

    /// While the app is open, check whenever the next check is due.
    private func tick() {
        guard state.monitoring, !checking else { return }
        if (state.nextCheckAt ?? .distantPast) <= Date() {
            Task { await checkNow() }
        }
    }

    func startMonitoring() {
        guard hasAccess else {
            tab = "konto"
            return
        }
        if !state.monitoring { state.awaitingAlertSince = Date() }
        state.monitoring = true
        state.authNotified = false
        state.nextCheckAt = nil
        log("Monitorowanie uruchomione")
        if isDemo { return }
        Stats.profile(state.config, monitoring: true)
        Stats.event("monitoring_on")
        startPool()
        let owner = ownerVersion
        Task {
            let allowed = await Notifier.requestAuthorization()
            guard owner == ownerVersion, state.monitoring else { return }
            notificationsAllowed = allowed
            await checkNow()
        }
        if let captured = state.sessionCapturedAt { Notifier.scheduleSessionReminder(capturedAt: captured) }
    }

    private func startPool() {
        stopPool()
        guard !isDemo, state.monitoring, hasAccess, let config = state.config, config.problems().isEmpty else { return }
        let version = poolVersion
        poolListener = Pool.listen(config) { [weak self] slots in
            Task { @MainActor in
                guard let self, self.poolVersion == version else { return }
                // Serialize snapshots while iOS accepts a notification. A newer
                // snapshot must see the result of the previous submission.
                let previous = self.poolDelivery
                self.poolDelivery = Task {
                    await previous?.value
                    guard self.poolVersion == version else { return }
                    await self.onPoolSlots(slots, version: version)
                }
            }
        }
    }

    private func stopPool() {
        poolVersion += 1
        poolListener?.remove()
        poolListener = nil
    }

    /// A pooled (unverified) earlier slot from another user: notify once per slot.
    private func onPoolSlots(_ slots: [Slot], version: Int) async {
        guard !slots.isEmpty, await Notifier.isAuthorized(), poolVersion == version,
              state.monitoring, hasAccess, state.outcome?.needsLogin != true,
              let config = state.config else { return }
        let better = slots.filter { $0.isBetter(than: config.currentSlotDate) }
        guard !better.isEmpty else { return }
        var notified = state.poolNotified ?? []
        let fresh = better.filter { !notified.contains($0.signature) && $0.signature != state.lastNotifiedSignature }
        guard let best = fresh.first else { return }
        let shown = Array(fresh.prefix(Api.shownSlots))
        guard await Notifier.slotFound(best: best, all: shown, current: config.currentSlotDate, pooled: true) else { return }
        guard poolVersion == version, state.outcome?.needsLogin != true else {
            Notifier.cancel(Notifier.poolId)
            return
        }
        Stats.poolHit(fresh.count)
        notified += fresh.map(\.signature)
        state.poolNotified = Array(notified.suffix(80))
        log("Pula: \(fresh.count) nowych wcześniejszych terminów (niezweryfikowane)")
    }

    func stopMonitoring() {
        revision += 1
        state.monitoring = false
        state.nextCheckAt = nil
        BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: Self.refreshTaskId)
        Notifier.cancel(Notifier.sessionId)
        log("Monitorowanie zatrzymane")
        if isDemo { return }
        Stats.event("monitoring_off")
        Stats.profile(state.config, monitoring: false)
        stopPool()
    }

    /// iOS decides when this actually runs: usually every 15 min to a few hours.
    func scheduleBackgroundRefresh() {
        guard state.monitoring else { return }
        let request = BGAppRefreshTaskRequest(identifier: Self.refreshTaskId)
        let interval = TimeInterval(state.config?.effectivePollInterval ?? Api.defaultPollInterval)
        request.earliestBeginDate = max(Date().addingTimeInterval(interval), state.nextCheckAt ?? .distantPast)
        try? BGTaskScheduler.shared.submit(request)
    }

    func backgroundRefresh() async {
        scheduleBackgroundRefresh()
        await checkNow()
        scheduleBackgroundRefresh()
    }

    func open(route: String?) {
        switch route {
        case "reservation": sheet = .reservation
        case "login": sheet = .login(auto: Keychain.hasCredentials)
        case "konto": tab = "konto"
        default: break
        }
    }

    private func resetPkkLookup() {
        pkkVersion += 1
        fetchingPkk = false
        pkkChoices = []
        pkkMessage = nil
    }

    /// The login sheet can close immediately. A late response cannot overwrite a
    /// manual edit or a profile belonging to another session.
    func lookupPkk(automatic: Bool = false) async -> PkkProfile? {
        guard !fetchingPkk, !clearingAccount, hasSession else { return nil }
        if isDemo { return PkkProfile(pkkNumber: "00000000000000000000", categoryName: "B") }
        let version = pkkVersion
        let generation = CookieJar.generation
        let category = state.config?.category ?? Self.emptyConfig.category
        fetchingPkk = true
        pkkChoices = []
        pkkMessage = nil
        defer { if version == pkkVersion { fetchingPkk = false } }
        let result = await PkkLookup.fetch { url in
            guard !Task.isCancelled, self.pkkVersion == version, CookieJar.generation == generation else { return (nil, Data()) }
            let response = await HTTP.request(url)
            return (response.status, response.data)
        }
        guard !Task.isCancelled, pkkVersion == version, generation == CookieJar.generation, hasSession else { return nil }
        guard result.profiles.count == 1, let profile = result.profiles.first else {
            pkkChoices = result.profiles
            pkkMessage = result.profiles.isEmpty ? result.problem : "Wybierz właściwy profil w polu PKK."
            if result.profiles.isEmpty { log(result.problem) }
            return nil
        }
        guard automatic else { return profile }
        guard !PkkProfile.valid(state.config?.profileNumber ?? "") else { return nil }
        let id = StaticData.categoryId(forName: profile.categoryName, in: Catalog.categories)
        editConfig { config in
            config.profileNumber = profile.pkkNumber
            if config.category == category, let id { config.category = id }
        }
        pkkMessage = "Pobrano PKK z info-kierowca.pl. Sprawdź numer i kategorię."
        log("Pobrano PKK z info-kierowca.pl")
        return profile
    }

    func onLoginSuccess() {
        resetPkkLookup()
        state.sessionCapturedAt = Date()
        state.authNotified = false
        hasSession = true
        if state.outcome?.needsLogin == true { state.outcome = nil; state.message = "" }
        Stats.status("CONNECTED")
        log("Zalogowano")
        Notifier.cancel(Notifier.authId)
        if state.monitoring, let captured = state.sessionCapturedAt { Notifier.scheduleSessionReminder(capturedAt: captured) }
        state.nextCheckAt = nil
        if state.monitoring { Task { await checkNow() } }
    }

    func logout() async {
        resetPkkLookup()
        revision += 1
        state.hits = []
        state.outcome = .noSession
        state.message = ""
        Notifier.cancel(Notifier.slotId, Notifier.poolId)
        await CookieJar.clearSession()
        state.sessionCapturedAt = nil
        hasSession = false
        Notifier.cancel(Notifier.sessionId)
        log("Sesja usunięta")
    }

    // MARK: Checking

    /// One polling cycle: keep the session alive, search, compare with the current
    /// booking, notify. A port of the desktop app's run_check().
    @discardableResult
    func checkNow() async -> Outcome? {
        guard !checking, !clearingAccount, isDemo || !Account.configured || Account.shared.user != nil else { return nil }
        let currentRevision = revision
        let owner = ownerVersion
        if isDemo {
            checking = true
            try? await Task.sleep(nanoseconds: 900_000_000)
            checking = false
            guard currentRevision == revision else { return nil }
            state.lastCheckAt = Date()
            state.nextCheckAt = Date().addingTimeInterval(TimeInterval(Api.defaultPollInterval))
            return state.outcome
        }
        checking = true
        // Its own task: a pull-to-refresh or a closed sheet must not cancel requests halfway.
        defer { checking = false }
        let result = await Task { await self.runCheck(version: currentRevision, owner: owner) }.value
        guard currentRevision == revision, let outcome = result else { return nil }
        let present = await CookieJar.hasSession()
        guard currentRevision == revision else { return nil }
        hasSession = present
        let interval = TimeInterval(state.config?.effectivePollInterval ?? Api.defaultPollInterval)
        var next = Date().addingTimeInterval(interval)
        if state.rateLimitUntil > next.timeIntervalSince1970 { next = Date(timeIntervalSince1970: state.rateLimitUntil + 2) }
        state.nextCheckAt = next
        if outcome == .rateLimited, state.rateLimitUntil > state.rateLimitNotified {
            state.rateLimitNotified = state.rateLimitUntil
            if state.monitoring { Notifier.rateLimited(until: Date(timeIntervalSince1970: state.rateLimitUntil)) }
        } else if outcome != .rateLimited {
            state.rateLimitNotified = 0
            Notifier.cancel(Notifier.limitId)
        }
        if outcome.needsLogin { onSessionLost() }
        return outcome
    }

    private func onSessionLost() {
        resetPkkLookup()
        hasSession = false
        // In the foreground, go straight to the login (it fills in Profil Zaufany by itself).
        if isActive && UIApplication.shared.applicationState == .active {
            if sheet == nil { sheet = .login(auto: Keychain.hasCredentials) }
        }
        if state.monitoring && notificationsAllowed && !state.authNotified {
            Notifier.cancel(Notifier.sessionId)
            state.authNotified = true
            Notifier.sessionExpired()
        }
    }

    private func finish(_ outcome: Outcome, _ message: String = "") -> Outcome {
        var updated = state
        updated.lastCheckAt = Date()
        if outcome == .noSlot || outcome == .slotFound {
            updated.lastSuccessAt = updated.lastCheckAt
        } else {
            updated.hits = []
            Notifier.cancel(Notifier.slotId, Notifier.poolId)
        }
        if state.outcome != outcome { Stats.status(outcome.rawValue) }
        updated.outcome = outcome
        updated.message = message
        state = updated
        log(outcome.label + (message.isEmpty ? "" : ": \(message)"))
        return outcome
    }

    private func time(_ seconds: TimeInterval) -> String {
        let f = DateFormatter()
        f.dateFormat = "HH:mm"
        return f.string(from: Date(timeIntervalSince1970: seconds))
    }

    private func runCheck(version: Int, owner: Int) async -> Outcome? {
        let authorized = await Notifier.isAuthorized()
        guard version == revision else { return nil }
        notificationsAllowed = authorized
        if !hasAccess {
            await Billing.shared.refresh()
            guard version == revision else { return nil }
            if !hasAccess {
                if state.monitoring {
                    stopMonitoring()
                    Notifier.accessEnded()
                }
                return finish(.setupIncomplete, "brak aktywnego dostępu do radaru")
            }
        }
        guard let config = state.config, config.problems().isEmpty else {
            return finish(.setupIncomplete, state.config?.problems().joined(separator: "; ") ?? "")
        }
        await CookieJar.repairCookies()
        let present = await CookieJar.hasSession()
        guard version == revision else { return nil }
        guard present else { return finish(.noSession) }

        // 1. Keep the session alive (renews the short-lived access token).
        let refresh = await HTTP.request(Api.refreshURL)
        guard version == revision else { return nil }
        switch refresh.status {
        case nil: return finish(.networkError, "odświeżenie sesji: \(refresh.text.prefix(140))")
        case 200, 204: break
        // A 500 from refresh has been observed to mean an expired cookie too.
        case 401, 403, 404, 500: return finish(.authExpired, "odświeżenie sesji: HTTP \(refresh.status!)")
        default: return finish(.unexpected, "odświeżenie sesji: HTTP \(refresh.status!)")
        }

        // 2. Stay under the search quota.
        let now = Date().timeIntervalSince1970
        if state.rateLimitUntil > now { return finish(.rateLimited, "do \(time(state.rateLimitUntil))") }
        if let resume = SearchQuota.localResumeAt(state.searchTimes, now: now) {
            state.rateLimitUntil = resume
            return finish(.rateLimited, "do \(time(resume))")
        }

        // 3. Search.
        let today = LocalDay.today()
        let request = Search.buildRequest(config: config, today: today, allCenterIds: Catalog.centers.map(\.id))
        let result = await HTTP.request(request.url, method: "POST", body: request.bodyData)
        guard version == revision else {
            if owner == ownerVersion && result.status == 200 && !isDemo {
                state.searchTimes = SearchQuota.record(state.searchTimes, now: now)
            }
            return nil
        }
        switch result.status {
        case nil: return finish(.networkError, "wyszukiwanie: \(result.text.prefix(140))")
        case 401, 403, 500: return finish(.authExpired, "wyszukiwanie: HTTP \(result.status!)")
        case 429:
            state.rateLimitUntil = SearchQuota.resumeAfter429(header: result.header, times: state.searchTimes, now: now)
            return finish(.rateLimited, "serwer: do \(time(state.rateLimitUntil))")
        case 200: break
        default:
            let why = StaticData.serverMessage(result.data) ?? String(result.text.prefix(160))
            return finish(.unexpected, "wyszukiwanie: HTTP \(result.status!) — \(why)")
        }

        // An HTTP 200 used up one search even if its body turns out to be unusable.
        state.searchTimes = SearchQuota.record(state.searchTimes, now: now)
        state.rateLimitUntil = SearchQuota.resumeAfterLastAllowed(header: result.header, now: now) ?? 0

        let slots: [Slot]
        do {
            slots = try Search.parse(result.data, config: config, lower: searchStartDate(config.searchStartDate, today: today))
        } catch {
            return finish(.unexpected, "nie udało się odczytać odpowiedzi")
        }
        state.hits = slots
        // Share what we just observed so other watchers of these centers benefit.
        Pool.publish(slots, category: config.category)

        let better = slots.filter { $0.isBetter(than: config.currentSlotDate) }
        var previous = state.previousMatches ?? Set((state.caught ?? []).map(\.slot.signature))
        let detected = CaughtSlot.newDetections(better, previous: &previous)
        state.previousMatches = previous
        guard let best = better.first else {
            state.lastNotifiedSignature = ""
            state.notifiedSlots = []
            Notifier.cancel(Notifier.slotId, Notifier.poolId)
            return finish(.noSlot, slots.isEmpty ? "" : "\(slots.count) pasujących, ale nie wcześniej niż obecny termin")
        }
        state.caught = CaughtSlot.record(state.caught ?? [], found: detected, now: Date())
        Stats.caught(detected, current: config.currentSlotDate)
        // Notify only about the nearest earlier slots not told to the user yet, so a brand-new
        // slot alerts (also once notifications are finally allowed) but known ones never alert twice.
        let delivered = state.notifiedSlots ?? []
        let toAnnounce = better.prefix(Api.shownSlots).filter { !delivered.contains($0.signature) }
        if authorized, let newBest = toAnnounce.first {
            let sent = await Notifier.slotFound(best: newBest, all: Array(toAnnounce), current: config.currentSlotDate)
            guard version == revision else {
                Notifier.cancel(Notifier.slotId)
                return nil
            }
            if sent {
                state.lastNotifiedSignature = newBest.signature
                state.notifiedSlots = Array((delivered + toAnnounce.map(\.signature)).suffix(80))
                if state.monitoring, notificationsAllowed, let start = state.awaitingAlertSince {
                    state.awaitingAlertSince = nil
                    Stats.event("first_alert", slot: newBest, waitSeconds: Int(Date().timeIntervalSince(start)))
                }
            }
        }
        return finish(.slotFound, best.describe)
    }
}
