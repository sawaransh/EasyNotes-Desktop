package com.sawaransh.lilacnotes.sync

import android.content.Context
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.work.*
import com.sawaransh.lilacnotes.App
import com.sawaransh.lilacnotes.data.local.database.NoteDatabase
import java.util.concurrent.TimeUnit

internal const val RETENTION = 30L * 86400000L
internal data class Deleted(val id: Int, val title: String, val body: String, val until: Long)

internal fun SupportSQLiteDatabase.prepareTrash() {
    execSQL("""CREATE TABLE IF NOT EXISTS trash (
        id INTEGER PRIMARY KEY, title TEXT, body TEXT, pinned INTEGER, encrypted INTEGER,
        created INTEGER, rank INTEGER, modified INTEGER, expires INTEGER)""")
}

internal fun SupportSQLiteDatabase.archive(id: Int, now: Long = System.currentTimeMillis()) {
    prepareTrash()
    execSQL("""INSERT OR IGNORE INTO trash SELECT id, [note-name], [note-description], pinned,
        encrypted, created_at, rank, modified, ? FROM [notes-table] WHERE id=?""",arrayOf(now+RETENTION,id))
}

internal suspend fun NoteDatabase.bin(restore: Int? = null, now: Long = System.currentTimeMillis()) = withTransaction {
    val sql = openHelper.writableDatabase
    sql.prepareTrash()
    sql.execSQL("DELETE FROM trash WHERE expires<=?", arrayOf(now))
    if (restore != null) {
        sql.execSQL("""INSERT INTO [notes-table] (id,[note-name],[note-description],pinned,encrypted,created_at,rank,modified)
            SELECT id,title,body,pinned,encrypted,created,rank,? FROM trash WHERE id=?""",arrayOf(now,restore))
        sql.execSQL("DELETE FROM trash WHERE id=?",arrayOf(restore))
    }
    buildList {
        sql.query("SELECT id,title,body,encrypted,expires FROM trash ORDER BY expires DESC").use {
            while (it.moveToNext()) {
                val vault = it.getInt(3)!=0
                add(Deleted(it.getInt(0),if(vault) "Vault note" else it.getString(1),
                    if(vault) "" else it.getString(2),it.getLong(4)))
            }
        }
    }
}

class TrashCleanup(context: Context, params: WorkerParameters) : CoroutineWorker(context,params) {
    override suspend fun doWork(): Result {
        (applicationContext as App).notes.instance().bin()
        return Result.success()
    }
}
