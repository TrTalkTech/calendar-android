package com.example.calendar.data

import java.time.LocalDate
import java.time.LocalDateTime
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
    private val rescheduleStub = RuRegex.word(
        """перенеси|перенести|сдвинь|сдвинуть|перенес$w*|перенос$w*""",
    )
    private val cancelStub = RuRegex.word(
        """отмени|отменить|отмена\s+встреч$w*|удали\s+встреч$w*|созвона\s+.+\s+не\s+будет""",
    )
    private val negateCreate = RuRegex.word(
        """не\s+создавай|не\s+создать|не\s+надо\s+создавать|не\s+добавляй\s+встреч$w*""",
    )
    private val freeBusyStub = RuRegex.word(
        """свобод(?:ен|на|ны|одн$w*)\s+ли|я\s+свобод(?:ен|на)|найди\s+(?:окно|время)|есть\s+время|когда\s+я\s+свобод""",
    )
    private val openDayStub = RuRegex.word(
        """открой|открыть|покажи\s+календар$w*|перейди\s+на""",
    )
    private val whenIsStub = RuRegex.word(
        """когда\s+(?:следующ$w*\s+)?(?:синк|демо|встреч$w*|созвон)|что\s+(?:у\s+меня\s+)?дальше|что\s+дальше""",
    )
    private val findSlotStub = RuRegex.word("""найди\s+время""")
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

        when {
            refuseMass.containsMatchIn(trimmed) -> {
                return AssistantIntent.Refuse(
                    "Массовое удаление из чата недоступно. Удаляйте встречи по одной в календаре.",
                )
            }
            negateCreate.containsMatchIn(trimmed) -> {
                return AssistantIntent.Clarify(
                    "Ок, встречу не создаю. Если нужно отменить уже существующую — откройте её в календаре (пока из чата отмена в разработке).",
                )
            }
            timesheet.containsMatchIn(trimmed) -> return AssistantIntent.TimesheetWeek
            summarize.containsMatchIn(trimmed) -> return AssistantIntent.SummarizeWeek
            agendaCue.containsMatchIn(trimmed) && relativeDayWord.containsMatchIn(trimmed) &&
                !summarize.containsMatchIn(trimmed) -> {
                val dayWord = extractAgendaDayWord(trimmed) ?: "сегодня"
                return AssistantIntent.SummarizeDay(resolveRelativeDay(dayWord, now.toLocalDate()))
            }
            freeBusyStub.containsMatchIn(trimmed) || findSlotStub.containsMatchIn(trimmed) -> {
                return AssistantIntent.Clarify(
                    "Пока не умею искать свободные окна. Откройте день в календаре или спросите «что завтра».",
                )
            }
            whenIsStub.containsMatchIn(trimmed) -> {
                return AssistantIntent.Clarify(
                    "Пока не умею отвечать «когда … / что дальше». Спросите «что сегодня» или «найди …».",
                )
            }
            rescheduleStub.containsMatchIn(trimmed) -> {
                return AssistantIntent.Clarify(
                    "Перенос встреч из чата пока в разработке. Откройте встречу в календаре и измените время.",
                )
            }
            cancelStub.containsMatchIn(trimmed) -> {
                return AssistantIntent.Clarify(
                    "Отмена встреч из чата пока в разработке. Откройте встречу в календаре и удалите её.",
                )
            }
            openDayStub.containsMatchIn(trimmed) && !createEventVerb.containsMatchIn(trimmed) &&
                !looksLikeEvent(lower) -> {
                return AssistantIntent.Clarify(
                    "Открытие дня из чата пока в разработке. Перейдите в календарь и выберите дату.",
                )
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
                // «найди время» already handled; plain search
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
            "Не понял запрос. Примеры: «Обед завтра в 12:30», «Что завтра», «Что на этой неделе», «Таймшит за неделю», «Найди бюджет», «Задачи на сегодня».",
        )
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
        // Drop leading time crumbs like «в 18» for reminder phrasing — keep as title fragment if alone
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
