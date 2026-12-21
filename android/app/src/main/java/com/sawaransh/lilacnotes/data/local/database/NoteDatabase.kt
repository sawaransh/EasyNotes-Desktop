package com.sawaransh.lilacnotes.data.local.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.sawaransh.lilacnotes.core.constant.DatabaseConst
import com.sawaransh.lilacnotes.data.local.dao.NoteDao
import com.sawaransh.lilacnotes.domain.model.Note

@Database(
    entities = [Note::class],
    version = DatabaseConst.NOTES_DATABASE_VERSION,
    exportSchema = false
)
abstract class NoteDatabase : RoomDatabase() {

    abstract fun noteDao(): NoteDao
}