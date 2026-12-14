import IKCore
import SwiftUI

/// First-run setup: connect info-kierowca.pl, pick WORDs, exam and category, then dates.
struct OnboardingView: View {
    @EnvironmentObject private var model: AppModel
    @State private var step: Int
    @State private var sheet: Edit?
    @State private var fetchedPkk = false

    private static let steps = 4

    private enum Edit: String, Identifiable {
        case currentDate, startDate, hours, pkk
        var id: String { rawValue }
    }

    init(startStep: Int = 0) {
        _step = State(initialValue: startStep)
    }

    private var config: MonitorConfig { model.state.config ?? AppModel.emptyConfig }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                topBar
                ScrollView {
                    VStack(alignment: .leading, spacing: 18) {
                        switch step {
                        case 0: connectStep
                        case 1: centersStep
                        case 2: examStep
                        default: whenStep
                        }
                    }
                    .padding(.horizontal, 20)
                    .padding(.top, 8)
                    .padding(.bottom, 24)
                    .id(step)
                    .transition(.asymmetric(insertion: .move(edge: .trailing).combined(with: .opacity), removal: .opacity))
                }
                bottomBar
            }
            .background(Theme.background.ignoresSafeArea())
            .toolbar(.hidden, for: .navigationBar)
        }
        .sheet(item: $sheet) { which in
            switch which {
            case .currentDate:
                DateSheet(title: "Obecny termin egzaminu", clearLabel: "Nie mam terminu", value: config.currentSlotDate) { d in
                    model.editConfig { $0.currentSlotDate = d }
                }
            case .startDate:
                DateSheet(title: "Szukaj od dnia", clearLabel: "Jak najwcześniej", value: config.searchStartDate) { d in
                    model.editConfig { $0.searchStartDate = d }
                }
            case .hours:
                HoursSheet(from: config.earliestHour, to: config.latestHour) { from, to in
                    model.editConfig { $0.earliestHour = from; $0.latestHour = to }
                }
            case .pkk:
                PkkSheet(value: config.profileNumber) { pkk, category in
                    model.editConfig { $0.profileNumber = pkk; if let category { $0.category = category } }
                }
            }
        }
        .onChange(of: model.hasSession) { connected in
            if connected { Task { await prefillFromAccount() } }
        }
    }

    // MARK: Chrome

    private var topBar: some View {
        HStack(spacing: 14) {
            Button { go(step - 1) } label: {
                Image(systemName: "chevron.left")
                    .font(.body.weight(.bold))
                    .frame(width: 40, height: 40)
                    .background(Theme.card, in: Circle())
            }
            .opacity(step > 0 ? 1 : 0)
            .disabled(step == 0)
            HStack(spacing: 6) {
                ForEach(0..<Self.steps, id: \.self) { i in
                    Capsule()
                        .fill(i <= step ? AnyShapeStyle(LinearGradient(colors: [Theme.blue, Theme.indigo], startPoint: .leading, endPoint: .trailing))
                                        : AnyShapeStyle(Color.secondary.opacity(0.2)))
                        .frame(height: 6)
                }
            }
            Text("\(step + 1)/\(Self.steps)")
                .font(.subheadline.weight(.semibold).monospacedDigit())
                .foregroundStyle(.secondary)
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 10)
    }

    @ViewBuilder
    private var bottomBar: some View {
        VStack(spacing: 8) {
            switch step {
            case 0:
                if model.hasSession {
                    next("Dalej") { go(1) }
                } else {
                    Button { model.sheet = .login(auto: false) } label: { Text("Połącz konto").primaryButton() }
                        .buttonStyle(PressableStyle())
                    Button { go(1) } label: { Text("Zrobię to później").secondaryButton() }
                        .buttonStyle(PressableStyle())
                }
            case 1:
                next(config.organizationIds.isEmpty ? "Wybierz ośrodek" : "Dalej", enabled: !config.organizationIds.isEmpty) { go(2) }
            case 2:
                next(config.profileNumber.isEmpty ? "Uzupełnij numer PKK" : "Dalej",
                     enabled: !config.profileNumber.isEmpty && !config.examTypes.isEmpty) { go(3) }
            default:
                next("Włącz radar", icon: "dot.radiowaves.left.and.right") { finish() }
            }
        }
        .padding(.horizontal, 20)
        .padding(.top, 10)
        .padding(.bottom, 8)
        .background(Theme.background)
    }

    private func next(_ title: String, icon: String? = nil, enabled: Bool = true, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if let icon { Image(systemName: icon) }
                Text(title)
            }
            .primaryButton(enabled: enabled)
        }
        .buttonStyle(PressableStyle())
        .disabled(!enabled)
    }

    private func heading(_ title: String, _ subtitle: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(.system(size: 30, weight: .heavy)).tracking(-0.4)
            Text(subtitle).font(.body).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
        }
        .padding(.top, 6)
    }

    // MARK: Steps

    private var connectStep: some View {
        VStack(alignment: .leading, spacing: 18) {
            heading("Połącz info-kierowca.pl", "Terminy sprawdzam na Twoim koncie info-kierowca.pl — tak samo, jak robisz to w przeglądarce.")
            HStack(spacing: 14) {
                IconBadge(systemName: model.hasSession ? "checkmark" : "building.columns.fill",
                          color: model.hasSession ? Theme.green : Theme.blue, size: 48)
                VStack(alignment: .leading, spacing: 3) {
                    Text(model.hasSession ? "Połączono" : "Logowanie przez login.gov.pl")
                        .font(.headline)
                        .foregroundStyle(model.hasSession ? Theme.green : .primary)
                    Text(model.hasSession ? "Konto info-kierowca.pl jest połączone." : "Profil Zaufany, mObywatel lub bankowość.")
                        .font(.subheadline).foregroundStyle(.secondary)
                }
            }
            .card()
            VStack(alignment: .leading, spacing: 14) {
                bullet("lock.fill", "Nie znamy Twojego hasła — logujesz się na stronie rządowej.")
                bullet("magnifyingglass", "Szukam tylko terminów; nic nie rezerwuję bez Ciebie.")
                bullet("key.fill", "Później możesz włączyć automatyczne logowanie (zakładka Profil).")
            }
            .padding(.horizontal, 4)
        }
    }

    private func bullet(_ icon: String, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: icon).foregroundStyle(Theme.blue).frame(width: 22)
            Text(text).font(.subheadline).fixedSize(horizontal: false, vertical: true)
        }
    }

    private var centersStep: some View {
        VStack(alignment: .leading, spacing: 18) {
            heading("Gdzie zdajesz?", "Wybierz do \(Api.maxWatchedCenters) ośrodków WORD. Jedno sprawdzenie obejmuje wszystkie.")
            VStack(spacing: 0) {
                ForEach(config.organizationIds, id: \.self) { id in
                    HStack(spacing: 12) {
                        IconBadge(systemName: "mappin", color: Theme.blue, size: 32)
                        Text(ConfigSummary.shortName(Catalog.centerName(id))).font(.body.weight(.medium))
                        Spacer()
                        Button {
                            model.editConfig { $0.organizationIds.removeAll { $0 == id } }
                        } label: {
                            Image(systemName: "xmark.circle.fill").font(.title3).foregroundStyle(.tertiary)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.vertical, 10)
                    Divider().padding(.leading, 44)
                }
                if config.organizationIds.count < Api.maxWatchedCenters {
                    NavigationLink {
                        CentersPicker(selection: Binding(
                            get: { model.state.config?.organizationIds ?? [] },
                            set: { ids in model.editConfig { $0.organizationIds = ids } }
                        ))
                    } label: {
                        HStack(spacing: 12) {
                            Image(systemName: "plus").font(.body.weight(.bold)).frame(width: 32, height: 32)
                                .foregroundStyle(Theme.blue)
                                .background(Theme.blue.opacity(0.12), in: RoundedRectangle(cornerRadius: 9, style: .continuous))
                            Text(config.organizationIds.isEmpty ? "Wybierz ośrodek WORD" : "Dodaj kolejny ośrodek")
                                .font(.body.weight(.semibold)).foregroundStyle(Theme.blue)
                            Spacer()
                            Image(systemName: "chevron.right").font(.caption.weight(.bold)).foregroundStyle(.tertiary)
                        }
                        .padding(.vertical, 10)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            .card(padding: 14)
            Text(config.organizationIds.isEmpty ? "Nie wybrano ośrodka" : "Wybrano \(config.organizationIds.count) z \(Api.maxWatchedCenters)")
                .font(.footnote).foregroundStyle(.secondary).padding(.horizontal, 4)
        }
    }

    private var examStep: some View {
        VStack(alignment: .leading, spacing: 18) {
            heading("Jaki egzamin?", "Powiadomię Cię tylko o egzaminach, które Cię interesują.")
            label("Egzamin")
            HStack(spacing: 12) {
                typeCard(.theoretical, icon: "book.fill", title: "Teoria", subtitle: "test na komputerze")
                typeCard(.practice, icon: "car.fill", title: "Praktyka", subtitle: "jazda po mieście")
            }
            label("Kategoria")
            FlowLayout(spacing: 8) {
                ForEach(quickCategories, id: \.id) { cat in
                    let on = config.category == cat.id
                    Button { model.editConfig { $0.category = cat.id } } label: {
                        Text(cat.code)
                            .font(.body.weight(.semibold))
                            .padding(.horizontal, 18)
                            .padding(.vertical, 10)
                            .foregroundStyle(on ? Color.white : Color.primary)
                            .background(on ? AnyShapeStyle(LinearGradient(colors: [Theme.blue, Theme.indigo], startPoint: .leading, endPoint: .trailing))
                                           : AnyShapeStyle(Theme.card), in: Capsule())
                            .overlay(Capsule().strokeBorder(on ? .clear : Color.secondary.opacity(0.2)))
                    }
                    .buttonStyle(.plain)
                }
                Menu {
                    ForEach(Catalog.categories) { cat in
                        Button("\(cat.code) — \(ConfigSummary.categoryName(cat.code))") { model.editConfig { $0.category = cat.id } }
                    }
                } label: {
                    Text("Inna…")
                        .font(.body.weight(.semibold))
                        .padding(.horizontal, 18)
                        .padding(.vertical, 10)
                        .foregroundStyle(Theme.blue)
                }
            }
            if let cat = Catalog.categories.first(where: { $0.id == config.category }) {
                Text("Kategoria \(cat.code): \(ConfigSummary.categoryName(cat.code))")
                    .font(.footnote).foregroundStyle(.secondary).padding(.horizontal, 4)
            }
            label("Numer PKK")
            VStack(alignment: .leading, spacing: 8) {
                Button { sheet = .pkk } label: {
                    ValueRow(icon: "person.text.rectangle.fill", title: "PKK",
                             value: config.profileNumber.isEmpty ? "Uzupełnij" : config.profileNumber, warn: config.profileNumber.isEmpty)
                }
                .buttonStyle(.plain)
                Text(fetchedPkk ? "Pobrałem go z Twojego konta info-kierowca.pl — sprawdź, czy się zgadza."
                     : model.hasSession ? "Znajdziesz go na info-kierowca.pl albo u instruktora."
                     : "Po połączeniu konta info-kierowca.pl uzupełnię go sam.")
                    .font(.footnote).foregroundStyle(.secondary)
            }
            .card(padding: 14)
        }
        .task { if config.profileNumber.isEmpty && model.hasSession { await prefillFromAccount() } }
    }

    private var quickCategories: [LicenseCategory] {
        let codes = ["B", "A", "A2", "AM", "C", "B+E"]
        return codes.compactMap { code in Catalog.categories.first { $0.code == code } }
    }

    private func label(_ text: String) -> some View {
        Text(text.uppercased()).font(.caption.weight(.bold)).foregroundStyle(.secondary).tracking(0.6).padding(.horizontal, 4)
    }

    private func typeCard(_ type: ExamType, icon: String, title: String, subtitle: String) -> some View {
        let on = config.examTypes.contains(type)
        return Button {
            model.editConfig { c in
                if c.examTypes.contains(type) { c.examTypes.remove(type) } else { c.examTypes.insert(type) }
            }
        } label: {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Image(systemName: icon).font(.title2).foregroundStyle(on ? Color.white : Theme.blue)
                    Spacer()
                    Image(systemName: on ? "checkmark.circle.fill" : "circle")
                        .font(.title3)
                        .foregroundStyle(on ? Color.white : Color.secondary.opacity(0.4))
                }
                Text(title).font(.headline).foregroundStyle(on ? Color.white : Color.primary)
                Text(subtitle).font(.footnote).foregroundStyle(on ? Color.white.opacity(0.85) : Color.secondary)
            }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(on ? AnyShapeStyle(LinearGradient(colors: [Theme.blue, Theme.indigo], startPoint: .topLeading, endPoint: .bottomTrailing))
                           : AnyShapeStyle(Theme.card), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(on ? .clear : Color.secondary.opacity(0.15)))
        }
        .buttonStyle(PressableStyle())
    }

    private var whenStep: some View {
        VStack(alignment: .leading, spacing: 18) {
            heading("Kiedy?", "Szukam terminów wcześniejszych niż Twój obecny. Wszystkie pola są opcjonalne.")
            VStack(spacing: 0) {
                Button { sheet = .currentDate } label: {
                    ValueRow(icon: "calendar.badge.checkmark", title: "Mój obecny termin", value: config.currentSlotDate?.display ?? "nie mam")
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 44)
                Button { sheet = .hours } label: {
                    ValueRow(icon: "clock.fill", title: "Godziny", value: ConfigSummary.hours(config.earliestHour, config.latestHour))
                }
                .buttonStyle(.plain)
                Divider().padding(.leading, 44)
                Button { sheet = .startDate } label: {
                    ValueRow(icon: "calendar", title: "Szukaj od", value: config.searchStartDate?.display ?? "jak najwcześniej")
                }
                .buttonStyle(.plain)
            }
            .card(padding: 12)
            VStack(alignment: .leading, spacing: 8) {
                Label("Radar będzie szukał", systemImage: "dot.radiowaves.left.and.right")
                    .font(.subheadline.weight(.bold)).foregroundStyle(Theme.blue)
                Text(ConfigSummary.text(model.state.config)).font(.body.weight(.medium))
                Text("Sprawdzam bez przerwy — dostaniesz powiadomienie, gdy pojawi się wcześniejszy termin.")
                    .font(.footnote).foregroundStyle(.secondary)
            }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.blue.opacity(0.08), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        }
    }

    // MARK: Actions

    private func go(_ target: Int) {
        guard target >= 0 else { return }
        if target == 1 && model.state.config == nil { model.editConfig { _ in } }
        withAnimation(.easeInOut(duration: 0.25)) { step = min(target, Self.steps - 1) }
    }

    private func prefillFromAccount() async {
        guard config.profileNumber.isEmpty else { return }
        if let pkk = model.state.prefillPkk {
            model.editConfig { c in
                c.profileNumber = pkk
                if let cat = model.state.prefillCategory { c.category = cat }
            }
            fetchedPkk = true
            return
        }
        let owner = model.state.ownerID
        guard let profile = await PkkFetcher.fetch(), !Task.isCancelled,
              model.state.ownerID == owner, !model.clearingAccount, config.profileNumber.isEmpty else { return }
        model.editConfig { c in
            c.profileNumber = profile.pkkNumber
            if let cat = StaticData.categoryId(forName: profile.categoryName, in: Catalog.categories) { c.category = cat }
        }
        fetchedPkk = true
    }

    private func finish() {
        model.state.onboarded = true
        model.log("Zapisano ustawienia")
        model.screenOverride = nil
        model.tab = "monitoring"
        if model.hasAccess && model.state.config?.problems().isEmpty == true { model.startMonitoring() }
    }
}
