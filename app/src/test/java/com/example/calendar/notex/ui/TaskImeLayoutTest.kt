package com.example.calendar.notex.ui

// FORK of NoteX app.notex (HEAD b68a7a7 checkbox-task-cards, 2026-12-13).
// Embedded in Calendar for the tasks UX, vault, S3, and archive export.


import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskImeLayoutTest {
    @Test
    fun taskIme001TagsStayVisibleWhenKeyboardClosed() {
        assertTrue(TaskImeLayout.showTagsFooter(imeOpen = false, tagsFocused = false))
        assertTrue(TaskImeLayout.showMetaChrome(imeOpen = false, tagsFocused = false))
    }

    @Test
    fun taskIme002BodyImeHidesTagsKeepsMeta() {
        // Body/title typing: tags collapse so they cannot cover the body.
        // Status/due stay in page scroll (locked UX).
        assertFalse(TaskImeLayout.showTagsFooter(imeOpen = true, tagsFocused = false))
        assertTrue(TaskImeLayout.showMetaChrome(imeOpen = true, tagsFocused = false))
    }

    @Test
    fun taskIme003TagFieldKeepsFooterAboveKeyboard() {
        assertTrue(TaskImeLayout.showTagsFooter(imeOpen = true, tagsFocused = true))
        assertTrue(TaskImeLayout.showMetaChrome(imeOpen = true, tagsFocused = true))
    }
}
