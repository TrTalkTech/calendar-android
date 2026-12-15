package com.example.calendar.notex.ui

// FORK of NoteX app.notex (HEAD b68a7a7 checkbox-task-cards, 2026-12-13).
// Embedded in Calendar for the tasks UX, vault, S3, and archive export.


import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Checklist checkbox taps must update checked state without requesting line focus
 * (which would enter note edit mode). Typing / Enter / backspace still grab focus.
 */
class NoteCheckboxEditGateTest {
    @Test
    fun checkboxToggleDoesNotRequestGrab() {
        assertFalse(NoteCheckboxEditGate.shouldGrabFocusOnCommit(fromCheckboxToggle = true))
    }

    @Test
    fun typingCommitStillRequestsGrab() {
        assertTrue(NoteCheckboxEditGate.shouldGrabFocusOnCommit(fromCheckboxToggle = false))
    }
}
