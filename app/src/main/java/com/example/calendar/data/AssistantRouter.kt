package com.example.calendar.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

sealed class AssistantIntent {
    data class CreateEvent(val draft: EventFormDraft, val parsed: ParsedQuickEvent) : AssistantIntent()
    data object SummarizeWeek : AssistantIntent()
    data class SummarizeDay(val date: LocalDate) : AssistantIntent()
    data object TimesheetWeek : AssistantIntent()
    data class Search(val query: String) : AssistantIntent()
    data object ListTasks : AssistantIntent()
    data class CreateTask(val title: String, val date: LocalDate) : AssistantIntent()
    data class CompleteTask(val query: String) : AssistantIntent()
    data class CheckFree(
        val date: LocalDate,
        val durationMinutes: Int? = null,
        val afterTime: LocalTime? = null,
    ) : AssistantIntent()
    data class RescheduleEvent(
        val titleQuery: String,
        val dayHint: LocalDate?,
        val newStart: LocalDateTime?,
        val relativeMinutes: Long?,
        val newDay: LocalDate?,
    ) : AssistantIntent()
    data class CancelEvent(
        val titleQuery: String,
        val dayHint: LocalDate?,
    ) : AssistantIntent()
    data class NavigateDay(val date: LocalDate) : AssistantIntent()
    data class Help(val message: String) : AssistantIntent()
    data class Clarify(val message: String) : AssistantIntent()
    data class Refuse(val message: String) : AssistantIntent()
}

object AssistantRouter {

    private val locale = Locale.forLanguageTag("ru")
    private val w = RuRegex.W

    private val summarize = RuRegex.word(
        """сводк$w*|итог$w*\s+недел$w*|что\s+на\s+(этой\s+)?недел$w*|на\s+этой\s+недел$w*|регулярн$w*""",
    )
    private val timesheet = RuRegex.word(
        """таймшит$w*|timesheet|сколько\s+часов|отч[её]т\s+по\s+час$w*|занятость\s+за\s+недел$w*|часы\s+за\s+недел$w*""",
    )
    private val search = RuRegex.word("""найди|найти|поиск|ищи|где\s+встреч$w*""")
    private val listTasks = Regex(
        """(?iu)^\s*задачи(?:\s+на\s+сегодня)?\s*$|^\s*список\s+задач$w*\s*$|^\s*мои\s+задачи\s*$|^\s*открытые\s+задачи\s*$""",
    )
    private val createTask = RuRegex.word("""(?:создай|создать|добавь|добавить)\s+задач$w*""")
    private val completeTask = RuRegex.word("""(?:отметь|закрой|выполни|сделал(?:а)?)\s+задач$w*""")

    private val refuseMass = RuRegex.word(
        """удали\s+вс[её]|удали\s+все\s+встреч$w*|очисти\s+календар$w*|очистить\s+календар$w*""",
    )
    private val agendaCue = RuRegex.word(
        """что|какие\s+встреч$w*|какой\s+план|расписание""",
    )
    private val relativeDayWord = RuRegex.word("""сегодня|завтра|вчера""")
    private val rescheduleCue = RuRegex.word(
        """перенеси|перенести|сдвинь|сдвинуть|перенес$w*|перенос$w*""",
    )
    private val cancelCue = RuRegex.word(
        """отмени|отменить|отмена\s+встреч$w*|удали\s+встреч$w*|созвона\s+.+\s+не\s+будет""",
    )
    private val negateCreate = RuRegex.word(
        """не\s+создавай|не\s+создать|не\s+надо\s+создавать|не\s+добавляй\s+встреч$w*""",
    )
    private val freeBusyCue = RuRegex.word(
        """свобод(?:ен|на|ны|одн$w*)\s+ли|я\s+свобод(?:ен|на)|найди\s+(?:окно|время)|есть\s+время|когда\s+я\s+свобод|окн[оа]\s+на""",
    )
    private val openDayCue = RuRegex.word(
        """открой|открыть|покажи\s+календар$w*|перейди\s+на|перейти\s+на""",
    )
    private val whenIsStub = RuRegex.word(
        """когда\s+(?:следующ$w*\s+)?(?:синк|демо|встреч$w*|созвон)|что\s+(?:у\s+меня\s+)?дальше|что\s+дальше""",
    )
    private val findSlotCue = RuRegex.word("""найди\s+время""")
    private val implicitTask = Regex(
        """(?iu)(?<!$w)(?:напомни(?:ть)?|не\s+забыть|todo:)(?!$w)|(?<!$w)(?:надо|нужно)(?!$w)\s+\S""",
    )
    private val createEventVerb = RuRegex.word(
        """создай\s+встреч$w*|создать\s+встреч$w*|добавь\s+встреч$w*|добавить\s+встреч$w*""",
    )

    fun route(
        text: String,
        now: LocalDateTime = LocalDateTime.now(),
        calendarId: Long? = null,
        contacts: List<EventInvitee> = emptyList(),
    ): AssistantIntent {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return AssistantIntent.Help("Напишите запрос: встречу, сводку недели, поиск или задачи.")
        }
        val lower = trimmed.lowercase(locale)
        val today = now.toLocalDate()

        when {
            refuseMass.containsMatchIn(trimmed) -> {
                return AssistantIntent.Refuse(
                    "Массовое удаление из чата недоступно. Удаляйте встречи по одной в календаре.",
                )
            }
            negateCreate.containsMatchIn(trimmed) -> {
                return AssistantIntent.Clarify(
                    "Ок, встречу не создаю. Если нужно отменить уже существующую — напишите «отмени …».",
                )
            }
            timesheet.containsMatchIn(trimmed) -> return AssistantIntent.TimesheetWeek
            summarize.containsMatchIn(trimmed) -> return AssistantIntent.SummarizeWeek
            agendaCue.containsMatchIn(trimmed) && relativeDayWord.containsMatchIn(trimmed) &&
                !summarize.containsMatchIn(trimmed) -> {
                val dayWord = extractAgendaDayWord(trimmed) ?: "сегодня"
                return AssistantIntent.SummarizeDay(resolveRelativeDay(dayWord, today))
            }
            freeBusyCue.containsMatchIn(trimmed) || findSlotCue.containsMatchIn(trimmed) -> {
                return parseCheckFree(trimmed, today)
            }
            whenIsStub.containsMatchIn(trimmed) -> {
                return AssistantIntent.Clarify(
                    "Пока не умею отвечать «когда … / что дальше». Спросите «что сегодня» или «найди …».",
                )
            }
            rescheduleCue.containsMatchIn(trimmed) -> {
                return parseReschedule(trimmed, now)
            }
            cancelCue.containsMatchIn(trimmed) -> {
                return parseCancel(trimmed, today)
            }
            openDayCue.containsMatchIn(trimmed) && !createEventVerb.containsMatchIn(trimmed) &&
                !looksLikeEvent(lower) -> {
                return parseNavigate(trimmed, today)
            }
            listTasks.containsMatchIn(trimmed) -> return AssistantIntent.ListTasks
            completeTask.containsMatchIn(trimmed) -> {
                val query = trimmed
                    .replace(completeTask, " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim(' ', '«', '»', '"')
                return if (query.isBlank()) {
                    AssistantIntent.Help("Укажите название задачи: «отметь задачу Купить молоко».")
                } else {
                    AssistantIntent.CompleteTask(query)
                }
            }
            createTask.containsMatchIn(trimmed) -> return parseCreateTask(trimmed, now)
            implicitTask.containsMatchIn(trimmed) && !createEventVerb.containsMatchIn(trimmed) -> {
                return parseImplicitTask(trimmed, now)
            }
            search.containsMatchIn(trimmed) -> {
                val query = trimmed
                    .replace(search, " ")
                    .replace(RuRegex.word("""встречу|встречи|событие|события"""), " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim(' ', '«', '»', '"', ':')
                return if (query.isBlank()) {
                    AssistantIntent.Help("Что искать? Например: «найди бюджет» или «найди Иванова».")
                } else {
                    AssistantIntent.Search(query)
                }
            }
        }

        val parsed = QuickEventParser.parse(trimmed, now, contacts)
        if (parsed != null && (parsed.recognizedDate || parsed.recognizedTime || looksLikeEvent(lower))) {
            return AssistantIntent.CreateEvent(QuickEventParser.toDraft(parsed, calendarId), parsed)
        }

        return AssistantIntent.Help(
            "Не понял запрос. Примеры: «Обед завтра в 12:30», «Свободен ли я завтра», «Перенеси обед на 13:30», «Открой пятницу», «Что завтра».",
        )
    }

    private fun parseCheckFree(trimmed: String, today: LocalDate): AssistantIntent {
        val dateHint = AssistantQueryParse.extractDate(trimmed, today)
        val (duration, durationKnown) = AssistantQueryParse.extractDurationMinutes(trimmed, default = 60)
        val wantsSlot = durationKnown ||
            RuRegex.word("""окн[оа]|найди\s+(?:окно|время)|есть\s+время""").containsMatchIn(trimmed)
        val after = when {
            RuRegex.word("""после\s+обеда""").containsMatchIn(trimmed) -> LocalTime.of(13, 0)
            else -> null
        }
        return AssistantIntent.CheckFree(
            date = dateHint.date,
            durationMinutes = if (wantsSlot) duration else null,
            afterTime = after,
        )
    }

    private fun parseReschedule(trimmed: String, now: LocalDateTime): AssistantIntent {
        val today = now.toLocalDate()
        val relative = AssistantQueryParse.extractRelativeShift(trimmed)
        val dateHint = AssistantQueryParse.extractDate(trimmed, today)
        val timeHint = AssistantQueryParse.extractTime(trimmed)

        // "на пятницу" / weekday after verb often means NEW day, not search day.
        val newDay: LocalDate? = when {
            relative != null -> null
            RuRegex.word("""на\s+(?:завтра|послезавтра|понедельник|вторник|среду|четверг|пятницу|субботу|воскресенье|пн|вт|ср|чт|пт|сб|вс)""")
                .containsMatchIn(trimmed) && dateHint.recognized -> dateHint.date
            RuRegex.word("""на\s+\d{1,2}\s+(?:января|февраля|марта|апреля|мая|июня|июля|августа|сентября|октября|ноября|декабря)""")
                .containsMatchIn(trimmed) && dateHint.recognized -> dateHint.date
            else -> null
        }

        val dayHint: LocalDate? = when {
            newDay != null -> {
                // "Созвон завтра перенеси на час позже" — day before verb is search day
                val beforeVerb = trimmed.split(rescheduleCue).firstOrNull().orEmpty()
                val searchDay = AssistantQueryParse.extractDate(beforeVerb, today)
                if (searchDay.recognized) searchDay.date else null
            }
            dateHint.recognized && timeHint.recognized -> dateHint.date
            dateHint.recognized && relative != null -> dateHint.date
            dateHint.recognized && !RuRegex.word("""на\s+""").containsMatchIn(trimmed) -> dateHint.date
            else -> {
                val beforeVerb = trimmed.split(rescheduleCue).firstOrNull().orEmpty()
                val searchDay = AssistantQueryParse.extractDate(beforeVerb, today)
                if (searchDay.recognized) searchDay.date else null
            }
        }

        val newStart: LocalDateTime? = when {
            relative != null -> null
            timeHint.recognized && timeHint.time != null -> {
                val day = newDay ?: dayHint ?: today
                day.atTime(timeHint.time)
            }
            else -> null
        }

        val titleQuery = AssistantQueryParse.extractTitleQuery(trimmed)
        if (titleQuery.isBlank() && relative == null && newStart == null && newDay == null) {
            return AssistantIntent.Clarify(
                "Укажите встречу для переноса, например: «перенеси обед на 13:30».",
            )
        }
        if (relative == null && newStart == null && newDay == null) {
            return AssistantIntent.Clarify(
                "Укажите новое время или день: «перенеси обед на 13:30» или «сдвинь Демо на пятницу».",
            )
        }
        return AssistantIntent.RescheduleEvent(
            titleQuery = titleQuery,
            dayHint = dayHint,
            newStart = newStart,
            relativeMinutes = relative?.minutes,
            newDay = newDay,
        )
    }

    private fun parseCancel(trimmed: String, today: LocalDate): AssistantIntent {
        val dateHint = AssistantQueryParse.extractDate(trimmed, today)
        val titleQuery = AssistantQueryParse.extractTitleQuery(trimmed)
        if (titleQuery.isBlank() && !dateHint.recognized) {
            return AssistantIntent.Clarify(
                "Укажите встречу для отмены, например: «отмени Демо завтра».",
            )
        }
        return AssistantIntent.CancelEvent(
            titleQuery = titleQuery,
            dayHint = if (dateHint.recognized) dateHint.date else null,
        )
    }

    private fun parseNavigate(trimmed: String, today: LocalDate): AssistantIntent {
        val dateHint = AssistantQueryParse.extractDate(trimmed, today)
        if (!dateHint.recognized) {
            return AssistantIntent.Clarify(
                "Укажите день: «открой завтра», «открой пятницу» или «перейди на 15 декабря».",
            )
        }
        return AssistantIntent.NavigateDay(dateHint.date)
    }

    private fun parseCreateTask(trimmed: String, now: LocalDateTime): AssistantIntent {
        var rest = trimmed.replace(createTask, " ").replace(Regex("""\s+"""), " ").trim()
        var date = now.toLocalDate()
        when {
            RuRegex.containsWord(rest, "завтра") -> {
                date = now.toLocalDate().plusDays(1)
                rest = rest.replace(RuRegex.word("завтра"), " ").trim()
            }
            RuRegex.containsWord(rest, "сегодня") -> {
                rest = rest.replace(RuRegex.word("сегодня"), " ").trim()
            }
        }
        rest = rest.trim(' ', '«', '»', '"', ':')
        return if (rest.isBlank()) {
            AssistantIntent.Help("Укажите текст задачи: «создай задачу Купить молоко».")
        } else {
            AssistantIntent.CreateTask(rest.replaceFirstChar { it.titlecase(locale) }, date)
        }
    }

    private fun parseImplicitTask(trimmed: String, now: LocalDateTime): AssistantIntent {
        var rest = trimmed
            .replace(RuRegex.word("""напомни(?:ть)?(?:\s+мне)?|не\s+забыть|todo:"""), " ")
            .replace(RuRegex.word("""надо|нужно"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '«', '»', '"', ':', ',')
        var date = now.toLocalDate()
        when {
            RuRegex.containsWord(rest, "завтра") -> {
                date = now.toLocalDate().plusDays(1)
                rest = rest.replace(RuRegex.word("завтра"), " ").trim()
            }
            RuRegex.containsWord(rest, "сегодня") -> {
                rest = rest.replace(RuRegex.word("сегодня"), " ").trim()
            }
        }
        rest = rest.trim(' ', '«', '»', '"', ':', ',')
        return if (rest.isBlank()) {
            AssistantIntent.Help("Укажите текст: «напомни купить молоко» или «надо позвонить маме».")
        } else {
            AssistantIntent.CreateTask(rest.replaceFirstChar { it.titlecase(locale) }, date)
        }
    }

    private fun extractAgendaDayWord(text: String): String? =
        relativeDayWord.find(text)?.value?.lowercase(locale)

    private fun resolveRelativeDay(word: String, today: LocalDate): LocalDate = when (word) {
        "завтра" -> today.plusDays(1)
        "вчера" -> today.minusDays(1)
        else -> today
    }

    private fun looksLikeEvent(lower: String): Boolean =
        RuRegex.word(
            """обед|йога|встреч$w*|митинг|созвон|совещани$w*|синк|standup|1:1|один\s+на\s+один""",
        ).containsMatchIn(lower)
}
