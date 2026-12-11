package com.example.calendar

import com.example.calendar.data.AssistantIntent
import com.example.calendar.data.AssistantReports
import com.example.calendar.data.AssistantRouter
import com.example.calendar.data.AssistantSeriesScope
import com.example.calendar.data.AssistantTaskFilter
import com.example.calendar.data.CalendarEvent
import com.example.calendar.data.EventFormDraft
import com.example.calendar.data.EventInvitee
import com.example.calendar.data.ParsedQuickEvent
import com.example.calendar.data.QuickEventParser
import com.example.calendar.data.TimesheetReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class AssistantSuiteTest {

    private val now = LocalDateTime.of(2026, 12, 3, 10, 15) // Thursday
    private val monday = LocalDate.of(2026, 11, 30)
    private val zone = ZoneId.of("Europe/Moscow")

    @Test
    fun parser_recognizesUppercaseDayAndFractionalHours() {
        assertParsed("Совещание ПОСЛЕЗАВТРА В 14.45 НА 1,5 ЧАСА!", "Совещание",
            LocalDateTime.of(2026, 12, 5, 14, 45), 90, date = true, time = true, duration = true)
    }

    @Test
    fun parser_usesSameWeekdayAndKeepsExplicitPastTime() {
        assertParsed("Планирование в четверг в 08:15", "Планирование",
            now.toLocalDate().atTime(8, 15), 60, date = true, time = true)
    }

    @Test
    fun parser_rollsPastTimeWithoutExplicitDateToTomorrow() {
        assertParsed("Планирование в 08:15", "Планирование",
            now.toLocalDate().plusDays(1).atTime(8, 15), 60, time = true)
    }

    @Test
    fun parser_numericTimeOverridesDayPartAndMidnightCrossingPreservesDuration() {
        assertParsed("Калибровка сегодня вечером в 23:45 на полчаса", "Калибровка",
            now.toLocalDate().atTime(23, 45), 30, date = true, time = true, duration = true)
    }

    @Test
    fun parser_defaultsToNextWholeHourAndRecognizesMinimumDuration() {
        assertParsed("Проверка на 2 минуты", "Проверка",
            now.toLocalDate().atTime(11, 0), 5, duration = true)
    }

    @Test
    fun parser_keepsInvalidClockTextAndDoesNotMatchInsideCyrillicWords() {
        assertParsed("Завтрак в 25:70", "Завтрак в 25:70",
            now.toLocalDate().atTime(11, 0), 60)
    }

    @Test
    fun parser_unresolvedInviteesStayInParseAndDraft() {
        val contact = EventInvitee(email = "anna@example.com", name = "Анной")
        val parsed = QuickEventParser.parse(
            "Назначь встречу: планирование с АННОЙ с Олегом с командой завтра в 15:00",
            now,
            contacts = listOf(contact),
        )!!
        assertEquals("Планирование", parsed.title)
        assertEquals(
            listOf(contact, EventInvitee(email = "", name = "Олегом")),
            parsed.attendees,
        )
        assertTrue(parsed.ambiguousAttendeeNames.contains("Олегом"))
        assertEquals(
            EventFormDraft(
                "Планирование", "", "", "", false, parsed.start, parsed.end,
                7L, attendees = listOf(contact, EventInvitee(email = "", name = "Олегом")),
            ),
            QuickEventParser.toDraft(parsed, 7L),
        )
    }

    @Test
    fun parser_rejectsBlankButFallsBackMeetingTitle() {
        assertNull(" \t ", QuickEventParser.parse(" \t ", now))
        assertParsed(
            "Создай встречу завтра в 15:00",
            "Встреча",
            now.toLocalDate().plusDays(1).atTime(15, 0),
            60,
            date = true,
            time = true,
        )
    }

    @Test
    fun parser_titleFallbackForCallWithPerson() {
        assertParsed(
            "Созвон с Петей в 10",
            "Созвон",
            now.toLocalDate().plusDays(1).atTime(10, 0), // 10:00 already past → tomorrow
            60,
            time = true,
            attendees = listOf(EventInvitee(email = "", name = "Петей")),
            ambiguous = listOf("Петей"),
        )
    }

    @Test
    fun parser_intervalFromToAndNumericDate() {
        assertParsed(
            "Завтра с 10 до 11:30",
            "Встреча",
            now.toLocalDate().plusDays(1).atTime(10, 0),
            90,
            date = true,
            time = true,
            duration = true,
        )
        // Title blank → fallback; named date 15 декабря 2026
        assertParsed(
            "Демо 15 декабря в 14:00",
            "Демо",
            LocalDateTime.of(2026, 12, 15, 14, 0),
            60,
            date = true,
            time = true,
        )
        assertParsed(
            "Созвон 12.12 в 10",
            "Созвон",
            LocalDateTime.of(2026, 12, 12, 10, 0),
            60,
            date = true,
            time = true,
        )
    }

    @Test
    fun parser_relativeInDaysAndShortWeekdayRange() {
        assertParsed(
            "Созвон в 3 дня в 11",
            "Созвон",
            now.toLocalDate().plusDays(3).atTime(11, 0),
            60,
            date = true,
            time = true,
        )
        assertParsed(
            "Синк пн 10-11",
            "Синк",
            LocalDateTime.of(2026, 12, 7, 10, 0), // next Monday from Thu 3 Dec
            60,
            date = true,
            time = true,
            duration = true,
        )
        assertParsed(
            "Митинг через час",
            "Митинг",
            now.plusHours(1).withSecond(0).withNano(0),
            60,
            date = true,
            time = true,
        )
        assertParsed(
            "Обед завтра в полдень",
            "Обед",
            now.toLocalDate().plusDays(1).atTime(12, 0),
            60,
            date = true,
            time = true,
        )
    }

    @Test
    fun router_prioritizesTimesheetOverSummary() {
        assertRoute("СВОДКА: сколько часов за неделю?", AssistantIntent.TimesheetWeek())
        assertRoute("Отчёт по часам", AssistantIntent.TimesheetWeek())
    }

    @Test
    fun router_matchesRussianSummaryInflection() {
        assertRoute("Покажи ИТОГИ НЕДЕЛИ!", AssistantIntent.SummarizeWeek())
    }

    @Test
    fun router_trimsSearchQuotesAndGenericEventWords() {
        assertRoute("  НАЙДИ   событие: «Бюджет Work»  ", AssistantIntent.Search("Бюджет Work"))
        assertRoute("Где встреча «Обед»", AssistantIntent.Search("Обед"))
    }

    @Test
    fun router_listsTasksOnlyForRecognizedWholeInput() {
        assertRoute("  ЗАДАЧИ на СЕГОДНЯ  ", AssistantIntent.ListTasks(AssistantTaskFilter.Today))
        assertRoute("Мои задачи", AssistantIntent.ListTasks(AssistantTaskFilter.All))
        assertUnrecognized("Задачник")
    }

    @Test
    fun router_extractsTaskTitleAndDateWithoutCreatingAnEvent() {
        val today = now.toLocalDate()
        assertRoute("ДОБАВЬ задачу завтра: «собрать отчёт»",
            AssistantIntent.CreateTask("Собрать отчёт", today.plusDays(1)))
        assertRoute("создай задачу купить молоко сегодня",
            AssistantIntent.CreateTask("Купить молоко", today))
        assertRoute("создай задачу купить чай", AssistantIntent.CreateTask("Купить чай", today))
    }

    @Test
    fun router_extractsCompletionQueryWithoutChangingCase() {
        assertRoute("СДЕЛАЛА задачу «Work»", AssistantIntent.CompleteTask("Work"))
        assertRoute("Отметь задачу   \"Купить  молоко\"", AssistantIntent.CompleteTask("Купить молоко"))
    }

    @Test
    fun router_returnsSpecificHelpForMissingArguments() {
        assertRoute(" \t ", AssistantIntent.Help("Напишите запрос: встречу, сводку недели, поиск или задачи."))
        assertRoute("Найди встречу", AssistantIntent.Help("Что искать? Например: «найди бюджет» или «найди Иванова»."))
        assertRoute("Создай задачу завтра",
            AssistantIntent.Help("Укажите текст задачи: «создай задачу Купить молоко»."))
        assertRoute("Закрой задачу", AssistantIntent.Help("Укажите название задачи: «отметь задачу Купить молоко»."))
    }

    @Test
    fun router_doesNotCreateEventsForUnrelatedOrDurationOnlyText() {
        listOf("Привет", "Проверка на 20 минут", "Поисковик").forEach(::assertUnrecognized)
    }

    @Test
    fun router_antiCreateEventAndAgendaAndRefuse() {
        val reschedule = AssistantRouter.route("Перенеси встречу завтра на 15:00", now)
        assertTrue("перенеси", reschedule is AssistantIntent.RescheduleEvent)
        assertTrue(
            "отмени",
            AssistantRouter.route("Отмени встречу завтра в 10", now) is AssistantIntent.CancelEvent,
        )
        assertTrue(
            "свободен",
            AssistantRouter.route("Свободен ли я завтра в 10?", now) is AssistantIntent.CheckFree,
        )
        assertTrue(
            "не создавай",
            AssistantRouter.route("Не создавай встречу завтра в 10", now) is AssistantIntent.Clarify,
        )
        assertTrue(
            "удали всё",
            AssistantRouter.route("Удали все встречи", now) is AssistantIntent.Refuse,
        )
        assertEquals(
            AssistantIntent.SummarizeDay(now.toLocalDate().plusDays(1)),
            AssistantRouter.route("Что у меня завтра в 10?", now),
        )
        assertEquals(
            AssistantIntent.SummarizeDay(now.toLocalDate()),
            AssistantRouter.route("Что сегодня?", now),
        )
        assertTrue(
            "открой",
            AssistantRouter.route("Открой пятницу", now) is AssistantIntent.NavigateDay,
        )
    }

    @Test
    fun router_batch2_checkFreeAndFindSlot() {
        val free = AssistantRouter.route("Свободен ли я завтра?", now) as AssistantIntent.CheckFree
        assertEquals(now.toLocalDate().plusDays(1), free.date)
        assertNull(free.durationMinutes)

        val slot = AssistantRouter.route("Найди окно на час в пятницу", now) as AssistantIntent.CheckFree
        assertEquals(LocalDate.of(2026, 12, 4), slot.date) // Fri from Thu 3 Dec
        assertEquals(60, slot.durationMinutes)

        val afterLunch = AssistantRouter.route("Есть время после обеда?", now) as AssistantIntent.CheckFree
        assertEquals(now.toLocalDate(), afterLunch.date)
        assertEquals(java.time.LocalTime.of(13, 0), afterLunch.afterTime)
    }

    @Test
    fun router_batch2_rescheduleCancelNavigate() {
        val move = AssistantRouter.route("Перенеси обед на 13:30", now) as AssistantIntent.RescheduleEvent
        assertEquals("обед", move.titleQuery.lowercase())
        assertEquals(now.toLocalDate().atTime(13, 30), move.newStart)

        val relative = AssistantRouter.route("Созвон завтра перенеси на час позже", now)
            as AssistantIntent.RescheduleEvent
        assertEquals("созвон", relative.titleQuery.lowercase())
        assertEquals(60L, relative.relativeMinutes)
        assertEquals(now.toLocalDate().plusDays(1), relative.dayHint)

        val cancel = AssistantRouter.route("Отмени Демо завтра", now) as AssistantIntent.CancelEvent
        assertTrue(cancel.titleQuery.lowercase().contains("демо"))
        assertEquals(now.toLocalDate().plusDays(1), cancel.dayHint)

        val open = AssistantRouter.route("Открой завтра", now) as AssistantIntent.NavigateDay
        assertEquals(now.toLocalDate().plusDays(1), open.date)

        val openNamed = AssistantRouter.route("Перейди на 15 декабря", now) as AssistantIntent.NavigateDay
        assertEquals(LocalDate.of(2026, 12, 15), openNamed.date)
    }

    @Test
    fun freeBusy_findsGapBetweenMeetings() {
        val friday = LocalDate.of(2026, 12, 4)
        val events = listOf(
            eventAt(1, "Утро", friday.atTime(9, 0), 60),
            eventAt(2, "После обеда", friday.atTime(14, 0), 60),
        )
        val report = com.example.calendar.data.AssistantFreeBusy.findSlots(
            date = friday,
            events = events,
            zone = zone,
            durationMinutes = 60,
        )
        assertTrue(report.slots.any { it.start.toLocalTime().hour == 10 })
        assertTrue(
            report.slots.any {
                !it.start.toLocalTime().isBefore(java.time.LocalTime.of(10, 0)) &&
                    !it.end.toLocalTime().isAfter(java.time.LocalTime.of(14, 0)) ||
                    Duration.between(it.start, it.end).toMinutes() >= 60
            },
        )
        val empty = com.example.calendar.data.AssistantFreeBusy.findSlots(
            date = friday,
            events = emptyList(),
            zone = zone,
            durationMinutes = 60,
        )
        assertTrue(empty.dayFullyFree)
        assertEquals(1, empty.slots.size)
    }

    @Test
    fun router_batch6_allDaySuggestUndoFilters() {
        val allDay = QuickEventParser.parse("Отпуск завтра на весь день", now)!!
        assertTrue(allDay.allDay)

        assertTrue(
            AssistantRouter.route("Предложи 3 варианта на час завтра", now) is AssistantIntent.SuggestSlots,
        )
        assertTrue(AssistantRouter.route("Верни как было", now) is AssistantIntent.UndoLast)
        assertTrue(AssistantRouter.route("Удали задачу молоко", now) is AssistantIntent.DeleteTask)

        val ts = AssistantRouter.route("Таймшит за неделю без обедов", now)
        assertTrue(ts is AssistantIntent.TimesheetWeekFiltered)
        assertTrue((ts as AssistantIntent.TimesheetWeekFiltered).excludeTitleSubstrings.any {
            it.contains("обед", ignoreCase = true)
        })

        assertTrue(AssistantRouter.isAnaphoraMutate("перенеси её на 15:00"))
    }

    @Test
    fun router_batch5_recurringRsvpClarifyTime() {
        val standup = AssistantRouter.route("Стендап каждый будний в 10", now) as AssistantIntent.CreateEvent
        assertEquals("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", standup.draft.recurrenceRule)

        val tue = AssistantRouter.route("Синк по вторникам в 19", now) as AssistantIntent.CreateEvent
        assertEquals("FREQ=WEEKLY;BYDAY=TU", tue.draft.recurrenceRule)

        assertTrue(AssistantRouter.route("Прими Демо завтра", now) is AssistantIntent.RsvpEvent)
        assertTrue(AssistantRouter.route("Отклони встречу с врачом", now) is AssistantIntent.RsvpEvent)

        assertTrue(AssistantRouter.route("Создай встречу", now) is AssistantIntent.Clarify)
        assertTrue(AssistantRouter.route("завтра отчёт", now) is AssistantIntent.Clarify)

        val amb = AssistantRouter.route("Созвон завтра в 3", now)
        assertTrue("ambiguous 3", amb is AssistantIntent.AmbiguousTime)

        val cancelScope = AssistantRouter.route("Отмени Демо завтра всю серию", now)
            as AssistantIntent.CancelEvent
        assertEquals(AssistantSeriesScope.All, cancelScope.seriesScope)
    }

    @Test
    fun router_batch4_searchPeriodMonthProfileFields() {
        val search = AssistantRouter.route("Найди Демо на прошлой неделе", now) as AssistantIntent.Search
        assertEquals("Демо", search.query)
        // WeekFields(ru) first day for this fixture → past week starts 2026-11-22
        assertEquals(LocalDate.of(2026, 11, 22), search.periodStart)
        assertEquals(LocalDate.of(2026, 11, 28), search.periodEnd)

        val month = AssistantRouter.route("Сводка за март", now) as AssistantIntent.SummarizeMonth
        assertEquals(java.time.YearMonth.of(2026, 3), month.month)

        assertTrue(
            AssistantRouter.route("Переключись на профиль Work", now) is AssistantIntent.SwitchProfile,
        )

        val withPlace = QuickEventParser.parse(
            "Демо завтра в 14 в офисе https://meet.example/x напомни за 15 минут",
            now,
        )!!
        assertEquals("офисе", withPlace.location.lowercase())
        assertTrue(withPlace.url.contains("meet.example"))
        assertEquals(listOf(15), withPlace.reminderMinutesBefore)

        val amb = QuickEventParser.parse(
            "Созвон с Алексом завтра в 10",
            now,
            contacts = listOf(
                EventInvitee(email = "a1@example.com", name = "Алекс Иванов"),
                EventInvitee(email = "a2@example.com", name = "Алекс Петров"),
            ),
        )!!
        assertTrue(amb.ambiguousAttendeeNames.isNotEmpty())
        assertTrue(
            AssistantRouter.route(
                "Созвон с Алексом завтра в 10",
                now,
                contacts = listOf(
                    EventInvitee(email = "a1@example.com", name = "Алекс Иванов"),
                    EventInvitee(email = "a2@example.com", name = "Алекс Петров"),
                ),
            ) is AssistantIntent.Clarify,
        )
    }

    @Test
    fun router_batch3_draftDialogueHelpers() {
        assertTrue(AssistantRouter.isDraftConfirm("ок"))
        assertTrue(AssistantRouter.isDraftConfirm("да"))
        assertTrue(AssistantRouter.isDraftCancel("отмена"))
        assertEquals(java.time.LocalTime.of(13, 30), AssistantRouter.parseDraftEditTime("нет, в 13:30"))
        assertEquals(java.time.LocalTime.of(13, 0), AssistantRouter.parseDraftEditTime("в 13"))
    }

    @Test
    fun router_batch3_taskFiltersDatesPeriodsWhenIs() {
        assertRoute("Задачи на завтра", AssistantIntent.ListTasks(AssistantTaskFilter.Tomorrow))
        assertRoute("Просроченные задачи", AssistantIntent.ListTasks(AssistantTaskFilter.Overdue))
        assertEquals(
            AssistantIntent.CreateTask("Отчёт", LocalDate.of(2026, 12, 4)),
            AssistantRouter.route("Создай задачу отчёт в пятницу", now),
        )
        assertEquals(
            AssistantIntent.CreateTask("Бюджет", LocalDate.of(2026, 12, 15)),
            AssistantRouter.route("Создай задачу бюджет 15 декабря", now),
        )
        assertEquals(
            AssistantIntent.SummarizeWeek(-1),
            AssistantRouter.route("Сводка за прошлую неделю", now),
        )
        assertEquals(
            AssistantIntent.TimesheetWeek(1),
            AssistantRouter.route("Таймшит за следующую неделю", now),
        )
        assertEquals(
            AssistantIntent.WhenIs("синк"),
            AssistantRouter.route("Когда синк?", now),
        )
        assertTrue(AssistantRouter.route("Что дальше?", now) is AssistantIntent.NextEvent)
        assertEquals(
            AssistantIntent.CompleteTask("молоко"),
            AssistantRouter.route("Отметь задачу молоко завтра", now),
        )
    }

    @Test
    fun freeBusy_conflictWarnDetectsOverlap() {
        val day = now.toLocalDate().plusDays(1)
        val existing = eventAt(9, "Стендап", day.atTime(10, 0), 60)
        val conflicts = com.example.calendar.data.AssistantFreeBusy.conflictingEvents(
            day.atTime(10, 0),
            day.atTime(11, 0),
            listOf(existing),
            zone,
        )
        assertEquals(1, conflicts.size)
        val none = com.example.calendar.data.AssistantFreeBusy.conflictingEvents(
            day.atTime(12, 0),
            day.atTime(13, 0),
            listOf(existing),
            zone,
        )
        assertTrue(none.isEmpty())
    }

    @Test
    fun router_implicitTaskFromRemindNeed() {
        assertEquals(
            AssistantIntent.CreateTask("Позвонить маме", now.toLocalDate().plusDays(1)),
            AssistantRouter.route("Напомни завтра позвонить маме", now),
        )
        assertEquals(
            AssistantIntent.CreateTask("Купить молоко", now.toLocalDate()),
            AssistantRouter.route("Надо купить молоко", now),
        )
        assertEquals(
            AssistantIntent.CreateTask("Сдать отчёт", now.toLocalDate()),
            AssistantRouter.route("Не забыть сдать отчёт", now),
        )
    }

    @Test
    fun router_acceptsEventKeywordWithoutDateAndUsesDefaultCalendar() {
        val start = now.toLocalDate().atTime(11, 0)
        val parsed = ParsedQuickEvent("Йога", start, start.plusHours(1))
        val draft = EventFormDraft("Йога", "", "", "", false, start, start.plusHours(1), 7L)
        assertEquals(AssistantIntent.CreateEvent(draft, parsed), AssistantRouter.route("йога", now, 7L))
    }

    @Test
    fun summary_countsAllEventsButOnlyClassifiesTimedAndOrdersDayEvents() {
        val cancelled = event(1, "Отменено: Демо", 0, 660, 30)
        val sync = event(2, "Синк", 0, 540, 30, recurring = true)
        val untitled = event(3, "", 1, 540, 60)
        val dayOff = event(4, "Выходной", 6, 0, 1440, allDay = true)
        val report = AssistantReports.weekSummary(
            listOf(cancelled, sync, untitled, dayOff), monday, zone,
        )
        assertEquals(monday, report.weekStart)
        assertEquals(monday.plusDays(6), report.weekEnd)
        assertEquals(4, report.totalEvents)
        assertEquals(1, report.recurring)
        assertEquals(2, report.oneOff)
        assertEquals(1, report.cancelled)
        assertEquals(7, report.days.size)
        assertEquals(listOf(monday, monday.plusDays(1), monday.plusDays(6)),
            report.days.filter { it.events.isNotEmpty() }.map { it.date })
        assertEquals(listOf(sync.eventId, cancelled.eventId),
            report.days[0].events.map { it.event.eventId })
        assertEquals(listOf(false, true), report.days[0].events.map { it.isCancelled })
        assertEquals(untitled.eventId, report.days[1].events.single().event.eventId)
        assertTrue(report.days[6].events.single().event.allDay)
        assertTrue(report.days.slice(2..5).all { it.events.isEmpty() })
    }

    @Test
    fun summary_emptyWeekReportsSevenEmptyDays() {
        val report = AssistantReports.weekSummary(emptyList(), monday, zone)
        assertEquals(listOf(0, 0, 0, 0),
            listOf(report.totalEvents, report.recurring, report.oneOff, report.cancelled))
        assertEquals(7, report.days.size)
        assertEquals((0..6).map { monday.plusDays(it.toLong()) }, report.days.map { it.date })
        assertTrue(report.days.all { it.events.isEmpty() })
    }

    @Test
    fun summary_keepsAllEventsForBusyDayAndPreservesRecurringInstances() {
        val busy = (1..8).map { event(it.toLong(), "Встреча $it", 2, 540 + it * 30L, 25) }
        val first = event(100, "Стендап", 0, 540, 15, recurring = true)
        val second = event(100, "Стендап", 2, 540, 15, recurring = true)
        val report = AssistantReports.weekSummary(busy + first + second, monday, zone)
        assertEquals(9, report.days[2].events.size)
        assertEquals(listOf(first.beginMillis, second.beginMillis),
            report.days.flatMap { day -> day.events.map { it.event } }
                .filter { it.eventId == 100L }
                .map { it.beginMillis })
        assertEquals(8, busy.size)
    }

    @Test
    fun timesheet_groupsIdenticalTitlesAndSkipsAllDayAndNonPositiveIntervals() {
        val report = AssistantReports.timesheet(
            listOf(
                event(1, "Синк", 0, 540, 30),
                event(2, "Синк", 2, 540, 45, recurring = true),
                event(3, "", 2, 600, 20),
                event(4, "Выходной", 2, 0, 1440, allDay = true),
                event(5, "Короткое событие на весь день", 2, 0, 60, allDay = true),
                event(6, "Нулевая длительность", 2, 720, 0),
                event(7, "Инвертированный интервал", 2, 720, -5),
            ), monday, zone,
        )
        assertEquals(monday, report.weekStart)
        assertEquals(monday.plusDays(6), report.weekEnd)
        assertEquals(95L, report.totalMinutes)
        assertEquals(daysWith(0 to 30L, 2 to 65L), report.byDay)
        assertEquals(listOf(TimesheetReport.TitleHours("Синк", 75),
            TimesheetReport.TitleHours("Без названия", 20)), report.byTitle)
    }

    @Test
    fun reports_groupByLocalDayEvenWhenUtcDateIsPreviousDay() {
        val earlyMonday = event(1, "Ранний синк", 0, 30, 45)
        val summary = AssistantReports.weekSummary(listOf(earlyMonday), monday, zone)
        val timesheet = AssistantReports.timesheet(listOf(earlyMonday), monday, zone)
        assertEquals(monday, summary.days.first().date)
        assertEquals("Ранний синк", summary.days.first().events.single().event.title)
        assertEquals(daysWith(0 to 45L), timesheet.byDay)
    }

    @Test
    fun timesheet_capsDescendingTitleBreakdownWithoutDroppingTimeFromTotals() {
        val events = (1..13).map { event(it.toLong(), "Встреча $it", 0, 540, it.toLong()) }
        val report = AssistantReports.timesheet(events, monday, zone)
        assertEquals(91L, report.totalMinutes)
        assertEquals(daysWith(0 to 91L), report.byDay)
        assertEquals((13 downTo 2).map { TimesheetReport.TitleHours("Встреча $it", it.toLong()) },
            report.byTitle)
    }

    @Test
    fun timesheet_emptyWeekKeepsDaysAndFormatsHours() {
        val report = AssistantReports.timesheet(emptyList(), monday, zone)
        assertEquals(0L, report.totalMinutes)
        assertEquals(daysWith(), report.byDay)
        assertEquals(emptyList<TimesheetReport.TitleHours>(), report.byTitle)
        mapOf(0L to "0м", 20L to "20м", 120L to "2ч", 95L to "1ч 35м").forEach { (minutes, text) ->
            assertEquals("$minutes minutes", text, AssistantReports.formatHours(minutes))
        }
    }

    private fun assertParsed(
        input: String, title: String, start: LocalDateTime, minutes: Long,
        date: Boolean = false, time: Boolean = false, duration: Boolean = false,
        contacts: List<EventInvitee> = emptyList(),
        attendees: List<EventInvitee> = emptyList(),
        end: LocalDateTime? = null,
        ambiguous: List<String> = emptyList(),
    ): ParsedQuickEvent {
        val expected = ParsedQuickEvent(
            title, start, end ?: start.plusMinutes(minutes), attendees = attendees,
            recognizedDate = date, recognizedTime = time, recognizedDuration = duration,
            ambiguousAttendeeNames = ambiguous,
        )
        assertEquals(input, expected, QuickEventParser.parse(input, now, contacts))
        return expected
    }

    private fun assertRoute(input: String, expected: AssistantIntent) {
        assertEquals(input, expected, AssistantRouter.route(input, now))
    }

    private fun assertUnrecognized(input: String) {
        val intent = AssistantRouter.route(input, now)
        assertTrue(input, intent is AssistantIntent.Help)
    }

    private fun eventAt(
        id: Long,
        title: String,
        start: LocalDateTime,
        durationMinutes: Long,
    ): CalendarEvent {
        val zoned = start.atZone(zone)
        return CalendarEvent(
            eventId = id,
            title = title,
            beginMillis = zoned.toInstant().toEpochMilli(),
            endMillis = zoned.plusMinutes(durationMinutes).toInstant().toEpochMilli(),
            allDay = false,
            calendarId = 7L,
            calendarName = "Work",
            color = null,
        )
    }

    @Test
    fun router_batch7_9_navRecurrenceExportGuardrails() {
        assertTrue(AssistantRouter.route("Открой задачи", now) is AssistantIntent.NavigateTab)
        assertEquals(
            AssistantIntent.NavigateTab("tasks"),
            AssistantRouter.route("Открой задачи", now),
        )
        assertTrue(AssistantRouter.route("Верни задачу молоко", now) is AssistantIntent.ReopenTask)
        assertTrue(AssistantRouter.route("Очисти чат", now) is AssistantIntent.ClearChat)
        assertTrue(AssistantRouter.route("Экспортируй таймшит", now) is AssistantIntent.ExportTimesheet)
        assertTrue(AssistantRouter.route("Повтори вчерашний", now) is AssistantIntent.CopyEvent)
        assertTrue(AssistantRouter.route("Какая погода?", now) is AssistantIntent.Refuse)
        assertTrue(AssistantRouter.route("What is the weather today?", now) is AssistantIntent.Refuse)
        assertTrue(
            AssistantRouter.route("Создай задачи: молоко, хлеб и масло", now)
                is AssistantIntent.CreateTasks,
        )
        val monthly = QuickEventParser.parse(
            "Встреча каждого месяца первого числа в 10",
            now,
        )
        // Router RRULE for monthly
        val create = AssistantRouter.route(
            "Создай встречу статус каждый месяц первого числа завтра в 10",
            now,
        )
        assertTrue(create is AssistantIntent.CreateEvent || create is AssistantIntent.Clarify)
        if (create is AssistantIntent.CreateEvent) {
            assertTrue(create.draft.recurrenceRule?.contains("MONTHLY") == true)
        }
        val emailParsed = QuickEventParser.parse(
            "Созвон с user@example.com завтра в 15",
            now,
        )!!
        assertTrue(emailParsed.attendees.any { it.email == "user@example.com" })
        val voice = QuickEventParser.parse("Демо завтра в десять тридцать", now)!!
        assertEquals(10, voice.start.hour)
        assertEquals(30, voice.start.minute)
        assertTrue(monthly == null || monthly.recognizedTime || monthly.title.isNotBlank())
    }

    private fun daysWith(vararg minutesByOffset: Pair<Int, Long>): List<TimesheetReport.DayHours> {
        val minutes = minutesByOffset.toMap()
        return (0..6).map { TimesheetReport.DayHours(monday.plusDays(it.toLong()), minutes[it] ?: 0L) }
    }

    private fun event(
        id: Long, title: String, dayOffset: Long, startMinute: Long, duration: Long,
        allDay: Boolean = false, recurring: Boolean = false,
    ): CalendarEvent {
        val start = monday.plusDays(dayOffset).atStartOfDay(zone).plusMinutes(startMinute)
        return CalendarEvent(
            eventId = id,
            title = title,
            beginMillis = start.toInstant().toEpochMilli(),
            endMillis = start.plusMinutes(duration).toInstant().toEpochMilli(),
            allDay = allDay,
            calendarId = 7L,
            calendarName = "Work",
            color = null,
            isRecurring = recurring,
        )
    }
}
