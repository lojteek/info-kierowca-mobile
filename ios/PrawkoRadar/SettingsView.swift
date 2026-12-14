import IKCore
import SwiftUI

struct SettingsView: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss

    @State private var pkk = ""
    @State private var category = 5
    @State private var theory = true
    @State private var practice = false
    @State private var centers: [Int] = []
    @State private var hasCurrentDate = false
    @State private var currentDate = Date()
    @State private var hasStartDate = false
    @State private var startDate = Date()
    @State private var hourFrom = 0
    @State private var hourTo = 24
    @State private var intervalMinutes = 7
    @State private var pzUser = ""
    @State private var pzPassword = ""
    @State private var hasCredentials = false
    @State private var loaded = false
    @State private var message: String?
    @State private var profiles: [PkkProfile] = []
    @State private var fetching = false

    var body: some View {
        Form {
            Section {
                HStack(spacing: 12) {
                    IconBadge(systemName: "person.text.rectangle.fill", color: Theme.blue)
                    TextField("Numer PKK", text: $pkk)
                        .keyboardType(.numberPad)
                        .font(.body.monospacedDigit())
                }
                Button {
                    Task { await fetchProfiles() }
                } label: {
                    HStack(spacing: 12) {
                        IconBadge(systemName: "arrow.down.circle.fill", color: Theme.indigo)
                        Text("Pobierz PKK i kategorię z konta")
                        Spacer()
                        if fetching { ProgressView() }
                    }
                }
                .disabled(!model.hasSession || fetching)
                Picker(selection: $category) {
                    ForEach(Catalog.categories) { Text($0.label).tag($0.id) }
                } label: {
                    RowLabel("Kategoria", icon: "car.fill", color: Theme.teal)
                }
                Toggle(isOn: $theory) { RowLabel("Egzamin teoretyczny", icon: "book.fill", color: Theme.orange) }
                Toggle(isOn: $practice) { RowLabel("Egzamin praktyczny", icon: "steeringwheel", color: Theme.green) }
            } header: {
                Text("Twój egzamin")
            }

            Section {
                NavigationLink {
                    CentersPicker(selection: $centers)
                } label: {
                    HStack(alignment: .top, spacing: 12) {
                        IconBadge(systemName: "mappin.circle.fill", color: Theme.red)
                        VStack(alignment: .leading, spacing: 4) {
                            if centers.isEmpty {
                                Text("Wybierz do \(Api.maxWatchedCenters) ośrodków…").foregroundStyle(.secondary)
                            } else {
                                ForEach(centers, id: \.self) { Text(Catalog.centerName($0)) }
                            }
                        }
                        .padding(.top, 4)
                    }
                }
            } header: {
                Text("Ośrodki WORD (maks. \(Api.maxWatchedCenters))")
            }

            Section {
                Toggle(isOn: $hasCurrentDate) { RowLabel("Mam już termin egzaminu", icon: "calendar.badge.checkmark", color: Theme.blue) }
                if hasCurrentDate {
                    DatePicker("Obecny termin", selection: $currentDate, displayedComponents: .date)
                }
                Toggle(isOn: $hasStartDate) { RowLabel("Szukaj od konkretnej daty", icon: "calendar", color: Theme.indigo) }
                if hasStartDate {
                    DatePicker("Najwcześniej", selection: $startDate,
                               in: LocalDay.today().adding(days: Api.searchStartMinDaysAhead).date()...,
                               displayedComponents: .date)
                }
                Stepper(value: $hourFrom, in: 0...23) {
                    RowLabel("Od godz. \(hourFrom):00", icon: "sunrise.fill", color: Theme.amber)
                }
                Stepper(value: $hourTo, in: 1...24) {
                    RowLabel("Do godz. \(hourTo):00", icon: "sunset.fill", color: Theme.orange)
                }
                Stepper(value: $intervalMinutes, in: (Api.minPollInterval / 60)...(Api.maxPollInterval / 60)) {
                    RowLabel("Co \(intervalMinutes) min", icon: "timer", color: Theme.slate)
                }
            } header: {
                Text("Terminy")
            } footer: {
                Text("Powiadomię tylko o terminach wcześniejszych niż obecny (bez obecnego — o każdym pasującym). Serwis pozwala na ok. 10 wyszukiwań na godzinę.")
            }

            Section {
                if hasCredentials {
                    RowLabel("Dane logowania zapisane", icon: "checkmark.shield.fill", color: Theme.green)
                    Button("Usuń dane logowania", role: .destructive) {
                        Keychain.delete()
                        hasCredentials = false
                    }
                }
                HStack(spacing: 12) {
                    IconBadge(systemName: "person.fill", color: Theme.slate)
                    TextField("Login lub e-mail", text: $pzUser)
                        .textContentType(.username)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                }
                HStack(spacing: 12) {
                    IconBadge(systemName: "key.fill", color: Theme.slate)
                    SecureField("Hasło", text: $pzPassword).textContentType(.password)
                }
                Button(hasCredentials ? "Zmień dane logowania" : "Zapisz dane logowania") { saveCredentials() }
                    .disabled(pzUser.isEmpty || pzPassword.isEmpty)
            } header: {
                Text("Profil Zaufany (opcjonalnie)")
            } footer: {
                Text("Gdy sesja wygaśnie, aplikacja sama przeklika logowanie i wpisze login i hasło — Ty tylko wpisujesz kod z SMS-a (iOS podpowie go nad klawiaturą). Dane są w pęku kluczy iPhone'a i nie opuszczają telefonu.")
            }

            Section {
                Button(role: .destructive) {
                    Task { await model.logout() }
                } label: {
                    RowLabel("Wyloguj (usuń sesję)", icon: "rectangle.portrait.and.arrow.right", color: Theme.red)
                }
            }
        }
        .navigationTitle("Ustawienia")
        .toolbar {
            ToolbarItem(placement: .confirmationAction) { Button("Zapisz") { save() } }
        }
        .alert("Ustawienia", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(message ?? "")
        }
        .confirmationDialog("Wybierz profil PKK", isPresented: Binding(get: { !profiles.isEmpty }, set: { if !$0 { profiles = [] } })) {
            ForEach(profiles, id: \.self) { p in
                Button("Kat. \(p.categoryName) — \(p.pkkNumber)") { apply(p) }
            }
        }
        .onAppear(perform: load)
    }

    private func load() {
        guard !loaded else { return }
        loaded = true
        let c = model.state.config
        pkk = (c?.profileNumber).flatMap { $0.isEmpty ? nil : $0 } ?? model.state.prefillPkk ?? ""
        category = c?.category ?? model.state.prefillCategory ?? 5
        theory = c?.examTypes.contains(.theoretical) ?? true
        practice = c?.examTypes.contains(.practice) ?? false
        centers = c?.organizationIds ?? []
        if let d = c?.currentSlotDate { hasCurrentDate = true; currentDate = d.date() }
        if let d = c?.searchStartDate { hasStartDate = true; startDate = d.date() }
        hourFrom = c?.earliestHour ?? 0
        hourTo = c?.latestHour ?? 24
        intervalMinutes = (c?.pollIntervalSeconds ?? Api.defaultPollInterval) / 60
        hasCredentials = Keychain.hasCredentials
    }

    private func save() {
        var types = Set<ExamType>()
        if theory { types.insert(.theoretical) }
        if practice { types.insert(.practice) }
        let config = MonitorConfig(
            organizationIds: centers, category: category, profileNumber: pkk.trimmingCharacters(in: .whitespaces),
            examTypes: types,
            currentSlotDate: hasCurrentDate ? LocalDay(date: currentDate) : nil,
            searchStartDate: hasStartDate ? LocalDay(date: startDate) : nil,
            earliestHour: hourFrom, latestHour: hourTo,
            pollIntervalSeconds: intervalMinutes * 60
        )
        let problems = config.problems()
        guard problems.isEmpty else {
            message = problems.joined(separator: "\n")
            return
        }
        model.state.config = config
        model.state.lastNotifiedSignature = ""
        model.log("Zapisano ustawienia")
        dismiss()
    }

    private func saveCredentials() {
        if Keychain.save(.init(username: pzUser.trimmingCharacters(in: .whitespaces), password: pzPassword)) {
            pzUser = ""
            pzPassword = ""
            hasCredentials = true
        } else {
            message = "Nie udało się zapisać danych w pęku kluczy"
        }
    }

    private func fetchProfiles() async {
        fetching = true
        defer { fetching = false }
        let result = await HTTP.request(Api.pkkProfilesURL)
        let found = result.status == 200 ? StaticData.pkkProfiles(result.data) : []
        if found.isEmpty {
            message = "Nie udało się pobrać profili (HTTP \(result.status.map(String.init) ?? "brak sieci"))"
        } else if found.count == 1 {
            apply(found[0])
        } else {
            profiles = found
        }
    }

    private func apply(_ profile: PkkProfile) {
        pkk = profile.pkkNumber
        if let id = StaticData.categoryId(forName: profile.categoryName, in: Catalog.categories) { category = id }
    }
}

/// Settings row title with a colored icon badge.
struct RowLabel: View {
    let title: String
    let icon: String
    let color: Color

    init(_ title: String, icon: String, color: Color) {
        self.title = title
        self.icon = icon
        self.color = color
    }

    var body: some View {
        HStack(spacing: 12) {
            IconBadge(systemName: icon, color: color)
            Text(title).foregroundStyle(.primary)
        }
    }
}

struct CentersPicker: View {
    @Binding var selection: [Int]
    @State private var query = ""

    private var filtered: [WordCenter] {
        guard !query.isEmpty else { return Catalog.centers }
        return Catalog.centers.filter {
            $0.name.localizedCaseInsensitiveContains(query) || ($0.location ?? "").localizedCaseInsensitiveContains(query)
        }
    }

    var body: some View {
        List(filtered) { center in
            Button {
                toggle(center.id)
            } label: {
                HStack {
                    VStack(alignment: .leading) {
                        Text(center.name)
                        if let location = center.location, !location.isEmpty, !center.name.contains(location) {
                            Text(location).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                    Spacer()
                    if selection.contains(center.id) { Image(systemName: "checkmark").foregroundStyle(Color.accentColor) }
                }
            }
            .foregroundStyle(.primary)
            .disabled(!selection.contains(center.id) && selection.count >= Api.maxWatchedCenters)
        }
        .searchable(text: $query, prompt: "Miasto lub nazwa")
        .navigationTitle("Wybrane: \(selection.count)/\(Api.maxWatchedCenters)")
    }

    private func toggle(_ id: Int) {
        if let i = selection.firstIndex(of: id) {
            selection.remove(at: i)
        } else if selection.count < Api.maxWatchedCenters {
            selection.append(id)
        }
    }
}
