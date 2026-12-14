import WidgetKit
import SwiftUI

struct Snapshot: TimelineEntry {
    let date = Date()
    let status: String
    let checked: Date?
}

struct Provider: TimelineProvider {
    func placeholder(in context: Context) -> Snapshot { Snapshot(status: "Mój radar", checked: nil) }

    func getSnapshot(in context: Context, completion: @escaping (Snapshot) -> Void) {
        completion(read())
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<Snapshot>) -> Void) {
        completion(Timeline(entries: [read()], policy: .after(Date().addingTimeInterval(1800))))
    }

    private func read() -> Snapshot {
        let prefs = UserDefaults(suiteName: "group.io.github.lojteek.prawkoradar")
        return Snapshot(status: prefs?.string(forKey: "status") ?? "Otwórz radar",
                        checked: prefs?.object(forKey: "checked") as? Date)
    }
}

struct RadarView: View {
    let entry: Snapshot
    private var gradient: LinearGradient {
        LinearGradient(colors: [.blue, .indigo], startPoint: .topLeading, endPoint: .bottomTrailing)
    }
    private var content: some View {
        VStack(alignment: .leading, spacing: 6) {
            Label("PrawkoRadar", systemImage: "dot.radiowaves.left.and.right").font(.caption.bold())
            Text(entry.status).font(.headline).minimumScaleFactor(0.75)
            if let checked = entry.checked {
                Text("Ostatni odczyt").font(.caption2)
                Text(checked, style: .relative).font(.caption)
            }
        }.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }
    var body: some View {
        if #available(iOS 17.0, *) {
            content.foregroundStyle(.white).containerBackground(for: .widget) { gradient }
        } else {
            content.padding().foregroundColor(.white).background(gradient)
        }
    }
}

@main
struct RadarWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "RadarWidget", provider: Provider()) { entry in
            RadarView(entry: entry)
        }
        .configurationDisplayName("PrawkoRadar")
        .description("Stan monitoringu i ostatnie sprawdzenie.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}
