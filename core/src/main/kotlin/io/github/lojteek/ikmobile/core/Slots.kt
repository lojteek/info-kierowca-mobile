package io.github.lojteek.ikmobile.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import kotlin.random.Random

/** One free exam slot found by a search. */
data class Slot(
    val wordId: Int,
    val wordName: String,
    val examType: ExamType,
    val dateTime: LocalDateTime,
    val places: Int?,
    val examId: String?,
) {
    /** Identity used to avoid notifying twice about the same slot (ignores the spot count). */
    val signature: String get() = "$wordId|${examType.apiName}|$dateTime"

    fun isBetterThan(currentSlotDate: LocalDate?): Boolean =
        currentSlotDate == null || dateTime.toLocalDate() < currentSlotDate

    fun toJson(): JSONObject = JSONObject()
        .put("wordId", wordId)
        .put("wordName", wordName)
        .put("examType", examType.apiName)
        .put("dateTime", dateTime.toString())
        .put("places", places ?: JSONObject.NULL)
        .put("examId", examId ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject): Slot? {
            val type = ExamType.fromApi(o.optString("examType")) ?: return null
            val dt = parseApiDateTime(o.optString("dateTime")) ?: return null
            return Slot(
                wordId = o.optInt("wordId"),
                wordName = o.optString("wordName"),
                examType = type,
                dateTime = dt,
                places = if (o.isNull("places")) null else o.optInt("places"),
                examId = if (o.isNull("examId")) null else o.optString("examId"),
            )
        }

        fun listToJson(slots: List<Slot>): String = JSONArray().apply { slots.forEach { put(it.toJson()) } }.toString()

        fun listFromJson(raw: String?): List<Slot> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(raw)
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::fromJson) }
            } catch (e: Exception) {
                emptyList()
            }
        }
    }
}

/** A slot that was earlier than the current booking when it was found. */
data class CaughtSlot(val slot: Slot, val foundAtMillis: Long) {
    fun toJson(): JSONObject = slot.toJson().put("foundAt", foundAtMillis)

    companion object {
        const val LIMIT = 20

        fun fromJson(o: JSONObject): CaughtSlot? = Slot.fromJson(o)?.let { CaughtSlot(it, o.optLong("foundAt")) }

        fun listToJson(list: List<CaughtSlot>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        fun listFromJson(raw: String?): List<CaughtSlot> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(raw)
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::fromJson) }
            } catch (e: Exception) {
                emptyList()
            }
        }

        /** Adds slots not caught before (newest first) and keeps the most recent [LIMIT]. */
        fun record(history: List<CaughtSlot>, found: List<Slot>, nowMillis: Long): List<CaughtSlot> {
            val known = history.map { it.slot.signature }.toSet()
            val fresh = found.filter { it.signature !in known }.distinctBy { it.signature }.map { CaughtSlot(it, nowMillis) }
            return (fresh + history).take(LIMIT)
        }
    }
}

private val PL_DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

fun Slot.describe(): String {
    val spots = when (places) {
        null -> ""
        1 -> " · 1 miejsce"
        in 2..4 -> " · $places miejsca"
        else -> " · $places miejsc"
    }
    return "${examType.label} ${dateTime.format(PL_DATE_TIME)} — ${shortWordName(wordName)}$spots"
}

fun shortWordName(name: String): String {
    val prefix = "WORD Warszawa M/E "
    return if (name.startsWith(prefix)) name.removePrefix(prefix) else name
}

fun parseApiDateTime(raw: String?): LocalDateTime? {
    if (raw.isNullOrBlank()) return null
    return try {
        LocalDateTime.parse(raw)
    } catch (e: Exception) {
        try {
            OffsetDateTime.parse(raw).toLocalDateTime()
        } catch (e2: Exception) {
            null
        }
    }
}

data class SearchRequest(val url: String, val body: JSONObject)

object Search {
    /**
     * Builds the search call the site's own reservation page makes.
     *
     * One center uses OneCenterExam; several use MultipleCentersExams, which needs
     * exactly five ids, so the list is padded with random other centers whose
     * results are thrown away when parsing.
     */
    fun buildRequest(
        config: MonitorConfig,
        today: LocalDate,
        allCenterIds: List<Int>,
        random: Random = Random.Default,
    ): SearchRequest {
        val lower = searchStartDate(config.searchStartDate, today)
        val wanted = config.organizationIds.distinct()
        val single = config.searchMode == SearchMode.SINGLE
        val ids = if (single) wanted else padOrganizationIds(wanted, allCenterIds, random)
        val body = JSONObject()
            .put("startDate", lower.toString())
            .put("organizationId", JSONArray(ids))
            .put("category", config.category)
            .put("profileNumber", config.profileNumber.trim())
            .put("profileType", "Pkk")
        return SearchRequest(if (single) Api.ONE_CENTER_SEARCH_URL else Api.MULTI_CENTER_SEARCH_URL, body)
    }

    fun padOrganizationIds(wanted: List<Int>, allCenterIds: List<Int>, random: Random = Random.Default): List<Int> {
        val distinct = wanted.distinct()
        if (distinct.size >= Api.SEARCH_ORG_ID_COUNT) return distinct.take(Api.SEARCH_ORG_ID_COUNT)
        val filler = allCenterIds.distinct().filter { it !in distinct }.shuffled(random)
        return distinct + filler.take(Api.SEARCH_ORG_ID_COUNT - distinct.size)
    }

    private fun accept(config: MonitorConfig, lower: LocalDate, dt: LocalDateTime): Boolean =
        !dt.toLocalDate().isBefore(lower) && dt.hour >= config.earliestHour && dt.hour < config.latestHour

    private fun slotFrom(exam: JSONObject, config: MonitorConfig, lower: LocalDate, wordId: Int, wordName: String): Slot? {
        val type = ExamType.fromApi(exam.optString("examType", "")) ?: return null
        if (type !in config.examTypes) return null
        val dt = parseApiDateTime(if (exam.isNull(type.dateTimeField)) null else exam.optString(type.dateTimeField)) ?: return null
        if (!accept(config, lower, dt)) return null
        val places = if (exam.has(type.placesField) && !exam.isNull(type.placesField)) exam.optInt(type.placesField) else null
        if (places != null && places <= 0) return null
        val id = if (exam.has(type.idField) && !exam.isNull(type.idField)) exam.opt(type.idField)?.toString() else null
        return Slot(wordId, wordName, type, dt, places, id)
    }

    /** MultipleCentersExams returns a list of centers, each with its exams. */
    fun parseMultiCenter(body: String, config: MonitorConfig, lower: LocalDate): List<Slot> {
        val results = JSONArray(body)
        val watched = config.organizationIds.toSet()
        val slots = mutableListOf<Slot>()
        for (i in 0 until results.length()) {
            val word = results.optJSONObject(i) ?: continue
            val wordId = word.optInt("wordId", -1)
            if (wordId !in watched) continue
            val wordName = word.optString("wordName", "WORD #$wordId")
            val exams = word.optJSONArray("examCollectionForDay") ?: continue
            for (j in 0 until exams.length()) {
                val exam = exams.optJSONObject(j) ?: continue
                slotFrom(exam, config, lower, wordId, wordName)?.let(slots::add)
            }
        }
        return slots.sortedBy { it.dateTime }
    }

    /** OneCenterExam returns one object: days, each with examCollections. */
    fun parseOneCenter(body: String, config: MonitorConfig, lower: LocalDate): List<Slot> {
        val result = JSONObject(body)
        val wordId = config.organizationIds.first()
        val slots = mutableListOf<Slot>()
        val days = result.optJSONArray("examCollectionForDay") ?: return emptyList()
        for (i in 0 until days.length()) {
            val day = days.optJSONObject(i) ?: continue
            val exams = day.optJSONArray("examCollections") ?: continue
            for (j in 0 until exams.length()) {
                val exam = exams.optJSONObject(j) ?: continue
                val name = exam.optString("organizationName", "").ifBlank { "WORD #$wordId" }
                slotFrom(exam, config, lower, wordId, name)?.let(slots::add)
            }
        }
        return slots.sortedBy { it.dateTime }
    }

    fun parse(body: String, config: MonitorConfig, lower: LocalDate): List<Slot> =
        if (config.searchMode == SearchMode.SINGLE) parseOneCenter(body, config, lower)
        else parseMultiCenter(body, config, lower)
}
