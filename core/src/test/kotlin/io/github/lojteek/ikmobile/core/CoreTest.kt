package io.github.lojteek.ikmobile.core

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class CoreTest {
    private val config = MonitorConfig(
        organizationIds = listOf(26),
        category = 5,
        profileNumber = "12345678901234567890",
        examTypes = setOf(ExamType.THEORETICAL),
        currentSlotDate = LocalDate.of(2026, 9, 1),
        searchStartDate = LocalDate.of(2026, 8, 20),
    )

    @Test
    fun searchStartNeverBeforeTwoDaysAhead() {
        val today = LocalDate.of(2026, 8, 9)
        assertEquals(LocalDate.of(2026, 8, 11), searchStartDate(null, today))
        assertEquals(LocalDate.of(2026, 8, 11), searchStartDate(LocalDate.of(2026, 8, 1), today))
        assertEquals(LocalDate.of(2026, 8, 20), searchStartDate(LocalDate.of(2026, 8, 20), today))
    }

    @Test
    fun multiCenterRequestIsPaddedToFive() {
        val cfg = config.copy(organizationIds = listOf(26, 25))
        val req = Search.buildRequest(cfg, LocalDate.of(2026, 8, 9), listOf(1, 2, 3, 4, 25, 26, 99), Random(1))
        assertEquals(Api.MULTI_CENTER_SEARCH_URL, req.url)
        val ids = req.body.getJSONArray("organizationId")
        assertEquals(5, ids.length())
        assertEquals(26, ids.getInt(0))
        assertEquals(25, ids.getInt(1))
        assertEquals(5, (0 until 5).map { ids.getInt(it) }.toSet().size)
        assertEquals("2026-08-20", req.body.getString("startDate"))
        assertEquals("Pkk", req.body.getString("profileType"))
    }

    @Test
    fun singleCenterUsesOneCenterEndpoint() {
        val req = Search.buildRequest(config, LocalDate.of(2026, 8, 9), listOf(1, 2, 26))
        assertEquals(Api.ONE_CENTER_SEARCH_URL, req.url)
        assertEquals(1, req.body.getJSONArray("organizationId").length())
    }

    @Test
    fun parsesMultiCenterAndFilters() {
        val cfg = config.copy(organizationIds = listOf(26, 25), earliestHour = 8, latestHour = 16)
        val body = """
            [{"wordId": 26, "wordName": "WORD Test", "examCollectionForDay": [
                {"examType": "Theoretical", "theoryDateTime": "2026-08-19T10:00:00", "placeTheoryAmount": 1},
                {"examType": "Theoretical", "theoryDateTime": "2026-08-21T10:00:00", "placeTheoryAmount": 2, "theoryId": "abc"},
                {"examType": "Theoretical", "theoryDateTime": "2026-08-22T17:00:00", "placeTheoryAmount": 2},
                {"examType": "Practice", "practiceDateTime": "2026-08-21T09:00:00", "placePracticeAmount": 1},
                {"examType": "Theoretical", "theoryDateTime": "2026-08-20T08:00:00", "placeTheoryAmount": 3}
            ]},
            {"wordId": 999, "wordName": "Padding", "examCollectionForDay": [
                {"examType": "Theoretical", "theoryDateTime": "2026-08-21T10:00:00", "placeTheoryAmount": 9}
            ]}]
        """.trimIndent()
        val slots = Search.parse(body, cfg, LocalDate.of(2026, 8, 20))
        assertEquals(listOf("2026-08-20T08:00", "2026-08-21T10:00"), slots.map { it.dateTime.toString() })
        assertEquals("abc", slots[1].examId)
        assertEquals(2, slots[1].places)
    }

    @Test
    fun parsesOneCenter() {
        val body = """
            {"examCollectionForDay": [{"examCollections": [
                {"examType": "Theoretical", "theoryDateTime": "2026-08-25T12:30:00", "placeTheoryAmount": 4, "organizationName": "WORD Kraków"}
            ]}]}
        """.trimIndent()
        val slots = Search.parse(body, config, LocalDate.of(2026, 8, 20))
        assertEquals(1, slots.size)
        assertEquals("WORD Kraków", slots[0].wordName)
        assertEquals(26, slots[0].wordId)
        assertTrue(slots[0].isBetterThan(LocalDate.of(2026, 9, 1)))
        assertTrue(!slots[0].isBetterThan(LocalDate.of(2026, 8, 25)))
    }

    @Test
    fun slotJsonRoundTrip() {
        val s = Slot(26, "WORD X", ExamType.PRACTICE, LocalDateTime.of(2026, 1, 2, 3, 4), null, "7")
        assertEquals(1, s.gain(LocalDate.of(2026, 1, 3)))
        assertEquals(null, s.gain(null))
        assertEquals(null, s.gain(LocalDate.of(2026, 1, 2)))
        assertEquals(listOf(s), Slot.listFromJson(Slot.listToJson(listOf(s))))
    }

    @Test
    fun quota() {
        val now = 100_000L
        val times = (0 until 10).map { now - 3000 + it * 10L }
        assertEquals(times.first() + 3600 + 5, SearchQuota.localResumeAt(times, now))
        assertNull(SearchQuota.localResumeAt(times.drop(1), now))
        assertNull(SearchQuota.localResumeAt(times, now + 4000))
        val headers = mapOf("Retry-After" to "120", "x-ratelimit-reset" to "${now + 60}")
        assertEquals(now + 125, SearchQuota.resumeAfter429({ headers[it] }, emptyList(), now))
        assertEquals(now + 3605, SearchQuota.resumeAfter429({ null }, emptyList(), now))
        val real = 1_790_000_000L
        val last = mapOf("x-ratelimit-remaining" to "0", "x-ratelimit-reset" to "${(real + 300) * 1000}")
        assertEquals(real + 305, SearchQuota.resumeAfterLastAllowed({ last[it] }, real))
    }

    @Test
    fun smsCodes() {
        assertEquals("12345678", PzSms.extractCode("Operacja nr 1 z dnia 14.12.2026 godz. 10:00:00 Logowanie. Kod: 12345678"))
        assertEquals("87654321", PzSms.extractCode("Profil Zaufany: logowanie, kod 87654321"))
        assertNull(PzSms.extractCode("Twoja paczka 12345678 czeka"))
        assertNull(PzSms.extractCode(null))
    }

    @Test
    fun urls() {
        assertTrue(AuthUrls.isPzOrigin("https://pz.gov.pl/dt/login"))
        assertTrue(AuthUrls.isPzOrigin("https://podmiotyzewnetrzne.login.gov.pl/x"))
        assertTrue(!AuthUrls.isPzOrigin("https://evilpz.gov.pl/"))
        assertTrue(!AuthUrls.isPzOrigin("http://pz.gov.pl/"))
        assertTrue(AuthUrls.isAllowedAuthPage("https://sso.pwpw.pl/"))
        assertTrue(AuthUrls.isNoProfileAlert("https://pz.gov.pl/ui/au/alert?case=pzip-wk-login-no-profile"))
        assertEquals("\"a\\\"b\\u003c\"", jsString("a\"b<"))
    }

    /** A scripted site that walks through the whole Profil Zaufany flow. */
    private class FakeSite : AuthBrowser {
        var url = "about:blank"
        var step = 0
        val cookies = mutableMapOf("__Secure-PUDOJT" to "old", "__Secure-PUDOJTMD" to "m", "__Host-Http-PUDO-DeviceId" to "d")
        var typed = mutableMapOf<String, String>()
        var submittedCode: String? = null

        override fun currentUrl() = url
        override fun navigate(url: String) { this.url = url }
        override fun sessionCookies() = cookies.toMap()
        override fun call(function: String, vararg args: String): String? = when (function) {
            PzScripts.SELECT_IDENTITY_PROVIDER -> { url = "https://login.gov.pl/"; "clicked" }
            PzScripts.FORM_STATUS -> if (step >= 1) "ready" else null
            PzScripts.CLICK_LABEL -> { step = 1; url = "https://pz.gov.pl/dt/login"; "clicked" }
            PzScripts.SET_CREDENTIAL -> { typed[args[0]] = args[1]; "ready" }
            PzScripts.SUBMIT_CREDENTIALS -> { step = 2; "submitted" }
            PzScripts.CHALLENGE_STATUS -> if (step >= 2) "sms" else null
            PzScripts.SET_OTP -> "ready"
            PzScripts.SUBMIT_OTP -> {
                submittedCode = args[0]
                url = "https://info-kierowca.pl/cases"
                cookies["__Secure-PUDOJT"] = "new"
                "submitted"
            }
            else -> null
        }
    }

    @Test
    fun caughtSlotsKeepFirstSightingAndLimit() {
        val a = Slot(26, "WORD Warszawa M/E Bemowo", ExamType.PRACTICE, java.time.LocalDateTime.of(2027, 1, 5, 10, 20), 1, null)
        val b = a.copy(dateTime = a.dateTime.plusDays(1))
        var history = CaughtSlot.record(emptyList(), listOf(a), 1_000)
        history = CaughtSlot.record(history, listOf(a.copy(places = 3), b), 2_000)
        assertEquals(listOf(b.signature, a.signature), history.map { it.slot.signature })
        assertEquals(1_000, history.last().foundAtMillis)
        assertEquals(history, CaughtSlot.listFromJson(CaughtSlot.listToJson(history)))
        val many = (1..30L).map { a.copy(dateTime = a.dateTime.plusHours(it)) }
        assertEquals(CaughtSlot.LIMIT, CaughtSlot.record(history, many, 3_000).size)
        assertTrue(config.copy(organizationIds = listOf(1, 2, 3, 4)).problems().isNotEmpty())
        assertTrue(config.copy(organizationIds = listOf(1, 2, 3)).problems().isEmpty())
    }

    @Test
    fun profilZaufanyHappyPath() {
        var now = 1_000_000L
        val site = FakeSite()
        val codes = listOf(ReceivedCode("11111111", now - 60_000))
        val otp = OtpSource { since ->
            val fresh = if (site.step >= 2) listOf(ReceivedCode("22334455", now)) else emptyList()
            (codes + fresh).filter { it.receivedAtMillis >= since }
        }
        val login = ProfilZaufanyLogin(site, otp, "user", "p\"ss", clock = { now }, sleep = { now += it })
        val cookies = login.authenticate()
        assertEquals("new", cookies["__Secure-PUDOJT"])
        assertEquals("\"22334455\"", site.submittedCode)
        assertEquals("\"p\\\"ss\"", site.typed["\"password\""])
        assertEquals(PzState.SUCCESS, login.state)
    }

    @Test
    fun profilZaufanyTimesOutWithoutSms() {
        var now = 0L
        val site = FakeSite()
        val login = ProfilZaufanyLogin(site, { emptyList() }, "u", "p", clock = { now }, sleep = { now += it })
        val e = assertFailsWith<AuthFailure> { login.authenticate() }
        assertEquals("sms_timeout", e.reason)
        assertEquals(PzState.WAIT_FOR_SMS, e.state)
    }

    @Test
    fun accessStacksPurchasesAndCountsDays() {
        val day = 24L * 60 * 60 * 1000
        assertEquals(0L, Access.until(emptyList()))
        assertEquals(14 * day, Access.until(listOf(0L)))
        // A second purchase while still active extends from the current end.
        assertEquals(28 * day, Access.until(listOf(10 * day, 0L)))
        // A purchase after expiry starts from its own time.
        assertEquals(114 * day, Access.until(listOf(0L, 100 * day)))
        assertEquals(8 * day, Access.entitlement(day, emptyList()))
        assertEquals(22 * day, Access.entitlement(day, listOf(Access.PRODUCT_ID to 2 * day)))
        assertEquals(64 * day, Access.entitlement(day, listOf(Access.PRODUCT_ID to 22 * day, Access.LEGACY_ID to 20 * day, "other" to 99 * day)))
        assertTrue(Access.isActive(30 * day, 29 * day))
        assertTrue(!Access.isActive(30 * day, 30 * day))
        assertEquals(1, Access.daysLeft(30 * day, 29 * day + 1))
        assertEquals(30, Access.daysLeft(30 * day, 0))
        assertEquals(0, Access.daysLeft(30 * day, 31 * day))
        assertEquals("1 dzień", Access.daysLabel(1))
        assertEquals("5 dni", Access.daysLabel(5))
    }

    @Test
    fun pkkNeedsTwentyDigits() {
        assertTrue(config.problems().isEmpty())
        assertEquals(listOf("Numer PKK ma 20 cyfr — wpisano 19"), config.copy(profileNumber = "1234567890123456789").problems())
        assertEquals(listOf("Podaj numer PKK"), config.copy(profileNumber = " ").problems())
    }

    @Test
    fun serverMessageReadsValidationDetails() {
        val body = """[{"id":"x","message":"Validation error","type":"Validation","details":[{"message":"Zapytanie o terminy nie powiod\u0142o si\u0119"}]}]"""
        assertEquals("Zapytanie o terminy nie powiodło się", StaticData.serverMessage(body))
        assertEquals("Bad", StaticData.serverMessage("""{"title":"Bad"}"""))
        assertNull(StaticData.serverMessage("<html>"))
    }

    @Test
    fun sharedPoolFiltersAndMerges() {
        val today = LocalDate.of(2026, 8, 1)
        val now = 1_000_000_000_000L
        val fresh = 15 * 60 * 1000L
        fun slot(id: Int, type: ExamType, dt: LocalDateTime, places: Int? = 3) =
            Slot(id, "WORD #$id", type, dt, places, null)

        val match = slot(26, ExamType.THEORETICAL, LocalDateTime.of(2026, 8, 25, 10, 0))
        val pool = listOf(
            PooledSlot(match, 5, now - 60_000),                                                   // kept
            PooledSlot(slot(26, ExamType.THEORETICAL, LocalDateTime.of(2026, 8, 26, 11, 0)), 5, now - fresh * 2), // stale
            PooledSlot(slot(26, ExamType.THEORETICAL, LocalDateTime.of(2026, 8, 27, 9, 0)), 2, now),  // wrong category
            PooledSlot(slot(99, ExamType.THEORETICAL, LocalDateTime.of(2026, 8, 28, 9, 0)), 5, now),  // wrong center
            PooledSlot(slot(26, ExamType.PRACTICE, LocalDateTime.of(2026, 8, 29, 9, 0)), 5, now),     // wrong exam type
            PooledSlot(slot(26, ExamType.THEORETICAL, LocalDateTime.of(2026, 8, 10, 10, 0)), 5, now),  // before start date
            PooledSlot(slot(26, ExamType.THEORETICAL, LocalDateTime.of(2026, 8, 25, 10, 0), places = 1), 5, now - 90_000), // duplicate of match
        )
        val kept = SharedPool.freshSlots(pool, config, today, now, fresh)
        assertEquals(listOf(match.signature), kept.map { it.signature })

        // Stable, user-independent document id.
        assertEquals("26_5_Theoretical_202608251000", SharedPool.docId(match, 5))
        assertEquals(SharedPool.docId(match, 5), SharedPool.docId(match.copy(places = 1), 5))

        // Own results win on duplicates; everything sorted earliest first.
        val own = listOf(slot(26, ExamType.THEORETICAL, LocalDateTime.of(2026, 8, 25, 10, 0), places = 9))
        val extra = slot(26, ExamType.THEORETICAL, LocalDateTime.of(2026, 8, 22, 8, 0))
        val merged = SharedPool.merge(own, listOf(extra, own.first().copy(places = 1)))
        assertEquals(listOf(extra.signature, own.first().signature), merged.map { it.signature })
        assertEquals(9, merged.first { it.signature == own.first().signature }.places)
    }

    @Test
    fun pkkProfilesTolerateShapes() {
        val plain = """[{"pkkNumber":"12345678901234567890","categoryName":"B","pesel":"x"},{"pkkNumber":""}]"""
        assertEquals(listOf(PkkProfile("12345678901234567890", "B")), StaticData.parsePkkProfiles(plain))
        val wrapped = """{"profiles":[{"name":"Jan","PkkNumber":12345678901234567891,"category":"A2"}]}"""
        assertEquals(listOf(PkkProfile("12345678901234567891", "A2")), StaticData.parsePkkProfiles(wrapped))
        val noCategory = """[{"pkk":"1234 5678 9012"}]"""
        assertEquals(listOf(PkkProfile("123456789012", "")), StaticData.parsePkkProfiles(noCategory))
        assertEquals(emptyList<PkkProfile>(), StaticData.parsePkkProfiles("""{"error":"unauthorized"}"""))
        assertEquals("{profiles}", StaticData.jsonShape(wrapped))
        assertEquals("[2×{categoryName,pesel,pkkNumber}]", StaticData.jsonShape(plain))
    }
}
