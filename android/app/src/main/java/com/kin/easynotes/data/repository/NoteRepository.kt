package com.kin.easynotes.data.repository

import com.kin.easynotes.data.local.database.NoteDatabaseProvider
import com.kin.easynotes.domain.model.Note
import com.kin.easynotes.domain.repository.NoteRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import android.app.Application
import com.kin.easynotes.sync.BackgroundSync

class NoteRepositoryImpl @Inject constructor(
    private val provider: NoteDatabaseProvider, private val app: Application
) : NoteRepository {
    override fun getAllNotes(): Flow<List<Note>> {
        return provider.noteDao().getAllNotes()
    }

    override suspend fun addNote(note: Note) {
        provider.noteDao().addNote(note)
        BackgroundSync.soon(app)
    }

    override suspend fun updateNote(note: Note) {
        provider.noteDao().updateNote(note)
        BackgroundSync.soon(app)
    }

    override suspend fun deleteNote(note: Note) {
        provider.noteDao().deleteNote(note)
        BackgroundSync.soon(app)
    }

    override fun getNoteById(id: Int): Flow<Note> {
        return provider.noteDao().getNoteById(id)
    }

    override fun getLastNoteId(): Long? {
        return provider.noteDao().getLastNoteId()
    }
}