package io.github.lojteek.ikmobile.core

/**
 * Endpoints and limits of info-kierowca.pl, as used by the site's own web app.
 *
 * The API is undocumented and may change at any time.
 */
object Api {
    const val BASE = "https://info-kierowca.pl"
    const val LOGIN_URL = "$BASE/login"
    const val RESERVATION_URL = "$BASE/reservation"
    const val CASES_URL = "$BASE/cases"

    const val REFRESH_URL = "$BASE/bknd/auth/api/v1/jwt/refresh"
    const val MULTI_CENTER_SEARCH_URL = "$BASE/bknd/exam/api/v1/Schedules/user/MultipleCentersExams"
    const val ONE_CENTER_SEARCH_URL = "$BASE/bknd/exam/api/v1/Schedules/user/OneCenterExam"
    const val PKK_PROFILES_URL = "$BASE/bknd/status/api/v1/pkk/get_profiles"

    /** Cookies that together make up a logged-in session. */
    val SESSION_COOKIES = setOf("__Secure-PUDOJT", "__Secure-PUDOJTMD", "__Host-Http-PUDO-DeviceId")
    const val ACCESS_TOKEN_COOKIE = "__Secure-PUDOJT"

    /** The multi-center search rejects anything but exactly five center ids. */
    const val SEARCH_ORG_ID_COUNT = 5

    /** How many WORD centers a user can watch at once (keeps the list clear). */
    const val MAX_WATCHED_CENTERS = 3

    /** How many of the nearest found slots the app surfaces and notifies about. */
    const val SHOWN_SLOTS = 3

    /** A PKK number (Profil Kandydata na Kierowcę) always has 20 digits. */
    const val PKK_LENGTH = 20

    /** Shared observation pool (Firestore): collection name and how long a pooled slot stays relevant. */
    const val POOL_COLLECTION = "slot_pool"
    const val POOL_FRESHNESS_SECONDS = 1200L

    /** The site lets you search from two days ahead at the earliest. */
    const val SEARCH_START_MIN_DAYS_AHEAD = 2L

    /** Observed absolute lifetime of one login, independent of token refreshes. */
    const val SESSION_LIFETIME_SECONDS = 3600L

    /** With Profil Zaufany the app logs in again this long before the session ends. */
    const val PROACTIVE_RELOGIN_LEAD_SECONDS = 5 * 60L

    /** The site allows about 10 searches per hour; going over can earn a ban of several hours. */
    const val RATE_LIMIT_MAX_SEARCHES = 10
    const val RATE_LIMIT_WINDOW_SECONDS = 3600L
    const val RATE_LIMIT_SAFETY_SECONDS = 5L

    /** 6 minutes = exactly 10 searches per hour, the most the site allows. */
    const val DEFAULT_POLL_INTERVAL_SECONDS = 360
    const val MIN_POLL_INTERVAL_SECONDS = 360
    const val MAX_POLL_INTERVAL_SECONDS = 1800

    fun isOwnHost(host: String?): Boolean {
        val h = (host ?: "").lowercase()
        return h == "info-kierowca.pl" || h.endsWith(".info-kierowca.pl")
    }
}
