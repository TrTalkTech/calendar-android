package com.example.calendar.data

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

data class FreeSlot(
    val start: LocalDateTime,
    val end: LocalDateTime,
)

data class FreeBusyReport(
    val date: LocalDate,
    val durationMinutes: Int?,
    val slots: List<FreeSlot>,
    val busy: List<CalendarEvent>,
) {
    val dayFullyFree: Boolean get() = busy.none { !it.allDay } && slots.isNotEmpty()
}

object AssistantFreeBusy {

    /** Working window for slot search when prefs are out of scope. */
    val dayStart: LocalTime = LocalTime.of(9, 0)
    val dayEnd: LocalTime = LocalTime.of(19, 0)

    fun overlaps(
        draftStart: LocalDateTime,
        draftEnd: LocalDateTime,
        event: CalendarEvent,
        zone: ZoneId,
    ): Boolean {
        if (event.allDay) return false
        if (EventCancelled.isCancelledTitle(event.title)) return false
        val eStart = Instant.ofEpochMilli(event.beginMillis).atZone(zone).toLocalDateTime()
        val eEnd = Instant.ofEpochMilli(event.endMillis).atZone(zone).toLocalDateTime()
        return draftStart < eEnd && draftEnd > eStart
    }

    fun conflictingEvents(
        draftStart: LocalDateTime,
        draftEnd: LocalDateTime,
        events: List<CalendarEvent>,
        zone: ZoneId,
    ): List<CalendarEvent> =
        events.filter { overlaps(draftStart, draftEnd, it, zone) }
            .sortedBy { it.beginMillis }

    /**
     * Free windows of at least [durationMinutes] between [dayStart] and [dayEnd],
     * after optional [afterTime]. Timed busy events carve the day; all-day ignored.
     */
    fun findSlots(
        date: LocalDate,
        events: List<CalendarEvent>,
        zone: ZoneId,
        durationMinutes: Int = 60,
        afterTime: LocalTime? = null,
        windowStart: LocalTime = dayStart,
        windowEnd: LocalTime = dayEnd,
    ): FreeBusyReport {
        val duration = durationMinutes.coerceAtLeast(15).toLong()
        val startFloor = date.atTime(afterTime?.coerceAtLeast(windowStart) ?: windowStart)
        val endCeil = date.atTime(windowEnd)
        val busy = events
            .filterNot { it.allDay || EventCancelled.isCancelledTitle(it.title) }
            .map {
                Instant.ofEpochMilli(it.beginMillis).atZone(zone).toLocalDateTime() to
                    Instant.ofEpochMilli(it.endMillis).atZone(zone).toLocalDateTime()
            }
            .filter { (s, e) -> s.toLocalDate() == date || e.toLocalDate() == date || (s.toLocalDate() < date && e.toLocalDate() > date) }
            .map { (s, e) ->
                s.coerceAtLeast(date.atStartOfDay()) to e.coerceAtMost(date.plusDays(1).atStartOfDay())
            }
            .sortedBy { it.first }

        val gaps = mutableListOf<FreeSlot>()
        var cursor = startFloor
        for ((busyStart, busyEnd) in busy) {
            if (busyEnd <= cursor) continue
            if (busyStart > cursor) {
                val gapEnd = busyStart.coerceAtMost(endCeil)
                if (Duration.between(cursor, gapEnd).toMinutes() >= duration) {
                    gaps += FreeSlot(cursor, gapEnd)
                }
            }
            if (busyEnd > cursor) cursor = busyEnd
            if (cursor >= endCeil) break
        }
        if (cursor < endCeil && Duration.between(cursor, endCeil).toMinutes() >= duration) {
            gaps += FreeSlot(cursor, endCeil)
        }

        val timedBusy = events
            .filterNot { it.allDay || EventCancelled.isCancelledTitle(it.title) }
            .filter {
                val s = Instant.ofEpochMilli(it.beginMillis).atZone(zone).toLocalDate()
                s == date
            }
            .sortedBy { it.beginMillis }

        return FreeBusyReport(
            date = date,
            durationMinutes = durationMinutes,
            slots = gaps,
            busy = timedBusy,
        )
    }

    fun formatSlot(slot: FreeSlot): String {
        val fmt = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
        return "${slot.start.format(fmt)}–${slot.end.format(fmt)}"
    }
}
