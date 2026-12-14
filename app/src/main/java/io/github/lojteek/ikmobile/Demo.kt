package io.github.lojteek.ikmobile

import android.content.Context
import io.github.lojteek.ikmobile.core.ExamType
import io.github.lojteek.ikmobile.core.MonitorConfig
import io.github.lojteek.ikmobile.core.Slot
import io.github.lojteek.ikmobile.core.describe
import java.time.LocalDate

/**
 * Sample data instead of the real account: for trying the app out and for
 * screenshots. Uses a separate preferences file, so real settings stay untouched.
 */
object Demo {
    const val FILE = "ik_demo"

    @Volatile var active = false
        private set

    fun enable(context: Context) {
        active = true
        val store = Store(context)
        store.prefs.edit().clear().commit()
        val today = LocalDate.now()
        fun slot(word: Int, name: String, type: ExamType, days: Long, h: Int, m: Int, places: Int) =
            Slot(word, name, type, today.plusDays(days).atTime(h, m), places, null)
        val hits = listOf(
            slot(26, "WORD Warszawa M/E Bemowo", ExamType.PRACTICE, 6, 10, 20, 1),
            slot(25, "WORD Warszawa M/E Odlewnicza", ExamType.PRACTICE, 11, 8, 0, 3),
            slot(26, "WORD Warszawa M/E Bemowo", ExamType.PRACTICE, 15, 13, 30, 2),
            slot(25, "WORD Warszawa M/E Odlewnicza", ExamType.PRACTICE, 48, 9, 10, 4),
        )
        store.config = MonitorConfig(
            organizationIds = listOf(26, 25),
            category = 5,
            profileNumber = "00000000000000000000",
            examTypes = setOf(ExamType.PRACTICE),
            currentSlotDate = today.plusDays(42),
            searchStartDate = null,
            earliestHour = 7,
            latestHour = 18,
        )
        val now = System.currentTimeMillis()
        store.monitoringEnabled = true
        store.sessionCapturedAt = now - 14 * 60_000
        store.lastCheckAt = now - 2 * 60_000
        store.nextCheckAt = now + 5 * 60_000
        store.hits = hits
        store.outcome = Outcome.SLOT_FOUND.name
        store.message = hits[0].describe()
        store.log("Monitorowanie uruchomione")
        store.log("Zalogowano")
        store.log("Brak wcześniejszych terminów")
        store.log("Jest wcześniejszy termin!: ${hits[0].describe()}")
    }

    fun disable() {
        active = false
    }

    /** The notification a found slot produces, with sample data. */
    fun postSampleNotification(context: Context) {
        val store = Store(context)
        val config = store.config ?: return
        val better = store.hits.filter { it.isBetterThan(config.currentSlotDate) }
        if (better.isNotEmpty()) Notifications.slotFound(context, better.first(), better)
    }
}
