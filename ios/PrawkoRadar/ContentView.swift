import IKCore
import SwiftUI
import UIKit

struct ContentView: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        NavigationStack {
            ScrollViewReader { proxy in
                ScrollView {
                    VStack(alignment: .leading, spacing: 18) {
                        BrandHeader()
                        if model.isDemo { DemoBanner() }
                        HeroCard()
                        QuickActions()
                        if let best = model.bestSlot { BestSlotCard(slot: best) }
                        TodoCard()
                        CaughtSection()
                        SlotsSection().id("slots")
                        WatchCard()
                        LogCard()
                        InfoFooter()
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 32)
                }
                .onAppear {
                    if model.initialScreen == "slots" {
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { proxy.scrollTo("slots", anchor: .top) }
                    }
                }
            }
            .background(Theme.background.ignoresSafeArea())
            // Keep scrolled content from showing through the status bar.
            .safeAreaInset(edge: .top, spacing: 0) {
                Color.clear.frame(height: 0).background(Theme.background.ignoresSafeArea(edges: .top))
            }
            .navigationTitle("PrawkoRadar")
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(isPresented: $model.showSettings) { SettingsView() }
            .refreshable { await model.checkNow() }
            .sheet(item: $model.sheet) { sheet in
                switch sheet {
                case .login(let auto): LoginView(autoStart: auto).environmentObject(model)
                case .reservation: BrowserView(url: Api.reservationURL)
                }
            }
        }
        .tint(Theme.blue)
    }
}

// MARK: - Header

private struct BrandHeader: View {
    var body: some View {
        HStack(spacing: 12) {
            Image("Logo")
                .resizable()
                .frame(width: 48, height: 48)
                .shadow(color: Theme.blue.opacity(0.3), radius: 8, x: 0, y: 4)
            VStack(alignment: .leading, spacing: 1) {
                (Text("Prawko").foregroundColor(.primary) + Text("Radar").foregroundColor(Theme.blue))
                    .font(.system(size: 28, weight: .heavy))
                    .tracking(-0.4)
                Text("Wcześniejszy egzamin na prawo jazdy")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            Spacer()
            NavigationLink {
                SettingsView()
            } label: {
                Image(systemName: "gearshape.fill")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(.primary)
                    .frame(width: 44, height: 44)
                    .background(Theme.card, in: Circle())
                    .shadow(color: .black.opacity(0.06), radius: 8, x: 0, y: 3)
            }
            .accessibilityLabel("Ustawienia")
        }
        .padding(.top, 8)
    }
}

// MARK: - Hero

private struct HeroCard: View {
    @EnvironmentObject private var model: AppModel

    private enum Mood { case found, watching, attention, idle }

    private var mood: Mood {
        guard model.state.monitoring else {
            return model.state.outcome == .slotFound ? .found : .idle
        }
        switch model.state.outcome {
        case .slotFound: return .found
        case .noSession, .authExpired, .setupIncomplete, .unexpected, .networkError: return .attention
        default: return .watching
        }
    }

    private var colors: [Color] {
        switch mood {
        case .found: return [Theme.blue, Theme.indigo]
        case .watching: return [Theme.blue, Theme.indigo]
        case .attention: return [Theme.orange, Theme.red]
        case .idle: return [Theme.slate, Theme.slateLight]
        }
    }

    private var icon: String {
        switch mood {
        case .found: return "checkmark.seal.fill"
        case .watching: return "binoculars.fill"
        case .attention: return "exclamationmark.triangle.fill"
        case .idle: return "pause.circle.fill"
        }
    }

    private var eyebrow: String {
        switch mood {
        case .found: return "Znaleziono termin"
        case .watching: return "Szukam terminów"
        case .attention: return "Wymaga uwagi"
        case .idle: return "Monitorowanie wyłączone"
        }
    }

    private var title: String {
        if mood == .idle && model.state.outcome == nil { return "Gotowy do startu" }
        if mood == .found, let best = model.bestSlot {
            return "\(best.dateTime.day.day) \(Theme.monthsLong[best.dateTime.day.month - 1]), \(String(format: "%02d:%02d", best.dateTime.hour, best.dateTime.minute))"
        }
        return model.state.outcome?.label ?? "Gotowy do startu"
    }

    private var subtitle: String {
        if mood == .found, let best = model.bestSlot {
            var s = "\(best.examType.label) · \(best.shortWordName)"
            if let current = model.state.config?.currentSlotDate {
                let gain = Theme.daysFromToday(current) - Theme.daysFromToday(best.dateTime.day)
                if gain > 0 { s += "\n\(gain) dni wcześniej niż Twój obecny termin" }
            }
            return s
        }
        if mood == .idle && model.state.outcome == nil {
            return "Ustaw ośrodki i datę obecnego egzaminu, zaloguj się i naciśnij Start."
        }
        return model.state.message
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(alignment: .center, spacing: 14) {
                Image(systemName: icon)
                    .font(.system(size: 24, weight: .bold))
                    .foregroundStyle(mood == .found ? Theme.indigo : .white)
                    .frame(width: 54, height: 54)
                    .background(mood == .found ? Theme.mint : .white.opacity(0.2), in: Circle())
                VStack(alignment: .leading, spacing: 3) {
                    Text(eyebrow.uppercased())
                        .font(.caption.weight(.bold))
                        .tracking(0.8)
                        .foregroundStyle(mood == .found ? Theme.mint : .white.opacity(0.85))
                    Text(title)
                        .font(.system(.title2, design: .rounded).weight(.bold))
                        .lineLimit(2)
                        .minimumScaleFactor(0.8)
                }
                Spacer(minLength: 0)
                if model.checking { ProgressView().tint(.white) }
            }

            if !subtitle.isEmpty {
                Text(subtitle).font(.callout.weight(.medium)).opacity(0.92)
            }

            FlowLayout(spacing: 8) {
                if let last = model.state.lastCheckAt {
                    heroChip("clock.fill", "Sprawdzono \(Theme.time(last))")
                }
                if model.state.monitoring, let next = model.state.nextCheckAt, next > Date() {
                    heroChip("timer", "Następne \(Theme.time(next))")
                }
                if model.hasSession {
                    heroChip("checkmark.shield.fill", model.sessionExpiry.map { "Sesja do \(Theme.time($0))" } ?? "Zalogowano")
                } else {
                    heroChip("person.crop.circle.badge.exclamationmark", "Niezalogowano")
                }
            }

            Button {
                if model.state.monitoring { model.stopMonitoring() } else { model.startMonitoring() }
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: model.state.monitoring ? "stop.fill" : "play.fill")
                    Text(model.state.monitoring ? "Zatrzymaj monitorowanie" : "Rozpocznij monitorowanie")
                }
                .font(.headline)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 15)
                .foregroundStyle(colors[0])
                .background(.white, in: Capsule())
            }
            .buttonStyle(PressableStyle())
            .disabled(!model.state.monitoring && !(model.state.config?.problems().isEmpty ?? false))
        }
        .foregroundStyle(.white)
        .padding(20)
        .background(
            ZStack {
                LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing)
                Circle().fill(.white.opacity(0.08)).frame(width: 220).offset(x: 140, y: -90)
                Circle().fill(.white.opacity(0.06)).frame(width: 160).offset(x: -150, y: 110)
            }
        )
        .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
        .shadow(color: colors[0].opacity(0.35), radius: 18, x: 0, y: 10)
        .padding(.top, 4)
    }

    private func heroChip(_ icon: String, _ text: String) -> some View {
        HStack(spacing: 5) {
            Image(systemName: icon).font(.caption2.weight(.bold))
            Text(text).font(.caption.weight(.semibold))
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .background(.white.opacity(0.18), in: Capsule())
    }
}

// MARK: - Quick actions

private struct QuickActions: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        HStack(spacing: 12) {
            tile("arrow.triangle.2.circlepath", "Sprawdź", Theme.blue) { Task { await model.checkNow() } }
                .disabled(model.checking)
            tile("calendar.badge.plus", "Rezerwacja", Theme.blue) { model.sheet = .reservation }
            tile(model.hasSession ? "person.crop.circle.badge.checkmark" : "person.crop.circle.badge.plus",
                 model.hasSession ? "Konto" : "Zaloguj", Theme.blue) {
                model.sheet = .login(auto: false)
            }
        }
    }

    private func tile(_ icon: String, _ title: String, _ tint: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 9) {
                Image(systemName: icon)
                    .font(.system(size: 20, weight: .semibold))
                    .foregroundStyle(tint)
                    .frame(width: 46, height: 46)
                    .background(tint.opacity(0.13), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                Text(title).font(.footnote.weight(.semibold)).foregroundStyle(.primary)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 14)
            .background(Theme.card, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .shadow(color: .black.opacity(0.05), radius: 10, x: 0, y: 3)
        }
        .buttonStyle(PressableStyle())
    }
}

// MARK: - Best slot

private struct BestSlotCard: View {
    @EnvironmentObject private var model: AppModel
    let slot: Slot

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Pill(icon: "sparkles", text: "NAJLEPSZY TERMIN", tint: Theme.green, filled: true)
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
        let problems = model.state.config?.problems() ?? ["numer PKK, ośrodki i rodzaj egzaminu"]
        if !problems.isEmpty {
            list.append(Item(id: "setup", icon: "slider.horizontal.3", color: Theme.blue, title: "Uzupełnij ustawienia",
                             detail: problems.joined(separator: ", "), action: { model.showSettings = true }))
        }
        if !model.hasSession {
            list.append(Item(id: "login", icon: "person.badge.key.fill", color: Theme.blue, title: "Zaloguj się",
                             detail: "Przez login.gov.pl — Profil Zaufany lub mObywatel",
                             action: { model.sheet = .login(auto: Keychain.hasCredentials) }))
        }
        if !model.notificationsAllowed {
            list.append(Item(id: "notify", icon: "bell.badge.fill", color: Theme.blue, title: "Włącz powiadomienia",
                             detail: "Inaczej nie dowiesz się o wolnym terminie", action: openSettings))
        }
        if UIApplication.shared.backgroundRefreshStatus != .available && !model.isDemo {
            list.append(Item(id: "bg", icon: "arrow.triangle.2.circlepath", color: Theme.blue, title: "Odświeżanie w tle",
                             detail: "Włącz je dla aplikacji w Ustawieniach iPhone'a", action: openSettings))
        }
        if !model.hasSession && !model.isDemo {
            list.append(Item(id: "demo", icon: "play.rectangle.fill", color: Theme.blue, title: "Zobacz przykład",
                             detail: "Tryb demonstracyjny z przykładowymi danymi", action: { model.enableDemo() }))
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

// MARK: - Recently caught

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
        if !caught.isEmpty {
            let available = Set(model.state.hits.map(\.signature))
            let shown = Array(caught.prefix(8))
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Ostatnio złapane", trailing: caught.count > 8 ? "8 z \(caught.count)" : "\(caught.count)")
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

// MARK: - Slots

private struct SlotsSection: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        let hits = model.state.hits
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(title: "Znalezione terminy", trailing: hits.isEmpty ? nil : "\(hits.count)")
            if hits.isEmpty {
                VStack(spacing: 10) {
                    Image(systemName: "calendar.badge.clock").font(.system(size: 34)).foregroundStyle(Theme.slateLight)
                    Text("Tu pojawią się wolne terminy").font(.subheadline.weight(.semibold))
                    Text("Powiadomię Cię, gdy znajdę termin wcześniejszy niż Twój obecny.")
                        .font(.caption).foregroundStyle(.secondary).multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 10)
                .card()
            } else {
                VStack(spacing: 10) {
                    ForEach(hits.prefix(30)) { slot in
                        SlotRow(slot: slot, better: slot.isBetter(than: model.state.config?.currentSlotDate))
                    }
                }
            }
        }
    }
}

private struct SlotRow: View {
    @EnvironmentObject private var model: AppModel
    let slot: Slot
    let better: Bool

    var body: some View {
        Button {
            model.sheet = .reservation
        } label: {
            HStack(spacing: 14) {
                DateBadge(day: slot.dateTime.day, highlighted: better)
                VStack(alignment: .leading, spacing: 5) {
                    HStack(spacing: 6) {
                        Text("\(Theme.weekdaysShort[Theme.weekdayIndex(slot.dateTime.day)]) \(String(format: "%02d:%02d", slot.dateTime.hour, slot.dateTime.minute))")
                            .font(.headline)
                        if better { Image(systemName: "star.fill").font(.caption).foregroundStyle(Theme.amber) }
                    }
                    Text(slot.shortWordName).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                    HStack(spacing: 6) {
                        Pill(icon: slot.examType == .practice ? "car.fill" : "book.fill", text: slot.examType.label,
                             tint: better ? Theme.blue : .secondary)
                        if let places = slot.places {
                            Pill(icon: "person.2.fill", text: "\(places)", tint: better ? Theme.green : .secondary)
                        }
                        Pill(icon: nil, text: Theme.relative(slot.dateTime.day), tint: .secondary)
                    }
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.caption.weight(.bold)).foregroundStyle(.tertiary)
            }
            .card(padding: 12)
            .opacity(better ? 1 : 0.75)
        }
        .buttonStyle(PressableStyle())
    }
}

// MARK: - What is watched

private struct WatchCard: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        if let config = model.state.config {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Obserwujesz")
                VStack(alignment: .leading, spacing: 14) {
                    FlowLayout(spacing: 8) {
                        ForEach(config.organizationIds, id: \.self) { id in
                            Pill(icon: "mappin.circle.fill", text: Catalog.centerName(id), tint: Theme.blue)
                        }
                    }
                    Divider()
                    row("calendar", Theme.blue, "Obecny termin", config.currentSlotDate?.display ?? "brak — każdy pasujący")
                    row("calendar.badge.clock", Theme.blue, "Szukam od",
                        searchStartDate(config.searchStartDate, today: LocalDay.today()).display)
                    row("clock", Theme.blue, "Godziny", "\(config.earliestHour):00 – \(config.latestHour):00")
                    row(config.examTypes.contains(.practice) ? "car.fill" : "book.fill", Theme.blue, "Egzamin",
                        config.examTypes.map(\.label).sorted().joined(separator: " i "))
                }
                .card()
            }
        }
    }

    private func row(_ icon: String, _ color: Color, _ title: String, _ value: String) -> some View {
        HStack(spacing: 12) {
            IconBadge(systemName: icon, color: color, size: 28)
            Text(title).font(.subheadline)
            Spacer()
            Text(value).font(.subheadline.weight(.semibold)).foregroundStyle(.secondary).multilineTextAlignment(.trailing)
        }
    }
}

// MARK: - Log, footer, demo

private struct LogCard: View {
    @EnvironmentObject private var model: AppModel
    @State private var expanded = false

    var body: some View {
        if !model.state.log.isEmpty {
            DisclosureGroup(isExpanded: $expanded) {
                VStack(alignment: .leading, spacing: 4) {
                    ForEach(Array(model.state.log.prefix(20).enumerated()), id: \.offset) { _, line in
                        Text(line).font(.caption2.monospaced()).foregroundStyle(.secondary)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.top, 8)
            } label: {
                Label("Dziennik", systemImage: "list.bullet.rectangle").font(.subheadline.weight(.semibold))
            }
            .card()
        }
    }
}

private struct InfoFooter: View {
    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: "info.circle.fill").foregroundStyle(Theme.slateLight)
            Text("Gdy aplikacja jest otwarta, sprawdza co kilka minut. W tle iOS sam decyduje, kiedy ją wybudzić. Sesja info-kierowca.pl trwa ok. godzinę — przypomnę Ci o ponownym logowaniu.")
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .padding(.horizontal, 6)
    }
}

private struct DemoBanner: View {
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
