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
        Page(title: "Monitoring", subtitle: ConfigSummary.text(model.state.config)) {
            StatusCard()
            if let best = model.bestSlot { FoundBanner(slot: best) }
            if !model.hasAccess { AccessCard(compact: true) }
            TodoCard()
            WhereWhenCard()
            Text("Radar sprawdza co \((model.state.config?.effectivePollInterval ?? Api.defaultPollInterval) / 60) min — tyle pozwala info-kierowca.pl bez blokady. W tle iOS sam decyduje, kiedy wybudzić aplikację.")
                .font(.caption)
                .foregroundStyle(.secondary)
                .padding(.horizontal, 6)
        }
        .refreshable { await model.checkNow() }
    }
}

private enum Mood { case watching, attention, idle }

/// Radar status: live radar tile, one line of state, countdown bar, one action.
private struct StatusCard: View {
    @EnvironmentObject private var model: AppModel

    private var mood: Mood {
        guard model.state.monitoring else { return .idle }
        switch model.state.outcome {
        case .noSession, .authExpired, .setupIncomplete, .unexpected, .networkError: return .attention
        default: return .watching
        }
    }

    private var tile: [Color] {
        switch mood {
        case .watching: return [Theme.blue, Theme.indigo]
        case .attention: return [Theme.orange, Theme.red]
        case .idle: return [Theme.slateLight, Theme.slate]
        }
    }

    private var chip: (String, Color) {
        switch mood {
        case .watching: return (model.checking ? "Sprawdzam…" : "Aktywny", Theme.green)
        case .attention: return ("Wymaga uwagi", Theme.orange)
        case .idle: return ("Wyłączony", Theme.slateLight)
        }
    }

    private var headline: String {
        switch mood {
        case .watching: return "Szukam wcześniejszego terminu"
        case .attention: return model.state.outcome?.label ?? "Wymaga uwagi"
        case .idle: return "Radar jest wyłączony"
        }
    }

    private var detail: String {
        switch mood {
        case .watching: return "Dam znać powiadomieniem, gdy coś złapię."
        case .attention: return model.state.message.isEmpty ? "Sprawdź połączenie z info-kierowca.pl." : model.state.message
        case .idle:
            return model.state.lastCheckAt.map { "Ostatnie sprawdzenie o \(Theme.time($0))." }
                ?? "Włącz go, a poszukam wcześniejszego terminu."
        }
    }

    private var interval: Double { Double(model.state.config?.effectivePollInterval ?? Api.defaultPollInterval) }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 16) {
                RadarView(running: mood == .watching, blips: blips)
                    .frame(width: 70, height: 70)
                    .padding(9)
                    .background(LinearGradient(colors: tile, startPoint: .topLeading, endPoint: .bottomTrailing),
                                in: RoundedRectangle(cornerRadius: 22, style: .continuous))
                VStack(alignment: .leading, spacing: 5) {
                    HStack(spacing: 6) {
                        Circle().fill(chip.1).frame(width: 8, height: 8)
                        Text(chip.0).font(.caption.weight(.bold)).foregroundStyle(chip.1)
                    }
                    Text(headline).font(.headline).fixedSize(horizontal: false, vertical: true)
                    Text(detail).font(.subheadline).foregroundStyle(.secondary).lineLimit(3)
                }
                Spacer(minLength: 0)
            }
            if mood == .watching {
                TimelineView(.periodic(from: .now, by: 1)) { context in
                    countdown(context.date)
                }
            }
            actions
        }
        .card(padding: 18)
    }

    @ViewBuilder private func countdown(_ now: Date) -> some View {
        let left = max(0, model.state.nextCheckAt.map { $0.timeIntervalSince(now) } ?? 0)
        let progress = model.checking ? 1 : min(1, max(0, 1 - left / interval))
        VStack(spacing: 7) {
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule().fill(Theme.cardAlt)
                    Capsule()
                        .fill(LinearGradient(colors: [Theme.blue, Theme.indigo], startPoint: .leading, endPoint: .trailing))
                        .frame(width: max(6, geo.size.width * progress))
                }
            }
            .frame(height: 6)
            HStack {
                Text(model.checking ? "Sprawdzam teraz…"
                     : left > 0 ? String(format: "Następne sprawdzenie za %d:%02d", Int(left) / 60, Int(left) % 60)
                     : "Sprawdzam za chwilę…")
                Spacer()
                if let last = model.state.lastCheckAt { Text("ostatnie \(Theme.time(last))") }
            }
            .font(.caption.weight(.medium).monospacedDigit())
            .foregroundStyle(.secondary)
        }
    }

    @ViewBuilder private var actions: some View {
        let problems = model.state.config?.problems() ?? ["Uzupełnij ustawienia"]
        switch mood {
        case .idle:
            Button { model.startMonitoring() } label: {
                Label("Włącz radar", systemImage: "play.fill").primaryButton(enabled: problems.isEmpty)
            }
            .buttonStyle(PressableStyle())
            .disabled(!problems.isEmpty)
            if let first = problems.first {
                Label(first, systemImage: "exclamationmark.circle.fill")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(Theme.orange)
            }
        case .watching:
            Button { model.stopMonitoring() } label: {
                Label("Zatrzymaj radar", systemImage: "stop.fill").secondaryButton()
            }
            .buttonStyle(PressableStyle())
        case .attention:
            HStack(spacing: 10) {
                Button { model.stopMonitoring() } label: {
                    Text("Zatrzymaj").secondaryButton()
                }
                .buttonStyle(PressableStyle())
                if !model.hasSession {
                    Button { model.sheet = .login(auto: Keychain.hasCredentials) } label: {
                        Text("Zaloguj ponownie").primaryButton()
                    }
                    .buttonStyle(PressableStyle())
                } else {
                    Button { Task { await model.checkNow() } } label: {
                        Text("Spróbuj teraz").primaryButton()
                    }
                    .buttonStyle(PressableStyle())
                    .disabled(model.checking)
                }
            }
        }
    }

    private var blips: [CGPoint] {
        (model.state.caught ?? []).prefix(4).map { c in
            let h = UInt32(truncatingIfNeeded: c.slot.signature.hashValue)
            let angle = Double(h % 360) * .pi / 180
            let dist = 0.35 + Double((h >> 16) & 0xFF) / 255 * 0.5
            return CGPoint(x: cos(angle) * dist, y: sin(angle) * dist)
        }
    }
}

/// "Złapano termin" strip on the Monitoring tab; opens Terminy.
private struct FoundBanner: View {
    @EnvironmentObject private var model: AppModel
    let slot: Slot

    var body: some View {
        Button { model.tab = "terminy" } label: {
            HStack(spacing: 14) {
                Image(systemName: "sparkles")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(.white)
                    .frame(width: 42, height: 42)
                    .background(Theme.green, in: RoundedRectangle(cornerRadius: 13, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text("Złapałem wcześniejszy termin").font(.subheadline.weight(.bold)).foregroundStyle(Theme.green)
                    Text("\(SlotText.title(slot)) · \(slot.shortWordName)")
                        .font(.subheadline)
                        .foregroundStyle(.primary)
                        .lineLimit(1)
                }
                Spacer(minLength: 4)
                Image(systemName: "chevron.right").font(.footnote.weight(.bold)).foregroundStyle(Theme.green)
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.green.opacity(0.12), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
    }
}

/// The logo's radar, alive: rings, the "L" axes, a rotating sweep, mint blips.
struct RadarView: View {
    let running: Bool
    let blips: [CGPoint]

    var body: some View {
        TimelineView(.animation(paused: !running)) { context in
            Canvas { ctx, size in
                let r = min(size.width, size.height) / 2 - 1
                let c = CGPoint(x: size.width / 2, y: size.height / 2)
                for i in 1...3 {
                    let rr = r * CGFloat(i) / 3
                    ctx.stroke(Path(ellipseIn: CGRect(x: c.x - rr, y: c.y - rr, width: rr * 2, height: rr * 2)),
                               with: .color(.white.opacity(0.25)), lineWidth: 1.2)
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
                        .init(color: Theme.mint.opacity(0.6), location: 1),
                    ])
                    sweep.fill(Path(ellipseIn: CGRect(x: -r, y: -r, width: r * 2, height: r * 2)),
                               with: .conicGradient(gradient, center: .zero, angle: .zero))
                }
                var axes = Path()
                axes.move(to: CGPoint(x: c.x - r * 0.55, y: c.y - r * 0.62))
                axes.addLine(to: CGPoint(x: c.x - r * 0.55, y: c.y + r * 0.5))
                axes.addLine(to: CGPoint(x: c.x + r * 0.62, y: c.y + r * 0.5))
                ctx.stroke(axes, with: .color(.white.opacity(0.9)),
                           style: StrokeStyle(lineWidth: max(2.5, r * 0.07), lineCap: .round, lineJoin: .round))
                let outer = max(5, r * 0.11), inner = max(2.5, r * 0.055)
                for b in blips {
                    let p = CGPoint(x: c.x + b.x * r, y: c.y + b.y * r)
                    ctx.fill(Path(ellipseIn: CGRect(x: p.x - outer, y: p.y - outer, width: outer * 2, height: outer * 2)), with: .color(Theme.mint.opacity(0.3)))
                    ctx.fill(Path(ellipseIn: CGRect(x: p.x - inner, y: p.y - inner, width: inner * 2, height: inner * 2)), with: .color(Theme.mint))
                }
            }
        }
    }
}

/// Short Polish texts for a slot.
enum SlotText {
    static func clock(_ slot: Slot) -> String { String(format: "%02d:%02d", slot.dateTime.hour, slot.dateTime.minute) }

    /// "nd. 20 gru, 10:20"
    static func title(_ slot: Slot) -> String {
        let d = slot.dateTime.day
        return "\(Theme.weekdaysShort[Theme.weekdayIndex(d)]) \(d.day) \(Theme.months[d.month - 1].lowercased()), \(clock(slot))"
    }

    /// "1 miejsce", "3 miejsca", "5 miejsc"
    static func places(_ n: Int) -> String {
        let last = n % 10, lastTwo = n % 100
        if n == 1 { return "1 miejsce" }
        if (2...4).contains(last) && !(12...14).contains(lastTwo) { return "\(n) miejsca" }
        return "\(n) miejsc"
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

/// Row: soft icon, small title with the value under it, chevron.
struct ValueRow: View {
    let icon: String
    let title: String
    let value: String
    var warn = false

    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: icon)
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(warn ? Theme.orange : Theme.blue)
                .frame(width: 38, height: 38)
                .background((warn ? Theme.orange : Theme.blue).opacity(0.12), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(.caption).foregroundStyle(.secondary)
                Text(value)
                    .font(.body.weight(.semibold))
                    .foregroundStyle(warn ? Theme.orange : .primary)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)
            }
            Spacer(minLength: 8)
            Image(systemName: "chevron.right").font(.caption.weight(.bold)).foregroundStyle(.tertiary)
        }
        .padding(.vertical, 9)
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
                             value: c.organizationIds.isEmpty ? "Wybierz" : c.organizationIds.map { ConfigSummary.shortName(Catalog.centerName($0)) }.joined(separator: ", "),
                             warn: c.organizationIds.isEmpty)
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 52)
                Menu {
                    Button("Praktyka (jazda)") { model.editConfig { $0.examTypes = [.practice] } }
                    Button("Teoria") { model.editConfig { $0.examTypes = [.theoretical] } }
                    Button("Teoria i praktyka") { model.editConfig { $0.examTypes = [.theoretical, .practice] } }
                } label: {
                    ValueRow(icon: c.examTypes.contains(.practice) ? "car.fill" : "book.fill", title: "Egzamin", value: ConfigSummary.examLabel(c.examTypes))
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 52)
                Menu {
                    ForEach(Catalog.categories) { cat in
                        Button("\(cat.code) — \(ConfigSummary.categoryName(cat.code))") { model.editConfig { $0.category = cat.id } }
                    }
                } label: {
                    ValueRow(icon: "car.side.fill", title: "Kategoria", value: Catalog.categories.first { $0.id == c.category }?.code ?? "—")
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 52)
                Button { sheet = .currentDate } label: {
                    ValueRow(icon: "calendar.badge.checkmark", title: "Mój obecny termin", value: c.currentSlotDate?.display ?? "nie mam")
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 52)
                Button { sheet = .startDate } label: {
                    ValueRow(icon: "calendar", title: "Szukaj od", value: c.searchStartDate?.display ?? "jak najwcześniej")
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 52)
                Button { sheet = .hours } label: {
                    ValueRow(icon: "clock.fill", title: "Godziny", value: ConfigSummary.hours(c.earliestHour, c.latestHour))
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 52)
                Button { sheet = .pkk } label: {
                    ValueRow(icon: "person.text.rectangle.fill", title: "Numer PKK", value: c.profileNumber.isEmpty ? "Uzupełnij numer" : c.profileNumber, warn: c.profileNumber.isEmpty)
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

    private var digits: String { value.filter(\.isNumber) }
    private var wrongLength: Bool { !digits.isEmpty && digits.count != Api.pkkLength }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("20 cyfr", text: $value)
                        .keyboardType(.numberPad)
                        .font(.body.monospacedDigit())
                } footer: {
                    if wrongLength {
                        Text("Numer PKK ma \(Api.pkkLength) cyfr — wpisano \(digits.count).").foregroundStyle(Theme.orange)
                    } else {
                        Text("Profil Kandydata na Kierowcę, 20 cyfr — znajdziesz go na info-kierowca.pl albo u instruktora.")
                    }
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
                    Button("Zapisz") { onPick(digits, nil); dismiss() }.disabled(wrongLength)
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

    /// All PKK profiles of the account. Asks directly first; if the server refuses,
    /// asks again from inside the logged-in site, the way the site itself does.
    /// Logs why nothing was found (status, field names and a short, digit-masked
    /// hint from the reply; never numbers).
    @MainActor
    static func fetchAll() async -> [PkkProfile] {
        if AppModel.shared.isDemo { return [PkkProfile(pkkNumber: "00000000000000000000", categoryName: "B")] }
        var problems: [String] = []
        for attempt in 0..<2 {
            if attempt > 0 { try? await Task.sleep(nanoseconds: 1_500_000_000) }
            let result: HTTPResult
            if attempt == 0 { result = await HTTP.request(Api.pkkProfilesURL) } else { result = await PageFetch.get(Api.pkkProfilesURL) }
            let how = attempt == 0 ? "bezpośrednio" : "przez stronę"
            if result.status == 200 {
                let profiles = StaticData.pkkProfiles(result.data)
                if !profiles.isEmpty {
                    lastProblem = ""
                    if attempt > 0 { AppModel.shared.log("Numer PKK pobrany przez stronę info-kierowca.pl") }
                    return profiles
                }
                problems.append("\(how): brak numeru w odpowiedzi \(StaticData.jsonShape(result.data))")
            } else {
                let status = result.status.map { "HTTP \($0)" } ?? "brak połączenia"
                let hint = Self.hint(result.data)
                problems.append("\(how): \(status)" + (hint.isEmpty ? "" : " „\(hint)”"))
            }
        }
        let problem = problems.joined(separator: "; ")
        lastProblem = problem
        AppModel.shared.log("Numer PKK: nie udało się pobrać (\(problem))")
        return []
    }

    /// First words of an error reply, digits masked, so the log says what the server meant.
    private static func hint(_ data: Data) -> String {
        let text = String(decoding: data.prefix(400), as: UTF8.self)
        let masked = String(text.map { $0.isNumber ? "#" : $0 })
        let flat = masked.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespaces)
        return String(flat.prefix(90))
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
        HStack(spacing: 16) {
            Image(systemName: model.state.monitoring ? "dot.radiowaves.left.and.right" : "pause.fill")
                .font(.system(size: 22, weight: .semibold))
                .foregroundStyle(Theme.blue)
                .frame(width: 54, height: 54)
                .background(Theme.blue.opacity(0.12), in: RoundedRectangle(cornerRadius: 17, style: .continuous))
            VStack(alignment: .leading, spacing: 3) {
                Text(model.state.monitoring ? "Jeszcze nic wcześniejszego" : "Radar jest wyłączony").font(.headline)
                Text(detail).font(.subheadline).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            }
        }
        .card(padding: 18)
    }

    private var detail: String {
        if !model.state.monitoring { return "Włącz go w zakładce Monitoring." }
        if let current = model.state.config?.currentSlotDate {
            return "Szukam terminu przed \(current.display). Dam znać powiadomieniem."
        }
        return "Dam znać powiadomieniem, gdy coś złapię."
    }
}

private struct BestSlotCard: View {
    @EnvironmentObject private var model: AppModel
    let slot: Slot

    var body: some View {
        let d = slot.dateTime.day
        VStack(alignment: .leading, spacing: 16) {
            HStack {
                Text("NAJBLIŻSZY WOLNY TERMIN")
                    .font(.caption.weight(.bold))
                    .tracking(0.6)
                    .foregroundStyle(.secondary)
                Spacer()
                Pill(icon: nil, text: Theme.relative(d), tint: Theme.green)
            }
            HStack(spacing: 16) {
                VStack(spacing: 0) {
                    Text("\(d.day)").font(.system(size: 34, weight: .bold, design: .rounded))
                    Text(Theme.months[d.month - 1]).font(.system(size: 12, weight: .heavy)).tracking(0.5)
                }
                .foregroundStyle(Theme.green)
                .frame(width: 74, height: 78)
                .background(Theme.green.opacity(0.12), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                VStack(alignment: .leading, spacing: 5) {
                    Text("\(Theme.weekdays[Theme.weekdayIndex(d)].capitalized), \(SlotText.clock(slot))")
                        .font(.title3.weight(.bold))
                    Label(ConfigSummary.shortName(slot.wordName), systemImage: "mappin.and.ellipse")
                        .lineLimit(1)
                    Label(slot.examType.label + (slot.places.map { " · \(SlotText.places($0))" } ?? ""),
                          systemImage: slot.examType == .practice ? "car.fill" : "book.fill")
                }
                .font(.subheadline)
                .foregroundStyle(.secondary)
            }
            if let current = model.state.config?.currentSlotDate {
                let gain = Theme.daysFromToday(current) - Theme.daysFromToday(d)
                if gain > 0 {
                    Label("\(gain) dni wcześniej niż Twój termin (\(current.display))", systemImage: "arrow.up.forward")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Theme.green)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Theme.green.opacity(0.1), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
            }
            Button { model.sheet = .reservation } label: {
                Label("Zarezerwuj na info-kierowca.pl", systemImage: "arrow.up.right")
                    .font(.body.weight(.bold))
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .foregroundStyle(.white)
                    .background(Theme.green, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
            .buttonStyle(PressableStyle())
        }
        .card(padding: 18)
    }
}

/// One slot in a list: date square, day and time, subtitle, trailing status.
private struct SlotRow: View {
    let slot: Slot
    let subtitle: String
    let trailing: String
    let active: Bool
    var struck = false

    var body: some View {
        let d = slot.dateTime.day
        let tint = active ? Theme.green : Theme.slateLight
        HStack(spacing: 14) {
            VStack(spacing: 0) {
                Text("\(d.day)").font(.system(size: 18, weight: .bold, design: .rounded))
                Text(Theme.months[d.month - 1]).font(.system(size: 10, weight: .heavy))
            }
            .foregroundStyle(tint)
            .frame(width: 46, height: 46)
            .background(tint.opacity(0.12), in: RoundedRectangle(cornerRadius: 13, style: .continuous))
            VStack(alignment: .leading, spacing: 2) {
                Text("\(Theme.weekdays[Theme.weekdayIndex(d)].capitalized), \(SlotText.clock(slot))")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.primary)
                    .strikethrough(struck, color: .secondary)
                Text(subtitle)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            Spacer(minLength: 6)
            Text(trailing)
                .font(.caption.weight(.semibold))
                .foregroundStyle(active ? Theme.green : .secondary)
        }
        .padding(.vertical, 10)
        .contentShape(Rectangle())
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
                        Button {
                            if free { model.sheet = .reservation }
                        } label: {
                            SlotRow(slot: item.slot,
                                    subtitle: "\(item.slot.shortWordName) · złapano \(when(item.foundAt))",
                                    trailing: free ? "wolny" : "zajęty",
                                    active: free, struck: !free)
                        }
                        .buttonStyle(.plain)
                        .disabled(!free)
                        if index < shown.count - 1 { Divider().padding(.leading, 60) }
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
                        Button { model.sheet = .reservation } label: {
                            SlotRow(slot: slot,
                                    subtitle: "\(slot.shortWordName) · \(slot.examType.label)" + (slot.places.map { " · \(SlotText.places($0))" } ?? ""),
                                    trailing: Theme.relative(slot.dateTime.day),
                                    active: slot.isBetter(than: model.state.config?.currentSlotDate))
                        }
                        .buttonStyle(.plain)
                        if index < hits.count - 1 { Divider().padding(.leading, 60) }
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
