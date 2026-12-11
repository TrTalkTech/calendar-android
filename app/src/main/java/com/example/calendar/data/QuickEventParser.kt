package com.example.calendar.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

data class ParsedQuickEvent(
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean = false,
    val attendees: List<EventInvitee> = emptyList(),
    val location: String = "",
    val url: String = "",
    val reminderMinutesBefore: List<Int> = emptyList(),
    val recognizedDate: Boolean = false,
    val recognizedTime: Boolean = false,
    val recognizedDuration: Boolean = false,
    /** True when ≥1 attendee name matched multiple contacts and needs Clarify. */
    val ambiguousAttendeeNames: List<String> = emptyList(),
)

/**
 * Локальный RU NL → черновик встречи. Без LLM: даты/время/длительность вырезаются правилами,
 * остаток фразы становится заголовком.
 *
 * Границы слов — через [RuRegex] (Android не принимает `(?iU)\\b`).
 */
object QuickEventParser {

    private val locale = Locale.forLanguageTag("ru")
    private val w = RuRegex.W

    private val timeRangePattern = Regex(
        """(?iu)(?:(?<!$w)с\s+)?(\d{1,2})(?:[:.](\d{2}))?\s*(?:до|[-–—])\s*(\d{1,2})(?:[:.](\d{2}))?(?!$w)""",
    )
    private val timePattern = Regex(
        """(?iu)(?:(?<!$w)в\s+)?(\d{1,2})(?:[:.](\d{2}))?(?:\s*(?:час(?:а|ов)?|ч\.?))?(?!$w)""",
    )
    private val relativeInDays = RuRegex.word("""(?:через|в)\s+(\d+)\s*(?:день|дня|дней)""")
    private val throughHours = RuRegex.word("""через\s+(\d+)\s*(?:час(?:а|ов)?|ч\.?)""")
    private val throughOneHour = RuRegex.word("""через\s+(час|часик)""")
    private val throughMinutes = RuRegex.word("""через\s+(\d+)\s*(?:минут(?:ы|у)?|мин\.?)""")
    private val durationHoursPattern = RuRegex.word(
        """на\s+(\d+(?:[.,]\d+)?)\s*(?:час(?:а|ов)?|ч\.?)""",
    )
    private val durationOneHourPattern = RuRegex.word("""на\s+(час|часик)""")
    private val durationHalfHourPattern = RuRegex.word("""на\s+полчаса""")
    private val durationMinutesPattern = RuRegex.word(
        """на\s+(\d+)\s*(?:минут(?:ы|у)?|мин\.?)""",
    )
    private val withPerson = RuRegex.word(
        """с\s+([А-Яа-яA-Za-zЁё][\p{L}\p{N}_.\-]{1,40})""",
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

    private val meetingTypeWords = listOf(
        "встречу", "встреча", "митинг", "созвон", "совещание", "совещания",
    )
    private val urlPattern = Regex(
        """(?iu)https?://[^\s<>"']++""",
    )
    private val locationCue = RuRegex.word(
        """(?:в|на)\s+(?:офисе|офис|переговорн$w*|переговорке|метро\s+[\p{L}\p{N}\-]+|кафе\s+[\p{L}\p{N}\-]+|ресторане?\s+[\p{L}\p{N}\-]*)""",
    )
    private val locationAt = RuRegex.word(
        """(?:место|локация|где)\s*[:\-]?\s*([^\d,]{2,60})""",
    )
    private val reminderCue = RuRegex.word(
        """напоминан$w*\s+за\s+(\d+)\s*(?:минут(?:ы|у)?|мин\.?)|напомни\s+за\s+(\d+)\s*(?:минут(?:ы|у)?|мин\.?)|за\s+(\d+)\s*(?:минут(?:ы|у)?|мин\.?)\s+до""",
    )
    private val reminderHour = RuRegex.word(
        """напоминан$w*\s+за\s+(час|часик)|напомни\s+за\s+(час|часик)|за\s+час\s+до""",
    )

    fun parse(
        text: String,
        now: LocalDateTime = LocalDateTime.now(),
        contacts: List<EventInvitee> = emptyList(),
    ): ParsedQuickEvent? {
        val raw = text.trim()
        if (raw.isEmpty()) return null
        var working = raw
        var date = now.toLocalDate()
        var recognizedDate = false
        var recognizedTime = false
        var recognizedDuration = false
        var titleFallback: String? = null
        for (word in meetingTypeWords) {
            if (RuRegex.containsWord(working, word)) {
                titleFallback = when {
                    word.startsWith("созвон") -> "Созвон"
                    word.startsWith("митинг") -> "Митинг"
                    word.startsWith("совещани") -> "Совещание"
                    else -> "Встреча"
                }
                break
            }
        }

        // Relative "через N …" / "в N дня"
        throughOneHour.find(working)?.let { match ->
            val start = now.plusHours(1).withSecond(0).withNano(0)
            working = working.replace(match.value, " ")
            return finish(
                working = working,
                start = start,
                durationMinutes = 60,
                recognizedDate = true,
                recognizedTime = true,
                recognizedDuration = false,
                titleFallback = titleFallback,
                contacts = contacts,
                now = now,
            )
        }
        throughHours.find(working)?.let { match ->
            val hours = match.groupValues[1].toLongOrNull() ?: return@let
            val start = now.plusHours(hours).withSecond(0).withNano(0)
            working = working.replace(match.value, " ")
            return finish(
                working = working,
                start = start,
                durationMinutes = 60,
                recognizedDate = true,
                recognizedTime = true,
                recognizedDuration = false,
                titleFallback = titleFallback,
                contacts = contacts,
                now = now,
            )
        }
        throughMinutes.find(working)?.let { match ->
            val minutes = match.groupValues[1].toLongOrNull() ?: return@let
            val start = now.plusMinutes(minutes).withSecond(0).withNano(0)
            working = working.replace(match.value, " ")
            return finish(
                working = working,
                start = start,
                durationMinutes = 60,
                recognizedDate = true,
                recognizedTime = true,
                recognizedDuration = false,
                titleFallback = titleFallback,
                contacts = contacts,
                now = now,
            )
        }
        relativeInDays.find(working)?.let { match ->
            val days = match.groupValues[1].toLongOrNull() ?: return@let
            date = now.toLocalDate().plusDays(days)
            recognizedDate = true
            working = working.replace(match.value, " ")
        }

        when {
            RuRegex.containsWord(working, "послезавтра") -> {
                date = now.toLocalDate().plusDays(2)
                recognizedDate = true
                working = working.replace(RuRegex.word("послезавтра"), " ")
            }
            RuRegex.containsWord(working, "завтра") -> {
                date = now.toLocalDate().plusDays(1)
                recognizedDate = true
                working = working.replace(RuRegex.word("завтра"), " ")
            }
            RuRegex.containsWord(working, "сегодня") -> {
                date = now.toLocalDate()
                recognizedDate = true
                working = working.replace(RuRegex.word("сегодня"), " ")
            }
            else -> {
                namedDate.find(working)?.let { match ->
                    val day = match.groupValues[1].toIntOrNull() ?: return@let
                    val month = monthGenitive[match.groupValues[2].lowercase(locale)] ?: return@let
                    val year = match.groupValues.getOrNull(3)?.toIntOrNull()
                        ?: inferYear(now.toLocalDate(), month, day)
                    if (isValidDate(year, month, day)) {
                        date = LocalDate.of(year, month, day)
                        recognizedDate = true
                        working = working.replace(match.value, " ")
                    }
                } ?: numericDate.find(working)?.let { match ->
                    val day = match.groupValues[1].toIntOrNull() ?: return@let
                    val month = match.groupValues[2].toIntOrNull() ?: return@let
                    val yearRaw = match.groupValues.getOrNull(3)
                    val year = when {
                        yearRaw.isNullOrBlank() -> inferYear(now.toLocalDate(), month, day)
                        yearRaw.length == 2 -> 2000 + yearRaw.toInt()
                        else -> yearRaw.toInt()
                    }
                    if (isValidDate(year, month, day)) {
                        date = LocalDate.of(year, month, day)
                        recognizedDate = true
                        working = working.replace(match.value, " ")
                    }
                } ?: run {
                    for ((word, dow) in weekdayWords) {
                        if (RuRegex.containsWord(working, word)) {
                            date = nextOrSame(now.toLocalDate(), dow)
                            recognizedDate = true
                            working = working.replace(RuRegex.word("""(?:в\s+)?$word"""), " ")
                            break
                        }
                    }
                    if (!recognizedDate) {
                        for ((word, dow) in weekdayShort) {
                            if (RuRegex.containsWord(working, word)) {
                                date = nextOrSame(now.toLocalDate(), dow)
                                recognizedDate = true
                                working = working.replace(RuRegex.word("""(?:в\s+)?$word"""), " ")
                                break
                            }
                        }
                    }
                }
            }
        }

        var allDay = false
        if (RuRegex.word("""(?:на\s+)?весь\s+день|целый\s+день|all[\-\s]?day""").containsMatchIn(working)) {
            allDay = true
            recognizedDate = true
            recognizedTime = true
            working = working.replace(RuRegex.word("""(?:на\s+)?весь\s+день|целый\s+день|all[\-\s]?day"""), " ")
        }

        var location = ""
        var url = ""
        val reminders = mutableListOf<Int>()
        urlPattern.find(working)?.let { match ->
            url = match.value.trim()
            working = working.replace(match.value, " ")
        }
        locationCue.find(working)?.let { match ->
            location = match.value.replace(Regex("""(?iu)^(?:в|на)\s+"""), "").trim()
            working = working.replace(match.value, " ")
        } ?: locationAt.find(working)?.let { match ->
            location = match.groupValues[1].trim()
            working = working.replace(match.value, " ")
        }
        reminderCue.find(working)?.let { match ->
            val mins = match.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.toIntOrNull()
            if (mins != null) {
                reminders += mins
                working = working.replace(match.value, " ")
            }
        }
        if (reminderHour.containsMatchIn(working)) {
            reminders += 60
            working = working.replace(reminderHour, " ")
        }

        var durationMinutes = 60
        durationHoursPattern.find(working)?.let { match ->
            val hours = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 1.0
            durationMinutes = (hours * 60).toInt().coerceAtLeast(15)
            recognizedDuration = true
            working = working.replace(match.value, " ")
        }
        durationOneHourPattern.find(working)?.let { match ->
            durationMinutes = 60
            recognizedDuration = true
            working = working.replace(match.value, " ")
        }
        durationHalfHourPattern.find(working)?.let { match ->
            durationMinutes = 30
            recognizedDuration = true
            working = working.replace(match.value, " ")
        }
        durationMinutesPattern.find(working)?.let { match ->
            durationMinutes = match.groupValues[1].toIntOrNull()?.coerceAtLeast(5) ?: durationMinutes
            recognizedDuration = true
            working = working.replace(match.value, " ")
        }

        var time: LocalTime? = null
        var endTime: LocalTime? = null

        // Voice-style numerals: «в десять тридцать», «в девять»
        Regex("""(?iu)(?:(?<!$w)в\s+)?(час|два|три|четыре|пять|шесть|семь|восемь|девять|десять|одиннадцать|двенадцать)(?:\s+(ноль\s+)?(ноль|пять|десять|пятнадцать|двадцать|тридцать|сорок|сорок\s+пять|пятьдесят))?(?!\s*час)(?!$w)""")
            .find(working)?.let { match ->
                val hourWord = match.groupValues[1].lowercase(locale)
                val hour = when (hourWord) {
                    "час" -> 1
                    "два" -> 2
                    "три" -> 3
                    "четыре" -> 4
                    "пять" -> 5
                    "шесть" -> 6
                    "семь" -> 7
                    "восемь" -> 8
                    "девять" -> 9
                    "десять" -> 10
                    "одиннадцать" -> 11
                    "двенадцать" -> 12
                    else -> return@let
                }
                val minuteWord = match.groupValues.getOrNull(3)?.lowercase(locale).orEmpty()
                val minute = when {
                    minuteWord.isBlank() -> 0
                    minuteWord.contains("тридцать") -> 30
                    minuteWord.contains("пятнадцать") -> 15
                    minuteWord.contains("сорок пять") || minuteWord == "сорокпять" -> 45
                    minuteWord.contains("сорок") -> 40
                    minuteWord.contains("двадцать") -> 20
                    minuteWord.contains("десять") -> 10
                    minuteWord.contains("пятьдесят") -> 50
                    minuteWord == "пять" -> 5
                    minuteWord == "ноль" -> 0
                    else -> 0
                }
                // Daytime default for bare hour words in event phrases
                val h24 = if (hour in 1..7) hour + 12 else if (hour == 12) 12 else hour
                time = LocalTime.of(h24 % 24, minute)
                recognizedTime = true
                working = working.replace(match.value, " ")
            }

        when {
            RuRegex.containsWord(working, "полдень") || RuRegex.word("в\\s+полдень").containsMatchIn(working) -> {
                time = LocalTime.of(12, 0)
                recognizedTime = true
                working = working.replace(RuRegex.word("""(?:в\s+)?полдень"""), " ")
            }
            RuRegex.containsWord(working, "утром") -> {
                time = LocalTime.of(9, 0)
                recognizedTime = true
                working = working.replace(RuRegex.word("утром"), " ")
            }
            RuRegex.word("""днём|днем""").containsMatchIn(working) -> {
                time = LocalTime.of(13, 0)
                recognizedTime = true
                working = working.replace(RuRegex.word("""днём|днем"""), " ")
            }
            RuRegex.containsWord(working, "вечером") -> {
                time = LocalTime.of(19, 0)
                recognizedTime = true
                working = working.replace(RuRegex.word("вечером"), " ")
            }
        }

        timeRangePattern.find(working)?.let { match ->
            val h1 = match.groupValues[1].toIntOrNull() ?: return@let
            val m1 = match.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
            val h2 = match.groupValues[3].toIntOrNull() ?: return@let
            val m2 = match.groupValues.getOrNull(4)?.toIntOrNull() ?: 0
            if (h1 in 0..23 && m1 in 0..59 && h2 in 0..23 && m2 in 0..59) {
                time = LocalTime.of(h1, m1)
                endTime = LocalTime.of(h2, m2)
                recognizedTime = true
                recognizedDuration = true
                working = working.replace(match.value, " ")
            }
        }

        // «в 7 вечера» → 19:00
        Regex("""(?iu)(?:(?<!$w)в\s+)?(\d{1,2})(?:[:.](\d{2}))?\s*вечера(?!$w)""").find(working)?.let { match ->
            val hour = match.groupValues[1].toIntOrNull() ?: return@let
            val minute = match.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
            if (hour in 1..12 && minute in 0..59) {
                val h24 = if (hour == 12) 12 else hour + 12
                time = LocalTime.of(h24, minute)
                recognizedTime = true
                working = working.replace(match.value, " ")
            }
        }

        if (endTime == null) {
            timePattern.findAll(working).toList().lastOrNull()?.let { match ->
                val hour = match.groupValues[1].toIntOrNull() ?: return@let
                val minute = match.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
                if (hour in 0..23 && minute in 0..59) {
                    val after = working.substring(match.range.last + 1)
                    // «в 3 дня» already handled; leftover «дня» after time → skip
                    if (Regex("""(?iu)^\s*(?:день|дня|дней)(?!$w)""").containsMatchIn(after) &&
                        !match.value.contains(":")
                    ) {
                        return@let
                    }
                    val hasPrefixV = match.value.lowercase(locale).trimStart().startsWith("в")
                    val hasMinutes = match.groupValues.getOrNull(2)?.isNotBlank() == true
                    val hasHourWord = match.value.contains("час", ignoreCase = true) ||
                        RuRegex.word("""ч\.?""").containsMatchIn(match.value)
                    if (hasPrefixV || hasMinutes || hasHourWord || hour >= 8) {
                        time = LocalTime.of(hour, minute)
                        recognizedTime = true
                        working = working.replace(match.value, " ")
                    }
                }
            }
        }

        val attendees = mutableListOf<EventInvitee>()
        val ambiguous = mutableListOf<String>()
        val emailPattern = Regex("""(?iu)[a-z0-9._%+\-]+@[a-z0-9.\-]+\.[a-z]{2,}""")
        emailPattern.findAll(working).forEach { match ->
            attendees += EventInvitee(email = match.value.lowercase(locale), name = null)
            working = working.replace(match.value, " ")
        }
        withPerson.findAll(working).forEach { match ->
            val name = match.groupValues[1].trim()
            if (name.equals("командой", ignoreCase = true) ||
                name.equals("команда", ignoreCase = true)
            ) {
                working = working.replace(match.value, " ")
                return@forEach
            }
            if (emailPattern.matches(name)) {
                attendees += EventInvitee(email = name.lowercase(locale), name = null)
                working = working.replace(match.value, " ")
                return@forEach
            }
            val hits = contacts.filter { contactMatchesName(it, name) }
            when {
                hits.size > 1 -> {
                    ambiguous += name
                    attendees += EventInvitee(email = "", name = name)
                }
                hits.size == 1 -> attendees += hits.first()
                else -> {
                    // Unknown name → keep for Clarify (ambiguousAttendees)
                    ambiguous += name
                    attendees += EventInvitee(email = "", name = name)
                }
            }
            working = working.replace(match.value, " ")
        }

        working = working
            .replace(RuRegex.word("""создай|создать|добавь|добавить|назначь|назначить"""), " ")
            .replace(RuRegex.word("""встречу|встреча|митинг|созвон|совещание|совещания"""), " ")
            .replace(RuRegex.word("""и"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', ',', '.', '!', '?', '—', '-', ':')

        val title = working.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(locale) else it.toString()
        }.ifBlank {
            titleFallback
                ?: if (recognizedDate || recognizedTime || endTime != null) "Встреча" else return null
        }

        if (allDay) {
            val start = date.atStartOfDay()
            return ParsedQuickEvent(
                title = title,
                start = start,
                end = start.plusDays(1),
                allDay = true,
                attendees = attendees.filter { it.email.isNotBlank() || !it.name.isNullOrBlank() },
                location = location,
                url = url,
                reminderMinutesBefore = reminders.distinct(),
                recognizedDate = true,
                recognizedTime = true,
                recognizedDuration = true,
                ambiguousAttendeeNames = ambiguous.distinct(),
            )
        }

        val resolvedTime = time ?: run {
            val nextHour = now.toLocalTime()
                .plusHours(1)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
            LocalTime.of(nextHour.hour.coerceIn(0, 23), 0)
        }

        var start = LocalDateTime.of(date, resolvedTime)
        if (!recognizedDate && start.isBefore(now)) {
            start = start.plusDays(1)
        }
        val end = when {
            endTime != null -> {
                var endDt = LocalDateTime.of(date, endTime)
                if (!endDt.isAfter(start)) endDt = endDt.plusDays(1)
                endDt
            }
            else -> start.plusMinutes(durationMinutes.toLong())
        }
        return ParsedQuickEvent(
            title = title,
            start = start,
            end = end,
            allDay = false,
            attendees = attendees.filter { it.email.isNotBlank() || !it.name.isNullOrBlank() },
            location = location,
            url = url,
            reminderMinutesBefore = reminders.distinct(),
            recognizedDate = recognizedDate,
            recognizedTime = recognizedTime || time != null,
            recognizedDuration = recognizedDuration,
            ambiguousAttendeeNames = ambiguous.distinct(),
        )
    }

    fun toDraft(parsed: ParsedQuickEvent, calendarId: Long?): EventFormDraft =
        EventFormDraft(
            title = parsed.title,
            location = parsed.location,
            notes = "",
            url = parsed.url,
            allDay = parsed.allDay,
            start = parsed.start,
            end = if (parsed.allDay) parsed.start.toLocalDate().plusDays(1).atStartOfDay() else parsed.end,
            calendarId = calendarId,
            // Keep name-only invitees on the confirm card; writer filters blank emails.
            attendees = parsed.attendees.filter { it.email.isNotBlank() || !it.name.isNullOrBlank() },
            reminderMinutesBefore = parsed.reminderMinutesBefore,
        )

    private fun finish(
        working: String,
        start: LocalDateTime,
        durationMinutes: Int,
        recognizedDate: Boolean,
        recognizedTime: Boolean,
        recognizedDuration: Boolean,
        titleFallback: String?,
        contacts: List<EventInvitee>,
        now: LocalDateTime,
    ): ParsedQuickEvent? {
        var rest = working
        val attendees = mutableListOf<EventInvitee>()
        withPerson.findAll(rest).forEach { match ->
            val name = match.groupValues[1].trim()
            if (name.equals("командой", ignoreCase = true) || name.equals("команда", ignoreCase = true)) {
                rest = rest.replace(match.value, " ")
                return@forEach
            }
            val contact = contacts.firstOrNull {
                it.name?.contains(name, ignoreCase = true) == true ||
                    it.email.substringBefore('@').contains(name, ignoreCase = true)
            }
            attendees += contact ?: EventInvitee(email = "", name = name)
            rest = rest.replace(match.value, " ")
        }
        rest = rest
            .replace(RuRegex.word("""создай|создать|добавь|добавить|назначь|назначить"""), " ")
            .replace(RuRegex.word("""встречу|встреча|митинг|созвон|совещание|совещания"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', ',', '.', '!', '?', '—', '-', ':')
        val title = rest.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(locale) else it.toString()
        }.ifBlank { titleFallback ?: return null }
        return ParsedQuickEvent(
            title = title,
            start = start,
            end = start.plusMinutes(durationMinutes.toLong()),
            attendees = attendees.filter { it.email.isNotBlank() || !it.name.isNullOrBlank() },
            recognizedDate = recognizedDate,
            recognizedTime = recognizedTime,
            recognizedDuration = recognizedDuration,
        )
    }

    private fun contactMatchesName(contact: EventInvitee, rawName: String): Boolean {
        val name = rawName.trim()
        if (name.isEmpty()) return false
        if (contact.name?.contains(name, ignoreCase = true) == true) return true
        if (contact.email.substringBefore('@').contains(name, ignoreCase = true)) return true
        val q = name.lowercase(locale)
        val c = contact.name?.lowercase(locale)?.substringBefore(' ').orEmpty()
        if (q.length >= 4 && c.startsWith(q.take(4))) return true
        if (c.length >= 4 && q.startsWith(c.take(4))) return true
        return false
    }

    private fun inferYear(today: LocalDate, month: Int, day: Int): Int {
        val candidate = runCatching { LocalDate.of(today.year, month, day) }.getOrNull()
            ?: return today.year
        return if (candidate.isBefore(today.minusDays(30))) today.year + 1 else today.year
    }

    private fun isValidDate(year: Int, month: Int, day: Int): Boolean =
        runCatching { LocalDate.of(year, month, day) }.isSuccess

    private fun nextOrSame(from: LocalDate, day: DayOfWeek): LocalDate =
        from.with(TemporalAdjusters.nextOrSame(day))
}
