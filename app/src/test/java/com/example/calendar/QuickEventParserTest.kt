package com.example.calendar

import com.example.calendar.data.AssistantIntent
import com.example.calendar.data.AssistantRouter
import com.example.calendar.data.QuickEventParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class QuickEventParserTest {

    private val now = LocalDateTime.of(2026, 12, 3, 10, 15)

    @Test
    fun parse_tomorrowLunchWithTimeAndDuration() {
        val parsed = QuickEventParser.parse("Обед завтра в 12:30 на час", now)
        assertNotNull(parsed)
        assertEquals("Обед", parsed!!.title)
        assertEquals(LocalDateTime.of(2026, 12, 4, 12, 30), parsed.start)
        assertEquals(LocalDateTime.of(2026, 12, 4, 13, 30), parsed.end)
        assertTrue(parsed.recognizedDate)
        assertTrue(parsed.recognizedTime)
    }

    @Test
    fun parse_fridayAfternoon() {
        val parsed = QuickEventParser.parse("Синк в пятницу в 15:00", now)
        assertNotNull(parsed)
        assertEquals("Синк", parsed!!.title)
        assertEquals(4, parsed.start.dayOfMonth) // 2026-12-04 is Friday
        assertEquals(15, parsed.start.hour)
    }

    @Test
    fun parse_morningYogaTomorrow() {
        val parsed = QuickEventParser.parse("йога завтра утром", now)
        assertNotNull(parsed)
        assertEquals("Йога", parsed!!.title)
        assertEquals(LocalDateTime.of(2026, 12, 4, 9, 0), parsed.start)
    }

    @Test
    fun router_weekAndTimesheetAndSearch() {
        assertTrue(AssistantRouter.route("Что на этой неделе", now) is AssistantIntent.SummarizeWeek)
        assertTrue(AssistantRouter.route("Таймшит за неделю", now) is AssistantIntent.TimesheetWeek)
        val search = AssistantRouter.route("найди бюджет", now)
        assertTrue(search is AssistantIntent.Search)
        assertEquals("бюджет", (search as AssistantIntent.Search).query)
    }

    @Test
    fun router_createEventFromNaturalPhrase() {
        val intent = AssistantRouter.route("Обед завтра в 12:30", now, calendarId = 7L)
        assertTrue(intent is AssistantIntent.CreateEvent)
        val draft = (intent as AssistantIntent.CreateEvent).draft
        assertEquals("Обед", draft.title)
        assertEquals(7L, draft.calendarId)
    }
}
