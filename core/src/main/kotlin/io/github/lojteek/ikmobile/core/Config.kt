package io.github.lojteek.ikmobile.core

import java.time.LocalDate

enum class ExamType(
    val apiName: String,
    val label: String,
    val dateTimeField: String,
    val placesField: String,
    val idField: String,
) {
    THEORETICAL("Theoretical", "Teoria", "theoryDateTime", "placeTheoryAmount", "theoryId"),
    PRACTICE("Practice", "Praktyka", "practiceDateTime", "placePracticeAmount", "practiceId");

    companion object {
        fun fromApi(name: String?): ExamType? = entries.firstOrNull { it.apiName == name }
    }
}

enum class SearchMode { MULTI, SINGLE }

/** What to look for. Mirrors config.json of the desktop app. */
data class MonitorConfig(
    val organizationIds: List<Int>,
    val category: Int,
    val profileNumber: String,
    val examTypes: Set<ExamType>,
    /** Date of the exam you are already booked for; only earlier slots count as better. */
    val currentSlotDate: LocalDate?,
    /** Earliest acceptable exam date (optional). */
    val searchStartDate: LocalDate?,
    val earliestHour: Int = 0,
    val latestHour: Int = 24,
    val pollIntervalSeconds: Int = Api.DEFAULT_POLL_INTERVAL_SECONDS,
) {
    val searchMode: SearchMode
        get() = if (organizationIds.distinct().size == 1) SearchMode.SINGLE else SearchMode.MULTI

    /** Empty when the configuration can be used for searching; otherwise what is missing. */
    fun problems(): List<String> = buildList {
        if (organizationIds.isEmpty()) add("Wybierz co najmniej jeden WORD")
        if (organizationIds.distinct().size > Api.SEARCH_ORG_ID_COUNT) add("Można obserwować najwyżej ${Api.SEARCH_ORG_ID_COUNT} ośrodków")
        if (profileNumber.isBlank()) add("Podaj numer PKK")
        if (category <= 0) add("Wybierz kategorię")
        if (examTypes.isEmpty()) add("Wybierz rodzaj egzaminu")
        if (earliestHour !in 0..23 || latestHour !in 1..24 || earliestHour >= latestHour) add("Nieprawidłowy zakres godzin")
    }

    fun effectivePollIntervalSeconds(): Int =
        pollIntervalSeconds.coerceIn(Api.MIN_POLL_INTERVAL_SECONDS, Api.MAX_POLL_INTERVAL_SECONDS)
}

/** Lower search bound: the configured date, but never earlier than the site allows. */
fun searchStartDate(configured: LocalDate?, today: LocalDate): LocalDate {
    val minimum = today.plusDays(Api.SEARCH_START_MIN_DAYS_AHEAD)
    return if (configured == null || configured < minimum) minimum else configured
}
