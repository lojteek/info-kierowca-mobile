import IKCore
import SwiftUI
import UIKit

/// Sign in first, then the first-run setup, then the four tabs.
struct ContentView: View {
    @EnvironmentObject private var model: AppModel
    @ObservedObject private var account = Account.shared

    var body: some View {
        Group {
            if model.screenOverride == "auth" || (Account.configured && account.user == nil && !model.isDemo) {
                AuthView()
            } else if model.screenOverride == "setup" || (!model.isOnboarded && !model.isDemo) {
                OnboardingView(startStep: model.screenOverride == "setup" ? 1 : 0)
            } else {
                MainTabs()
            }
        }
        .sheet(item: $model.sheet) { sheet in
            switch sheet {
            case .login(let auto): LoginView(autoStart: auto).environmentObject(model)
            case .reservation: BrowserView(url: Api.reservationURL)
            }
        }
        .tint(Theme.blue)
    }
}

struct MainTabs: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        TabView(selection: $model.tab) {
            SlotsTab()
                .tabItem { Label("Terminy", systemImage: "calendar") }
                .badge(model.bestSlot == nil ? 0 : 1)
                .tag("terminy")
            MonitoringTab()
                .tabItem { Label("Monitoring", systemImage: "dot.radiowaves.left.and.right") }
                .tag("monitoring")
            AccountTab()
                .tabItem { Label("Konto", systemImage: "person.crop.circle") }
                .tag("konto")
            SettingsTab()
                .tabItem { Label("Ustawienia", systemImage: "gearshape") }
                .tag("ustawienia")
        }
    }
}

/// Scrollable tab page on the brand background.
struct Page<Content: View>: View {
    let title: String?
    let subtitle: String?
    let content: Content
    @EnvironmentObject private var model: AppModel

    init(title: String?, subtitle: String? = nil, @ViewBuilder content: () -> Content) {
        self.title = title
        self.subtitle = subtitle
        self.content = content()
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    if model.isDemo { DemoBanner() }
                    if let title {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(title).font(.system(size: 32, weight: .heavy)).tracking(-0.4)
                            if let subtitle { Text(subtitle).font(.subheadline).foregroundStyle(.secondary) }
                        }
                        .padding(.horizontal, 4)
                        .padding(.top, 8)
                    }
                    content
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 28)
            }
            .background(Theme.background.ignoresSafeArea())
            .safeAreaInset(edge: .top, spacing: 0) {
                Color.clear.frame(height: 0).background(Theme.background.ignoresSafeArea(edges: .top))
            }
            .toolbar(.hidden, for: .navigationBar)
        }
    }
}

// MARK: - Monitoring

private struct MonitoringTab: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        Page(title: nil) {
            HStack(spacing: 10) {
                Image("Logo").resizable().frame(width: 40, height: 40)
                (Text("Prawko").foregroundColor(.primary) + Text("Radar").foregroundColor(Theme.blue))
                    .font(.system(size: 26, weight: .heavy))
                    .tracking(-0.4)
                Spacer()
                if model.checking { ProgressView() }
            }
            .padding(.top, 6)
            RadarCard()
            if !model.hasAccess { AccessCard(compact: true) }
            TodoCard()
            WhereWhenCard()
            Text("Radar sprawdza co \((model.state.config?.effectivePollInterval ?? Api.defaultPollInterval) / 60) min — tak często, jak pozwala info-kierowca.pl (ok. 10 wyszukiwań na godzinę; częstsze grożą blokadą). Jedno sprawdzenie obejmuje wszystkie Twoje ośrodki. W tle iOS sam decyduje, kiedy wybudzić aplikację.")
                .font(.caption)
                .foregroundStyle(.secondary)
                .padding(.horizontal, 6)
        }
        .refreshable { await model.checkNow() }
    }
}

private enum Mood { case found, watching, attention, idle }

private struct RadarCard: View {
    @EnvironmentObject private var model: AppModel

    private var mood: Mood {
        let found = model.bestSlot != nil
        guard model.state.monitoring else { return model.state.outcome == .slotFound && found ? .found : .idle }
        switch model.state.outcome {
        case .slotFound: return found ? .found : .watching
        case .noSession, .authExpired, .setupIncomplete, .unexpected, .networkError: return .attention
        default: return .watching
        }
    }

    private var colors: [Color] {
        switch mood {
        case .found, .watching: return [Theme.blue, Theme.indigo]
        case .attention: return [Theme.orange, Theme.red]
        case .idle: return [Theme.slate, Theme.slateLight]
        }
    }

    private var eyebrow: String {
        switch mood {
        case .found: return "ZNALEZIONO TERMIN"
        case .watching: return "RADAR AKTYWNY"
        case .attention: return "WYMAGA UWAGI"
        case .idle: return "RADAR WYŁĄCZONY"
        }
    }

    private var title: String {
        switch mood {
        case .found:
            guard let best = model.bestSlot else { return "" }
            return "\(best.dateTime.day.day) \(Theme.monthsLong[best.dateTime.day.month - 1]), \(String(format: "%02d:%02d", best.dateTime.hour, best.dateTime.minute))"
        case .watching: return "Szukam wcześniejszego terminu"
        case .attention: return model.state.outcome?.label ?? "Wymaga uwagi"
        case .idle: return "Włącz radar, a ja poszukam"
        }
    }

    private var subtitle: String {
        if mood == .found, let best = model.bestSlot { return "\(best.examType.label) · \(best.shortWordName)" }
        if mood == .attention, !model.state.message.isEmpty { return model.state.message }
        return ConfigSummary.text(model.state.config)
    }

    private func countdown(_ now: Date) -> String {
        let last = model.state.lastCheckAt.map { " · ostatnie \(Theme.time($0))" } ?? ""
        guard model.state.monitoring else {
            return model.state.lastCheckAt.map { "Ostatnie sprawdzenie \(Theme.time($0))" } ?? "Radar czeka na włączenie"
        }
        if model.checking { return "Sprawdzam teraz…\(last)" }
        guard let next = model.state.nextCheckAt, next > now else { return "Sprawdzam za chwilę…\(last)" }
        let left = Int(next.timeIntervalSince(now))
        return String(format: "Następne sprawdzenie za %d:%02d", left / 60, left % 60) + last
    }

    var body: some View {
        VStack(spacing: 0) {
            Text(eyebrow)
                .font(.caption.weight(.heavy))
                .tracking(1.2)
                .foregroundStyle(mood == .found ? Theme.mint : .white.opacity(0.85))
            RadarView(running: model.state.monitoring && mood != .attention, blips: blips)
                .frame(width: 176, height: 176)
                .padding(.vertical, 14)
            Text(title)
                .font(.system(.title2, design: .rounded).weight(.bold))
                .multilineTextAlignment(.center)
            Text(subtitle)
                .font(.callout.weight(.medium))
                .opacity(0.9)
                .multilineTextAlignment(.center)
                .lineLimit(3)
                .padding(.top, 4)
            TimelineView(.periodic(from: .now, by: 1)) { context in
                Text(countdown(context.date))
                    .font(.footnote.weight(.semibold).monospacedDigit())
                    .padding(.horizontal, 14)
                    .padding(.vertical, 7)
                    .background(.white.opacity(0.18), in: Capsule())
            }
            .padding(.top, 14)
            HStack(spacing: 10) {
                Button {
                    if model.state.monitoring { model.stopMonitoring() } else { model.startMonitoring() }
                } label: {
                    Label(model.state.monitoring ? "Zatrzymaj" : "Włącz radar", systemImage: model.state.monitoring ? "stop.fill" : "play.fill")
                        .font(.headline)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 14)
                        .foregroundStyle(colors[0])
                        .background(.white, in: Capsule())
                }
                .buttonStyle(PressableStyle())
                .disabled(!model.state.monitoring && !(model.state.config?.problems().isEmpty ?? false))
                if mood == .found {
                    Button { model.tab = "terminy" } label: {
                        Label("Zobacz", systemImage: "calendar")
                            .font(.headline)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 14)
                            .foregroundStyle(Theme.indigo)
                            .background(Theme.mint, in: Capsule())
                    }
                    .buttonStyle(PressableStyle())
                } else if mood == .attention && !model.hasSession {
                    Button { model.sheet = .login(auto: Keychain.hasCredentials) } label: {
                        Label("Zaloguj", systemImage: "person.badge.key.fill")
                            .font(.headline)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 14)
                            .foregroundStyle(.white)
                            .background(.white.opacity(0.2), in: Capsule())
                    }
                    .buttonStyle(PressableStyle())
                }
            }
            .padding(.top, 18)
        }
        .foregroundStyle(.white)
        .frame(maxWidth: .infinity)
        .padding(20)
        .background(
            ZStack {
                LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing)
                Circle().fill(.white.opacity(0.07)).frame(width: 240).offset(x: 150, y: -140)
                Circle().fill(.white.opacity(0.05)).frame(width: 180).offset(x: -160, y: 150)
            }
        )
        .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
        .shadow(color: colors[0].opacity(0.35), radius: 18, x: 0, y: 10)
    }

    private var blips: [CGPoint] {
        (model.state.caught ?? []).prefix(5).map { c in
            let h = UInt32(truncatingIfNeeded: c.slot.signature.hashValue)
            let angle = Double(h % 360) * .pi / 180
            let dist = 0.35 + Double((h >> 16) & 0xFF) / 255 * 0.55
            return CGPoint(x: cos(angle) * dist, y: sin(angle) * dist)
        }
    }
}

/// The logo's radar, alive: rings, the "L" axes, a rotating sweep, mint blips.
struct RadarView: View {
    let running: Bool
    let blips: [CGPoint]

    var body: some View {
        TimelineView(.animation(paused: !running)) { context in
            Canvas { ctx, size in
                let r = min(size.width, size.height) / 2 - 2
                let c = CGPoint(x: size.width / 2, y: size.height / 2)
                for i in 1...3 {
                    let rr = r * CGFloat(i) / 3
                    ctx.stroke(Path(ellipseIn: CGRect(x: c.x - rr, y: c.y - rr, width: rr * 2, height: rr * 2)),
                               with: .color(.white.opacity(0.25)), lineWidth: 1.5)
                }
                if running {
                    let t = context.date.timeIntervalSinceReferenceDate
                    let angle = Angle.degrees((t.truncatingRemainder(dividingBy: 3.6)) / 3.6 * 360)
                    var sweep = ctx
                    sweep.translateBy(x: c.x, y: c.y)
                    sweep.rotate(by: angle)
                    let gradient = Gradient(stops: [
                        .init(color: .clear, location: 0),
                        .init(color: .clear, location: 0.72),
                        .init(color: Theme.mint.opacity(0.05), location: 0.8),
                        .init(color: Theme.mint.opacity(0.55), location: 1),
                    ])
                    sweep.fill(Path(ellipseIn: CGRect(x: -r, y: -r, width: r * 2, height: r * 2)),
                               with: .conicGradient(gradient, center: .zero, angle: .zero))
                }
                var axes = Path()
                axes.move(to: CGPoint(x: c.x - r * 0.55, y: c.y - r * 0.62))
                axes.addLine(to: CGPoint(x: c.x - r * 0.55, y: c.y + r * 0.5))
                axes.addLine(to: CGPoint(x: c.x + r * 0.62, y: c.y + r * 0.5))
                ctx.stroke(axes, with: .color(.white.opacity(0.85)), style: StrokeStyle(lineWidth: 4, lineCap: .round, lineJoin: .round))
                for b in blips {
                    let p = CGPoint(x: c.x + b.x * r, y: c.y + b.y * r)
                    ctx.fill(Path(ellipseIn: CGRect(x: p.x - 9, y: p.y - 9, width: 18, height: 18)), with: .color(Theme.mint.opacity(0.3)))
                    ctx.fill(Path(ellipseIn: CGRect(x: p.x - 4.5, y: p.y - 4.5, width: 9, height: 9)), with: .color(Theme.mint))
                }
            }
        }
    }
}

/// "Warszawa Bemowo +1 · Praktyka B"
enum ConfigSummary {
    static func text(_ c: MonitorConfig?) -> String {
        guard let c, let first = c.organizationIds.first else { return "Nie wybrano ośrodka" }
        let more = c.organizationIds.count > 1 ? " +\(c.organizationIds.count - 1)" : ""
        let code = Catalog.categories.first { $0.id == c.category }?.code ?? ""
        return "\(shortName(Catalog.centerName(first)))\(more) · \(examLabel(c.examTypes)) \(code)"
    }

    static func shortName(_ name: String) -> String {
        name.replacingOccurrences(of: "WORD ", with: "").replacingOccurrences(of: " M/E", with: "")
    }

    static func examLabel(_ types: Set<ExamType>) -> String {
        if types.count == 2 { return "Teoria i praktyka" }
        if types.contains(.practice) { return "Praktyka" }
        if types.contains(.theoretical) { return "Teoria" }
        return "nie wybrano"
    }

    static func hours(_ from: Int, _ to: Int) -> String { from == 0 && to == 24 ? "cały dzień" : "\(from):00 – \(to):00" }

    static let categoryNames = [
        "A": "motocykl", "A1": "lekki motocykl", "A2": "motocykl średniej mocy", "AM": "motorower",
        "B": "samochód osobowy", "B1": "czterokołowiec", "B+E": "samochód z przyczepą",
        "C": "samochód ciężarowy", "C1": "lekki samochód ciężarowy", "C+E": "ciężarowy z przyczepą",
        "C1+E": "lekki ciężarowy z przyczepą", "D": "autobus", "D1": "mały autobus",
        "D+E": "autobus z przyczepą", "D1+E": "mały autobus z przyczepą", "T": "ciągnik rolniczy", "PT": "tramwaj",
    ]

    static func categoryName(_ code: String) -> String { categoryNames[code] ?? code }
}

// MARK: - Where and when

/// Row: icon badge, title, value on the right, chevron.
struct ValueRow: View {
    let icon: String
    let title: String
    let value: String
    var warn = false

    var body: some View {
        HStack(spacing: 12) {
            IconBadge(systemName: icon, color: Theme.blue, size: 32)
            Text(title).font(.body.weight(.medium)).foregroundStyle(.primary)
            Spacer(minLength: 8)
            Text(value)
                .font(.subheadline)
                .foregroundStyle(warn ? Theme.orange : .secondary)
                .multilineTextAlignment(.trailing)
                .lineLimit(3)
            Image(systemName: "chevron.right").font(.caption.weight(.bold)).foregroundStyle(.tertiary)
        }
        .padding(.vertical, 11)
        .contentShape(Rectangle())
    }
}

private enum EditSheet: String, Identifiable {
    case currentDate, startDate, hours, pkk
    var id: String { rawValue }
}

struct WhereWhenCard: View {
    @EnvironmentObject private var model: AppModel
    @State private var sheet: EditSheet?

    var body: some View {
        let c = model.state.config ?? AppModel.emptyConfig
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(title: "Gdzie i kiedy")
            VStack(spacing: 0) {
                NavigationLink {
                    CentersPicker(selection: Binding(
                        get: { model.state.config?.organizationIds ?? [] },
                        set: { ids in model.editConfig { $0.organizationIds = ids } }
                    ))
                } label: {
                    ValueRow(icon: "mappin.circle.fill", title: "Ośrodki WORD",
                             value: c.organizationIds.isEmpty ? "Wybierz" : c.organizationIds.map { ConfigSummary.shortName(Catalog.centerName($0)) }.joined(separator: "\n"),
                             warn: c.organizationIds.isEmpty)
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 44)
                Menu {
                    Button("Praktyka (jazda)") { model.editConfig { $0.examTypes = [.practice] } }
                    Button("Teoria") { model.editConfig { $0.examTypes = [.theoretical] } }
                    Button("Teoria i praktyka") { model.editConfig { $0.examTypes = [.theoretical, .practice] } }
                } label: {
                    ValueRow(icon: c.examTypes.contains(.practice) ? "car.fill" : "book.fill", title: "Egzamin", value: ConfigSummary.examLabel(c.examTypes))
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 44)
                Menu {
                    ForEach(Catalog.categories) { cat in
                        Button("\(cat.code) — \(ConfigSummary.categoryName(cat.code))") { model.editConfig { $0.category = cat.id } }
                    }
                } label: {
                    ValueRow(icon: "car.side.fill", title: "Kategoria", value: Catalog.categories.first { $0.id == c.category }?.code ?? "—")
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 44)
                Button { sheet = .currentDate } label: {
                    ValueRow(icon: "calendar.badge.checkmark", title: "Mój obecny termin", value: c.currentSlotDate?.display ?? "nie mam")
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 44)
                Button { sheet = .startDate } label: {
                    ValueRow(icon: "calendar", title: "Szukaj od", value: c.searchStartDate?.display ?? "jak najwcześniej")
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 44)
                Button { sheet = .hours } label: {
                    ValueRow(icon: "clock.fill", title: "Godziny", value: ConfigSummary.hours(c.earliestHour, c.latestHour))
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 44)
                Button { sheet = .pkk } label: {
                    ValueRow(icon: "person.text.rectangle.fill", title: "Numer PKK", value: c.profileNumber.isEmpty ? "Uzupełnij" : c.profileNumber, warn: c.profileNumber.isEmpty)
                }
                .buttonStyle(.plain)
            }
            .card(padding: 12)
        }
        .sheet(item: $sheet) { which in
            switch which {
            case .currentDate:
                DateSheet(title: "Obecny termin egzaminu", clearLabel: "Nie mam terminu", value: c.currentSlotDate) { d in
                    model.editConfig { $0.currentSlotDate = d }
                }
            case .startDate:
                DateSheet(title: "Szukaj od dnia", clearLabel: "Jak najwcześniej", value: c.searchStartDate) { d in
                    model.editConfig { $0.searchStartDate = d }
                }
            case .hours:
                HoursSheet(from: c.earliestHour, to: c.latestHour) { from, to in
                    model.editConfig { $0.earliestHour = from; $0.latestHour = to }
                }
            case .pkk:
                PkkSheet(value: c.profileNumber) { pkk, category in
                    model.editConfig { $0.profileNumber = pkk; if let category { $0.category = category } }
                }
            }
        }
    }
}

struct DateSheet: View {
    let title: String
    let clearLabel: String
    let value: LocalDay?
    let onPick: (LocalDay?) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var date = Date()

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                DatePicker("", selection: $date, in: LocalDay.today().adding(days: Api.searchStartMinDaysAhead).date()..., displayedComponents: .date)
                    .datePickerStyle(.graphical)
                    .environment(\.locale, Locale(identifier: "pl_PL"))
                Button(clearLabel) { onPick(nil); dismiss() }
                    .font(.body.weight(.semibold))
                Spacer()
            }
            .padding()
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Anuluj") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Zapisz") { onPick(LocalDay(date: date)); dismiss() } }
            }
            .onAppear { if let value { date = value.date() } }
        }
        .presentationDetents([.large])
    }
}

struct HoursSheet: View {
    @State var from: Int
    @State var to: Int
    let onPick: (Int, Int) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Button("Cały dzień") { onPick(0, 24); dismiss() }
                    Button("Rano (6–12)") { onPick(6, 12); dismiss() }
                    Button("Po południu (12–18)") { onPick(12, 18); dismiss() }
                } header: { Text("Szybki wybór") }
                Section {
                    Stepper("Od \(from):00", value: $from, in: 0...23)
                    Stepper("Do \(to):00", value: $to, in: 1...24)
                } header: { Text("Własne godziny") } footer: {
                    if from >= to { Text("Godzina „od” musi być wcześniejsza niż „do”.").foregroundStyle(Theme.red) }
                }
            }
            .navigationTitle("Godziny egzaminu")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Anuluj") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Zapisz") { onPick(from, to); dismiss() }.disabled(from >= to)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

struct PkkSheet: View {
    @State var value: String
    let onPick: (String, Int?) -> Void
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var fetching = false
    @State private var message: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("20 cyfr", text: $value)
                        .keyboardType(.numberPad)
                        .font(.body.monospacedDigit())
                } footer: {
                    Text("Profilowy Kandydata na Kierowcę — znajdziesz go na info-kierowca.pl albo u instruktora.")
                }
                Section {
                    Button {
                        Task { await fetch() }
                    } label: {
                        HStack {
                            Label("Pobierz z konta info-kierowca.pl", systemImage: "arrow.down.circle.fill")
                            Spacer()
                            if fetching { ProgressView() }
                        }
                    }
                    .disabled(!model.hasSession || fetching)
                } footer: {
                    if let message { Text(message).foregroundStyle(Theme.red) }
                    else if !model.hasSession { Text("Najpierw połącz konto info-kierowca.pl (zakładka Konto).") }
                }
            }
            .navigationTitle("Numer PKK")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Anuluj") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Zapisz") { onPick(value.filter(\.isNumber), nil); dismiss() }
                }
            }
        }
        .presentationDetents([.medium])
    }

    private func fetch() async {
        fetching = true
        defer { fetching = false }
        guard let profile = await PkkFetcher.fetch() else {
            message = "Nie udało się pobrać numeru PKK (\(PkkFetcher.lastProblem)). Wpisz go ręcznie — jest na info-kierowca.pl w zakładce z profilem kandydata."
            return
        }
        onPick(profile.pkkNumber, StaticData.categoryId(forName: profile.categoryName, in: Catalog.categories))
        dismiss()
    }
}

enum PkkFetcher {
    /// What went wrong with the last fetch, for the PKK sheet.
    @MainActor static var lastProblem = ""

    /// PKK number and category from the info-kierowca.pl account (needs a session).
    @MainActor
    static func fetch() async -> PkkProfile? { await fetchAll().first }

    /// All PKK profiles of the account. Tries twice: right after logging in the
    /// endpoint sometimes is not ready yet. Logs why nothing was found (status and
    /// field names only, never values).
    @MainActor
    static func fetchAll() async -> [PkkProfile] {
        if AppModel.shared.isDemo { return [PkkProfile(pkkNumber: "00000000000000000000", categoryName: "B")] }
        var problem = ""
        for attempt in 0..<2 {
            if attempt > 0 { try? await Task.sleep(nanoseconds: 2_000_000_000) }
            let result = await HTTP.request(Api.pkkProfilesURL)
            if result.status == 200 {
                let profiles = StaticData.pkkProfiles(result.data)
                if !profiles.isEmpty {
                    lastProblem = ""
                    return profiles
                }
                problem = "brak numeru w odpowiedzi \(StaticData.jsonShape(result.data))"
            } else {
                problem = result.status.map { "HTTP \($0)" } ?? "brak połączenia"
            }
        }
        lastProblem = problem
        AppModel.shared.log("Numer PKK: nie udało się pobrać (\(problem))")
        return []
    }
}

// MARK: - To do

private struct TodoCard: View {
    @EnvironmentObject private var model: AppModel

    private struct Item: Identifiable {
        let id: String
        let icon: String
        let color: Color
        let title: String
        let detail: String
        let action: () -> Void
    }

    private var items: [Item] {
        var list: [Item] = []
        let openSettings = {
            if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
        }
        if !model.hasSession {
            list.append(Item(id: "login", icon: "person.badge.key.fill", color: Theme.orange, title: "Połącz info-kierowca.pl",
                             detail: "Zaloguj się przez login.gov.pl — bez tego radar nie szuka",
                             action: { model.sheet = .login(auto: Keychain.hasCredentials) }))
        }
        if model.isDemo { return list }
        if !model.notificationsAllowed {
            list.append(Item(id: "notify", icon: "bell.badge.fill", color: Theme.blue, title: "Włącz powiadomienia",
                             detail: "Inaczej nie dowiesz się o wolnym terminie", action: openSettings))
        }
        if UIApplication.shared.backgroundRefreshStatus != .available {
            list.append(Item(id: "bg", icon: "arrow.triangle.2.circlepath", color: Theme.blue, title: "Odświeżanie w tle",
                             detail: "Włącz je dla aplikacji w Ustawieniach iPhone'a", action: openSettings))
        }
        return list
    }

    var body: some View {
        let list = items
        if !list.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Do zrobienia")
                VStack(spacing: 0) {
                    ForEach(Array(list.enumerated()), id: \.element.id) { index, item in
                        Button(action: item.action) {
                            HStack(spacing: 14) {
                                IconBadge(systemName: item.icon, color: item.color, size: 34)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(item.title).font(.subheadline.weight(.semibold)).foregroundStyle(.primary)
                                    Text(item.detail).font(.caption).foregroundStyle(.secondary).multilineTextAlignment(.leading)
                                }
                                Spacer()
                                Image(systemName: "chevron.right").font(.caption.weight(.bold)).foregroundStyle(.tertiary)
                            }
                            .padding(.vertical, 11)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        if index < list.count - 1 { Divider().padding(.leading, 48) }
                    }
                }
                .card(padding: 14)
            }
        }
    }
}

// MARK: - Terminy

private struct SlotsTab: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        Page(title: "Terminy", subtitle: ConfigSummary.text(model.state.config)) {
            if let best = model.bestSlot { BestSlotCard(slot: best) } else { NoBestCard() }
            CaughtSection()
            AvailableSection()
        }
        .refreshable { await model.checkNow() }
    }
}

private struct NoBestCard: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        VStack(spacing: 8) {
            Image(systemName: "dot.radiowaves.left.and.right")
                .font(.system(size: 26, weight: .semibold))
                .foregroundStyle(Theme.blue)
                .frame(width: 60, height: 60)
                .background(Theme.blue.opacity(0.13), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            Text("Jeszcze nic wcześniejszego").font(.headline).padding(.top, 4)
            Text(detail).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            if let last = model.state.lastCheckAt {
                Pill(icon: "clock.fill", text: "Ostatnie sprawdzenie \(Theme.time(last))", tint: Theme.blue).padding(.top, 6)
            }
        }
        .frame(maxWidth: .infinity)
        .card(padding: 22)
    }

    private var detail: String {
        if !model.state.monitoring { return "Włącz radar w zakładce Monitoring — dam znać, gdy pojawi się wcześniejszy termin." }
        if let current = model.state.config?.currentSlotDate {
            return "Szukam terminu przed \(current.display). Gdy go złapię, dostaniesz powiadomienie."
        }
        return "Gdy złapię pasujący termin, dostaniesz powiadomienie."
    }
}

private struct BestSlotCard: View {
    @EnvironmentObject private var model: AppModel
    let slot: Slot

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Pill(icon: "sparkles", text: "NAJBLIŻSZY TERMIN", tint: Theme.green, filled: true)
                Spacer()
                Text(Theme.relative(slot.dateTime.day)).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.green)
            }
            HStack(spacing: 14) {
                DateBadge(day: slot.dateTime.day, highlighted: true)
                VStack(alignment: .leading, spacing: 3) {
                    Text("\(Theme.weekdays[Theme.weekdayIndex(slot.dateTime.day)].capitalized), godz. \(String(format: "%02d:%02d", slot.dateTime.hour, slot.dateTime.minute))")
                        .font(.headline)
                    Text(slot.wordName).font(.subheadline).foregroundStyle(.secondary).lineLimit(2)
                    HStack(spacing: 6) {
                        Pill(icon: slot.examType == .practice ? "car.fill" : "book.fill", text: slot.examType.label, tint: Theme.blue)
                        if let places = slot.places { Pill(icon: "person.2.fill", text: "\(places) wolne", tint: Theme.green) }
                    }
                }
            }
            if let current = model.state.config?.currentSlotDate {
                let gain = Theme.daysFromToday(current) - Theme.daysFromToday(slot.dateTime.day)
                if gain > 0 {
                    Text("\(gain) dni wcześniej niż Twój obecny termin (\(current.display))")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Theme.green)
                }
            }
            Button {
                model.sheet = .reservation
            } label: {
                Label("Zarezerwuj na info-kierowca.pl", systemImage: "arrow.up.right")
                    .font(.headline)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 13)
                    .foregroundStyle(.white)
                    .background(LinearGradient(colors: [Theme.green, Theme.teal], startPoint: .leading, endPoint: .trailing), in: Capsule())
            }
            .buttonStyle(PressableStyle())
        }
        .card(padding: 18)
        .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(Theme.green.opacity(0.35), lineWidth: 1.5))
    }
}

private struct CaughtSection: View {
    @EnvironmentObject private var model: AppModel

    private func when(_ date: Date) -> String {
        let cal = Calendar.current
        if cal.isDateInToday(date) { return "dziś \(Theme.time(date))" }
        if cal.isDateInYesterday(date) { return "wczoraj \(Theme.time(date))" }
        let f = DateFormatter()
        f.dateFormat = "dd.MM HH:mm"
        return f.string(from: date)
    }

    var body: some View {
        let caught = model.state.caught ?? []
        let available = Set(model.state.hits.map(\.signature))
        let shown = Array(caught.prefix(8))
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(title: "Ostatnio złapane", trailing: caught.isEmpty ? nil : (caught.count > 8 ? "8 z \(caught.count)" : "\(caught.count)"))
            if caught.isEmpty {
                Text("Tu zobaczysz każdy wcześniejszy termin, który radar złapał — także te, które ktoś już zajął.")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, 4)
            } else {
                VStack(spacing: 0) {
                    ForEach(Array(shown.enumerated()), id: \.element.id) { index, item in
                        let free = available.contains(item.slot.signature)
                        let tint = free ? Theme.green : Theme.slateLight
                        let d = item.slot.dateTime
                        Button {
                            if free { model.sheet = .reservation }
                        } label: {
                            HStack(spacing: 12) {
                                VStack(spacing: 0) {
                                    Text("\(d.day.day)").font(.system(size: 17, weight: .bold, design: .rounded))
                                    Text(Theme.months[d.day.month - 1]).font(.system(size: 10, weight: .heavy))
                                }
                                .foregroundStyle(tint)
                                .frame(width: 46, height: 46)
                                .background(tint.opacity(0.13), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("\(Theme.weekdaysShort[Theme.weekdayIndex(d.day)]) \(String(format: "%02d:%02d", d.hour, d.minute)) · \(item.slot.shortWordName)")
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(.primary)
                                        .lineLimit(1)
                                    Text("\(item.slot.examType.label) · złapano \(when(item.foundAt))")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                Spacer(minLength: 4)
                                Pill(icon: nil, text: free ? "wolny" : "zajęty", tint: tint, filled: free)
                            }
                            .padding(.vertical, 10)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .disabled(!free)
                        if index < shown.count - 1 { Divider().padding(.leading, 58) }
                    }
                }
                .card(padding: 14)
                Text("Wolne terminy szybko znikają — rezerwuj od razu po powiadomieniu.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, 6)
            }
        }
    }
}

private struct AvailableSection: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        let hits = Array(model.state.hits.prefix(20))
        if !hits.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Wszystkie wolne", trailing: "\(model.state.hits.count)")
                VStack(spacing: 0) {
                    ForEach(Array(hits.enumerated()), id: \.element.id) { index, slot in
                        let better = slot.isBetter(than: model.state.config?.currentSlotDate)
                        Button { model.sheet = .reservation } label: {
                            HStack(spacing: 12) {
                                DateBadge(day: slot.dateTime.day, highlighted: better)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("\(Theme.weekdaysShort[Theme.weekdayIndex(slot.dateTime.day)]) \(String(format: "%02d:%02d", slot.dateTime.hour, slot.dateTime.minute)) · \(slot.examType.label)")
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(.primary)
                                    Text(slot.shortWordName + (slot.places.map { " · miejsc: \($0)" } ?? ""))
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .lineLimit(1)
                                }
                                Spacer(minLength: 4)
                                Text(Theme.relative(slot.dateTime.day))
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(better ? Theme.green : .secondary)
                            }
                            .padding(.vertical, 8)
                            .contentShape(Rectangle())
                            .opacity(better ? 1 : 0.75)
                        }
                        .buttonStyle(.plain)
                        if index < hits.count - 1 { Divider().padding(.leading, 66) }
                    }
                }
                .card(padding: 14)
            }
        }
    }
}

// MARK: - Shared

struct DemoBanner: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "play.rectangle.fill").foregroundStyle(Theme.indigo)
            Text("Tryb demonstracyjny — przykładowe dane").font(.footnote.weight(.semibold))
            Spacer()
            Button("Zakończ") { model.disableDemo() }.font(.footnote.weight(.bold))
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(Theme.indigo.opacity(0.12), in: Capsule())
    }
}
