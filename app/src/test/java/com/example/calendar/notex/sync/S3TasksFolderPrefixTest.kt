package com.example.calendar.notex.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class S3TasksFolderPrefixTest {
    @Test
    fun defaultPrefixIsNoteXTasksSubfolder() {
        assertEquals("00 - Mobile/Tasks", S3Prefs.DEFAULT_PREFIX)
        assertTrue(S3Paths.isTasksFolderPrefix(S3Prefs.DEFAULT_PREFIX))
        assertFalse(S3Paths.isTasksFolderPrefix("00 - Mobile"))
    }

    @Test
    fun rootMarkdownIsTaskWhenPrefixIsTasksFolder() {
        assertEquals(
            S3Paths.VaultRoute.TASK,
            S3Paths.route("Купить молоко.md", tasksFolderAsRoot = true),
        )
        assertEquals(
            S3Paths.VaultRoute.NOTE,
            S3Paths.route("Купить молоко.md", tasksFolderAsRoot = false),
        )
        assertEquals(
            S3Paths.VaultRoute.TRASH,
            S3Paths.route("Trash/old__abcd1234.md", tasksFolderAsRoot = true),
        )
    }
}
