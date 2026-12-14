package io.github.lojteek.ikmobile

import android.content.Context
import io.github.lojteek.ikmobile.core.Api
import io.github.lojteek.ikmobile.core.CaughtSlot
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
class Checker(private val context: Context) {
    private val store = Store(context)

    private fun finish(outcome: Outcome, message: String = ""): Outcome {
        store.lastCheckAt = System.currentTimeMillis()
        store.outcome = outcome.name
        store.message = message
        store.log("${outcome.label}${if (message.isNotBlank()) ": $message" else ""}")
        return outcome
    }

    fun run(): Outcome {
        // Sample data only: never touch the network or the real account.
        if (Demo.active) {
            store.lastCheckAt = System.currentTimeMillis()
            return Outcome.entries.firstOrNull { it.name == store.outcome } ?: Outcome.NO_SLOT
        }
        val config = store.config
        if (config == null || config.problems().isNotEmpty()) {
            return finish(Outcome.SETUP_INCOMPLETE, config?.problems()?.joinToString("; ") ?: "")
        }
        if (!Session.present()) return finish(Outcome.NO_SESSION)

        // 1. Keep the session alive (renews the short-lived access token).
        val refresh = Http.request(context, Api.REFRESH_URL)
        when (refresh.status) {
            null -> return finish(Outcome.NETWORK_ERROR, "nie można połączyć się z info-kierowca.pl")
            200, 204 -> {}
            // A 500 from refresh has been observed to mean an expired cookie too.
            401, 403, 404, 500 -> return finish(Outcome.AUTH_EXPIRED, "odświeżenie sesji: HTTP ${refresh.status}")
            else -> return finish(Outcome.UNEXPECTED, "odświeżenie sesji: HTTP ${refresh.status}")
        }

        // 2. Stay under the search quota.
        val nowSec = System.currentTimeMillis() / 1000
        if (store.rateLimitUntil > nowSec) return finish(Outcome.RATE_LIMITED, "do ${Ui.time(store.rateLimitUntil * 1000)}")
        SearchQuota.localResumeAt(store.searchTimes, nowSec)?.let {
            store.rateLimitUntil = it
            return finish(Outcome.RATE_LIMITED, "do ${Ui.time(it * 1000)}")
        }

        // 3. Search.
        val today = LocalDate.now()
        val request = Search.buildRequest(config, today, Catalog.centers(context).map { it.id })
        val result = Http.request(context, request.url, "POST", request.body.toString())
        when (result.status) {
            null -> return finish(Outcome.NETWORK_ERROR, "nie można połączyć się z info-kierowca.pl")
            401, 403, 500 -> return finish(Outcome.AUTH_EXPIRED, "wyszukiwanie: HTTP ${result.status}")
            429 -> {
                store.rateLimitUntil = SearchQuota.resumeAfter429(result::header, store.searchTimes, nowSec)
                return finish(Outcome.RATE_LIMITED, "serwer: do ${Ui.time(store.rateLimitUntil * 1000)}")
            }
            200 -> {}
            else -> {
                val why = StaticData.serverMessage(result.body) ?: result.body.take(160)
                return finish(Outcome.UNEXPECTED, "wyszukiwanie: HTTP ${result.status} — $why")
            }
        }

        // An HTTP 200 used up one search even if its body turns out to be unusable.
        store.searchTimes = SearchQuota.record(store.searchTimes, nowSec)
        store.rateLimitUntil = SearchQuota.resumeAfterLastAllowed(result::header, nowSec) ?: 0L

        val slots = try {
            Search.parse(result.body, config, searchStartDate(config.searchStartDate, today))
        } catch (e: Exception) {
            return finish(Outcome.UNEXPECTED, "nie udało się odczytać odpowiedzi (${e.javaClass.simpleName})")
        }
        store.hits = slots

        val better = slots.filter { it.isBetterThan(config.currentSlotDate) }
        if (better.isEmpty()) {
            store.lastNotifiedSignature = ""
            val info = if (slots.isEmpty()) "" else "${slots.size} pasujących, ale nie wcześniej niż obecny termin"
            return finish(Outcome.NO_SLOT, info)
        }
        store.caught = CaughtSlot.record(store.caught, better, System.currentTimeMillis())
        val best = better.first()
        if (best.signature != store.lastNotifiedSignature) {
            store.lastNotifiedSignature = best.signature
            Notifications.slotFound(context, best, better)
        }
        return finish(Outcome.SLOT_FOUND, best.describe())
    }
}
