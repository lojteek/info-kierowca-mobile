import IKCore
import SwiftUI
import UIKit

// MARK: - Konto

struct AccountTab: View {
    @EnvironmentObject private var model: AppModel
    @ObservedObject private var account = Account.shared
    @State private var confirmDelete = false
    @State private var confirmSignOut = false
    @State private var showSettings = AppModel.shared.initialScreen == "ustawienia"
    @State private var error: String?

    var body: some View {
        Page(title: "Profil") {
            Button { showSettings = true } label: {
                RowLabel("Ustawienia", icon: "gearshape", color: Theme.blue)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .overlay(alignment: .trailing) { Image(systemName: "chevron.right") }
                    .card()
            }
            .navigationDestination(isPresented: $showSettings) { SettingsTab() }
            profileCard
            AccessCard(compact: false)
            infoKierowcaCard
            AutoLoginCard()
        }
        .alert("Wylogować się?", isPresented: $confirmSignOut) {
            Button("Wyloguj", role: .destructive) {
                Task {
                    do { try await Account.shared.signOut() }
                    catch { self.error = Account.message(error) }
                }
            }
            Button("Anuluj", role: .cancel) {}
        } message: {
            Text("Zatrzymamy radar i usuniemy z telefonu sesję, zapisany login, PKK, ustawienia i historię. Twój dostęp pozostanie na koncie.")
        }
        .alert("Usunąć konto PrawkoRadar?", isPresented: $confirmDelete) {
            Button("Usuń konto", role: .destructive) { Task { await delete() } }
            Button("Anuluj", role: .cancel) {}
        } message: {
            Text("Usuniemy Twoje konto. Opłacony dostęp przepadnie, a zakupy zostaną w historii sklepu.")
        }
        .alert("Konto", isPresented: Binding(get: { error != nil }, set: { if !$0 { error = nil } })) {
            Button("OK", role: .cancel) {}
        } message: { Text(error ?? "") }
    }

    private var profileCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 14) {
                Text(initial)
                    .font(.title2.weight(.bold))
                    .foregroundStyle(.white)
                    .frame(width: 52, height: 52)
                    .background(LinearGradient(colors: [Theme.blue, Theme.indigo], startPoint: .topLeading, endPoint: .bottomTrailing), in: Circle())
                VStack(alignment: .leading, spacing: 2) {
                    Text(model.isDemo ? "Konto przykładowe" : account.user == nil ? "Bez konta" : account.displayName)
                        .font(.headline).lineLimit(1)
                    Text(model.isDemo ? "tryb demonstracyjny" : account.user == nil ? "konta nie są skonfigurowane" : "Logowanie: \(account.providerLabel)")
                        .font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer()
            }
            if account.user != nil && !model.isDemo {
                HStack(spacing: 10) {
                    Button { confirmSignOut = true } label: {
                        Label("Wyloguj", systemImage: "rectangle.portrait.and.arrow.right").secondaryButton()
                    }
                    .buttonStyle(PressableStyle())
                    Button { confirmDelete = true } label: {
                        Label("Usuń konto", systemImage: "trash")
                            .font(.body.weight(.semibold))
                            .frame(maxWidth: .infinity, minHeight: 48)
                            .foregroundStyle(Theme.red)
                            .background(Theme.red.opacity(0.1), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                    }
                    .buttonStyle(PressableStyle())
                }
            }
        }
        .card()
    }

    private var initial: String {
        let name = model.isDemo ? "P" : account.displayName
        return name.first.map { String($0).uppercased() } ?? "P"
    }

    private var infoKierowcaCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(title: "info-kierowca.pl")
            VStack(alignment: .leading, spacing: 14) {
                HStack(spacing: 12) {
                    IconBadge(systemName: model.hasSession ? "checkmark" : "building.columns.fill",
                              color: model.hasSession ? Theme.green : Theme.blue, size: 36)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(model.hasSession ? "Połączono" : "Niepołączone").font(.headline)
                            .foregroundStyle(model.hasSession ? Theme.green : .primary)
                        Text(sessionDetail).font(.subheadline).foregroundStyle(.secondary)
                    }
                    Spacer()
                }
                if model.hasSession {
                    Button(role: .destructive) { Task { await model.logout() } } label: {
                        Text("Odłącz konto").font(.subheadline.weight(.semibold)).foregroundStyle(Theme.red)
                    }
                } else {
                    Button { model.sheet = .login(auto: Keychain.hasCredentials) } label: { Text("Połącz konto").primaryButton() }
                        .buttonStyle(PressableStyle())
                }
            }
            .card()
        }
    }

    private var sessionDetail: String {
        guard model.hasSession else { return "Zaloguj się przez login.gov.pl" }
        guard let expiry = model.sessionExpiry else { return "Sesja aktywna" }
        let minutes = Int(expiry.timeIntervalSinceNow / 60)
        return minutes > 0 ? "Sesja ważna jeszcze ok. \(minutes) min" : "Sesja mogła wygasnąć"
    }

    private func delete() async {
        do {
            try await Account.shared.delete()
        } catch {
            self.error = Account.message(error)
        }
    }
}

/// "9,99 zł / 14 dni": status, purchase and restore.
struct AccessCard: View {
    let compact: Bool
    @EnvironmentObject private var model: AppModel
    @ObservedObject private var billing = Billing.shared
    @State private var busy = false
    @State private var error: String?

    private var active: Bool { model.hasAccess }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top, spacing: 12) {
                IconBadge(systemName: active ? "checkmark.seal.fill" : "bolt.fill", color: active ? Theme.green : Theme.blue, size: 40)
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).font(.headline)
                    Text(subtitle).font(.subheadline).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
                if !active || !compact {
                    VStack(alignment: .trailing, spacing: 0) {
                        Text(billing.price ?? Access.priceLabel).font(.title3.weight(.heavy))
                        Text("za \(Access.days) dni").font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
            if !compact {
                VStack(alignment: .leading, spacing: 8) {
                    feature("dot.radiowaves.left.and.right", "Pierwsze 7 dni od rejestracji gratis")
                    feature("bell.badge.fill", "Powiadomienie o każdym wcześniejszym terminie")
                    feature("mappin.and.ellipse", "Do \(Api.maxWatchedCenters) ośrodków WORD naraz")
                    feature("arrow.uturn.backward.circle", "Bez automatycznego odnawiania")
                }
            }
            if let error {
                Text(error).font(.footnote).foregroundStyle(Theme.red)
            }
            if !(compact && active) {
                Button { Task { await buy() } } label: {
                    HStack {
                        if busy { ProgressView().tint(.white) }
                        Text(active ? "Przedłuż o \(Access.days) dni" : "Odblokuj radar — \(billing.price ?? Access.priceLabel)")
                    }
                    .primaryButton()
                }
                .buttonStyle(PressableStyle())
                .disabled(busy || model.isDemo)
            }
            if !compact {
                Button("Przywróć zakupy") { Task { await restore() } }
                    .font(.subheadline.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .disabled(busy || model.isDemo)
                Text("Jednorazowa płatność przez \(platformStore). Kolejny zakup dolicza \(Access.days) dni do obecnego dostępu.")
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
        .card()
        .task { await billing.refresh() }
    }

    private var platformStore: String { "App Store" }

    private var title: String {
        if !Billing.configured && !model.isDemo { return "Wersja testowa" }
        if active && model.accessEnd == model.trialEnd && !model.isDemo { return "7 dni gratis" }
        return active ? "Radar aktywny" : "Radar wyłączony"
    }

    private var subtitle: String {
        if !Billing.configured && !model.isDemo { return "Płatności nie są skonfigurowane — radar działa bez opłat." }
        if active, let until = model.accessEnd {
            let f = DateFormatter()
            f.locale = Locale(identifier: "pl_PL")
            f.dateFormat = "d MMMM"
            return "Zostało \(Access.daysLabel(Access.daysLeft(until))) · do \(f.string(from: until))"
        }
        return "Kup \(Access.days) dni monitorowania terminów."
    }

    private func feature(_ icon: String, _ text: String) -> some View {
        HStack(spacing: 10) {
            Image(systemName: icon).foregroundStyle(Theme.blue).frame(width: 22)
            Text(text).font(.subheadline)
        }
    }

    private func buy() async {
        error = nil
        busy = true
        defer { busy = false }
        do {
            if try await Billing.shared.buy() {
                model.log("Kupiono \(Access.days) dni dostępu")
                if model.isOnboarded && !model.state.monitoring { model.startMonitoring() }
            }
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func restore() async {
        error = nil
        busy = true
        defer { busy = false }
        do {
            try await Billing.shared.restore()
            if !model.hasAccess { error = "Nie znaleziono aktywnego dostępu na tym koncie." }
        } catch {
            self.error = error.localizedDescription
        }
    }
}

/// Profil Zaufany login and password in the Keychain, for logging in again by itself.
private struct AutoLoginCard: View {
    @State private var user = ""
    @State private var password = ""
    @State private var saved = Keychain.hasCredentials
    @State private var editing = false
    @State private var error: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(title: "Automatyczne logowanie")
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 12) {
                    IconBadge(systemName: "person.badge.key.fill", color: saved ? Theme.green : Theme.blue, size: 36)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Profil Zaufany").font(.headline)
                        Text(saved ? "Dane zapisane w pęku kluczy" : "Opcjonalnie").font(.subheadline).foregroundStyle(.secondary)
                    }
                    Spacer()
                }
                if editing || !saved {
                    field("person.fill") {
                        TextField("Login lub e-mail", text: $user)
                            .textContentType(.username)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                    }
                    field("key.fill") {
                        SecureField("Hasło", text: $password).textContentType(.password)
                    }
                    Button { save() } label: { Text("Zapisz").primaryButton(enabled: !user.isEmpty && !password.isEmpty) }
                        .buttonStyle(PressableStyle())
                        .disabled(user.isEmpty || password.isEmpty)
                } else {
                    HStack(spacing: 10) {
                        Button { editing = true } label: { Text("Zmień").secondaryButton() }
                            .buttonStyle(PressableStyle())
                        Button {
                            Keychain.delete()
                            saved = false
                        } label: {
                            Text("Usuń")
                                .font(.body.weight(.semibold))
                                .frame(maxWidth: .infinity, minHeight: 48)
                                .foregroundStyle(Theme.red)
                                .background(Theme.red.opacity(0.1), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                        }
                        .buttonStyle(PressableStyle())
                    }
                }
                if let error { Text(error).font(.footnote).foregroundStyle(Theme.red) }
                Text("Gdy sesja wygaśnie, aplikacja sama wpisze login i hasło — Ty tylko dotykasz kodu z SMS-a, który iOS podpowie nad klawiaturą. Dane nie opuszczają telefonu.")
                    .font(.caption).foregroundStyle(.secondary)
            }
            .card()
        }
    }

    private func field<F: View>(_ icon: String, @ViewBuilder _ content: () -> F) -> some View {
        HStack(spacing: 12) {
            Image(systemName: icon).foregroundStyle(Theme.blue).frame(width: 22)
            content()
        }
        .padding(.horizontal, 14)
        .frame(minHeight: 50)
        .background(Theme.cardAlt, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func save() {
        if Keychain.save(.init(username: user.trimmingCharacters(in: .whitespaces), password: password)) {
            user = ""
            password = ""
            saved = true
            editing = false
            error = nil
        } else {
            error = "Nie udało się zapisać danych w pęku kluczy."
        }
    }
}

// MARK: - Ustawienia

struct SettingsTab: View {
    @EnvironmentObject private var model: AppModel
    @State private var showHelp = false

    private var interval: Int { (model.state.config?.effectivePollInterval ?? Api.defaultPollInterval) / 60 }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Radar")
                VStack(spacing: 0) {
                    Stepper(value: Binding(get: { interval }, set: { m in model.editConfig { $0.pollIntervalSeconds = m * 60 } }),
                            in: (Api.minPollInterval / 60)...(Api.maxPollInterval / 60)) {
                        HStack(spacing: 12) {
                            IconBadge(systemName: "timer", color: Theme.blue, size: 32)
                            VStack(alignment: .leading, spacing: 1) {
                                Text("Sprawdzaj co \(interval) min").font(.body.weight(.medium))
                                Text("najczęściej co \(Api.minPollInterval / 60) min").font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                    .padding(.vertical, 8)
                    Divider().padding(.leading, 44)
                    Button { Task { await model.checkNow() } } label: {
                        HStack(spacing: 12) {
                            IconBadge(systemName: "arrow.clockwise", color: Theme.blue, size: 32)
                            Text("Sprawdź teraz").font(.body.weight(.medium)).foregroundStyle(.primary)
                            Spacer()
                            if model.checking { ProgressView() }
                        }
                        .padding(.vertical, 11)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .disabled(model.checking)
                }
                .card(padding: 12)
            }

            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Telefon")
                VStack(spacing: 0) {
                    statusRow("bell.badge.fill", "Powiadomienia", ok: model.notificationsAllowed)
                    Divider().padding(.leading, 44)
                    statusRow("arrow.triangle.2.circlepath", "Odświeżanie w tle", ok: UIApplication.shared.backgroundRefreshStatus == .available)
                }
                .card(padding: 12)
            }

            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Pomoc")
                VStack(spacing: 0) {
                    Button { showHelp = true } label: { linkRow("questionmark.circle.fill", "Jak to działa?") }
                        .buttonStyle(.plain)
                    Divider().padding(.leading, 44)
                    Button { model.screenOverride = "setup" } label: { linkRow("slider.horizontal.3", "Skonfiguruj od nowa") }
                        .buttonStyle(.plain)
                        .disabled(model.isDemo)
                    Divider().padding(.leading, 44)
                    Button {
                        if model.isDemo { model.disableDemo() } else { model.enableDemo() }
                    } label: {
                        linkRow("play.rectangle.fill", model.isDemo ? "Wyłącz tryb demonstracyjny" : "Tryb demonstracyjny")
                    }
                    .buttonStyle(.plain)
                }
                .card(padding: 12)
            }

            LogCard()

            Text("PrawkoRadar \(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "") · nie jest powiązany z info-kierowca.pl ani PWPW.")
                .font(.caption)
                .foregroundStyle(.secondary)
                .frame(maxWidth: .infinity)
                .multilineTextAlignment(.center)
                .padding(.top, 4)
        }
        .padding(16)
        }
        .background(Theme.background)
        .navigationTitle("Ustawienia")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .sheet(isPresented: $showHelp) { HelpSheet() }
    }

    private func statusRow(_ icon: String, _ title: String, ok: Bool) -> some View {
        Button {
            if !ok, let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
        } label: {
            HStack(spacing: 12) {
                IconBadge(systemName: icon, color: Theme.blue, size: 32)
                Text(title).font(.body.weight(.medium)).foregroundStyle(.primary)
                Spacer()
                Pill(icon: ok ? "checkmark" : nil, text: ok ? "Włączone" : "Włącz", tint: ok ? Theme.green : Theme.orange, filled: !ok)
            }
            .padding(.vertical, 11)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .allowsHitTesting(!ok)
    }

    private func linkRow(_ icon: String, _ title: String) -> some View {
        HStack(spacing: 12) {
            IconBadge(systemName: icon, color: Theme.blue, size: 32)
            Text(title).font(.body.weight(.medium)).foregroundStyle(.primary)
            Spacer()
            Image(systemName: "chevron.right").font(.caption.weight(.bold)).foregroundStyle(.tertiary)
        }
        .padding(.vertical, 11)
        .contentShape(Rectangle())
    }
}

private struct HelpSheet: View {
    @Environment(\.dismiss) private var dismiss

    private let items: [(String, String, String)] = [
        ("person.badge.key.fill", "Połącz info-kierowca.pl",
         "Logujesz się przez login.gov.pl. Sesja trwa ok. godziny — przypomnę o ponownym logowaniu albo zaloguję Cię sam (zakładka Profil)."),
        ("dot.radiowaves.left.and.right", "Radar szuka",
         "Co \(Api.defaultPollInterval / 60) minut sprawdzam wszystkie Twoje ośrodki naraz. Częściej nie można: info-kierowca.pl pozwala na ok. 10 wyszukiwań na godzinę i blokuje nadmiarowe."),
        ("bell.badge.fill", "Powiadomienie",
         "Gdy pojawi się termin wcześniejszy niż Twój obecny, dostaniesz powiadomienie z dźwiękiem."),
        ("hand.tap.fill", "Rezerwujesz sam",
         "Dotknij powiadomienia lub „Zarezerwuj” — otworzy się info-kierowca.pl. Wolne terminy szybko znikają, więc działaj od razu."),
        ("iphone", "W tle",
         "Gdy aplikacja jest otwarta, sprawdza regularnie. W tle iOS sam decyduje, kiedy ją wybudzić — zwykle co kilkanaście minut."),
    ]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    ForEach(Array(items.enumerated()), id: \.offset) { _, item in
                        HStack(alignment: .top, spacing: 14) {
                            IconBadge(systemName: item.0, color: Theme.blue, size: 38)
                            VStack(alignment: .leading, spacing: 4) {
                                Text(item.1).font(.headline)
                                Text(item.2).font(.subheadline).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                            }
                        }
                    }
                }
                .padding(20)
            }
            .background(Theme.background.ignoresSafeArea())
            .navigationTitle("Jak to działa")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Gotowe") { dismiss() } } }
        }
        .presentationDetents([.large])
    }
}

private struct LogCard: View {
    @EnvironmentObject private var model: AppModel
    @State private var expanded = false

    var body: some View {
        if !model.state.log.isEmpty {
            DisclosureGroup(isExpanded: $expanded) {
                VStack(alignment: .leading, spacing: 4) {
                    ForEach(Array(model.state.log.prefix(30).enumerated()), id: \.offset) { _, line in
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
