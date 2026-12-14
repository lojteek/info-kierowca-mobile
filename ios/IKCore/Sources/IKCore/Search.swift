import Foundation

public struct SearchRequest {
    public let url: URL
    public let body: [String: Any]

    public var bodyData: Data { (try? JSONSerialization.data(withJSONObject: body)) ?? Data() }
}

public enum SearchError: Error { case unexpectedShape }

public enum Search {
    /// Builds the search call the site's own reservation page makes.
    ///
    /// One center uses OneCenterExam; several use MultipleCentersExams, which needs
    /// exactly five ids, so the list is padded with random other centers whose
    /// results are thrown away when parsing.
    public static func buildRequest(config: MonitorConfig, today: LocalDay, allCenterIds: [Int],
                                    shuffle: ([Int]) -> [Int] = { $0.shuffled() }) -> SearchRequest {
        let lower = searchStartDate(config.searchStartDate, today: today)
        let single = config.searchMode == .single
        let ids = single ? config.distinctIds : padOrganizationIds(config.distinctIds, allCenterIds: allCenterIds, shuffle: shuffle)
        let body: [String: Any] = [
            "startDate": lower.iso,
            "organizationId": ids,
            "category": config.category,
            "profileNumber": config.profileNumber.trimmingCharacters(in: .whitespaces),
            "profileType": "Pkk",
        ]
        return SearchRequest(url: single ? Api.oneCenterSearchURL : Api.multiCenterSearchURL, body: body)
    }

    public static func padOrganizationIds(_ wanted: [Int], allCenterIds: [Int],
                                          shuffle: ([Int]) -> [Int] = { $0.shuffled() }) -> [Int] {
        var seen = Set<Int>()
        let distinct = wanted.filter { seen.insert($0).inserted }
        if distinct.count >= Api.searchOrgIdCount { return Array(distinct.prefix(Api.searchOrgIdCount)) }
        var fillerSeen = Set(distinct)
        let filler = shuffle(allCenterIds.filter { fillerSeen.insert($0).inserted })
        return distinct + filler.prefix(Api.searchOrgIdCount - distinct.count)
    }

    private static func slot(from exam: [String: Any], config: MonitorConfig, lower: LocalDay,
                             wordId: Int, wordName: String) -> Slot? {
        guard let raw = exam["examType"] as? String, let type = ExamType(rawValue: raw),
              config.examTypes.contains(type),
              let dtString = exam[type.dateTimeField] as? String,
              let dt = SlotDateTime(api: dtString) else { return nil }
        guard dt.day >= lower, dt.hour >= config.earliestHour, dt.hour < config.latestHour else { return nil }
        let places = (exam[type.placesField] as? NSNumber)?.intValue
        if let places, places <= 0 { return nil }
        var id: String?
        if let v = exam[type.idField], !(v is NSNull) { id = "\(v)" }
        return Slot(wordId: wordId, wordName: wordName, examType: type, dateTime: dt, places: places, examId: id)
    }

    /// MultipleCentersExams returns a list of centers, each with its exams.
    public static func parseMultiCenter(_ data: Data, config: MonitorConfig, lower: LocalDay) throws -> [Slot] {
        guard let results = try JSONSerialization.jsonObject(with: data) as? [[String: Any]] else {
            throw SearchError.unexpectedShape
        }
        let watched = Set(config.organizationIds)
        var slots: [Slot] = []
        for word in results {
            guard let wordId = (word["wordId"] as? NSNumber)?.intValue, watched.contains(wordId) else { continue }
            let name = word["wordName"] as? String ?? "WORD #\(wordId)"
            for exam in word["examCollectionForDay"] as? [[String: Any]] ?? [] {
                if let s = slot(from: exam, config: config, lower: lower, wordId: wordId, wordName: name) { slots.append(s) }
            }
        }
        return slots.sorted { $0.dateTime < $1.dateTime }
    }

    /// OneCenterExam returns one object: days, each with examCollections.
    public static func parseOneCenter(_ data: Data, config: MonitorConfig, lower: LocalDay) throws -> [Slot] {
        guard let result = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw SearchError.unexpectedShape
        }
        guard let wordId = config.distinctIds.first else { return [] }
        var slots: [Slot] = []
        for day in result["examCollectionForDay"] as? [[String: Any]] ?? [] {
            for exam in day["examCollections"] as? [[String: Any]] ?? [] {
                let name = (exam["organizationName"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? "WORD #\(wordId)"
                if let s = slot(from: exam, config: config, lower: lower, wordId: wordId, wordName: name) { slots.append(s) }
            }
        }
        return slots.sorted { $0.dateTime < $1.dateTime }
    }

    public static func parse(_ data: Data, config: MonitorConfig, lower: LocalDay) throws -> [Slot] {
        config.searchMode == .single
            ? try parseOneCenter(data, config: config, lower: lower)
            : try parseMultiCenter(data, config: config, lower: lower)
    }
}

/// Keeps searches under the portal's quota instead of finding the limit through an
/// HTTP 429. Times are Unix seconds.
public enum SearchQuota {
    public static func recent(_ times: [TimeInterval], now: TimeInterval) -> [TimeInterval] {
        Array(times.filter { $0 > now - Api.rateLimitWindow }.sorted().suffix(Api.rateLimitMaxSearches))
    }

    public static func record(_ times: [TimeInterval], now: TimeInterval) -> [TimeInterval] {
        Array((recent(times, now: now) + [now]).suffix(Api.rateLimitMaxSearches))
    }

    /// When the next search may run under our own quota, or nil if it may run now.
    public static func localResumeAt(_ times: [TimeInterval], now: TimeInterval) -> TimeInterval? {
        let r = recent(times, now: now)
        guard r.count >= Api.rateLimitMaxSearches, let first = r.first else { return nil }
        return first + Api.rateLimitWindow + Api.rateLimitSafety
    }

    /// x-ratelimit-reset as Unix seconds (milliseconds tolerated).
    public static func parseReset(_ raw: String?) -> TimeInterval? {
        guard let raw, let v = Double(raw.trimmingCharacters(in: .whitespaces)) else { return nil }
        let seconds = v > 10_000_000_000 ? v / 1000 : v
        return seconds > 0 ? seconds : nil
    }

    public static func parseRetryAfter(_ raw: String?, now: TimeInterval) -> TimeInterval? {
        guard let raw, let v = Double(raw.trimmingCharacters(in: .whitespaces)), v >= 0 else { return nil }
        return now + v
    }

    /// When searching may resume after HTTP 429. Server timing wins.
    public static func resumeAfter429(header: (String) -> String?, times: [TimeInterval], now: TimeInterval) -> TimeInterval {
        let candidates = [parseReset(header("x-ratelimit-reset")), parseRetryAfter(header("Retry-After"), now: now)]
            .compactMap { $0 }.filter { $0 > now }
        if let latest = candidates.max() { return latest + Api.rateLimitSafety }
        return localResumeAt(times, now: now) ?? now + Api.rateLimitWindow + Api.rateLimitSafety
    }

    /// After a successful search that the server says was the last one allowed.
    public static func resumeAfterLastAllowed(header: (String) -> String?, now: TimeInterval) -> TimeInterval? {
        guard header("x-ratelimit-remaining")?.trimmingCharacters(in: .whitespaces) == "0",
              let reset = parseReset(header("x-ratelimit-reset")), reset > now else { return nil }
        return reset + Api.rateLimitSafety
    }
}

public struct WordCenter: Codable, Hashable, Identifiable {
    public let id: Int
    public let name: String
    public let location: String?
    public let lat: Double?
    public let lon: Double?
}

public struct LicenseCategory: Codable, Hashable, Identifiable {
    public let id: Int
    public let code: String
    public let label: String
}

public struct PkkProfile: Hashable {
    public let pkkNumber: String
    public let categoryName: String

    public static func valid(_ value: String) -> Bool {
        value.count == Api.pkkLength && value.utf8.allSatisfy { (48...57).contains($0) }
    }

    public init(pkkNumber: String, categoryName: String) {
        self.pkkNumber = pkkNumber
        self.categoryName = categoryName
    }
}

public enum StaticData {
    public static func centers(_ data: Data) -> [WordCenter] {
        ((try? JSONDecoder().decode([WordCenter].self, from: data)) ?? [])
            .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
    }

    public static func categories(_ data: Data) -> [LicenseCategory] {
        (try? JSONDecoder().decode([LicenseCategory].self, from: data)) ?? []
    }

    public static func categoryId(forName name: String, in categories: [LicenseCategory]) -> Int? {
        // The reservation service returns BE, C1E, ... while the catalogue uses B+E, C1+E.
        func normalized(_ code: String) -> String {
            code.uppercased().filter { !$0.isWhitespace && $0 != "+" }
        }
        let wanted = normalized(name)
        return categories.first { normalized($0.code) == wanted }?.id
    }

    /// Keep a numeric PKK as text before decoding JSON to avoid rounding a 20-digit integer.
    public static func pkkProfiles(_ data: Data) -> [PkkProfile] {
        let keys = ["pkknumber", "pkk", "pkkno", "numerpkk", "nrpkk", "profilenumber"]
        let categories = ["categoryname", "category", "categorycode", "kategoria", "drivinglicensecategory"]
        let pattern = #"("(?i:\#(keys.joined(separator: "|")))"\s*:\s*)([0-9]{20})(?=\s*[,}])"#
        let text = String(decoding: data, as: UTF8.self)
            .replacingOccurrences(of: pattern, with: #"$1"$2""#, options: .regularExpression)
        guard let root = try? JSONSerialization.jsonObject(with: Data(text.utf8)) else { return [] }
        var profiles: [PkkProfile] = []
        func visit(_ item: Any) {
            if let items = item as? [Any] { items.forEach(visit); return }
            guard let object = item as? [String: Any] else { return }
            var fields: [String: String] = [:]
            for (key, value) in object {
                if let string = value as? String { fields[key.lowercased()] = string }
            }
            if let raw = keys.compactMap({ fields[$0] }).first {
                let digits = raw.filter { !$0.isWhitespace }
                guard PkkProfile.valid(digits), !profiles.contains(where: { $0.pkkNumber == digits }) else { return }
                let category = categories.compactMap { fields[$0] }.first ?? ""
                profiles.append(PkkProfile(pkkNumber: digits, categoryName: category.trimmingCharacters(in: .whitespaces)))
            } else {
                for (key, value) in object where ["profiles", "pkkprofiles", "data", "items", "result", "results"].contains(key.lowercased()) {
                    visit(value)
                }
            }
        }
        visit(root)
        return profiles
    }

    /// The human-readable messages of an error reply such as
    /// [{"message":"Validation error","details":[{"message":"…"}]}], or nil.
    public static func serverMessage(_ data: Data) -> String? {
        guard let root = try? JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed]) else { return nil }
        var out: [String] = []
        func walk(_ o: Any) {
            if let a = o as? [Any] { a.forEach(walk); return }
            guard let d = o as? [String: Any] else { return }
            if let details = d["details"] as? [Any], !details.isEmpty { details.forEach(walk); return }
            if let errors = d["errors"] { walk(errors); return }
            for key in ["message", "detail", "title"] {
                if let m = d[key] as? String, !m.isEmpty { out.append(m); return }
            }
        }
        walk(root)
        let text = out.reduce(into: [String]()) { if !$0.contains($1) { $0.append($1) } }.joined(separator: "; ")
        return text.isEmpty ? nil : String(text.prefix(220))
    }

    /// The response's shape without any values (for the log when no PKK was found).
    public static func jsonShape(_ data: Data) -> String {
        guard let root = try? JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed]) else {
            return data.isEmpty ? "pusta odpowiedź" : "nie JSON (\(data.count) B)"
        }
        func keys(_ o: Any) -> String {
            if let d = o as? [String: Any] { return "{" + d.keys.sorted().joined(separator: ",") + "}" }
            if let a = o as? [Any] { return "[\(a.count)×" + (a.first.map(keys) ?? "") + "]" }
            return "wartość"
        }
        return keys(root)
    }
}
