import IKCore
import SwiftUI
import UIKit

/// Sign in first, then the first-run setup, then the three tabs.
struct ContentView: View {
    @EnvironmentObject private var model: AppModel
    @ObservedObject private var account = Account.shared

    var body: some View {
        Group {
            if model.clearingAccount {
                ProgressView("Przygotowuję konto…")
            } else if model.screenOverride == "auth" || (Account.configured && account.user == nil && !model.isDemo) {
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
            MonitoringTab()
                .tabItem { Label("Radar", systemImage: "dot.radiowaves.left.and.right") }
                .tag("monitoring")
            SlotsTab()
                .tabItem { Label("Terminy", systemImage: "calendar") }
                .badge(model.bestSlot == nil ? 0 : 1)
                .tag("terminy")
            AccountTab()
                .tabItem { Label("Profil", systemImage: "person.crop.circle") }
                .tag("konto")

        }
    }
}

/// Scrollable tab page on the brand background.
struct Page<Content: View>: View {
    var eyebrow: String? = nil
    let title: String?
    let subtitle: String?
    let content: Content
    @EnvironmentObject private var model: AppModel

    init(eyebrow: String? = nil, title: String?, subtitle: String? = nil, @ViewBuilder content: () -> Content) {
        self.eyebrow = eyebrow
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
                            if let eyebrow {
                                Text(eyebrow.uppercased())
                                    .font(.footnote.weight(.bold))
                                    .tracking(1.2)
                                    .foregroundStyle(Theme.blue)
                            }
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
        Page(title: "Mój radar") {
            NextSlotHero()
            RadarStatusCard()
            RadarFilters()
            if !model.hasAccess { AccessCard(compact: true) } else { AccessRow() }
            TodoCard()
        }
        .refreshable { await model.checkNow() }
    }
}

private enum Mood { case watching, attention, idle }

extension AppModel {
    fileprivate var mood: Mood {
        guard state.monitoring else { return .idle }
        switch state.outcome {
        case .noSession, .authExpired, .setupIncomplete, .unexpected, .networkError: return .attention
        default: return .watching
        }
    }
}

private struct NextSlotHero: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        if let best = model.bestSlot {
            Button { model.tab = "terminy" } label: {
                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        Text("Najbliższy termin").font(.subheadline.weight(.semibold))
                        Spacer()
                        Text(Theme.relative(best.dateTime.day))
                            .font(.footnote.bold())
                            .foregroundStyle(Theme.ink)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(Theme.mint, in: Capsule())
                    }
                    Text(SlotText.big(best))
                        .font(.system(size: 34, weight: .bold, design: .rounded))
                        .minimumScaleFactor(0.7)
                        .lineLimit(1)
                    Text("\(ConfigSummary.shortName(best.wordName)) · \(best.examType.label)")
                        .font(.subheadline)
                    if let days = best.gain(model.state.config?.currentSlotDate) {
                        Text("Możesz zdawać \(Access.daysLabel(days)) wcześniej").font(.subheadline.bold())
                    }
                    Text("Zobacz szczegóły  →").font(.subheadline.bold()).padding(.top, 8)
                }
                .multilineTextAlignment(.leading)
                .foregroundStyle(.white)
                .padding(20)
                .background(LinearGradient(colors: [Theme.blue, Theme.indigo], startPoint: .leading, endPoint: .trailing),
                            in: RoundedRectangle(cornerRadius: 22, style: .continuous))
            }
            .buttonStyle(PressableStyle())
        }
    }
}

private struct RadarFilters: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        let c = model.state.config ?? AppModel.emptyConfig
        VStack(spacing: 0) {
            NavigationLink {
                CentersPicker(selection: Binding(
                    get: { model.state.config?.organizationIds ?? [] },
                    set: { ids in model.editConfig { $0.organizationIds = ids } }
                ))
            } label: {
                ValueRow(icon: "mappin.circle.fill", title: "Ośrodki WORD",
                         value: c.organizationIds.isEmpty ? "Wybierz ośrodki" : c.organizationIds.map { ConfigSummary.shortName(Catalog.centerName($0)) }.joined(separator: ", "))
            }
            Divider().padding(.leading, 52)
            NavigationLink { WhereWhenScreen() } label: {
                ValueRow(icon: "slider.horizontal.3", title: "Filtry egzaminu", value: range(c))
            }
        }
        .buttonStyle(.plain)
        .card(padding: 14)
    }

    private func range(_ c: MonitorConfig) -> String {
        let from = c.searchStartDate.map { "od \($0.display)" } ?? "od zaraz"
        let to = c.currentSlotDate.map { "przed \($0.display)" } ?? "bez limitu"
        let hours = c.earliestHour == 0 && c.latestHour == 24 ? "" : " · \(c.earliestHour)–\(c.latestHour)"
        return "Szukam \(from), \(to)\(hours)"
    }
}

private struct RadarControls: View {
    @Environment(\.dynamicTypeSize) private var typeSize
    @EnvironmentObject private var model: AppModel

    var body: some View {
        let on = model.state.monitoring
        let canStart = model.state.config?.problems().isEmpty ?? false
        let check = Label(model.checking ? "Sprawdzam…" : "Sprawdź", systemImage: "arrow.clockwise")
        let layout = typeSize >= .xxLarge ? AnyLayout(VStackLayout(spacing: 8)) : AnyLayout(HStackLayout(spacing: 8))
        layout {
            if on {
                Button { model.stopMonitoring() } label: { Text("Wstrzymaj").secondaryButton() }
            } else {
                Button { model.startMonitoring() } label: { Text("Włącz").primaryButton(enabled: canStart) }
                    .disabled(!canStart)
            }
            Button { Task { await model.checkNow() } } label: {
                if on { check.primaryButton() } else { check.secondaryButton() }
            }
            .disabled(model.checking)
        }
        .buttonStyle(PressableStyle())
    }
}

/// What is watched and when the next check comes, with a countdown ring.
private struct RadarStatusCard: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        let c = model.state.config ?? AppModel.emptyConfig
        let mood = model.mood
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .center, spacing: 12) {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Monitoring").font(.title3.bold())
                    StatusChip(mood: mood, minutes: c.effectivePollInterval / 60)
                    VStack(alignment: .leading, spacing: 3) {
                        Text("Kat. \(Catalog.categories.first { $0.id == c.category }?.code ?? "—") · \(ConfigSummary.examLabel(c.examTypes))")
                    }
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
                CountdownRing(mood: mood)
            }
            if model.state.outcome == .rateLimited, model.state.rateLimitUntil > Date().timeIntervalSince1970 {
                TimelineView(.periodic(from: .now, by: 1)) { ctx in
                    let left = max(0, Int(model.state.rateLimitUntil - ctx.date.timeIntervalSince1970))
                    Label("info-kierowca.pl wstrzymał wyszukiwanie — wróci za \(left / 60):\(String(format: "%02d", left % 60))",
                          systemImage: "hourglass")
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(Theme.amber)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(Theme.amber.opacity(0.12), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
            }
            if mood == .attention {
                VStack(alignment: .leading, spacing: 10) {
                    Label(model.state.message.isEmpty ? (model.state.outcome?.label ?? "Wymaga uwagi") : model.state.message,
                          systemImage: "exclamationmark.triangle.fill")
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(Theme.orange)
                        .fixedSize(horizontal: false, vertical: true)
                    if !model.hasSession {
                        Button { model.sheet = .login(auto: Keychain.hasCredentials) } label: {
                            Text("Zaloguj ponownie").primaryButton()
                        }
                        .buttonStyle(PressableStyle())
                    }
                }
            } else if mood == .idle, let first = model.state.config?.problems().first ?? (model.state.config == nil ? "Uzupełnij ustawienia" : nil) {
                NavigationLink { WhereWhenScreen() } label: {
                    Label(first, systemImage: "exclamationmark.circle.fill")
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(Theme.orange)
                }
            }
            RadarControls()
        }
        .card(padding: 20)
    }

}

private struct StatusChip: View {
    let mood: Mood
    let minutes: Int

    private var text: String {
        switch mood {
        case .watching: return "Aktywny · co \(minutes) min"
        case .attention: return "Wymaga uwagi"
        case .idle: return "Wyłączony"
        }
    }

    private var color: Color {
        switch mood {
        case .watching: return Theme.green
        case .attention: return Theme.orange
        case .idle: return Theme.slateLight
        }
    }

    var body: some View {
        HStack(spacing: 7) {
            Circle().fill(color).frame(width: 8, height: 8)
                .overlay(Circle().stroke(color.opacity(0.35), lineWidth: 4))
            Text(text).font(.footnote.weight(.semibold))
        }
        .padding(.horizontal, 11)
        .padding(.vertical, 6)
        .background(color.opacity(0.12), in: Capsule())
    }
}

/// Ring filling up until the next check; the time left in the middle.
private struct CountdownRing: View {
    @EnvironmentObject private var model: AppModel
    let mood: Mood

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            let interval = Double(model.state.config?.effectivePollInterval ?? Api.defaultPollInterval)
            let left = max(0, model.state.nextCheckAt.map { $0.timeIntervalSince(context.date) } ?? 0)
            let progress = mood == .watching ? (model.checking ? 1 : min(1, max(0.02, 1 - left / interval))) : 0
            ZStack {
                Circle().stroke(Theme.cardAlt, lineWidth: 10)
                Circle()
                    .trim(from: 0, to: progress)
                    .stroke(AngularGradient(colors: [Theme.blue, Theme.indigo, Theme.mint, Theme.blue], center: .center),
                            style: StrokeStyle(lineWidth: 10, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                VStack(spacing: 0) {
                    switch mood {
                    case .watching:
                        Text(model.checking ? "…" : String(format: "%d:%02d", Int(left) / 60, Int(left) % 60))
                            .font(.system(size: 24, weight: .heavy, design: .rounded))
                            .monospacedDigit()
                        Text(model.checking ? "sprawdzam" : "do sprawdz.").font(.caption2).foregroundStyle(.secondary)
                    case .attention:
                        Image(systemName: "exclamationmark").font(.system(size: 26, weight: .heavy)).foregroundStyle(Theme.orange)
                    case .idle:
                        Image(systemName: "pause.fill").font(.system(size: 22, weight: .bold)).foregroundStyle(.secondary)
                    }
                }
            }
            .frame(width: 88, height: 88)
        }
    }
}

/// "Dostęp · aktywny do …" row, opens Konto.
private struct AccessRow: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        if Billing.configured || model.isDemo {
            Button { model.tab = "konto" } label: {
                HStack(spacing: 14) {
                    Image(systemName: "checkmark.seal.fill")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundStyle(Theme.blue)
                        .frame(width: 46, height: 46)
                        .background(Theme.blue.opacity(0.12), in: Circle())
                    VStack(alignment: .leading, spacing: 2) {
                        Text(model.accessEnd == model.trialEnd && !model.isDemo ? "7 dni gratis" : "Dostęp do radaru").font(.headline).foregroundStyle(.primary)
                        Text(model.accessEnd.map { "aktywny do \(Theme.day($0))" } ?? "aktywny")
                            .font(.subheadline).foregroundStyle(.secondary)
                    }
                    Spacer()
                    Image(systemName: "chevron.right").font(.footnote.weight(.bold)).foregroundStyle(.tertiary)
                }
                .card(padding: 14)
            }
            .buttonStyle(PressableStyle())
        }
    }
}

/// "Gdzie i kiedy" as its own screen (from Filtry egzaminu).
struct WhereWhenScreen: View {
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                WhereWhenCard()
                Text("Zmiany zapisują się od razu i obowiązują od następnego sprawdzenia.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, 6)
            }
            .padding(16)
        }
        .background(Theme.background.ignoresSafeArea())
        .navigationTitle("Gdzie i kiedy")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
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

    /// "12 sty · 13:15"
    static func big(_ slot: Slot) -> String {
        let d = slot.dateTime.day
        return "\(d.day) \(Theme.months[d.month - 1].lowercased()) · \(clock(slot))"
    }

    /// "śr. 30 grudnia, 08:50"
    static func longDay(_ slot: Slot) -> String {
        let d = slot.dateTime.day
        return "\(Theme.weekdaysShort[Theme.weekdayIndex(d)]) \(d.day) \(Theme.monthsLong[d.month - 1]), \(clock(slot))"
    }

    private static func plural(_ n: Int, _ one: String, _ few: String, _ many: String) -> String {
        if n == 1 { return "1 \(one)" }
        if (2...4).contains(n % 10) && !(12...14).contains(n % 100) { return "\(n) \(few)" }
        return "\(n) \(many)"
    }

    static func centers(_ n: Int) -> String { n == 0 ? "Brak ośrodków" : plural(n, "ośrodek", "ośrodki", "ośrodków") }
    static func inCenters(_ n: Int) -> String { n == 1 ? "1 ośrodku" : "\(n) ośrodkach" }
    static func slots(_ n: Int) -> String { plural(n, "termin", "terminy", "terminów") }

    /// "przed chwilą", "5 min temu", "o 14:29"
    static func ago(_ date: Date, now: Date) -> String {
        let m = Int(now.timeIntervalSince(date) / 60)
        if m < 1 { return "przed chwilą" }
        if m < 60 { return "\(m) min temu" }
        return "o \(Theme.time(date))"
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
                    else if !model.hasSession { Text("Najpierw połącz konto info-kierowca.pl (zakładka Profil).") }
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
        Page(title: "Terminy") {
            CheckedLine()
            if let best = model.bestSlot { BestSlotHero(slot: best) } else { NoBestCard() }
            AvailableSection()
            CaughtSection()
        }
        .refreshable { await model.checkNow() }
    }
}

/// "● 3 terminy w 2 ośrodkach · sprawdzono 2 min temu"
private struct CheckedLine: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { context in
            let hits = model.available
            let centers = Set(hits.map(\.wordId)).count
            let found = hits.isEmpty ? "Brak wolnych terminów" : "\(SlotText.slots(hits.count)) w \(SlotText.inCenters(centers))"
            let checked = model.state.lastCheckAt.map { " · sprawdzono \(SlotText.ago($0, now: context.date))" } ?? ""
            HStack(spacing: 8) {
                Circle().fill(model.state.monitoring && model.confirmed ? Theme.green : Theme.slateLight).frame(width: 8, height: 8)
                if model.confirmed {
                    Text(found + checked).font(.subheadline).foregroundStyle(.secondary)
                } else {
                    Text(model.state.outcome?.label ?? "Czekam na sprawdzenie")
                        .font(.subheadline).foregroundStyle(.secondary)
                }
            }
            .padding(.horizontal, 4)
            .padding(.top, -6)
        }
    }
}

private struct NoBestCard: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label("Najbliższy wolny termin", systemImage: "scope")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(.secondary)
            Text(!model.state.monitoring ? "Radar stoi" : (model.confirmed ? "Jeszcze nic" : "Brak aktualnych danych"))
                .font(.system(size: 34, weight: .heavy, design: .rounded))
            Text(detail).font(.subheadline).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            if !model.state.monitoring {
                Button { model.tab = "monitoring" } label: { Text("Przejdź do monitoringu").secondaryButton() }
                    .buttonStyle(PressableStyle())
                    .padding(.top, 4)
            }
        }
        .heroCard()
    }

    private var detail: String {
        if !model.state.monitoring { return "Włącz radar, a dam znać o wcześniejszym terminie." }
        if !model.confirmed {
            if let date = model.state.lastSuccessAt {
                return "Ostatnie udane sprawdzenie: " + date.formatted(date: .abbreviated, time: .shortened)
            }
            return "Czekam na pierwsze udane sprawdzenie z tymi ustawieniami."
        }
        if let current = model.state.config?.currentSlotDate {
            return "Szukam terminu przed \(current.display). Gdy go złapię, dostaniesz powiadomienie."
        }
        return "Gdy złapię pasujący termin, dostaniesz powiadomienie."
    }
}

private struct BestSlotHero: View {
    @EnvironmentObject private var model: AppModel
    let slot: Slot

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("Najbliższy wolny termin", systemImage: "scope")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.secondary)
                Spacer()
                Text(Theme.relative(slot.dateTime.day))
                    .font(.footnote.weight(.bold))
                    .foregroundStyle(Theme.ink)
                    .padding(.horizontal, 11)
                    .padding(.vertical, 5)
                    .background(Theme.mint, in: Capsule())
            }
            Text(SlotText.big(slot))
                .font(.system(size: 40, weight: .heavy, design: .rounded))
                .monospacedDigit()
                .minimumScaleFactor(0.7)
                .lineLimit(1)
            VStack(alignment: .leading, spacing: 3) {
                Text(ConfigSummary.shortName(slot.wordName)).font(.title3.weight(.bold))
                Text("\(Theme.weekdays[Theme.weekdayIndex(slot.dateTime.day)].capitalized) · \(slot.examType.label)"
                     + (slot.places.map { " · \(SlotText.places($0))" } ?? ""))
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
            if let current = model.state.config?.currentSlotDate {
                let gain = Theme.daysFromToday(current) - Theme.daysFromToday(slot.dateTime.day)
                if gain > 0 {
                    Label("\(Access.daysLabel(gain)) wcześniej niż Twój termin (\(current.display))", systemImage: "arrow.up.forward")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Theme.green)
                }
            }
            Button { model.sheet = .reservation } label: {
                Label("Zarezerwuj na info-kierowca.pl", systemImage: "arrow.up.right")
                    .font(.body.weight(.bold))
                    .frame(maxWidth: .infinity, minHeight: 54)
                    .foregroundStyle(.white)
                    .background(LinearGradient(colors: [Theme.green, Theme.teal], startPoint: .leading, endPoint: .trailing),
                                in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            }
            .buttonStyle(PressableStyle())
            .padding(.top, 4)
        }
        .heroCard()
    }
}

/// One slot in a list: date tile, WORD name, day and time, trailing status.
private struct SlotRow: View {
    let slot: Slot
    let subtitle: String
    let trailing: String
    let active: Bool
    var struck = false
    var chevron = false

    var body: some View {
        let d = slot.dateTime.day
        let tint = active ? Theme.green : Theme.slateLight
        HStack(spacing: 14) {
            VStack(spacing: 0) {
                Text("\(d.day)").font(.system(size: 18, weight: .heavy, design: .rounded))
                Text(Theme.months[d.month - 1]).font(.system(size: 10, weight: .heavy))
            }
            .foregroundStyle(tint)
            .frame(width: 48, height: 48)
            .background(tint.opacity(0.13), in: RoundedRectangle(cornerRadius: 15, style: .continuous))
            VStack(alignment: .leading, spacing: 3) {
                Text(ConfigSummary.shortName(slot.wordName))
                    .font(.body.weight(.semibold))
                    .foregroundStyle(.primary)
                    .lineLimit(1)
                Text(subtitle)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .strikethrough(struck, color: .secondary)
                    .lineLimit(1)
            }
            Spacer(minLength: 6)
            Text(trailing)
                .font(.footnote.weight(.semibold))
                .foregroundStyle(active ? Theme.green : .secondary)
            if chevron {
                Image(systemName: "chevron.right").font(.caption.weight(.bold)).foregroundStyle(.tertiary)
            }
        }
        .padding(.vertical, 12)
        .contentShape(Rectangle())
    }
}

private struct CaughtSection: View {
    @State private var expanded = false
    @EnvironmentObject private var model: AppModel

    private func summary(_ caught: [CaughtSlot]) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = LocalDay.warsaw
        let today = caught.filter { calendar.isDateInToday($0.foundAt) }.count
        let grouped = Dictionary(grouping: caught) { calendar.component(.hour, from: $0.foundAt) }
        let hour = grouped.keys.sorted().max { (grouped[$0]?.count ?? 0) < (grouped[$1]?.count ?? 0) } ?? 0
        return String(format: "Dzisiaj: %d · Najczęściej o %02d:00–%02d:00", today, hour, hour + 1)
    }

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
        let available = Set(model.available.map(\.signature))
        let freeCount = caught.filter { available.contains($0.slot.signature) }.count
        let centers = Set(caught.map { $0.slot.wordId }).count
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(title: "Historia radaru", trailing: nil)
            if caught.isEmpty {
                Text("Zbieramy statystyki. Potrwa to kilka dni. Tutaj zobaczysz ostatnie wykrycia.")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, 4)
            } else {
                DisclosureGroup(isExpanded: $expanded) {
                    Text(summary(caught)).font(.subheadline.bold()).foregroundStyle(Theme.blue)
                    Text("Wykrycia w historii telefonu: \(caught.count)")
                        .font(.caption).foregroundStyle(.secondary)
                    ForEach(Array(caught.enumerated()), id: \.element.id) { index, item in
                        let free = available.contains(item.slot.signature)
                        Button {
                            if free { model.sheet = .reservation }
                        } label: {
                            SlotRow(slot: item.slot,
                                    subtitle: "\(SlotText.longDay(item.slot)) · złapano \(when(item.foundAt))",
                                    trailing: free ? "wolny" : "zajęty",
                                    active: free, struck: !free, chevron: free)
                        }
                        .buttonStyle(.plain)
                        .disabled(!free)
                        if index < caught.count - 1 { Divider().padding(.leading, 62) }
                    }
                } label: {
                    VStack(alignment: .leading, spacing: 3) {
                        Text("W historii: \(caught.count) · nadal wolne: \(freeCount)")
                            .font(.subheadline.bold()).foregroundStyle(.primary)
                        Text("\(SlotText.centers(centers)) · " + (expanded ? "Zwiń historię" : "Pokaż historię"))
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                }
                .card(padding: 14)
            }
        }
    }
}

private struct AvailableSection: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        let best = model.bestSlot?.signature
        let remaining = model.available.filter { $0.signature != best }
        let hits = Array(remaining.prefix(20))
        if !hits.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: best == nil ? "Wolne terminy" : "Pozostałe wolne", trailing: "\(remaining.count)")
                VStack(spacing: 0) {
                    ForEach(Array(hits.enumerated()), id: \.element.id) { index, slot in
                        Button { model.sheet = .reservation } label: {
                            SlotRow(slot: slot,
                                    subtitle: "\(SlotText.longDay(slot)) · \(slot.examType.label)",
                                    trailing: Theme.relative(slot.dateTime.day),
                                    active: slot.isBetter(than: model.state.config?.currentSlotDate),
                                    chevron: true)
                        }
                        .buttonStyle(.plain)
                        if index < hits.count - 1 { Divider().padding(.leading, 62) }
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
