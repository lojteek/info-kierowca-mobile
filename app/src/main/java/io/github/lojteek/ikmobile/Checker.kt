package io.github.lojteek.ikmobile

import android.content.Context
import io.github.lojteek.ikmobile.core.Api
import io.github.lojteek.ikmobile.core.CaughtSlot
import io.github.lojteek.ikmobile.core.MonitorConfig
import io.github.lojteek.ikmobile.core.Search
import io.github.lojteek.ikmobile.core.SearchQuota
import io.github.lojteek.ikmobile.core.StaticData
import io.github.lojteek.ikmobile.core.describe
import io.github.lojteek.ikmobile.core.searchStartDate
import java.time.LocalDate

enum class Outcome(val label: String) {
    SETUP_INCOMPLETE("Uzupełnij ustawienia"),
    NO_SESSION("Brak sesji — zaloguj się"),
    AUTH_EXPIRED("Sesja wygasła"),
    NETWORK_ERROR("Brak połączenia"),
    UNEXPECTED("Nieoczekiwana odpowiedź serwera"),
    RATE_LIMITED("Limit wyszukiwań — czekam"),
    NO_SLOT("Brak wcześniejszych terminów"),
    SLOT_FOUND("Jest wcześniejszy termin!"),
}

/**
 * One polling cycle: keep the session alive, search, compare with the current
 * booking, notify. A port of the desktop app's run_check().
 */
class Checker(
    private val context: Context,
    private val hasSession: () -> Boolean = Session::present,
    private val request: (Context, String, String, String?) -> HttpResult = Http::request,
) {
    private val store = Store(context)

    private var revision = 0L
    private var accountEpoch = 0L
    private fun stale() = store.revision != revision || Account.epoch != accountEpoch
    private fun finish(outcome: Outcome, message: String = ""): Outcome = synchronized(Store.lock) {
        if (stale()) return Outcome.SETUP_INCOMPLETE
        store.lastCheckAt = System.currentTimeMillis()
        if (outcome == Outcome.NO_SLOT || outcome == Outcome.SLOT_FOUND) {
            store.lastSuccessAt = store.lastCheckAt
        } else {
            store.hitsJson = ""
            Notifications.cancelSlots(context)
        }
        if (store.outcome != outcome.name) Stats.status(outcome.name)
        store.outcome = outcome.name
        store.message = message
        store.log("${outcome.label}${if (message.isNotBlank()) ": $message" else ""}")
        return outcome
    }

    /** Record a rate-limit block and tell the user once per block, with a live countdown. */
    private fun rateLimited(untilSec: Long, serverSide: Boolean): Outcome = synchronized(Store.lock) {
        if (stale()) return Outcome.SETUP_INCOMPLETE
        store.rateLimitUntil = untilSec
        if (store.monitoringEnabled && untilSec > store.rateLimitNotified) {
            store.rateLimitNotified = untilSec
            Notifications.rateLimited(context, untilSec * 1000)
        }
        val prefix = if (serverSide) "serwer: do " else "do "
        return finish(Outcome.RATE_LIMITED, prefix + Ui.time(untilSec * 1000))
    }

    fun run(): Outcome {
        // Sample data only: never touch the network or the real account.
        if (Demo.active) {
            store.lastCheckAt = System.currentTimeMillis()
            return Outcome.entries.firstOrNull { it.name == store.outcome } ?: Outcome.NO_SLOT
        }
        val config = synchronized(Store.lock) {
            revision = store.revision
            accountEpoch = Account.epoch
            store.config
        }
        if (config == null || config.problems().isNotEmpty()) {
            return finish(Outcome.SETUP_INCOMPLETE, config?.problems()?.joinToString("; ") ?: "")
        }
        if (!hasSession()) return finish(Outcome.NO_SESSION)
        if (stale()) return Outcome.SETUP_INCOMPLETE

        // 1. Keep the session alive (renews the short-lived access token).
        val refresh = request(context, Api.REFRESH_URL, "GET", null)
        if (stale()) return Outcome.SETUP_INCOMPLETE
        when (refresh.status) {
            null -> return finish(Outcome.NETWORK_ERROR, "nie można połączyć się z info-kierowca.pl")
            200, 204 -> {}
            // A 500 from refresh has been observed to mean an expired cookie too.
            401, 403, 404, 500 -> return finish(Outcome.AUTH_EXPIRED, "odświeżenie sesji: HTTP ${refresh.status}")
            else -> return finish(Outcome.UNEXPECTED, "odświeżenie sesji: HTTP ${refresh.status}")
        }

        // 2. Stay under the search quota.
        val nowSec = System.currentTimeMillis() / 1000
        if (store.rateLimitUntil > nowSec) return rateLimited(store.rateLimitUntil, serverSide = false)
        SearchQuota.localResumeAt(store.searchTimes, nowSec)?.let { return rateLimited(it, serverSide = false) }

        // 3. Search.
        val today = LocalDate.now()
        val search = Search.buildRequest(config, today, Catalog.centers(context).map { it.id })
        if (stale()) return Outcome.SETUP_INCOMPLETE
        val result = request(context, search.url, "POST", search.body.toString())
        return synchronized(Store.lock) {
            if (stale()) {
                // A completed search counts against the same account's quota even after a filter change.
                if (Account.epoch == accountEpoch && result.status == 200) {
                    store.searchTimes = SearchQuota.record(store.searchTimes, nowSec)
                }
                Outcome.SETUP_INCOMPLETE
            } else {
                process(result, config, today, nowSec)
            }
        }
    }

    private fun process(result: HttpResult, config: MonitorConfig, today: LocalDate, nowSec: Long): Outcome {
        when (result.status) {
            null -> return finish(Outcome.NETWORK_ERROR, "nie można połączyć się z info-kierowca.pl")
            401, 403, 500 -> return finish(Outcome.AUTH_EXPIRED, "wyszukiwanie: HTTP ${result.status}")
            429 -> return rateLimited(SearchQuota.resumeAfter429(result::header, store.searchTimes, nowSec), serverSide = true)
            200 -> {}
            else -> {
                val why = StaticData.serverMessage(result.body) ?: result.body.take(160)
                return finish(Outcome.UNEXPECTED, "wyszukiwanie: HTTP ${result.status} — $why")
            }
        }

        // An HTTP 200 used up one search even if its body turns out to be unusable.
        store.searchTimes = SearchQuota.record(store.searchTimes, nowSec)
        store.rateLimitUntil = SearchQuota.resumeAfterLastAllowed(result::header, nowSec) ?: 0L
        store.rateLimitNotified = 0L
        Notifications.cancelRateLimit(context)

        val slots = try {
            Search.parse(result.body, config, searchStartDate(config.searchStartDate, today))
        } catch (e: Exception) {
            return finish(Outcome.UNEXPECTED, "nie udało się odczytać odpowiedzi (${e.javaClass.simpleName})")
        }
        store.hits = slots
        // Share what we just observed so other watchers of these centers benefit.
        Pool.publish(slots, config.category)

        val better = slots.filter { it.isBetterThan(config.currentSlotDate) }.distinctBy { it.signature }
        val knownBefore = store.previousMatches
        store.previousMatches = better.mapTo(mutableSetOf()) { it.signature }
        if (better.isEmpty()) {
            store.lastNotifiedSignature = ""
            store.notifiedSlots = ""
            Notifications.cancelSlots(context)
            val info = if (slots.isEmpty()) "" else "${slots.size} pasujących, ale nie wcześniej niż obecny termin"
            return finish(Outcome.NO_SLOT, info)
        }
        val detected = better.filter { it.signature !in knownBefore }
        if (detected.isNotEmpty()) {
            store.caught = CaughtSlot.record(store.caught, detected, System.currentTimeMillis())
            Stats.caught(detected, config.currentSlotDate)
        }
        val best = better.first()
        // Notify only about the nearest earlier slots we have not told the user about yet,
        // so a brand-new slot alerts (also once notifications are finally allowed) but known
        // ones never alert twice.
        val delivered = store.notifiedSlots.split(',').filter { it.isNotBlank() }
        val toAnnounce = better.take(Api.SHOWN_SLOTS).filter { it.signature !in delivered }
        if (toAnnounce.isNotEmpty() && Notifications.slotFound(context, toAnnounce.first(), toAnnounce)) {
            store.lastNotifiedSignature = toAnnounce.first().signature
            store.notifiedSlots = (delivered + toAnnounce.map { it.signature }).takeLast(80).joinToString(",")
        }
        return finish(Outcome.SLOT_FOUND, best.describe())
    }
}
