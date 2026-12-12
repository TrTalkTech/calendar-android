package com.example.calendar.notex.ui

// FORK of NoteX app.notex (HEAD b68a7a7 checkbox-task-cards, 2026-12-13).
// Embedded in Calendar for the tasks UX, vault, S3, and archive export.


import org.junit.Assert.assertEquals
import org.junit.Test

class TaskMetaCardHeightTest {
    @Test
    fun fixedHeightMatchesTallestMeasuredCardDp() {
        // OnePlus CPH2913: tags card 658px @ density 3.5 → 188dp.
        assertEquals(188, TASK_META_CARD_HEIGHT_DP)
    }
}
