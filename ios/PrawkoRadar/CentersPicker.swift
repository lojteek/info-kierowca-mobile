import IKCore
import SwiftUI
import CoreLocation
import MapKit

final class CenterLocator: NSObject, ObservableObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    @Published var nearest: [WordCenter] = []
    @Published var failed = false
    @Published var locating = false

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyKilometer
    }
    func locate() {
        locating = true
        switch manager.authorizationStatus {
        case .notDetermined: manager.requestWhenInUseAuthorization()
        case .authorizedAlways, .authorizedWhenInUse: manager.requestLocation()
        default: failed = true; locating = false
        }
    }
    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        if locating && manager.authorizationStatus != .notDetermined { locate() }
    }
    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        failed = true
        locating = false
    }
    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        locating = false
        guard let here = locations.last else { failed = true; return }
        func distance(_ c: WordCenter) -> Double {
            guard let lat = c.lat, let lon = c.lon else { return .infinity }
            return here.distance(from: CLLocation(latitude: lat, longitude: lon))
        }
        nearest = Array(Catalog.centers.sorted { distance($0) < distance($1) }.prefix(Api.maxWatchedCenters))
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
    @StateObject private var locator = CenterLocator()
    @State private var showMap = false
    @State private var region = MKCoordinateRegion(center: .init(latitude: 52.1, longitude: 19.2), span: .init(latitudeDelta: 7, longitudeDelta: 11))

    private var filtered: [WordCenter] {
        guard !query.isEmpty else { return Catalog.centers }
        return Catalog.centers.filter {
            $0.name.localizedCaseInsensitiveContains(query) || ($0.location ?? "").localizedCaseInsensitiveContains(query)
        }
    }

    var body: some View {
        List {
            HStack {
                Button(locator.locating ? "Szukam…" : "Najbliższe") { locator.locate() }
                    .disabled(locator.locating)
                Spacer()
                Button(showMap ? "Ukryj mapę" : "Mapa WORD") { showMap.toggle() }
            }.buttonStyle(.borderless)
            if showMap {
                Map(coordinateRegion: $region, annotationItems: filtered) { point in
                    MapAnnotation(coordinate: .init(latitude: point.lat ?? 0, longitude: point.lon ?? 0)) {
                        Button { query = point.location?.components(separatedBy: " (").first ?? point.name } label: {
                            Image(systemName: "mappin.circle.fill").font(.title2)
                                .foregroundStyle(selection.contains(point.id) ? Theme.green : Theme.blue)
                                .background(.white, in: Circle()).accessibilityLabel(point.name)
                        }.buttonStyle(.plain)
                    }
                }.frame(height: 300)
                Text("Przybliżone położenie miejscowości · GeoNames CC BY 4.0").font(.caption)
            }
            ForEach(filtered) { center in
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
        }
        .alert("Nie udało się ustalić położenia. Wybierz ośrodki ręcznie.", isPresented: $locator.failed) {
            Button("OK") {}
        }
        .confirmationDialog("Najbliższe według położenia miejscowości", isPresented: Binding(
            get: { !locator.nearest.isEmpty }, set: { if !$0 { locator.nearest = [] } }
        ), titleVisibility: .visible) {
            Button("Zastąp wybór") {
                selection = locator.nearest.map(\.id)
                query = ""
            }
        } message: { Text(locator.nearest.map(\.name).joined(separator: "\n")) }
        .searchable(text: $query, prompt: "Miasto lub nazwa")
        .toolbar(.visible, for: .navigationBar)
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
