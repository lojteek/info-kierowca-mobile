import IKCore
import SwiftUI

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
