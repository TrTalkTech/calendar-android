package com.example.calendar.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Shared RU date/time crumbs for freebusy / navigate / mutate intents.
 * Mirrors [QuickEventParser] rules without building a create draft.
 */
object AssistantQueryParse {

    private val locale = Locale.forLanguageTag("ru")
    private val w = RuRegex.W

    private val timePattern = Regex(
        """(?iu)(?:(?<!$w)(?:в|на)\s+)?(\d{1,2})(?:[:.](\d{2}))?(?!$w)""",
    )
    private val durationHours = RuRegex.word("""на\s+(\d+(?:[.,]\d+)?)\s*(?:час(?:а|ов)?|ч\.?)""")
    private val durationOneHour = RuRegex.word("""на\s+(час|часик)|окн[оа]\s+на\s+час""")
    private val durationHalf = RuRegex.word("""на\s+полчаса""")
    private val durationMinutes = RuRegex.word("""на\s+(\d+)\s*(?:минут(?:ы|у)?|мин\.?)""")
    private val relativeLater = RuRegex.word(
        """на\s+(\d+)\s*(?:час(?:а|ов)?|ч\.?)\s+позже|на\s+час\s+позже""",
    )
    private val relativeEarlier = RuRegex.word(
        """на\s+(\d+)\s*(?:час(?:а|ов)?|ч\.?)\s+раньше|на\s+час\s+раньше""",
    )
    private val relativeLaterMinutes = RuRegex.word(
        """на\s+(\d+)\s*(?:минут(?:ы|у)?|мин\.?)\s+позже""",
    )
    private val relativeEarlierMinutes = RuRegex.word(
        """на\s+(\d+)\s*(?:минут(?:ы|у)?|мин\.?)\s+раньше""",
    )
    private val numericDate = Regex(
        """(?iu)(?<!$w)(\d{1,2})[./](\d{1,2})(?:[./](\d{2,4}))?(?!$w)""",
    )
    private val namedDate = Regex(
        """(?iu)(?<!$w)(\d{1,2})\s+(января|февраля|марта|апреля|мая|июня|июля|августа|сентября|октября|ноября|декабря)(?:\s+(\d{4}))?(?!$w)""",
    )
    private val monthGenitive = mapOf(
        "января" to 1, "февраля" to 2, "марта" to 3, "апреля" to 4,
        "мая" to 5, "июня" to 6, "июля" to 7, "августа" to 8,
        "сентября" to 9, "октября" to 10, "ноября" to 11, "декабря" to 12,
    )
    private val weekdayWords = mapOf(
        "понедельник" to DayOfWeek.MONDAY,
        "вторник" to DayOfWeek.TUESDAY,
        "среду" to DayOfWeek.WEDNESDAY,
        "среда" to DayOfWeek.WEDNESDAY,
        "четверг" to DayOfWeek.THURSDAY,
        "пятницу" to DayOfWeek.FRIDAY,
        "пятница" to DayOfWeek.FRIDAY,
        "субботу" to DayOfWeek.SATURDAY,
        "суббота" to DayOfWeek.SATURDAY,
        "воскресенье" to DayOfWeek.SUNDAY,
    )
    private val weekdayShort = mapOf(
        "пн" to DayOfWeek.MONDAY,
        "вт" to DayOfWeek.TUESDAY,
        "ср" to DayOfWeek.WEDNESDAY,
        "чт" to DayOfWeek.THURSDAY,
        "пт" to DayOfWeek.FRIDAY,
        "сб" to DayOfWeek.SATURDAY,
        "вс" to DayOfWeek.SUNDAY,
    )
    private val nextWeekday = RuRegex.word(
        """следующ(?:ий|ую|ее|его)\s+(понедельник|вторник|среду|среда|четверг|пятницу|пятница|субботу|суббота|воскресенье)""",
    )

    data class DateHint(val date: LocalDate, val recognized: Boolean)
    data class TimeHint(val time: LocalTime?, val recognized: Boolean)
    data class RelativeShift(val minutes: Long)

    fun extractDate(text: String, today: LocalDate): DateHint {
        var working = text
        when {
            RuRegex.containsWord(working, "послезавтра") ->
                return DateHint(today.plusDays(2), true)
            RuRegex.containsWord(working, "завтра") ->
                return DateHint(today.plusDays(1), true)
            RuRegex.containsWord(working, "вчера") ->
                return DateHint(today.minusDays(1), true)
            RuRegex.containsWord(working, "сегодня") ->
                return DateHint(today, true)
        }
        nextWeekday.find(working)?.let { match ->
            val word = match.groupValues[1].lowercase(locale)
            val dow = weekdayWords[word] ?: return@let
            return DateHint(today.with(TemporalAdjusters.next(dow)), true)
        }
        namedDate.find(working)?.let { match ->
            val day = match.groupValues[1].toIntOrNull() ?: return@let
            val month = monthGenitive[match.groupValues[2].lowercase(locale)] ?: return@let
            val year = match.groupValues.getOrNull(3)?.toIntOrNull()
                ?: inferYear(today, month, day)
            if (isValid(year, month, day)) return DateHint(LocalDate.of(year, month, day), true)
        }
        numericDate.find(working)?.let { match ->
            val day = match.groupValues[1].toIntOrNull() ?: return@let
            val month = match.groupValues[2].toIntOrNull() ?: return@let
            val yearRaw = match.groupValues.getOrNull(3)
            val year = when {
                yearRaw.isNullOrBlank() -> inferYear(today, month, day)
                yearRaw.length == 2 -> 2000 + yearRaw.toInt()
                else -> yearRaw.toInt()
            }
            if (isValid(year, month, day)) return DateHint(LocalDate.of(year, month, day), true)
        }
        for ((word, dow) in weekdayWords) {
            if (RuRegex.containsWord(working, word)) {
                return DateHint(nextOrSame(today, dow), true)
            }
        }
        for ((word, dow) in weekdayShort) {
            if (RuRegex.containsWord(working, word)) {
                return DateHint(nextOrSame(today, dow), true)
            }
        }
        return DateHint(today, false)
    }

    fun extractTime(text: String): TimeHint {
        when {
            RuRegex.containsWord(text, "полдень") -> return TimeHint(LocalTime.of(12, 0), true)
            RuRegex.word("""после\s+обеда""").containsMatchIn(text) ->
                return TimeHint(LocalTime.of(13, 0), true)
            RuRegex.containsWord(text, "утром") -> return TimeHint(LocalTime.of(9, 0), true)
            RuRegex.word("""днём|днем""").containsMatchIn(text) ->
                return TimeHint(LocalTime.of(13, 0), true)
            RuRegex.containsWord(text, "вечером") -> return TimeHint(LocalTime.of(18, 0), true)
        }
        // Prefer "на HH:MM" / "в HH:MM" over bare digits that may be durations.
        val match = Regex(
            """(?iu)(?<!$w)(?:на|в)\s+(\d{1,2})(?:[:.](\d{2}))?(?!$w)""",
        ).find(text) ?: timePattern.find(text)
        if (match != null) {
            val h = match.groupValues[1].toIntOrNull() ?: return TimeHint(null, false)
            val m = match.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
            if (h in 0..23 && m in 0..59) return TimeHint(LocalTime.of(h, m), true)
        }
        return TimeHint(null, false)
    }

    fun extractDurationMinutes(text: String, default: Int = 60): Pair<Int, Boolean> {
        durationHours.find(text)?.let { match ->
            val hours = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 1.0
            return (hours * 60).toInt().coerceAtLeast(15) to true
        }
        if (durationOneHour.containsMatchIn(text)) return 60 to true
        if (durationHalf.containsMatchIn(text)) return 30 to true
        durationMinutes.find(text)?.let { match ->
            val m = match.groupValues[1].toIntOrNull()?.coerceAtLeast(5) ?: return@let
            return m to true
        }
        return default to false
    }

    fun extractRelativeShift(text: String): RelativeShift? {
        relativeLaterMinutes.find(text)?.let {
            return RelativeShift(it.groupValues[1].toLongOrNull() ?: return@let)
        }
        relativeEarlierMinutes.find(text)?.let {
            return RelativeShift(-(it.groupValues[1].toLongOrNull() ?: return@let))
        }
        relativeLater.find(text)?.let { match ->
            val hours = match.groupValues.getOrNull(1)?.toLongOrNull() ?: 1L
            return RelativeShift(hours * 60)
        }
        relativeEarlier.find(text)?.let { match ->
            val hours = match.groupValues.getOrNull(1)?.toLongOrNull() ?: 1L
            return RelativeShift(-(hours * 60))
        }
        return null
    }

    /** Strip mutate/nav verbs and date/time crumbs; leftover is a title query. */
    fun extractTitleQuery(text: String, vararg extraStrip: Regex): String {
        var working = text
        for (rx in extraStrip) {
            working = working.replace(rx, " ")
        }
        working = working
            .replace(RuRegex.word("""перенеси|перенести|сдвинь|сдвинуть|перенес$w*|перенос$w*"""), " ")
            .replace(RuRegex.word("""отмени|отменить|удали|удалить"""), " ")
            .replace(RuRegex.word("""открой|открыть|покажи|перейди\s+на|перейти\s+на"""), " ")
            .replace(RuRegex.word("""календар$w*|день|дату"""), " ")
            .replace(RuRegex.word("""встречу|встречи|событие|события"""), " ")
            .replace(RuRegex.word("""сегодня|завтра|послезавтра|вчера"""), " ")
            .replace(nextWeekday, " ")
            .replace(namedDate, " ")
            .replace(numericDate, " ")
            .replace(RuRegex.word("""на\s+час\s+позже|на\s+час\s+раньше"""), " ")
            .replace(relativeLater, " ")
            .replace(relativeEarlier, " ")
            .replace(relativeLaterMinutes, " ")
            .replace(relativeEarlierMinutes, " ")
            .replace(RuRegex.word("""(?:в|на)\s+\d{1,2}(?:[:.]\d{2})?"""), " ")
            .replace(RuRegex.word("""утром|днём|днем|вечером|полдень|после\s+обеда"""), " ")
        for ((word, _) in weekdayWords) {
            working = working.replace(RuRegex.word("""(?:в\s+)?$word"""), " ")
        }
        for ((word, _) in weekdayShort) {
            working = working.replace(RuRegex.word("""(?:в\s+)?$word"""), " ")
        }
        return working.replace(Regex("""\s+"""), " ").trim(' ', '«', '»', '"', ':', ',', '.')
    }

    fun stripDateTimeCrumbs(text: String): String {
        var working = text
        working = working
            .replace(RuRegex.word("""сегодня|завтра|послезавтра|вчера"""), " ")
            .replace(nextWeekday, " ")
            .replace(namedDate, " ")
            .replace(numericDate, " ")
            .replace(durationHours, " ")
            .replace(durationOneHour, " ")
            .replace(durationHalf, " ")
            .replace(durationMinutes, " ")
            .replace(RuRegex.word("""(?:в|на)\s+\d{1,2}(?:[:.]\d{2})?"""), " ")
            .replace(RuRegex.word("""утром|днём|днем|вечером|полдень|после\s+обеда"""), " ")
            .replace(RuRegex.word("""свобод(?:ен|на|ны|одн$w*)\s+ли|я\s+свобод(?:ен|на)|найди\s+(?:окно|время)|есть\s+время|когда\s+я\s+свобод|окн[оа]"""), " ")
        for ((word, _) in weekdayWords) {
            working = working.replace(RuRegex.word("""(?:в\s+)?$word"""), " ")
        }
        for ((word, _) in weekdayShort) {
            working = working.replace(RuRegex.word("""(?:в\s+)?$word"""), " ")
        }
        return working.replace(Regex("""\s+"""), " ").trim()
    }

    private fun inferYear(today: LocalDate, month: Int, day: Int): Int {
        val candidate = runCatching { LocalDate.of(today.year, month, day) }.getOrNull()
            ?: return today.year
        return if (candidate.isBefore(today.minusDays(30))) today.year + 1 else today.year
    }

    private fun isValid(year: Int, month: Int, day: Int): Boolean =
        runCatching { LocalDate.of(year, month, day) }.isSuccess

    private fun nextOrSame(from: LocalDate, day: DayOfWeek): LocalDate {
        val same = from.with(TemporalAdjusters.nextOrSame(day))
        return same
    }
}
