package com.sawaransh.lilacnotes.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.sawaransh.lilacnotes.domain.model.Note
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Query("SELECT * FROM `notes-table` WHERE encrypted=0 AND id=:id")
    suspend fun widgetNote(id: Int): Note?

    @Query("SELECT * FROM `notes-table` WHERE encrypted=0 ORDER BY pinned DESC, created_at DESC")
    fun widgetChoices(): Flow<List<Note>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addNote(note: Note): Long

    @Query("SELECT * FROM `notes-table`")
    fun getAllNotes(): Flow<List<Note>>

    @Query("UPDATE `notes-table` SET rank=:rank WHERE id=:id")
    suspend fun setRank(id: Int, rank: Long)

    @Query("UPDATE `notes-table` SET `note-name`=:title, `note-description`=:body, pinned=:pinned, encrypted=:encrypted, modified=:now WHERE id=:id AND (`note-name`!=:title OR `note-description`!=:body OR pinned!=:pinned OR encrypted!=:encrypted)")
    suspend fun edit(id: Int, title: String, body: String, pinned: Boolean, encrypted: Boolean, now: Long)

    @Delete
    suspend fun deleteNote(note: Note)

    @Query("SELECT * FROM `notes-table` WHERE id=:id")
    fun getNoteById(id: Int): Flow<Note?>
}
