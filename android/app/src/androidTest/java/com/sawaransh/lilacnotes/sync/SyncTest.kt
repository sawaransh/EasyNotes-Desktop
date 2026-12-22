package com.sawaransh.lilacnotes.sync

import android.util.Base64
import androidx.room.Room
import androidx.room.withTransaction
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
        val args = InstrumentationRegistry.getArguments()
        args.getString("digits")?.let { assertEquals(it, host.verification.replace(" ","")) }
        assertEquals("# My Tasks\n\n- [x] Done\n- [ ] Gym",Note(name="My Tasks",description="[X] Done\n[ ] Gym").markdown())
        assertEquals("```\n[ ] text\n```",Note(name="",description="```\n[ ] text\n```").markdown())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val invalid = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(invalid).use {
            it.putNextEntry(java.util.zip.ZipEntry("Plan.md"))
            it.write("# Plan".toByteArray())
        }
        val staged = java.io.File.createTempFile("qa-", ".db", context.cacheDir)
        try {
            assertTrue(runCatching { com.sawaransh.lilacnotes.data.repository.validateBackup(invalid.toByteArray(),staged) }.isFailure)
        } finally { staged.delete() }
        if (args.getString("merge") == "yes") {
            // Exercise the old credential migration in isolated test storage.
            val storage = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(),"pairing").toFile()
            val isolated = object : android.content.ContextWrapper(context) {
                override fun getNoBackupFilesDir() = storage
            }
            val plain = String(Base64.decode(config,Base64.DEFAULT))
            val legacy = java.io.File(storage,"desktop.json").apply { writeText(plain) }
            val alias = "test-" + java.util.UUID.randomUUID()
            val store = PairingStore(isolated,alias)
            try {
                assertEquals(plain,store.read())
                assertFalse(legacy.exists())
                assertFalse(java.io.File(storage,"pairing.enc").readText().contains(host.pin))
                assertEquals(plain,PairingStore(isolated,alias).read())
            } finally { store.clear(); storage.deleteRecursively() }
        }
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
            if (host.cloud != null || args.getString("merge") == "yes") {
                val local = list(a).single { it.name == "Android" }
                suspend fun change(db: NoteDatabase, id: Int, text: String) =
                    db.noteDao().edit(id,"Android",text,true,false,123456L)
                change(a,local.id,"one\ntwo")
                synchronize(a,host)
                synchronize(b,host)
                change(a,local.id,"ONE\ntwo")
                change(b,remote.id,"one\nTWO")
                synchronize(a,host)
                synchronize(b,host)
                synchronize(a,host)
                assertEquals("ONE\nTWO",dao.widgetNote(local.id)?.description)
                assertTrue(a.pending(local.id).isEmpty())
                change(a,local.id,"6 PM")
                change(b,remote.id,"7 PM")
                synchronize(a,host)
                synchronize(b,host)
                synchronize(a,host)
                synchronize(b,host)
                assertEquals("6 PM",dao.widgetNote(local.id)?.description)
                assertEquals(listOf(Alternative("Android","7 PM")),a.pending(local.id))
                assertEquals(2,list(b).size)
                a.withTransaction {
                    change(a,local.id,"6:30 PM")
                    a.openHelper.writableDatabase.reviews(local.id,emptyList())
                }
                synchronize(a,host)
                synchronize(b,host)
                assertTrue(b.pending(remote.id).isEmpty())
                assertEquals("6:30 PM",b.noteDao().widgetNote(remote.id)?.description)
            }
            dao.deleteNote(list(a).single { it.name == "Desktop" })
            synchronize(a, host)
            synchronize(b, host)
            assertEquals(1, list(b).size)
            if (args.getString("merge") == "yes") {
                val removed=b.bin().single()
                assertEquals("Desktop",removed.title)
                assertEquals(1,b.bin(now=removed.until-1).size)
                assertTrue(b.bin(restore=removed.id).isEmpty())
                synchronize(b,host)
                synchronize(a,host)
                assertEquals(1,list(a).count { it.name=="Desktop" })
                val again=list(a).single { it.name=="Desktop" }
                a.withTransaction {
                    a.openHelper.writableDatabase.archive(again.id)
                    dao.deleteNote(again)
                }
                synchronize(a,host)
                val deadline=a.bin().single().until
                assertTrue(a.bin(now=deadline).isEmpty())
                synchronize(b,host)
                assertEquals(1,list(b).size)
                assertEquals(1,b.bin().size)
            }
            assertTrue(list(a).any { it.encrypted })
        } finally { a.close(); b.close() }
    }
}
