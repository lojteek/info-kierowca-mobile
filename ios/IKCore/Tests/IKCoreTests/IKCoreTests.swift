import XCTest
@testable import IKCore

final class IKCoreTests: XCTestCase {
    let config = MonitorConfig(
        organizationIds: [26], category: 5, profileNumber: "12345678901234567890",
        examTypes: [.theoretical], currentSlotDate: LocalDay(year: 2026, month: 9, day: 1),
        searchStartDate: LocalDay(year: 2026, month: 8, day: 20)
    )

    func testRepeatedLargeSnapshotDoesNotCountAsNew() {
        let slots = (0..<25).map { minute in
            Slot(wordId: 26, wordName: "WORD TEST", examType: .theoretical,
                 dateTime: SlotDateTime(day: LocalDay(year: 2026, month: 8, day: 24), hour: 10, minute: minute),
                 places: 1, examId: nil)
        }
        var previous = Set<String>()
        XCTAssertEqual(CaughtSlot.newDetections(slots + slots, previous: &previous).count, 25)
        XCTAssertEqual(CaughtSlot.record([], found: slots, now: Date()).count, 20)
        XCTAssertEqual(CaughtSlot.newDetections(slots, previous: &previous).count, 0)
        XCTAssertEqual(CaughtSlot.newDetections(slots, previous: &previous).count, 0)
        XCTAssertEqual(CaughtSlot.newDetections([], previous: &previous).count, 0)
        XCTAssertEqual(CaughtSlot.newDetections([slots[0]], previous: &previous).count, 1)
    }

    func testExplicitZeroPlacesAreExcludedFromSearchAndPool() throws {
        let today = LocalDay(year: 2026, month: 8, day: 19)
        let data = Data("""
        {"examCollectionForDay":[{"examCollections":[
          {"examType":"Theoretical","theoryDateTime":"2026-08-24T11:00:00","placeTheoryAmount":0},
          {"examType":"Theoretical","theoryDateTime":"2026-08-24T11:30:00","placeTheoryAmount":-1},
          {"examType":"Theoretical","theoryDateTime":"2026-08-24T12:00:00","placeTheoryAmount":1}
        ]}]}
        """.utf8)
        let hits = try Search.parse(data, config: config, lower: today)
        XCTAssertEqual(hits.count, 1)
        let valid = try XCTUnwrap(hits.first)
        XCTAssertEqual(valid.places, 1)
        let unavailable = Slot(wordId: 26, wordName: "WORD TEST", examType: .theoretical,
                               dateTime: valid.dateTime, places: 0, examId: nil)
        let now = Date()
        let input = [unavailable, valid].map { PooledSlot(slot: $0, category: 5, lastSeen: now) }
        XCTAssertEqual(SharedPool.freshSlots(input, config: config, today: today, now: now, freshness: 60), [valid])
    }

    func testCaughtSlotsKeepFirstSightingAndLimit() {
        let a = Slot(wordId: 26, wordName: "WORD Warszawa M/E Bemowo", examType: .practice,
                     dateTime: SlotDateTime(day: LocalDay(year: 2027, month: 1, day: 5), hour: 10, minute: 20), places: 1, examId: nil)
        let b = Slot(wordId: 26, wordName: a.wordName, examType: .practice,
                     dateTime: SlotDateTime(day: LocalDay(year: 2027, month: 1, day: 6), hour: 10, minute: 20), places: 2, examId: nil)
        XCTAssertEqual(a.gain(b.dateTime.day), 1)
        XCTAssertNil(a.gain(nil))
        XCTAssertNil(a.gain(a.dateTime.day))
        var history = CaughtSlot.record([], found: [a], now: Date(timeIntervalSince1970: 1))
        history = CaughtSlot.record(history, found: [a, b], now: Date(timeIntervalSince1970: 2))
        XCTAssertEqual(history.map(\.slot.signature), [b.signature, a.signature])
        XCTAssertEqual(history.last?.foundAt, Date(timeIntervalSince1970: 1))
        var c = config
        c.organizationIds = [1, 2, 3, 4]
        XCTAssertFalse(c.problems().isEmpty)
        c.organizationIds = [1, 2, 3]
        XCTAssertTrue(c.problems().isEmpty)
    }

    func testDates() {
        XCTAssertEqual(LocalDay(iso: "2026-02-28")!.adding(days: 1).iso, "2026-03-01")
        XCTAssertEqual(SlotDateTime(api: "2026-08-20T10:05:00.000+02:00")!.iso, "2026-08-20T10:05")
        XCTAssertNil(SlotDateTime(api: "nonsense"))
        let today = LocalDay(year: 2026, month: 8, day: 9)
        XCTAssertEqual(searchStartDate(nil, today: today).iso, "2026-08-11")
        XCTAssertEqual(searchStartDate(LocalDay(year: 2026, month: 8, day: 1), today: today).iso, "2026-08-11")
        XCTAssertEqual(searchStartDate(LocalDay(year: 2026, month: 8, day: 20), today: today).iso, "2026-08-20")
    }

    func testMultiCenterRequestIsPaddedToFive() {
        var cfg = config
        cfg.organizationIds = [26, 25]
        let req = Search.buildRequest(config: cfg, today: LocalDay(year: 2026, month: 8, day: 9),
                                      allCenterIds: [1, 2, 3, 4, 25, 26, 99])
        XCTAssertEqual(req.url, Api.multiCenterSearchURL)
        let ids = req.body["organizationId"] as! [Int]
        XCTAssertEqual(ids.count, 5)
        XCTAssertEqual(Array(ids.prefix(2)), [26, 25])
        XCTAssertEqual(Set(ids).count, 5)
        XCTAssertEqual(req.body["startDate"] as? String, "2026-08-20")
        XCTAssertFalse(req.bodyData.isEmpty)
    }

    func testSingleCenterUsesOneCenterEndpoint() {
        let req = Search.buildRequest(config: config, today: LocalDay(year: 2026, month: 8, day: 9), allCenterIds: [1, 26])
        XCTAssertEqual(req.url, Api.oneCenterSearchURL)
        XCTAssertEqual((req.body["organizationId"] as! [Int]).count, 1)
    }

    func testParsesMultiCenterAndFilters() throws {
        var cfg = config
        cfg.organizationIds = [26, 25]
        cfg.earliestHour = 8
        cfg.latestHour = 16
        let body = """
        [{"wordId": 26, "wordName": "WORD Test", "examCollectionForDay": [
            {"examType": "Theoretical", "theoryDateTime": "2026-08-19T10:00:00", "placeTheoryAmount": 1},
            {"examType": "Theoretical", "theoryDateTime": "2026-08-21T10:00:00", "placeTheoryAmount": 2, "theoryId": 77},
            {"examType": "Theoretical", "theoryDateTime": "2026-08-22T17:00:00", "placeTheoryAmount": 2},
            {"examType": "Practice", "practiceDateTime": "2026-08-21T09:00:00", "placePracticeAmount": 1},
            {"examType": "Theoretical", "theoryDateTime": "2026-08-20T08:00:00", "placeTheoryAmount": 3}
        ]},
        {"wordId": 999, "wordName": "Padding", "examCollectionForDay": [
            {"examType": "Theoretical", "theoryDateTime": "2026-08-21T10:00:00", "placeTheoryAmount": 9}
        ]}]
        """
        let slots = try Search.parse(Data(body.utf8), config: cfg, lower: LocalDay(year: 2026, month: 8, day: 20))
        XCTAssertEqual(slots.map(\.dateTime.iso), ["2026-08-20T08:00", "2026-08-21T10:00"])
        XCTAssertEqual(slots[1].examId, "77")
        XCTAssertEqual(slots[1].places, 2)
    }

    func testParsesOneCenter() throws {
        let body = """
        {"examCollectionForDay": [{"examCollections": [
            {"examType": "Theoretical", "theoryDateTime": "2026-08-25T12:30:00", "placeTheoryAmount": 4, "organizationName": "WORD Kraków"}
        ]}]}
        """
        let slots = try Search.parse(Data(body.utf8), config: config, lower: LocalDay(year: 2026, month: 8, day: 20))
        XCTAssertEqual(slots.count, 1)
        XCTAssertEqual(slots[0].wordName, "WORD Kraków")
        XCTAssertTrue(slots[0].isBetter(than: LocalDay(year: 2026, month: 9, day: 1)))
        XCTAssertFalse(slots[0].isBetter(than: LocalDay(year: 2026, month: 8, day: 25)))
        let round = try JSONDecoder().decode([Slot].self, from: JSONEncoder().encode(slots))
        XCTAssertEqual(round, slots)
    }

    func testQuota() {
        let now: TimeInterval = 100_000
        let times = (0..<10).map { now - 3000 + Double($0) * 10 }
        XCTAssertEqual(SearchQuota.localResumeAt(times, now: now), times[0] + 3605)
        XCTAssertNil(SearchQuota.localResumeAt(Array(times.dropFirst()), now: now))
        let h = ["Retry-After": "120", "x-ratelimit-reset": "\(Int(now) + 60)"]
        XCTAssertEqual(SearchQuota.resumeAfter429(header: { h[$0] }, times: [], now: now), now + 125)
        XCTAssertEqual(SearchQuota.resumeAfter429(header: { _ in nil }, times: [], now: now), now + 3605)
    }

    func testUrlsAndQuoting() {
        XCTAssertTrue(AuthUrls.isPzOrigin("https://pz.gov.pl/dt/login"))
        XCTAssertFalse(AuthUrls.isPzOrigin("https://evilpz.gov.pl/"))
        XCTAssertFalse(AuthUrls.isPzOrigin("http://pz.gov.pl/"))
        XCTAssertTrue(AuthUrls.isNoProfileAlert("https://pz.gov.pl/ui/au/alert?case=pzip-wk-login-no-profile"))
        XCTAssertEqual(jsString("a\"b<"), "\"a\\\"b\\u003c\"")
    }

    func testPkkNeedsTwentyDigits() {
        XCTAssertTrue(config.problems().isEmpty)
        var c = config
        c.profileNumber = "1234567890123456789"
        XCTAssertEqual(c.problems(), ["Numer PKK ma 20 cyfr — wpisano 19"])
    }

    func testServerMessage() {
        let body = #"[{"id":"x","message":"Validation error","details":[{"message":"Zapytanie o terminy nie powiod\u0142o si\u0119"}]}]"#
        XCTAssertEqual(StaticData.serverMessage(Data(body.utf8)), "Zapytanie o terminy nie powiodło się")
        XCTAssertNil(StaticData.serverMessage(Data("<html>".utf8)))
    }

    @MainActor
    func testPkkReservationAndFallback() async {
        let reservation = URL(string: "https://info-kierowca.pl/bknd/exam/api/v1/pkk/get_profiles_for_reservation")!
        let json = Data(#"[{"pkkNumber":"01234567890123456789","categoryName":"BE"}]"#.utf8)
        var calls: [URL] = []
        let first = await PkkLookup.fetch { url in
            calls.append(url)
            return (200, json)
        }
        XCTAssertEqual(calls, [reservation])
        XCTAssertEqual(first.profiles.first?.pkkNumber, "01234567890123456789")
        let categories = StaticData.categories(Data(#"[{"id":7,"code":"B+E","label":"B+E"}]"#.utf8))
        XCTAssertEqual(StaticData.categoryId(forName: first.profiles[0].categoryName, in: categories), 7)
        calls.removeAll()
        let recovered = await PkkLookup.fetch { url in
            calls.append(url)
            return url == reservation ? (500, Data()) : (200, json)
        }
        XCTAssertEqual(calls, [reservation, Api.pkkStatusURL])
        XCTAssertEqual(recovered.profiles, first.profiles)
        XCTAssertTrue(recovered.problem.isEmpty)
    }

    @MainActor
    func testPkkServerErrorDoesNotExposeDataOrRepeatUnauthorizedCalls() async {
        for code in [200, 302, 401, 403, 429, 500] {
            var attempts = 0
            let result = await PkkLookup.fetch { _ in
                attempts += 1
                return (code, Data((code == 200 ? "[]" : "dane prywatne 12345678901234567890").utf8))
            }
            XCTAssertEqual(attempts, code == 500 ? 2 : 1)
            XCTAssertTrue(result.profiles.isEmpty)
            XCTAssertFalse(result.problem.isEmpty)
            XCTAssertFalse(result.problem.contains("prywatne"))
            XCTAssertFalse(result.problem.contains("123456"))
            if code == 500 { XCTAssertTrue(result.problem.contains("HTTP 500")) }
        }
    }

    func testPkkDoesNotReadErrorPagesOrPartialNumbers() {
        let json = #"{"profiles":[{"pkkNumber":"0123 4567 8901 2345 6789","x":{},"categoryName":"A2"},{"pkkNumber":"01234567890123456789"},{"pkkNumber":"11111111111111111111","categoryName":"B"},{"pkkNumber":"33333333333333333333x"}]}"#
        let found = StaticData.pkkProfiles(Data(json.utf8))
        XCTAssertEqual(found.map(\.pkkNumber), ["01234567890123456789", "11111111111111111111"])
        XCTAssertEqual(found.map(\.categoryName), ["A2", "B"])
        XCTAssertTrue(StaticData.pkkProfiles(Data(#"<html>"pkkNumber":"11111111111111111111"</html>"#.utf8)).isEmpty)
    }

    func testPkkProfiles() {
        let json = #"[{"pkkNumber":"12345678901234567890","categoryName":"B","pesel":"x"},{"pkkNumber":""}]"#
        XCTAssertEqual(StaticData.pkkProfiles(Data(json.utf8)), [PkkProfile(pkkNumber: "12345678901234567890", categoryName: "B")])
        let wrapped = #"{"profiles":[{"name":"Jan","PkkNumber":12345678901234567891,"category":"A2"}]}"#
        XCTAssertEqual(StaticData.pkkProfiles(Data(wrapped.utf8)), [PkkProfile(pkkNumber: "12345678901234567891", categoryName: "A2")])
        XCTAssertTrue(StaticData.pkkProfiles(Data(#"[{"pkk":"1234 5678 9012"}]"#.utf8)).isEmpty)
        XCTAssertEqual(StaticData.pkkProfiles(Data(#"{"error":"unauthorized"}"#.utf8)), [])
        XCTAssertEqual(StaticData.jsonShape(Data(wrapped.utf8)), "{profiles}")
        XCTAssertEqual(StaticData.jsonShape(Data(json.utf8)), "[2×{categoryName,pesel,pkkNumber}]")
    }

    @MainActor
    func testProfilZaufanyFlowWaitsForUserCode() async throws {
        var clock: TimeInterval = 1_000
        let site = FakeSite()
        var codeRequested = false
        let login = ProfilZaufanyLogin(
            browser: site, username: "user", password: "p\"ss",
            onCodeNeeded: {
                codeRequested = true
                site.userTypesCode()
            },
            now: { clock }, sleep: { clock += $0 }
        )
        let cookies = try await login.authenticate()
        XCTAssertTrue(codeRequested)
        XCTAssertEqual(cookies["__Secure-PUDOJT"], "new")
        XCTAssertEqual(site.typed["\"password\""], "\"p\\\"ss\"")
        XCTAssertEqual(login.state, .success)
    }

    @MainActor
    func testProfilZaufanyTimesOutWithoutCode() async {
        var clock: TimeInterval = 0
        let site = FakeSite()
        let login = ProfilZaufanyLogin(browser: site, username: "u", password: "p", now: { clock }, sleep: { clock += $0 })
        do {
            _ = try await login.authenticate()
            XCTFail("expected failure")
        } catch let e as AuthFailure {
            XCTAssertEqual(e.reason, "sms_timeout")
            XCTAssertEqual(e.state, .waitForUserCode)
        } catch {
            XCTFail("\(error)")
        }
    }
}

final class AccessTests: XCTestCase {
    func testAccessStacksPurchasesAndCountsDays() {
        let day: TimeInterval = 86400
        let d = { (n: Double) in Date(timeIntervalSince1970: n * day) }
        XCTAssertNil(Access.until(purchases: []))
        XCTAssertEqual(Access.until(purchases: [d(0)]), d(14))
        XCTAssertEqual(Access.until(purchases: [d(10), d(0)]), d(28))
        XCTAssertEqual(Access.until(purchases: [d(0), d(100)]), d(114))
        XCTAssertEqual(Access.entitlement(created: d(1), purchases: []), d(8))
        XCTAssertEqual(Access.entitlement(created: d(1), purchases: [(Access.productId, d(2))]), d(22))
        XCTAssertEqual(Access.entitlement(created: d(1), purchases: [(Access.productId, d(22)), (Access.legacyId, d(20)), ("other", d(99))]), d(64))
        XCTAssertTrue(Access.isActive(d(30), now: d(29)))
        XCTAssertFalse(Access.isActive(d(30), now: d(30)))
        XCTAssertEqual(Access.daysLeft(d(30), now: d(29).addingTimeInterval(1)), 1)
        XCTAssertEqual(Access.daysLeft(d(30), now: d(0)), 30)
        XCTAssertEqual(Access.daysLeft(d(30), now: d(31)), 0)
        XCTAssertEqual(Access.daysLabel(1), "1 dzień")
    }

    func testSharedPoolFiltersAndMerges() {
        let config = MonitorConfig(
            organizationIds: [26], category: 5, profileNumber: "12345678901234567890",
            examTypes: [.theoretical], currentSlotDate: LocalDay(year: 2026, month: 9, day: 1),
            searchStartDate: LocalDay(year: 2026, month: 8, day: 20)
        )
        let now = Date(timeIntervalSince1970: 1_000_000_000)
        let today = LocalDay(year: 2026, month: 8, day: 1)
        let fresh: TimeInterval = 15 * 60
        func slot(_ id: Int, _ type: ExamType, _ day: Int, hour: Int = 10, places: Int? = 3) -> Slot {
            Slot(wordId: id, wordName: "WORD #\(id)", examType: type,
                 dateTime: SlotDateTime(day: LocalDay(year: 2026, month: 8, day: day), hour: hour, minute: 0),
                 places: places, examId: nil)
        }
        let match = slot(26, .theoretical, 25)
        let pool: [PooledSlot] = [
            PooledSlot(slot: match, category: 5, lastSeen: now.addingTimeInterval(-60)),
            PooledSlot(slot: slot(26, .theoretical, 26), category: 5, lastSeen: now.addingTimeInterval(-fresh * 2)), // stale
            PooledSlot(slot: slot(26, .theoretical, 27), category: 2, lastSeen: now),  // wrong category
            PooledSlot(slot: slot(99, .theoretical, 28), category: 5, lastSeen: now),  // wrong center
            PooledSlot(slot: slot(26, .practice, 29), category: 5, lastSeen: now),     // wrong exam type
            PooledSlot(slot: slot(26, .theoretical, 10), category: 5, lastSeen: now),  // before start date
            PooledSlot(slot: slot(26, .theoretical, 25, places: 1), category: 5, lastSeen: now.addingTimeInterval(-90)), // duplicate
        ]
        let kept = SharedPool.freshSlots(pool, config: config, today: today, now: now, freshness: fresh)
        XCTAssertEqual(kept.map(\.signature), [match.signature])

        XCTAssertEqual(SharedPool.docId(match, category: 5), "26_5_Theoretical_202608251000")

        let own = [slot(26, .theoretical, 25, places: 9)]
        let extra = slot(26, .theoretical, 22, hour: 8)
        let merged = SharedPool.merge(own: own, pooled: [extra, slot(26, .theoretical, 25, places: 1)])
        XCTAssertEqual(merged.map(\.signature), [extra.signature, own[0].signature])
        XCTAssertEqual(merged.first { $0.signature == own[0].signature }?.places, 9)
    }
}

/// A scripted site that walks through the Profil Zaufany flow.
@MainActor
final class FakeSite: AuthBrowser {
    var url = "about:blank"
    var step = 0
    var cookies = ["__Secure-PUDOJT": "old", "__Secure-PUDOJTMD": "m", "__Host-Http-PUDO-DeviceId": "d"]
    var typed: [String: String] = [:]
    var isClosed = false

    func currentURL() async -> String? { url }
    func navigate(_ url: URL) async { self.url = url.absoluteString }
    func sessionCookies() async -> [String: String] { cookies }

    func userTypesCode() {
        url = "https://info-kierowca.pl/cases"
        cookies["__Secure-PUDOJT"] = "new"
    }

    func call(_ function: String, _ args: [String]) async -> String? {
        switch function {
        case PzScripts.selectIdentityProvider: url = "https://login.gov.pl/"; return "clicked"
        case PzScripts.formStatus: return step >= 1 ? "ready" : nil
        case PzScripts.clickLabel: step = 1; url = "https://pz.gov.pl/dt/login"; return "clicked"
        case PzScripts.setCredential: typed[args[0]] = args[1]; return "ready"
        case PzScripts.submitCredentials: step = 2; return "submitted"
        case PzScripts.challengeStatus: return step >= 2 ? "sms" : nil
        default: return nil
        }
    }
}
