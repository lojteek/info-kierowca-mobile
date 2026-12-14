package io.github.lojteek.ikmobile.core

/**
 * Keeps searches under the portal's quota (about 10 per hour) instead of finding
 * the limit through an HTTP 429. Times are Unix epoch seconds.
 */
object SearchQuota {
    /** Accepted searches still inside the rolling window, oldest first. */
    fun recent(times: List<Long>, now: Long): List<Long> =
        times.filter { it > now - Api.RATE_LIMIT_WINDOW_SECONDS }.sorted().takeLast(Api.RATE_LIMIT_MAX_SEARCHES)

    fun record(times: List<Long>, now: Long): List<Long> = (recent(times, now) + now).takeLast(Api.RATE_LIMIT_MAX_SEARCHES)

    /** When the next search may run under our own quota, or null if it may run now. */
    fun localResumeAt(times: List<Long>, now: Long): Long? {
        val r = recent(times, now)
        if (r.size < Api.RATE_LIMIT_MAX_SEARCHES) return null
        return r.first() + Api.RATE_LIMIT_WINDOW_SECONDS + Api.RATE_LIMIT_SAFETY_SECONDS
    }

    /** x-ratelimit-reset as epoch seconds (milliseconds tolerated). */
    fun parseReset(raw: String?): Long? {
        val v = raw?.trim()?.toDoubleOrNull() ?: return null
        val seconds = if (v > 10_000_000_000.0) v / 1000.0 else v
        return if (seconds > 0) seconds.toLong() else null
    }

    fun parseRetryAfter(raw: String?, now: Long): Long? {
        val v = raw?.trim()?.toDoubleOrNull() ?: return null
        return if (v >= 0) now + v.toLong() else null
    }

    /**
     * When searching may resume after HTTP 429. Server timing wins; our own history is
     * only a fallback, and with nothing usable we wait a full window.
     */
    fun resumeAfter429(header: (String) -> String?, times: List<Long>, now: Long): Long {
        val candidates = listOfNotNull(
            parseReset(header("x-ratelimit-reset"))?.takeIf { it > now },
            parseRetryAfter(header("Retry-After"), now)?.takeIf { it > now },
        )
        if (candidates.isNotEmpty()) return candidates.max() + Api.RATE_LIMIT_SAFETY_SECONDS
        return localResumeAt(times, now) ?: (now + Api.RATE_LIMIT_WINDOW_SECONDS + Api.RATE_LIMIT_SAFETY_SECONDS)
    }

    /** After a successful search that the server says was the last one allowed. */
    fun resumeAfterLastAllowed(header: (String) -> String?, now: Long): Long? {
        if (header("x-ratelimit-remaining")?.trim() != "0") return null
        val reset = parseReset(header("x-ratelimit-reset")) ?: return null
        return if (reset > now) reset + Api.RATE_LIMIT_SAFETY_SECONDS else null
    }
}

/** Waits between failed automatic logins: 1, 2, 5, 15, 30 min. */
object ReloginBackoff {
    private val DELAYS = longArrayOf(60, 120, 300, 900, 1800)

    /** After this many consecutive failures automatic login stops until you log in by hand. */
    const val MAX_FAILURES = 4

    fun delaySeconds(failures: Int): Long = if (failures <= 0) 0 else DELAYS[(failures - 1).coerceAtMost(DELAYS.size - 1)]

    /** Failures that cannot fix themselves by retrying. */
    fun isPermanent(reason: String): Boolean = reason in setOf("invalid_credentials", "profil_zaufany_inactive", "no_credentials")
}
