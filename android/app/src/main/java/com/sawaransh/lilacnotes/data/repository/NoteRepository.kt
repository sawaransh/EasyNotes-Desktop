package com.sawaransh.lilacnotes.data.repository

import com.sawaransh.lilacnotes.data.local.database.NoteDatabaseProvider
import com.sawaransh.lilacnotes.domain.model.Note
import com.sawaransh.lilacnotes.domain.repository.NoteRepository
import kotlinx.coroutines.flow.Flow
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
        provider.noteDao().edit(note.id, note.name, note.description, note.pinned, note.encrypted, System.currentTimeMillis())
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

    override suspend fun deleteNote(note: Note) {
        provider.noteDao().deleteNote(note)
        BackgroundSync.soon(app)
        com.sawaransh.lilacnotes.widget.NotesWidget.refresh(app)
    }

    override fun getNoteById(id: Int): Flow<Note?> {
        return provider.noteDao().getNoteById(id)
    }
}
