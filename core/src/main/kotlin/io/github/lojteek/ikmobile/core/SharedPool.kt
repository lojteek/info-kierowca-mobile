package io.github.lojteek.ikmobile.core

import java.time.LocalDate

/**
 * A slot another user's device reported to the shared pool. Only facts about the
 * exam slot are shared — never a session, cookie, PESEL or PKK number, and never
 * who will take it. The pool lets everyone watching the same WORD learn about a
 * free slot between their own searches; each device still queries info-kierowca.pl
 * only on its own account and within the per-account limit, so the pool adds no
 * load there.
 */
data class PooledSlot(val slot: Slot, val category: Int, val lastSeenMillis: Long)

object SharedPool {
    /**
     * Stable id for a slot in a given category, the same for every user, so two
     * devices reporting the same slot write to one document instead of many.
     */
    fun docId(slot: Slot, category: Int): String {
        val dt = slot.dateTime
        // Built from explicit fields (not toString, which varies with seconds) so an
        // Android and an iPhone compute the same id for the same slot.
        val stamp = "%04d%02d%02d%02d%02d".format(dt.year, dt.monthValue, dt.dayOfMonth, dt.hour, dt.minute)
        return "${slot.wordId}_${category}_${slot.examType.apiName}_$stamp"
    }

    /**
     * Pooled slots that still match the user's settings and were seen recently
     * enough to be worth showing, converted back to [Slot].
     */
    fun freshSlots(
        pooled: List<PooledSlot>,
        config: MonitorConfig,
        today: LocalDate,
        nowMillis: Long,
        freshnessMillis: Long,
    ): List<Slot> {
        val lower = searchStartDate(config.searchStartDate, today)
        return pooled.asSequence()
            .filter { it.category == config.category }
            .filter { (it.slot.places ?: 1) > 0 }
            .filter { it.slot.wordId in config.organizationIds }
            .filter { it.slot.examType in config.examTypes }
            .filter { nowMillis - it.lastSeenMillis in 0..freshnessMillis }
            .map { it.slot }
            .filter { !it.dateTime.toLocalDate().isBefore(lower) }
            .filter { it.dateTime.hour >= config.earliestHour && it.dateTime.hour < config.latestHour }
            .distinctBy { it.signature }
            .sortedBy { it.dateTime }
            .toList()
    }

    /**
     * The user's own search results plus any fresh pooled slots not already in
     * them, earliest first. The device's own results win on duplicates (they are
     * the most direct reading), so spot counts stay the user's own.
     */
    fun merge(own: List<Slot>, pooled: List<Slot>): List<Slot> {
        val seen = own.mapTo(HashSet()) { it.signature }
        val extra = pooled.filter { seen.add(it.signature) }
        return (own + extra).sortedBy { it.dateTime }
    }
}
