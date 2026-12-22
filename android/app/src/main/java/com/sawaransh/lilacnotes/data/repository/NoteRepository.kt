package com.sawaransh.lilacnotes.data.repository

import com.sawaransh.lilacnotes.data.local.database.NoteDatabaseProvider
import com.sawaransh.lilacnotes.domain.model.Note
import com.sawaransh.lilacnotes.domain.repository.NoteRepository
import kotlinx.coroutines.flow.Flow
import com.sawaransh.lilacnotes.sync.archive
import com.sawaransh.lilacnotes.sync.prepareReviews
import com.sawaransh.lilacnotes.sync.reviews
import javax.inject.Inject
import androidx.room.withTransaction
import android.app.Application
import com.sawaransh.lilacnotes.sync.BackgroundSync

class NoteRepositoryImpl @Inject constructor(
    private val provider: NoteDatabaseProvider, private val app: Application
) : NoteRepository {
    override fun getAllNotes(): Flow<List<Note>> {
        return provider.noteDao().getAllNotes()
    }

    override suspend fun addNote(note: Note): Long {
        val id = provider.noteDao().addNote(note)
        BackgroundSync.soon(app)
        return id
    }

    override suspend fun updateNote(note: Note) {
        val db = provider.instance()
        db.withTransaction {
            if (note.encrypted && !canRemove(note.id)) return@withTransaction
            db.noteDao().edit(note.id, note.name, note.description, note.pinned, note.encrypted, System.currentTimeMillis())
        }
        BackgroundSync.soon(app)
        com.sawaransh.lilacnotes.widget.NotesWidget.refresh(app)
    }

    suspend fun reorder(ranks: Map<Int, Long>) {
        val db = provider.instance()
        db.withTransaction {
            ranks.forEach { (id, rank) -> db.noteDao().setRank(id, rank) }
        }
        BackgroundSync.soon(app)
        com.sawaransh.lilacnotes.widget.NotesWidget.refresh(app)
    }

    private fun canRemove(id: Int): Boolean {
        val sql = provider.instance().openHelper.writableDatabase
        sql.prepareReviews()
        if (sql.reviews(id).isNotEmpty()) {
            com.sawaransh.lilacnotes.presentation.Status.show("Review conflicting edits before removing this note.", true)
            return false
        }
        val linked = sql.query("SELECT 1 FROM sqlite_master WHERE type='table' AND name='desktop_links'").use { it.moveToFirst() }
        if (linked) sql.execSQL("UPDATE sync_base SET data='' WHERE uuid IN (SELECT uuid FROM desktop_links WHERE local=?)",arrayOf(id))
        return true
    }

    override suspend fun deleteNote(note: Note) {
        val db = provider.instance()
        db.withTransaction {
            if (canRemove(note.id)) {
                db.openHelper.writableDatabase.archive(note.id)
                db.noteDao().deleteNote(note)
            }
        }
        BackgroundSync.soon(app)
        com.sawaransh.lilacnotes.widget.NotesWidget.refresh(app)
    }

    override fun getNoteById(id: Int): Flow<Note?> {
        return provider.noteDao().getNoteById(id)
    }
}
