package com.example.calendar.data

import java.time.LocalDate

/** Row the assistant shows. The tasks themselves live in the NoteX vault. */
data class CalendarTask(
    val eventId: Long,
    val calendarId: Long,
    val title: String,
    val date: LocalDate?,
    val done: Boolean,
    val notes: String = "",
    val color: Int? = null,
    val calendarName: String? = null,
    val reminderMinutesBefore: List<Int> = emptyList(),
)
