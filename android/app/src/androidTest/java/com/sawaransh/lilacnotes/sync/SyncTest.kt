package com.sawaransh.lilacnotes.sync

import android.util.Base64
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.sawaransh.lilacnotes.data.local.database.NoteDatabase
import com.sawaransh.lilacnotes.domain.model.Note
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*

class SyncTest {
    @Test fun roundTrip() = runBlocking(Dispatchers.IO) {
        val config = InstrumentationRegistry.getArguments().getString("pairing")
        val host = Pairing(String(Base64.decode(config, Base64.DEFAULT)))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun device() = Room.inMemoryDatabaseBuilder(context, NoteDatabase::class.java).build()
        val a = device()
        val b = device()
        val dao = a.noteDao()
        suspend fun list(db: NoteDatabase) = db.noteDao().getAllNotes().first()
        try {
            dao.addNote(Note(name="Android",description="**Hello** 👋"))
            dao.addNote(Note(name="Private",description="Secret",encrypted=true))
            synchronize(a, host)
            assertTrue(list(a).any { it.name == "Desktop" })
            synchronize(b, host)
            assertEquals(2, list(b).size)
            val remote = list(b).single { it.name == "Android" }
            assertEquals("**Hello** 👋", remote.description)
            b.noteDao().edit(remote.id,remote.name,remote.description,true,false,12345L)
            b.noteDao().setRank(remote.id, 2L)
            synchronize(b, host)
            synchronize(a, host)
            assertTrue(list(a).single { it.name == "Android" }.pinned)
            assertEquals(2L, list(a).single { it.name == "Android" }.rank)
            dao.deleteNote(list(a).single { it.name == "Desktop" })
            synchronize(a, host)
            synchronize(b, host)
            assertEquals(1, list(b).size)
            assertTrue(list(a).any { it.encrypted })
        } finally { a.close(); b.close() }
    }
}
