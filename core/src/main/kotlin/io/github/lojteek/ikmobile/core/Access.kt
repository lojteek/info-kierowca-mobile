package io.github.lojteek.ikmobile.core

/**
 * Paid access: one purchase = [DAYS] days of monitoring, without auto-renewal.
 * Buying again while access is still active adds the days on top.
 */
object Access {
    /** Same product id in Google Play and App Store (and in RevenueCat). */
    const val PRODUCT_ID = "prawkoradar_14_dni"
    const val LEGACY_ID = "prawkoradar_30_dni"
    const val TRIAL_DAYS = 7
    const val DAYS = 14
    const val PRICE_LABEL = "9,99 zł"

    private const val DAY_MILLIS = 24L * 60 * 60 * 1000

    /** End of paid access (epoch millis) from purchase times of [PRODUCT_ID], or 0 if none. */
    fun until(purchaseTimesMillis: List<Long>, days: Int = DAYS): Long {
        var end = 0L
        for (t in purchaseTimesMillis.sorted()) end = maxOf(end, t) + days * DAY_MILLIS
        return end
    }

    fun trialEnd(created: Long?) = if (created != null && created > 0) created + TRIAL_DAYS * DAY_MILLIS else 0L

    fun entitlement(created: Long?, purchases: List<Pair<String, Long>>): Long {
        var end = trialEnd(created)
        for ((id, time) in purchases.sortedBy { it.second }) {
            val duration = when (id) {
                PRODUCT_ID -> DAYS
                LEGACY_ID -> 30
                else -> continue
            }
            end = maxOf(time, end) + duration * DAY_MILLIS
        }
        return end
    }

    fun isActive(untilMillis: Long, nowMillis: Long = System.currentTimeMillis()) = untilMillis > nowMillis

    /** Whole days left, rounded up (so "1 dzień" until the very end). */
    fun daysLeft(untilMillis: Long, nowMillis: Long = System.currentTimeMillis()): Int =
        if (untilMillis <= nowMillis) 0 else ((untilMillis - nowMillis + DAY_MILLIS - 1) / DAY_MILLIS).toInt()

    /** Polish plural for days: 1 dzień, 2 dni. */
    fun daysLabel(n: Int) = if (n == 1) "1 dzień" else "$n dni"
}
