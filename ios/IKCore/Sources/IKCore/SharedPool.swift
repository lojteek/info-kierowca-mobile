import Foundation

/// A slot another user's device reported to the shared pool. Only facts about the
/// exam slot are shared — never a session, cookie, PESEL or PKK number, and never
/// who will take it. The pool lets everyone watching the same WORD learn about a
/// free slot between their own searches; each device still queries info-kierowca.pl
/// only on its own account and within the per-account limit, so the pool adds no
/// load there.
public struct PooledSlot: Codable, Hashable {
    public let slot: Slot
    public let category: Int
    public let lastSeen: Date

    public init(slot: Slot, category: Int, lastSeen: Date) {
        self.slot = slot
        self.category = category
        self.lastSeen = lastSeen
    }
}

public enum SharedPool {
    /// Stable id for a slot in a given category, the same for every user, so two
    /// devices reporting the same slot write to one document instead of many.
    public static func docId(_ slot: Slot, category: Int) -> String {
        let d = slot.dateTime
        // Built from explicit fields (not the ISO string) so an iPhone and an
        // Android compute the same id for the same slot.
        let stamp = String(format: "%04d%02d%02d%02d%02d", d.day.year, d.day.month, d.day.day, d.hour, d.minute)
        return "\(slot.wordId)_\(category)_\(slot.examType.rawValue)_\(stamp)"
    }

    /// Pooled slots that still match the user's settings and were seen recently
    /// enough to be worth showing, converted back to `Slot`.
    public static func freshSlots(
        _ pooled: [PooledSlot],
        config: MonitorConfig,
        today: LocalDay,
        now: Date,
        freshness: TimeInterval
    ) -> [Slot] {
        let lower = searchStartDate(config.searchStartDate, today: today)
        let watched = Set(config.organizationIds)
        var seen = Set<String>()
        return pooled.filter { p in
            (p.slot.places ?? 1) > 0
                && p.category == config.category
                && watched.contains(p.slot.wordId)
                && config.examTypes.contains(p.slot.examType)
                && now.timeIntervalSince(p.lastSeen) >= 0
                && now.timeIntervalSince(p.lastSeen) <= freshness
                && p.slot.dateTime.day >= lower
                && p.slot.dateTime.hour >= config.earliestHour
                && p.slot.dateTime.hour < config.latestHour
        }
        .map(\.slot)
        .filter { seen.insert($0.signature).inserted }
        .sorted { $0.dateTime < $1.dateTime }
    }

    /// The user's own search results plus any fresh pooled slots not already in
    /// them, earliest first. The device's own results win on duplicates (they are
    /// the most direct reading), so spot counts stay the user's own.
    public static func merge(own: [Slot], pooled: [Slot]) -> [Slot] {
        var seen = Set(own.map(\.signature))
        let extra = pooled.filter { seen.insert($0.signature).inserted }
        return (own + extra).sorted { $0.dateTime < $1.dateTime }
    }
}
