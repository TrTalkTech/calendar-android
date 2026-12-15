package com.example.calendar.notex.ui

// FORK of NoteX app.notex (branch cursor/notex-task-ux-67b7, 2026-12-11).
// Embedded in Calendar for the tasks UX, vault, S3, and archive export.


import androidx.compose.ui.text.TextRange
import com.example.calendar.notex.notes.NoteDoc
import com.example.calendar.notex.notes.NoteMarkup

internal enum class NoteFocusKind { None, Tap, LastLine, Programmatic }

internal data class NoteFocusIntent(
    val kind: NoteFocusKind = NoteFocusKind.None,
    val caret: Int = 0,
)

internal object NoteFieldFocus {
    fun applyEcho(
        doc: NoteDoc,
        incomingStart: Int,
        incomingEnd: Int,
        intent: NoteFocusIntent,
        composing: Boolean,
    ): Pair<TextRange, NoteFocusIntent> {
        val collapsed = incomingStart == incomingEnd
        if (intent.kind == NoteFocusKind.None) {
            return TextRange(
                NoteMarkup.snapCaret(doc, incomingStart),
                NoteMarkup.snapCaret(doc, incomingEnd),
            ) to intent
        }
        if (composing && !collapsed) {
            return TextRange(
                NoteMarkup.snapCaret(doc, incomingStart),
                NoteMarkup.snapCaret(doc, incomingEnd),
            ) to intent
        }
        val held = if (intent.kind == NoteFocusKind.LastLine) {
            NoteMarkup.caretAtLastLineEnd(doc)
        } else {
            intent.caret
        }
        if (collapsed && (incomingEnd == 0 || incomingEnd == held)) {
            return TextRange(held) to intent.copy(caret = held)
        }
        return TextRange(
            NoteMarkup.snapCaret(doc, incomingStart),
            NoteMarkup.snapCaret(doc, incomingEnd),
        ) to NoteFocusIntent()
    }
}
