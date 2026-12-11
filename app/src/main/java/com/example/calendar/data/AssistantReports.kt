package com.example.calendar.data

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class WeekSummaryEvent(
    val event: CalendarEvent,
    val isCancelled: Boolean,
)

data class WeekSummaryDay(
    val date: LocalDate,
    val events: List<WeekSummaryEvent>,
)

data class WeekSummaryReport(
    val weekStart: LocalDate,
    val weekEnd: LocalDate,
    val totalEvents: Int,
    val recurring: Int,
    val oneOff: Int,
    val cancelled: Int,
    val days: List<WeekSummaryDay>,
)

data class TimesheetReport(
    val weekStart: LocalDate,
    val weekEnd: LocalDate,
    val totalMinutes: Long,
    val byDay: List<DayHours>,
    val byTitle: List<TitleHours>,
) {
    data class DayHours(val date: LocalDate, val minutes: Long)
    data class TitleHours(val title: String, val minutes: Long)
}

object AssistantReports {

    /** Single-day AgendaDay report: [weekStart] == [weekEnd] == [date]. */
    fun daySummary(
        events: List<CalendarEvent>,
        date: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): WeekSummaryReport {
        val timed = events.filterNot { it.allDay }
        val recurring = timed.count { it.isRecurring }
        val oneOff = timed.size - recurring
        val cancelled = events.count { EventCancelled.isCancelledTitle(it.title) }
        val dayEvents = events
            .filter { eventDay(it, zone) == date }
            .map { WeekSummaryEvent(it, EventCancelled.isCancelledTitle(it.title)) }
            .sortedWith(
                compareBy<WeekSummaryEvent> { it.isCancelled }
                    .thenBy { !it.event.allDay }
                    .thenBy { it.event.beginMillis },
            )
        return WeekSummaryReport(
            weekStart = date,
            weekEnd = date,
            totalEvents = events.size,
            recurring = recurring,
            oneOff = oneOff.coerceAtLeast(0),
            cancelled = cancelled,
            days = listOf(WeekSummaryDay(date, dayEvents)),
        )
    }

    fun isDaySummary(report: WeekSummaryReport): Boolean =
        report.weekStart == report.weekEnd

    fun weekSummary(
        events: List<CalendarEvent>,
        weekStart: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): WeekSummaryReport {
        val weekEnd = weekStart.plusDays(6)
        val timed = events.filterNot { it.allDay }
        val recurring = timed.count { it.isRecurring }
        val oneOff = timed.size - recurring
        val cancelled = events.count { EventCancelled.isCancelledTitle(it.title) }
        val days = (0..6).map { offset ->
            val day = weekStart.plusDays(offset.toLong())
            val dayEvents = events
                .filter { eventDay(it, zone) == day }
                .map { WeekSummaryEvent(it, EventCancelled.isCancelledTitle(it.title)) }
                .sortedWith(
                    compareBy<WeekSummaryEvent> { it.isCancelled }
                        .thenBy { !it.event.allDay }
                        .thenBy { it.event.beginMillis },
                )
            WeekSummaryDay(day, dayEvents)
        }
        return WeekSummaryReport(
            weekStart = weekStart,
            weekEnd = weekEnd,
            totalEvents = events.size,
            recurring = recurring,
            oneOff = oneOff.coerceAtLeast(0),
            cancelled = cancelled,
            days = days,
        )
    }

    fun timesheet(
        events: List<CalendarEvent>,
        weekStart: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): TimesheetReport {
        val weekEnd = weekStart.plusDays(6)
        val timed = events.filterNot { it.allDay && Duration.between(
            Instant.ofEpochMilli(it.beginMillis),
            Instant.ofEpochMilli(it.endMillis),
        ).toHours() >= 12 }
            .filterNot { it.allDay }

        val byDayMap = linkedMapOf<LocalDate, Long>()
        (0..6).forEach { byDayMap[weekStart.plusDays(it.toLong())] = 0L }
        val byTitleMap = linkedMapOf<String, Long>()
        var total = 0L

        for (event in timed) {
            val minutes = Duration.between(
                Instant.ofEpochMilli(event.beginMillis),
                Instant.ofEpochMilli(event.endMillis),
            ).toMinutes().coerceAtLeast(0)
            if (minutes <= 0) continue
            total += minutes
            val day = eventDay(event, zone)
            if (day in byDayMap) {
                byDayMap[day] = (byDayMap[day] ?: 0) + minutes
            }
            val title = event.title.ifBlank { "Без названия" }
            byTitleMap[title] = (byTitleMap[title] ?: 0) + minutes
        }

        return TimesheetReport(
            weekStart = weekStart,
            weekEnd = weekEnd,
            totalMinutes = total,
            byDay = byDayMap.map { TimesheetReport.DayHours(it.key, it.value) },
            byTitle = byTitleMap.entries
                .sortedByDescending { it.value }
                .take(12)
                .map { TimesheetReport.TitleHours(it.key, it.value) },
        )
    }

    fun formatHours(minutes: Long): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0L -> "${m}м"
            m == 0L -> "${h}ч"
            else -> "${h}ч ${m}м"
        }
    }

    private fun eventDay(event: CalendarEvent, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(event.beginMillis).atZone(zone).toLocalDate()
}
