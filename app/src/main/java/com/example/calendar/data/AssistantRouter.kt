package com.example.calendar.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.util.Locale

enum class AssistantTaskFilter { All, Today, Tomorrow, Overdue }

enum class AssistantSeriesScope { ThisOnly, ThisAndFuture, All }

enum class AssistantRsvpAnswer { Accept, Decline, Tentative }

sealed class AssistantIntent {
    data class CreateEvent(val draft: EventFormDraft, val parsed: ParsedQuickEvent) : AssistantIntent()
    data class SummarizeWeek(val weekOffset: Int = 0) : AssistantIntent()
    data class SummarizeDay(val date: LocalDate) : AssistantIntent()
    data class SummarizeMonth(val month: YearMonth) : AssistantIntent()
    data class TimesheetWeek(val weekOffset: Int = 0) : AssistantIntent()
    data class Search(
        val query: String,
        val periodStart: LocalDate? = null,
        val periodEnd: LocalDate? = null,
    ) : AssistantIntent()
    data class ListTasks(val filter: AssistantTaskFilter = AssistantTaskFilter.All) : AssistantIntent()
    data class CreateTask(val title: String, val date: LocalDate) : AssistantIntent()
    data class CreateTasks(val titles: List<String>, val date: LocalDate) : AssistantIntent()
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
        val seriesScope: AssistantSeriesScope? = null,
    ) : AssistantIntent()
    data class CancelEvent(
        val titleQuery: String,
        val dayHint: LocalDate?,
        val seriesScope: AssistantSeriesScope? = null,
    ) : AssistantIntent()
    data class NavigateDay(val date: LocalDate) : AssistantIntent()
    data class WhenIs(val query: String) : AssistantIntent()
    data object NextEvent : AssistantIntent()
    data class SwitchProfile(val query: String) : AssistantIntent()
    data class RsvpEvent(
        val answer: AssistantRsvpAnswer,
        val titleQuery: String,
        val dayHint: LocalDate?,
    ) : AssistantIntent()
    data class AmbiguousTime(
        val draft: EventFormDraft,
        val hour12: Int,
    ) : AssistantIntent()
    data class EditTask(
        val query: String,
        val newTitle: String? = null,
        val newDate: LocalDate? = null,
    ) : AssistantIntent()
    data class DeleteTask(val query: String) : AssistantIntent()
    data class EditEvent(
        val titleQuery: String,
        val dayHint: LocalDate?,
        val newTitle: String? = null,
        val newDurationMinutes: Int? = null,
        val addUrl: String? = null,
    ) : AssistantIntent()
    data class SuggestSlots(
        val date: LocalDate,
        val durationMinutes: Int,
        val count: Int = 3,
    ) : AssistantIntent()
    data class TimesheetWeekFiltered(
        val weekOffset: Int = 0,
        val excludeTitleSubstrings: List<String> = emptyList(),
        val calendarNameHint: String? = null,
    ) : AssistantIntent()
    data object UndoLast : AssistantIntent()
    data class ReopenTask(val query: String) : AssistantIntent()
    data class NavigateTab(val tab: String) : AssistantIntent() // calendar|tasks|settings|profiles
    data class JoinCall(val titleQuery: String) : AssistantIntent()
    data class CopyEvent(val titleQuery: String, val dayHint: LocalDate?) : AssistantIntent()
    data class ExportTimesheet(val weekOffset: Int = 0) : AssistantIntent()
    data object ClearChat : AssistantIntent()
    data class Help(val message: String) : AssistantIntent()
    data class Clarify(val message: String) : AssistantIntent()
    data class Refuse(val message: String) : AssistantIntent()
}

object AssistantRouter {

    private val locale = Locale.forLanguageTag("ru")
    private val w = RuRegex.W

    private val summarize = RuRegex.word(
        """сводк$w*|итог$w*\s+недел$w*|что\s+на\s+(этой\s+|прошлой\s+|следующей\s+)?недел$w*|регулярн$w*""",
    )
    private val summarizeMonth = RuRegex.word(
        """сводк$w*\s+за\s+(январ$w*|феврал$w*|март$w*|апрел$w*|ма[йя]|июн$w*|июл$w*|август$w*|сентябр$w*|октябр$w*|ноябр$w*|декабр$w*)""",
    )
    private val switchProfile = RuRegex.word(
        """переключи(?:сь)?\s+на\s+профиль|включи\s+профиль|профиль\s+|смени\s+профиль""",
    )
    private val monthNames = mapOf(
        "январ" to 1, "феврал" to 2, "март" to 3, "апрел" to 4, "ма" to 5,
        "июн" to 6, "июл" to 7, "август" to 8, "сентябр" to 9, "октябр" to 10,
        "ноябр" to 11, "декабр" to 12,
    )
    private val searchPeriodPastWeek = RuRegex.word("""прошл$w*\s+недел$w*|на\s+прошлой\s+недел$w*""")
    private val searchPeriodThisWeek = RuRegex.word("""этой\s+недел$w*|на\s+этой\s+недел$w*""")
    private val searchPeriodNextWeek = RuRegex.word("""следующ$w*\s+недел$w*|на\s+следующей\s+недел$w*""")
    private val timesheet = RuRegex.word(
        """таймшит$w*|timesheet|сколько\s+часов|отч[её]т\s+по\s+час$w*|занятость\s+за\s+недел$w*|часы\s+за\s+недел$w*""",
    )
    private val search = RuRegex.word("""найди|найти|поиск|ищи|где\s+встреч$w*""")
    private val listTasksToday = Regex(
        """(?iu)^\s*задачи\s+на\s+сегодня\s*$|^\s*сегодняшние\s+задачи\s*$""",
    )
    private val listTasksTomorrow = Regex(
        """(?iu)^\s*задачи\s+на\s+завтра\s*$|^\s*завтрашние\s+задачи\s*$""",
    )
    private val listTasksOverdue = Regex(
        """(?iu)^\s*просроченн$w*\s+задач$w*\s*$|^\s*задачи\s+просроченн$w*\s*$""",
    )
    private val listTasks = Regex(
        """(?iu)^\s*задачи(?:\s+на\s+сегодня)?\s*$|^\s*список\s+задач$w*\s*$|^\s*мои\s+задачи\s*$|^\s*открытые\s+задачи\s*$""",
    )
    private val createTask = RuRegex.word("""(?:создай|создать|добавь|добавить)\s+задач$w*""")
    private val completeTask = RuRegex.word("""(?:отметь|закрой|выполни|сделал(?:а)?)\s+задач$w*""")
    private val weekPast = RuRegex.word("""прошл$w*\s+недел$w*|за\s+прошл""")
    private val weekNext = RuRegex.word("""следующ$w*\s+недел$w*|на\s+следующ""")
    private val whenIsCue = Regex("""(?iu)(?<!$w)когда(?!$w)""")
    private val nextEventCue = RuRegex.word("""что\s+(?:у\s+меня\s+)?дальше|что\s+дальше|следующ$w*\s+встреч$w*""")
    private val draftConfirm = Regex(
        """(?iu)^\s*(?:ок|окей|да|добавляй|добавь|подтверждаю|верно|хорошо)\s*[!.]?\s*$""",
    )
    private val draftCancel = Regex(
        """(?iu)^\s*(?:отмена|отменить|не\s+надо|не\s+добавляй|не\s+создавай|cancel)\s*[!.]?\s*$""",
    )
    private val draftEditTime = Regex(
        """(?iu)^\s*(?:нет,?\s*)?(?:давай\s+)?(?:в|на)\s+(\d{1,2})(?:[:.](\d{2}))?\s*$""",
    )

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
    private val findSlotCue = RuRegex.word("""найди\s+время""")

    /** True when short reply edits/confirms an open create card. */
    fun isDraftDialogue(text: String): Boolean {
        val t = text.trim()
        return draftConfirm.matches(t) || draftCancel.matches(t) || draftEditTime.matches(t)
    }

    fun parseDraftEditTime(text: String): LocalTime? {
        val match = draftEditTime.matchEntire(text.trim()) ?: return null
        val h = match.groupValues[1].toIntOrNull() ?: return null
        val m = match.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
        if (h !in 0..23 || m !in 0..59) return null
        return LocalTime.of(h, m)
    }

    fun isDraftConfirm(text: String): Boolean = draftConfirm.matches(text.trim())
    fun isDraftCancel(text: String): Boolean = draftCancel.matches(text.trim())
    private val implicitTask = Regex(
        """(?iu)(?<!$w)(?:напомни(?:ть)?|не\s+забыть|todo:)(?!$w)|(?<!$w)(?:надо|нужно)(?!$w)\s+\S""",
    )
    private val createEventVerb = RuRegex.word(
        """создай\s+встреч$w*|создать\s+встреч$w*|добавь\s+встреч$w*|добавить\s+встреч$w*""",
    )
    private val recurringCue = RuRegex.word(
        """каждый\s+будний|по\s+будням|ежедневн$w*|каждый\s+день|по\s+(понедельникам|вторникам|средам|четвергам|пятницам|субботам|воскресеньям)|каждую\s+неделю""",
    )
    private val rsvpAccept = RuRegex.word("""прими|принять|accept|подтверди\s+приглашени$w*""")
    private val rsvpDecline = RuRegex.word("""отклони|отклонить|decline|откажись\s+от\s+встреч$w*""")
    private val rsvpTentative = RuRegex.word("""под\s+вопрос|возможно|tentative""")
    private val seriesThis = RuRegex.word("""только\s+эт$w*|это\s+вхождени$w*|этот\s+раз""")
    private val seriesFuture = RuRegex.word("""эт$w*\s+и\s+следующ|с\s+этого\s+раза|дальше""")
    private val seriesAll = RuRegex.word("""всю\s+сери$w*|все\s+повторы|все\s+вхождени$w*""")
    private val incompleteCreate = Regex(
        """(?iu)^\s*(?:создай|создать|добавь|добавить)\s+встреч$w*\s*$""",
    )
    private val bareTaskish = Regex(
        """(?iu)^\s*(?:завтра|сегодня)\s+.+""",
    )
    private val editTaskCue = RuRegex.word("""(?:переименуй|измени|сдвинь)\s+задач$w*|задач$w*\s+назови""")
    private val deleteTaskCue = RuRegex.word("""(?:удали|убери)\s+задач$w*""")
    private val editEventCue = RuRegex.word(
        """(?:переименуй|измени\s+название|продли|сократи|добавь\s+ссылк$w*)\s+""",
    )
    private val suggestSlotsCue = RuRegex.word(
        """предложи\s+(?:\d+\s+)?вариант$w*|три\s+вариант$w*|когда\s+свободны\s+с|свободны\s+ли\s+мы""",
    )
    private val undoCue = RuRegex.word("""верни\s+как\s+было|отмени\s+последн|undo|вернуть""")
    private val anaphoraHer = RuRegex.word("""перенеси\s+е[её]|отмени\s+е[её]|сдвинь\s+е[её]""")
    private val reopenTask = RuRegex.word(
        """верни\s+задач$w*|открой\s+снова\s+задач$w*|открой\s+закрыт$w*\s+задач$w*|reopen\s+task""",
    )
    private val openTasksTab = RuRegex.word(
        """открой\s+задачи(?!$w)|вкладк$w*\s+задач$w*|перейди\s+в\s+задач$w*|покажи\s+вкладку\s+задач$w*""",
    )
    private val openSettings = RuRegex.word("""открой\s+настройк$w*|открой\s+профил$w*""")
    private val joinCall = RuRegex.word("""подключись|войди\s+в\s+(?:звонок|митинг)|join\s+(?:call|meet)|открой\s+ссылк$w*""")
    private val copyEvent = RuRegex.word(
        """повтори\s+вчерашн$w*|скопируй\s+встреч$w*|дублируй\s+встреч$w*|повтори\s+встреч$w*""",
    )
    private val exportTimesheet = RuRegex.word(
        """экспорт(?:ируй)?\s+таймшит$w*|выгрузи\s+таймшит$w*|скопируй\s+таймшит$w*""",
    )
    private val clearChat = RuRegex.word("""очисти\s+чат$w*|очистить\s+историю|clear\s+chat""")
    private val offTopic = RuRegex.word(
        """погод$w*|анекдот|рецепт|курс\s+доллар|кто\s+президент|напиши\s+код|chatgpt|llm|пригласи\s+всех|рассылк$w*\s+на\s+\d+|спам""",
    )
    private val englishOnly = Regex("""(?iu)^\s*[a-z][a-z0-9\s,.'!?\-]{2,}\s*$""")
    private val voiceTenThirty = RuRegex.word("""в\s+десять\s+тридцать|в\s+десять""")
    private val monthlyRec = RuRegex.word("""кажд$w*\s+месяц|раз\s+в\s+месяц|ежемесячн$w*|первого\s+числа""")
    private val yearlyRec = RuRegex.word("""кажд$w*\s+год|раз\s+в\s+год|ежегодн$w*""")
    private val biweekly = RuRegex.word("""раз\s+в\s+две\s+недел$w*|каждые\s+две\s+недел$w*""")
    private val emailPattern = Regex("""(?iu)[a-z0-9._%+\-]+@[a-z0-9.\-]+\.[a-z]{2,}""")
    private val workingHoursBlock = RuRegex.word("""не\s+ставь\s+до\s+\d+|не\s+раньше\s+\d+""")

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
            incompleteCreate.matches(trimmed) -> {
                return AssistantIntent.Clarify(
                    "Что создать? Напишите название и время, например: «Создай встречу Демо завтра в 14». Или «создай задачу …».",
                )
            }
            rsvpAccept.containsMatchIn(trimmed) || rsvpDecline.containsMatchIn(trimmed) ||
                rsvpTentative.containsMatchIn(trimmed) -> {
                return parseRsvp(trimmed, today)
            }
            offTopic.containsMatchIn(trimmed) -> {
                return AssistantIntent.Refuse(
                    "Я помогаю только с календарём и задачами — без погоды, анекдотов и кода.",
                )
            }
            clearChat.containsMatchIn(trimmed) -> return AssistantIntent.ClearChat
            exportTimesheet.containsMatchIn(trimmed) -> {
                return AssistantIntent.ExportTimesheet(weekOffsetOf(trimmed))
            }
            copyEvent.containsMatchIn(trimmed) -> {
                val day = if (RuRegex.containsWord(trimmed, "вчерашн")) today.minusDays(1)
                else AssistantQueryParse.extractDate(trimmed, today).date
                val q = AssistantQueryParse.extractTitleQuery(trimmed)
                return AssistantIntent.CopyEvent(q, day)
            }
            joinCall.containsMatchIn(trimmed) -> {
                val q = AssistantQueryParse.extractTitleQuery(trimmed)
                return AssistantIntent.JoinCall(q)
            }
            openSettings.containsMatchIn(trimmed) -> {
                val tab = if (RuRegex.containsWord(trimmed, "профил")) "profiles" else "settings"
                return AssistantIntent.NavigateTab(tab)
            }
            openTasksTab.containsMatchIn(trimmed) && !reopenTask.containsMatchIn(trimmed) -> {
                return AssistantIntent.NavigateTab("tasks")
            }
            reopenTask.containsMatchIn(trimmed) -> {
                val q = trimmed.replace(reopenTask, " ").replace(Regex("""\s+"""), " ").trim()
                return if (q.isBlank()) {
                    AssistantIntent.Clarify("Какую задачу открыть снова?")
                } else {
                    AssistantIntent.ReopenTask(q)
                }
            }
            workingHoursBlock.containsMatchIn(trimmed) -> {
                return AssistantIntent.Clarify(
                    "Учту пожелание про рабочие часы в следующих версиях. Пока ставьте время явно («в 10» или позже).",
                )
            }
            englishOnly.matches(trimmed) && !looksLikeEvent(lower) &&
                !search.containsMatchIn(trimmed) &&
                !clearChat.containsMatchIn(trimmed) &&
                !joinCall.containsMatchIn(trimmed) &&
                !reopenTask.containsMatchIn(trimmed) -> {
                return AssistantIntent.Refuse(
                    "Пока понимаю в основном русский. Напишите по-русски или коротко: lunch tomorrow 12:30.",
                )
            }
            undoCue.containsMatchIn(trimmed) -> return AssistantIntent.UndoLast
            suggestSlotsCue.containsMatchIn(trimmed) -> {
                val dateHint = AssistantQueryParse.extractDate(trimmed, today)
                val (dur, _) = AssistantQueryParse.extractDurationMinutes(trimmed, 60)
                return AssistantIntent.SuggestSlots(
                    date = if (dateHint.recognized) dateHint.date else today,
                    durationMinutes = dur,
                    count = 3,
                )
            }
            deleteTaskCue.containsMatchIn(trimmed) -> {
                val q = trimmed.replace(deleteTaskCue, " ").replace(Regex("""\s+"""), " ").trim()
                return if (q.isBlank()) {
                    AssistantIntent.Clarify("Укажите задачу: «удали задачу Купить молоко».")
                } else {
                    AssistantIntent.DeleteTask(q)
                }
            }
            editTaskCue.containsMatchIn(trimmed) -> {
                val dateHint = AssistantQueryParse.extractDate(trimmed, today)
                var rest = trimmed.replace(editTaskCue, " ")
                val newTitle = Regex("""(?iu)(?:назови|в)\s+[«\"]?(.+?)[»\"]?\s*$""").find(rest)
                    ?.groupValues?.getOrNull(1)?.trim()
                rest = AssistantQueryParse.stripDateTimeCrumbs(rest).replace(Regex("""\s+"""), " ").trim()
                return AssistantIntent.EditTask(
                    query = rest.ifBlank { newTitle.orEmpty() },
                    newTitle = newTitle,
                    newDate = if (dateHint.recognized) dateHint.date else null,
                )
            }
            editEventCue.containsMatchIn(trimmed) -> {
                return parseEditEvent(trimmed, today)
            }
            timesheet.containsMatchIn(trimmed) -> {
                val offset = weekOffsetOf(trimmed)
                val exclude = mutableListOf<String>()
                if (RuRegex.word("""без\s+обед$w*|исключая\s+обед$w*""").containsMatchIn(trimmed)) {
                    exclude += "обед"
                }
                val calHint = Regex("""(?iu)по\s+календар$w*\s+([^\s]+)""").find(trimmed)
                    ?.groupValues?.getOrNull(1)
                return if (exclude.isNotEmpty() || calHint != null) {
                    AssistantIntent.TimesheetWeekFiltered(offset, exclude, calHint)
                } else {
                    AssistantIntent.TimesheetWeek(weekOffset = offset)
                }
            }
            summarizeMonth.containsMatchIn(trimmed) -> {
                return parseSummarizeMonth(trimmed, today)
            }
            summarize.containsMatchIn(trimmed) -> {
                return AssistantIntent.SummarizeWeek(weekOffset = weekOffsetOf(trimmed))
            }
            switchProfile.containsMatchIn(trimmed) -> {
                val q = trimmed
                    .replace(switchProfile, " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim(' ', '«', '»', '"')
                return if (q.isBlank()) {
                    AssistantIntent.Clarify("Укажите профиль: «переключись на профиль Work».")
                } else {
                    AssistantIntent.SwitchProfile(q)
                }
            }
            agendaCue.containsMatchIn(trimmed) && relativeDayWord.containsMatchIn(trimmed) &&
                !summarize.containsMatchIn(trimmed) -> {
                val dayWord = extractAgendaDayWord(trimmed) ?: "сегодня"
                return AssistantIntent.SummarizeDay(resolveRelativeDay(dayWord, today))
            }
            freeBusyCue.containsMatchIn(trimmed) || findSlotCue.containsMatchIn(trimmed) -> {
                return parseCheckFree(trimmed, today)
            }
            nextEventCue.containsMatchIn(trimmed) -> return AssistantIntent.NextEvent
            whenIsCue.containsMatchIn(trimmed) -> {
                val query = trimmed
                    .replace(whenIsCue, " ")
                    .replace(RuRegex.word("""следующ$w*|встреч$w*|созвон|событи$w*"""), " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim(' ', '?', '!', '«', '»', '"')
                return if (query.isBlank()) {
                    AssistantIntent.NextEvent
                } else {
                    AssistantIntent.WhenIs(query)
                }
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
            listTasksOverdue.containsMatchIn(trimmed) ->
                return AssistantIntent.ListTasks(AssistantTaskFilter.Overdue)
            listTasksTomorrow.containsMatchIn(trimmed) ->
                return AssistantIntent.ListTasks(AssistantTaskFilter.Tomorrow)
            listTasksToday.containsMatchIn(trimmed) || listTasks.containsMatchIn(trimmed) -> {
                // Chip «Задачи на сегодня» and bare «задачи на сегодня» → Today filter.
                val filter = if (
                    listTasksToday.containsMatchIn(trimmed) ||
                    RuRegex.word("""на\s+сегодня""").containsMatchIn(trimmed)
                ) {
                    AssistantTaskFilter.Today
                } else {
                    AssistantTaskFilter.All
                }
                return AssistantIntent.ListTasks(filter)
            }
            completeTask.containsMatchIn(trimmed) -> {
                var query = trimmed
                    .replace(completeTask, " ")
                    .replace(RuRegex.word("""сегодня|завтра|послезавтра|вчера"""), " ")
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
                return parseSearch(trimmed, today)
            }
        }

        if (bareTaskish.matches(trimmed) && !looksLikeEvent(lower) &&
            !RuRegex.word("""в\s+\d""").containsMatchIn(trimmed)
        ) {
            return AssistantIntent.Clarify(
                "Это задача или встреча? Напишите «создай задачу …» или укажите время встречи.",
            )
        }

        val parsed = QuickEventParser.parse(trimmed, now, contacts)
        if (parsed != null && (parsed.recognizedDate || parsed.recognizedTime || looksLikeEvent(lower) ||
                recurringCue.containsMatchIn(trimmed))
        ) {
            if (parsed.ambiguousAttendeeNames.isNotEmpty()) {
                val names = parsed.ambiguousAttendeeNames.joinToString(", ")
                val multi = parsed.ambiguousAttendeeNames.any { name ->
                    val needle = name.lowercase(locale).take(4)
                    contacts.count {
                        it.name?.lowercase(locale)?.contains(needle) == true ||
                            it.email.lowercase(locale).contains(needle)
                    } > 1
                }
                return AssistantIntent.Clarify(
                    if (multi) {
                        "Несколько контактов для «$names». Уточните полное имя или email."
                    } else {
                        "Не знаю участника «$names». Укажите email или выберите имя из контактов."
                    },
                )
            }
            // Invalid clock already left in title by parser; detect leftover 25:xx
            if (Regex("""(?iu)\b([01]?\d|2[0-4]):([0-5]\d)\b""").find(trimmed) == null &&
                Regex("""(?iu)\b(\d{1,2}):(\d{2})\b""").containsMatchIn(trimmed)
            ) {
                return AssistantIntent.Clarify(
                    "Некорректное время. Укажите часы 0–23 и минуты 0–59.",
                )
            }
            var draft = QuickEventParser.toDraft(parsed, calendarId)
            val calHint = Regex(
                """(?iu)(?<!$w)в\s+([A-Za-zА-Яа-яЁё][\p{L}\p{N}_.\-]{1,40})(?!$w)""",
            ).findAll(trimmed).map { it.groupValues[1] }.firstOrNull { hint ->
                val h = hint.lowercase(locale)
                val blocked = listOf(
                    "офисе", "офис", "метро", "кафе", "переговор", "ресторан",
                    "понедельник", "вторник", "сред", "четверг", "пятниц", "суббот", "воскресень",
                    "полдень",
                )
                blocked.none { h.startsWith(it) }
            }
            if (calHint != null) {
                draft = draft.copy(notes = "cal:$calHint")
            }
            val rrule = parseRecurrenceRule(trimmed, parsed.start.toLocalDate())
            if (rrule != null) {
                draft = draft.copy(recurrenceRule = rrule)
            }
            // Ambiguous «в 3» (1–7) without утра/вечера / minutes
            val bareHour = Regex(
                """(?iu)(?<!$w)в\s+([1-7])(?!\s*[:.]\d)(?!\s*(?:утра|вечера|мин))(?!$w)""",
            ).find(trimmed)
            val hasDayPart = RuRegex.word("""утром|вечером|утра|вечера|днём|днем|полдень""").containsMatchIn(trimmed)
            if (bareHour != null && !hasDayPart && parsed.recognizedTime) {
                val h = bareHour.groupValues[1].toInt()
                return AssistantIntent.AmbiguousTime(draft, h)
            }
            // Incomplete: event keyword but no time and no recurrence → ask
            if (!parsed.recognizedTime && rrule == null && createEventVerb.containsMatchIn(trimmed) &&
                !parsed.recognizedDate
            ) {
                return AssistantIntent.Clarify(
                    "Укажите время: «Создай встречу Демо завтра в 14:00».",
                )
            }
            return AssistantIntent.CreateEvent(draft, parsed)
        }

        return AssistantIntent.Help(
            "Не понял запрос. Примеры: «Обед завтра в 12:30», «Стендап каждый будний в 10», «Прими Демо», «Свободен ли я завтра».",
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
            seriesScope = parseSeriesScope(trimmed),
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
            seriesScope = parseSeriesScope(trimmed),
        )
    }

    private fun parseSeriesScope(text: String): AssistantSeriesScope? = when {
        seriesAll.containsMatchIn(text) -> AssistantSeriesScope.All
        seriesFuture.containsMatchIn(text) -> AssistantSeriesScope.ThisAndFuture
        seriesThis.containsMatchIn(text) -> AssistantSeriesScope.ThisOnly
        else -> null
    }

    private fun parseRsvp(trimmed: String, today: LocalDate): AssistantIntent {
        val answer = when {
            rsvpDecline.containsMatchIn(trimmed) -> AssistantRsvpAnswer.Decline
            rsvpTentative.containsMatchIn(trimmed) -> AssistantRsvpAnswer.Tentative
            else -> AssistantRsvpAnswer.Accept
        }
        val dateHint = AssistantQueryParse.extractDate(trimmed, today)
        var query = trimmed
            .replace(rsvpAccept, " ")
            .replace(rsvpDecline, " ")
            .replace(rsvpTentative, " ")
            .replace(RuRegex.word("""встреч$w*|приглашени$w*|событи$w*"""), " ")
        query = AssistantQueryParse.stripDateTimeCrumbs(query)
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '«', '»', '"')
        return AssistantIntent.RsvpEvent(
            answer = answer,
            titleQuery = query,
            dayHint = if (dateHint.recognized) dateHint.date else null,
        )
    }

    private fun parseRecurrenceRule(text: String, anchor: LocalDate): String? {
        val hasRec = recurringCue.containsMatchIn(text) || monthlyRec.containsMatchIn(text) ||
            yearlyRec.containsMatchIn(text) || biweekly.containsMatchIn(text)
        if (!hasRec) return null
        var rule = when {
            yearlyRec.containsMatchIn(text) -> "FREQ=YEARLY;INTERVAL=1"
            monthlyRec.containsMatchIn(text) -> "FREQ=MONTHLY;INTERVAL=1;BYMONTHDAY=1"
            biweekly.containsMatchIn(text) ->
                com.example.calendar.RRuleBuilder.weeklyWithByDay(2, anchor)
            RuRegex.word("""каждый\s+будний|по\s+будням""").containsMatchIn(text) ->
                "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"
            RuRegex.word("""каждый\s+день|ежедневн$w*""").containsMatchIn(text) ->
                "FREQ=DAILY;INTERVAL=1"
            RuRegex.word("""по\s+понедельникам|каждый\s+понедельник""").containsMatchIn(text) ->
                "FREQ=WEEKLY;BYDAY=MO"
            RuRegex.word("""по\s+вторникам|каждый\s+вторник""").containsMatchIn(text) ->
                "FREQ=WEEKLY;BYDAY=TU"
            RuRegex.word("""по\s+средам|каждую\s+среду""").containsMatchIn(text) ->
                "FREQ=WEEKLY;BYDAY=WE"
            RuRegex.word("""по\s+четвергам|каждый\s+четверг""").containsMatchIn(text) ->
                "FREQ=WEEKLY;BYDAY=TH"
            RuRegex.word("""по\s+пятницам|каждую\s+пятницу""").containsMatchIn(text) ->
                "FREQ=WEEKLY;BYDAY=FR"
            RuRegex.word("""каждую\s+неделю""").containsMatchIn(text) ->
                com.example.calendar.RRuleBuilder.weeklyWithByDay(1, anchor)
            else -> com.example.calendar.RRuleBuilder.weeklyWithByDay(1, anchor)
        }
        // until March / до марта
        Regex("""(?iu)до\s+(январ$w*|феврал$w*|март$w*|апрел$w*|ма[йя]|июн$w*|июл$w*|август$w*|сентябр$w*|октябр$w*|ноябр$w*|декабр$w*)""")
            .find(text)?.groupValues?.getOrNull(1)?.let { monthWord ->
                val m = monthNames.entries.firstOrNull { monthWord.startsWith(it.key) }?.value ?: return@let
                val until = LocalDate.of(anchor.year + if (m < anchor.monthValue) 1 else 0, m, 1)
                    .minusDays(1)
                val untilStr = until.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)
                rule = "$rule;UNTIL=${untilStr}T235959Z"
            }
        return rule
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
        val dateHint = AssistantQueryParse.extractDate(rest, now.toLocalDate())
        val date = if (dateHint.recognized) dateHint.date else now.toLocalDate()
        rest = AssistantQueryParse.stripDateTimeCrumbs(rest)
            .trim(' ', '«', '»', '"', ':')
        if (rest.isBlank()) {
            return AssistantIntent.Help("Укажите текст задачи: «создай задачу Купить молоко».")
        }
        // Multi-todo: «создай задачи: молоко, хлеб и масло» / numbered list
        val parts = rest
            .split(Regex("""(?iu)\s*(?:,|;|\n|\d+[.)]\s+|и\s+)+\s*"""))
            .map { it.trim(' ', '«', '»', '"', '-', '—') }
            .filter { it.length >= 2 }
        return if (parts.size >= 2 && (rest.contains(',') || rest.contains(';') ||
                Regex("""\d+[.)]""").containsMatchIn(rest) ||
                RuRegex.word("задачи").containsMatchIn(trimmed))
        ) {
            AssistantIntent.CreateTasks(
                parts.map { it.replaceFirstChar { c -> c.titlecase(locale) } },
                date,
            )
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
        val dateHint = AssistantQueryParse.extractDate(rest, now.toLocalDate())
        val date = if (dateHint.recognized) dateHint.date else now.toLocalDate()
        rest = AssistantQueryParse.stripDateTimeCrumbs(rest)
            .trim(' ', '«', '»', '"', ':', ',')
        return if (rest.isBlank()) {
            AssistantIntent.Help("Укажите текст: «напомни купить молоко» или «надо позвонить маме».")
        } else {
            AssistantIntent.CreateTask(rest.replaceFirstChar { it.titlecase(locale) }, date)
        }
    }

    private fun weekOffsetOf(text: String): Int = when {
        weekPast.containsMatchIn(text) -> -1
        weekNext.containsMatchIn(text) -> 1
        else -> 0
    }

    fun isAnaphoraMutate(text: String): Boolean = anaphoraHer.containsMatchIn(text)

    fun anaphoraAction(text: String): String = when {
        cancelCue.containsMatchIn(text) -> "cancel"
        rescheduleCue.containsMatchIn(text) -> "reschedule"
        else -> "reschedule"
    }

    private fun parseEditEvent(trimmed: String, today: LocalDate): AssistantIntent {
        val dateHint = AssistantQueryParse.extractDate(trimmed, today)
        val url = Regex("""(?iu)https?://\S+""").find(trimmed)?.value
        val (dur, durKnown) = AssistantQueryParse.extractDurationMinutes(trimmed, 60)
        var newTitle: String? = null
        Regex("""(?iu)(?:переименуй|назови)\s+(?:встреч$w*\s+)?(?:«|\")?(.+?)(?:»|\")?(?:\s+в|\s+на|\s*$)""")
            .find(trimmed)?.groupValues?.getOrNull(1)?.trim()?.let { newTitle = it }
        val titleQuery = AssistantQueryParse.extractTitleQuery(
            trimmed
                .replace(editEventCue, " ")
                .replace(Regex("""(?iu)https?://\S+"""), " "),
        )
        if (titleQuery.isBlank() && newTitle == null && url == null && !durKnown) {
            return AssistantIntent.Clarify("Укажите встречу: «продли Демо на 2 часа».")
        }
        return AssistantIntent.EditEvent(
            titleQuery = titleQuery.ifBlank { newTitle.orEmpty() },
            dayHint = if (dateHint.recognized) dateHint.date else null,
            newTitle = newTitle,
            newDurationMinutes = if (durKnown) dur else null,
            addUrl = url,
        )
    }

    private fun parseSummarizeMonth(trimmed: String, today: LocalDate): AssistantIntent {
        val lower = trimmed.lowercase(locale)
        var year = today.year
        Regex("""(?iu)(20\d{2})""").find(trimmed)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
            year = it
        }
        val ordered = monthNames.entries.sortedByDescending { it.key.length }
        for ((prefix, month) in ordered) {
            if (prefix == "ма") {
                if (Regex("""(?iu)ма[йя](?!\p{L})""").containsMatchIn(lower)) {
                    return AssistantIntent.SummarizeMonth(YearMonth.of(year, month))
                }
                continue
            }
            if (lower.contains(prefix)) {
                return AssistantIntent.SummarizeMonth(YearMonth.of(year, month))
            }
        }
        return AssistantIntent.Clarify("Укажите месяц: «сводка за март».")
    }

    private fun parseSearch(trimmed: String, today: LocalDate): AssistantIntent {
        var periodStart: LocalDate? = null
        var periodEnd: LocalDate? = null
        val weekFields = java.time.temporal.WeekFields.of(Locale.forLanguageTag("ru"))
        val thisWeekStart = today.with(weekFields.dayOfWeek(), 1)
        when {
            searchPeriodPastWeek.containsMatchIn(trimmed) -> {
                periodStart = thisWeekStart.minusWeeks(1)
                periodEnd = periodStart.plusDays(6)
            }
            searchPeriodNextWeek.containsMatchIn(trimmed) -> {
                periodStart = thisWeekStart.plusWeeks(1)
                periodEnd = periodStart.plusDays(6)
            }
            searchPeriodThisWeek.containsMatchIn(trimmed) -> {
                periodStart = thisWeekStart
                periodEnd = thisWeekStart.plusDays(6)
            }
            else -> {
                val day = AssistantQueryParse.extractDate(trimmed, today)
                if (day.recognized) {
                    periodStart = day.date
                    periodEnd = day.date
                }
            }
        }
        var query = trimmed
            .replace(search, " ")
            .replace(RuRegex.word("""встречу|встречи|событие|события"""), " ")
            .replace(searchPeriodPastWeek, " ")
            .replace(searchPeriodNextWeek, " ")
            .replace(searchPeriodThisWeek, " ")
            .replace(RuRegex.word("""сегодня|завтра|послезавтра|вчера"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '«', '»', '"', ':')
        // Strip weekdays / named dates left in query
        query = AssistantQueryParse.stripDateTimeCrumbs(query)
        return if (query.isBlank()) {
            AssistantIntent.Help("Что искать? Например: «найди бюджет» или «найди Иванова».")
        } else {
            AssistantIntent.Search(query, periodStart, periodEnd)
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
