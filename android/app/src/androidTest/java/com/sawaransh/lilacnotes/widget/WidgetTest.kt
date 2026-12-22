package com.sawaransh.lilacnotes.widget

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.sawaransh.lilacnotes.data.local.database.NoteDatabase
import com.sawaransh.lilacnotes.domain.model.Note
import com.sawaransh.lilacnotes.domain.model.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class WidgetTest {
    @Test fun selectionFollowsEditsAndClearsOnDeletion() = runBlocking(Dispatchers.IO) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, NoteDatabase::class.java).build()
        try {
            val dao = db.noteDao()
            val note = Note(id = 5, name = "Books", description = "[ ] Read")
            dao.addNote(note)
            dao.addNote(note.copy(id = 6, encrypted = true))
            assertEquals(listOf(note), dao.widgetChoices().first())
            assertNull(dao.widgetNote(6))
            dao.edit(5, "Books", "- [x] Read\n[ ] Return", false, false, 12L)
            assertEquals("☑ Read\n☐ Return", NotesWidget.preview(dao.widgetNote(5)!!.description))
            dao.edit(5, "Books", "Secret", false, true, 13L)
            assertNull(dao.widgetNote(5))
            dao.deleteNote(note)
            assertNull(dao.getNoteById(5).first())
            assertNull(dao.widgetNote(5))
        } finally { db.close() }
    }

    @Test fun protectPreviews() {
        assertFalse(Settings().hidePreviews)
        assertTrue(Settings(screenProtection = true).hidePreviews)
        assertTrue(Settings(fingerprint = true).hidePreviews)
        assertTrue(Settings(passcode = "1234").hidePreviews)
        assertTrue(Settings(pattern = "012345").hidePreviews)
    }
}
