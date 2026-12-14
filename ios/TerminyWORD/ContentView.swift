import IKCore
import SwiftUI
import UIKit

struct ContentView: View {
    @EnvironmentObject private var model: AppModel

    private static let timeFormat: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "HH:mm"
        return f
    }()

    private static let dateTimeFormat: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "dd.MM HH:mm"
        return f
    }()

    var body: some View {
        NavigationStack {
            List {
                statusSection
                actionsSection
                warningsSection
                hitsSection
                Section("Jak to działa na iPhonie") {
                    Text("Gdy aplikacja jest otwarta, sprawdza co kilka minut. W tle iOS sam decyduje, kiedy ją wybudzić — zwykle co kilkanaście minut do kilku godzin. Sesja info-kierowca.pl wygasa po ok. godzinie; wtedy dostaniesz przypomnienie, a logowanie Profilem Zaufanym wypełnia się samo — wystarczy wpisać kod z SMS-a, który iOS podpowie nad klawiaturą.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                if !model.state.log.isEmpty {
                    Section("Dziennik") {
                        ForEach(Array(model.state.log.prefix(15).enumerated()), id: \.offset) { _, line in
                            Text(line).font(.caption.monospaced())
                        }
                    }
                }
            }
            .navigationTitle("Terminy WORD")
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    NavigationLink {
                        SettingsView()
                    } label: {
                        Image(systemName: "gearshape")
                    }
                }
            }
            .refreshable { await model.checkNow() }
            .sheet(item: $model.sheet) { sheet in
                switch sheet {
                case .login(let auto): LoginView(autoStart: auto).environmentObject(model)
                case .reservation: BrowserView(url: Api.reservationURL)
                }
            }
        }
    }

    private var statusColor: Color {
        switch model.state.outcome {
        case .slotFound: return .green
        case .noSession, .authExpired, .unexpected, .setupIncomplete: return .red
        default: return .secondary
        }
    }

    private var statusSection: some View {
        Section {
            VStack(alignment: .leading, spacing: 6) {
                Label(model.state.monitoring ? "Monitorowanie włączone" : "Monitorowanie wyłączone",
                      systemImage: model.state.monitoring ? "dot.radiowaves.left.and.right" : "pause.circle")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                HStack {
                    Text(model.state.outcome?.label ?? "Jeszcze nie sprawdzano").font(.title3.bold())
                    if model.checking { ProgressView().padding(.leading, 4) }
                }
                .foregroundStyle(statusColor)
                if !model.state.message.isEmpty { Text(model.state.message) }
                if let last = model.state.lastCheckAt {
                    Text("Ostatnie sprawdzenie: \(Self.dateTimeFormat.string(from: last))").font(.footnote)
                }
                if model.state.monitoring, let next = model.state.nextCheckAt, next > Date() {
                    Text("Następne ok. \(Self.timeFormat.string(from: next)) (gdy aplikacja jest otwarta)").font(.footnote)
                }
                Text(sessionText).font(.footnote)
                if let config = model.state.config {
                    Text("Obserwowane: \(config.organizationIds.map(Catalog.centerName).joined(separator: ", "))")
                        .font(.footnote)
                    Text("Obecny termin: \(config.currentSlotDate?.display ?? "—")").font(.footnote)
                }
            }
            .padding(.vertical, 4)
        }
    }

    private var sessionText: String {
        guard model.hasSession else { return "Sesja: brak — zaloguj się" }
        guard let expiry = model.sessionExpiry else { return "Sesja: aktywna" }
        return "Sesja: wygasa ok. \(Self.timeFormat.string(from: expiry))"
    }

    private var actionsSection: some View {
        Section {
            Button {
                if model.state.monitoring { model.stopMonitoring() } else { model.startMonitoring() }
            } label: {
                Label(model.state.monitoring ? "Zatrzymaj monitorowanie" : "Start",
                      systemImage: model.state.monitoring ? "stop.circle" : "play.circle")
            }
            .disabled(!model.state.monitoring && !(model.state.config?.problems().isEmpty ?? false))
            Button {
                Task { await model.checkNow() }
            } label: {
                Label("Sprawdź teraz", systemImage: "arrow.clockwise")
            }
            .disabled(model.checking)
            Button {
                model.sheet = .login(auto: false)
            } label: {
                Label("Zaloguj się", systemImage: "person.crop.circle")
            }
            Button {
                model.sheet = .reservation
            } label: {
                Label("Otwórz rezerwację", systemImage: "calendar")
            }
        }
    }

    @ViewBuilder
    private var warningsSection: some View {
        let problems = model.state.config?.problems() ?? ["Uzupełnij ustawienia: numer PKK, ośrodki, rodzaj egzaminu"]
        let backgroundOff = UIApplication.shared.backgroundRefreshStatus != .available
        if !problems.isEmpty || !model.hasSession || !model.notificationsAllowed || backgroundOff {
            Section("Do zrobienia") {
                if !problems.isEmpty {
                    NavigationLink {
                        SettingsView()
                    } label: {
                        Label(problems.joined(separator: "\n"), systemImage: "exclamationmark.triangle")
                    }
                }
                if !model.hasSession {
                    Button {
                        model.sheet = .login(auto: Keychain.hasCredentials)
                    } label: {
                        Label("Nie jesteś zalogowany do info-kierowca.pl", systemImage: "exclamationmark.triangle")
                    }
                }
                if !model.notificationsAllowed {
                    Button {
                        if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
                    } label: {
                        Label("Włącz powiadomienia — inaczej nie dowiesz się o terminie", systemImage: "bell.slash")
                    }
                }
                if backgroundOff {
                    Button {
                        if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
                    } label: {
                        Label("Włącz „Odświeżanie w tle” dla aplikacji", systemImage: "arrow.triangle.2.circlepath")
                    }
                }
            }
        }
    }

    @ViewBuilder
    private var hitsSection: some View {
        if !model.state.hits.isEmpty {
            Section {
                ForEach(model.state.hits.prefix(30)) { slot in
                    let better = slot.isBetter(than: model.state.config?.currentSlotDate)
                    Button {
                        model.sheet = .reservation
                    } label: {
                        HStack(alignment: .top) {
                            Image(systemName: better ? "star.fill" : "circle")
                                .foregroundStyle(better ? Color.yellow : Color.secondary)
                            Text(slot.describe).fontWeight(better ? .semibold : .regular)
                        }
                    }
                    .foregroundStyle(.primary)
                }
            } header: {
                Text("Znalezione terminy (\(model.state.hits.count))")
            } footer: {
                Text("★ = wcześniej niż Twój obecny termin. Dotknij, aby otworzyć rezerwację.")
            }
        }
    }
}
