import Foundation

/// A calendar day without a time zone (exam dates are Polish local dates).
public struct LocalDay: Codable, Comparable, Hashable, CustomStringConvertible {
    public let year: Int
    public let month: Int
    public let day: Int

    public static let warsaw = TimeZone(identifier: "Europe/Warsaw")!

    public init(year: Int, month: Int, day: Int) {
        self.year = year
        self.month = month
        self.day = day
    }

    /// Parses "yyyy-MM-dd" (anything after the date is ignored).
    public init?(iso: String) {
        let parts = iso.prefix(10).split(separator: "-")
        guard parts.count == 3, let y = Int(parts[0]), let m = Int(parts[1]), let d = Int(parts[2]),
              (1...12).contains(m), (1...31).contains(d) else { return nil }
        self.init(year: y, month: m, day: d)
    }

    public init(date: Date, timeZone: TimeZone = LocalDay.warsaw) {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = timeZone
        let c = cal.dateComponents([.year, .month, .day], from: date)
        self.init(year: c.year!, month: c.month!, day: c.day!)
    }

    public static func today(timeZone: TimeZone = LocalDay.warsaw) -> LocalDay { LocalDay(date: Date(), timeZone: timeZone) }

    /// Noon of this day in the given zone, for date pickers.
    public func date(timeZone: TimeZone = LocalDay.warsaw) -> Date {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = timeZone
        return cal.date(from: DateComponents(year: year, month: month, day: day, hour: 12))!
    }

    public func adding(days: Int) -> LocalDay {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "UTC")!
        let d = cal.date(from: DateComponents(year: year, month: month, day: day, hour: 12))!
        return LocalDay(date: cal.date(byAdding: .day, value: days, to: d)!, timeZone: cal.timeZone)
    }

    public var iso: String { String(format: "%04d-%02d-%02d", year, month, day) }
    public var display: String { String(format: "%02d.%02d.%04d", day, month, year) }
    public var description: String { iso }

    public static func < (a: LocalDay, b: LocalDay) -> Bool { (a.year, a.month, a.day) < (b.year, b.month, b.day) }

    public init(from decoder: Decoder) throws {
        let raw = try decoder.singleValueContainer().decode(String.self)
        guard let d = LocalDay(iso: raw) else {
            throw DecodingError.dataCorrupted(.init(codingPath: decoder.codingPath, debugDescription: "bad date \(raw)"))
        }
        self = d
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.singleValueContainer()
        try c.encode(iso)
    }
}

/// Date and time of an exam, in Polish local time as the API returns it.
public struct SlotDateTime: Codable, Comparable, Hashable, CustomStringConvertible {
    public let day: LocalDay
    public let hour: Int
    public let minute: Int

    public init(day: LocalDay, hour: Int, minute: Int) {
        self.day = day
        self.hour = hour
        self.minute = minute
    }

    /// Parses "2026-08-20T10:00:00" (seconds, fractions and offsets are ignored).
    public init?(api raw: String) {
        guard raw.count >= 16, let day = LocalDay(iso: raw) else { return nil }
        let chars = Array(raw)
        guard chars[10] == "T" || chars[10] == " ",
              let h = Int(String(chars[11...12])), let m = Int(String(chars[14...15])),
              (0...23).contains(h), (0...59).contains(m) else { return nil }
        self.init(day: day, hour: h, minute: m)
    }

    public var iso: String { String(format: "%@T%02d:%02d", day.iso, hour, minute) }
    public var display: String { String(format: "%@ %02d:%02d", day.display, hour, minute) }
    public var description: String { iso }

    public static func < (a: SlotDateTime, b: SlotDateTime) -> Bool {
        (a.day, a.hour, a.minute) < (b.day, b.hour, b.minute)
    }

    public init(from decoder: Decoder) throws {
        let raw = try decoder.singleValueContainer().decode(String.self)
        guard let v = SlotDateTime(api: raw) else {
            throw DecodingError.dataCorrupted(.init(codingPath: decoder.codingPath, debugDescription: "bad datetime \(raw)"))
        }
        self = v
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.singleValueContainer()
        try c.encode(iso)
    }
}

public enum ExamType: String, Codable, CaseIterable, Hashable {
    case theoretical = "Theoretical"
    case practice = "Practice"

    public var label: String { self == .theoretical ? "Teoria" : "Praktyka" }
    var dateTimeField: String { self == .theoretical ? "theoryDateTime" : "practiceDateTime" }
    var placesField: String { self == .theoretical ? "placeTheoryAmount" : "placePracticeAmount" }
    var idField: String { self == .theoretical ? "theoryId" : "practiceId" }
}

public enum SearchMode { case multi, single }

/// What to look for. Mirrors config.json of the desktop app.
public struct MonitorConfig: Codable, Equatable {
    public var organizationIds: [Int]
    public var category: Int
    public var profileNumber: String
    public var examTypes: Set<ExamType>
    /// Date of the exam you are already booked for; only earlier slots count as better.
    public var currentSlotDate: LocalDay?
    /// Earliest acceptable exam date (optional).
    public var searchStartDate: LocalDay?
    public var earliestHour: Int
    public var latestHour: Int
    public var pollIntervalSeconds: Int

    public init(organizationIds: [Int] = [], category: Int = 5, profileNumber: String = "",
                examTypes: Set<ExamType> = [.theoretical], currentSlotDate: LocalDay? = nil,
                searchStartDate: LocalDay? = nil, earliestHour: Int = 0, latestHour: Int = 24,
                pollIntervalSeconds: Int = Api.defaultPollInterval) {
        self.organizationIds = organizationIds
        self.category = category
        self.profileNumber = profileNumber
        self.examTypes = examTypes
        self.currentSlotDate = currentSlotDate
        self.searchStartDate = searchStartDate
        self.earliestHour = earliestHour
        self.latestHour = latestHour
        self.pollIntervalSeconds = pollIntervalSeconds
    }

    var distinctIds: [Int] {
        var seen = Set<Int>()
        return organizationIds.filter { seen.insert($0).inserted }
    }

    public var searchMode: SearchMode { distinctIds.count == 1 ? .single : .multi }

    /// Empty when the configuration can be used for searching; otherwise what is missing.
    public func problems() -> [String] {
        var p: [String] = []
        if distinctIds.isEmpty { p.append("Wybierz co najmniej jeden WORD") }
        if distinctIds.count > Api.maxWatchedCenters { p.append("Można obserwować najwyżej \(Api.maxWatchedCenters) ośrodki") }
        let pkk = profileNumber.filter(\.isNumber)
        if pkk.isEmpty { p.append("Podaj numer PKK") }
        else if pkk.count != Api.pkkLength { p.append("Numer PKK ma \(Api.pkkLength) cyfr — wpisano \(pkk.count)") }
        if category <= 0 { p.append("Wybierz kategorię") }
        if examTypes.isEmpty { p.append("Wybierz rodzaj egzaminu") }
        if !(0...23).contains(earliestHour) || !(1...24).contains(latestHour) || earliestHour >= latestHour {
            p.append("Nieprawidłowy zakres godzin")
        }
        return p
    }

    public var effectivePollInterval: Int { min(max(pollIntervalSeconds, Api.minPollInterval), Api.maxPollInterval) }
}

/// Lower search bound: the configured date, but never earlier than the site allows.
public func searchStartDate(_ configured: LocalDay?, today: LocalDay) -> LocalDay {
    let minimum = today.adding(days: Api.searchStartMinDaysAhead)
    guard let configured, configured >= minimum else { return minimum }
    return configured
}

/// One free exam slot found by a search.
public struct Slot: Codable, Hashable, Identifiable {
    public let wordId: Int
    public let wordName: String
    public let examType: ExamType
    public let dateTime: SlotDateTime
    public let places: Int?
    public let examId: String?

    public init(wordId: Int, wordName: String, examType: ExamType, dateTime: SlotDateTime, places: Int?, examId: String?) {
        self.wordId = wordId
        self.wordName = wordName
        self.examType = examType
        self.dateTime = dateTime
        self.places = places
        self.examId = examId
    }

    /// Identity used to avoid notifying twice about the same slot (ignores the spot count).
    public var signature: String { "\(wordId)|\(examType.rawValue)|\(dateTime.iso)" }
    public var id: String { signature }

    public func isBetter(than currentSlotDate: LocalDay?) -> Bool {
        guard let currentSlotDate else { return true }
        return dateTime.day < currentSlotDate
    }

    public var shortWordName: String {
        let prefix = "WORD Warszawa M/E "
        return wordName.hasPrefix(prefix) ? String(wordName.dropFirst(prefix.count)) : wordName
    }

    public var describe: String {
        var spots = ""
        if let places {
            switch places {
            case 1: spots = " · 1 miejsce"
            case 2...4: spots = " · \(places) miejsca"
            default: spots = " · \(places) miejsc"
            }
        }
        return "\(examType.label) \(dateTime.display) — \(shortWordName)\(spots)"
    }
}

/// A slot that was earlier than the current booking when it was found.
public struct CaughtSlot: Codable, Hashable, Identifiable {
    public let slot: Slot
    public let foundAt: Date

    public init(slot: Slot, foundAt: Date) {
        self.slot = slot
        self.foundAt = foundAt
    }

    public var id: String { slot.signature }

    public static let limit = 20

    /// A failed check must not replace this snapshot. Only the displayed history is capped.
    public static func newDetections(_ matches: [Slot], previous: inout Set<String>) -> [Slot] {
        var current = Set<String>()
        let new = matches.filter { current.insert($0.signature).inserted && !previous.contains($0.signature) }
        previous = current
        return new
    }

    /// Adds slots not caught before (newest first) and keeps the most recent `limit`.
    public static func record(_ history: [CaughtSlot], found: [Slot], now: Date) -> [CaughtSlot] {
        var known = Set(history.map(\.slot.signature))
        var fresh: [CaughtSlot] = []
        for slot in found where known.insert(slot.signature).inserted {
            fresh.append(CaughtSlot(slot: slot, foundAt: now))
        }
        return Array((fresh + history).prefix(limit))
    }
}

public extension Slot {
    func gain(_ current: LocalDay?) -> Int? {
        guard let current, current > dateTime.day else { return nil }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = LocalDay.warsaw
        return calendar.dateComponents([.day], from: dateTime.day.date(), to: current.date()).day
    }
}
