package com.sawaransh.lilacnotes.sync

import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.sawaransh.lilacnotes.data.local.database.NoteDatabase
import org.json.JSONArray

internal fun SupportSQLiteDatabase.prepareReviews() {
    execSQL("CREATE TABLE IF NOT EXISTS pending_edits(local INTEGER PRIMARY KEY, versions TEXT NOT NULL)")
    execSQL("CREATE TABLE IF NOT EXISTS sync_base(host TEXT, uuid TEXT, revision INTEGER, data TEXT, PRIMARY KEY(host,uuid))")
}

internal fun SupportSQLiteDatabase.reviews(id: Int): List<Alternative> =
    query("SELECT versions FROM pending_edits WHERE local=?", arrayOf(id)).use {
        if (it.moveToFirst()) JSONArray(it.getString(0)).alternatives() else emptyList()
    }

internal fun SupportSQLiteDatabase.reviews(id: Int, values: List<Alternative>) {
    if (values.isEmpty()) execSQL("DELETE FROM pending_edits WHERE local=?",arrayOf(id))
    else execSQL("INSERT OR REPLACE INTO pending_edits VALUES(?,?)", arrayOf(id,values.encode().toString()))
}

internal suspend fun NoteDatabase.pending(id: Int) = withTransaction {
    val sql = openHelper.writableDatabase
    sql.prepareReviews()
    sql.reviews(id)
}

// Changes to the review table alone do not invalidate Room's note collection.
internal val reviewIds = kotlinx.coroutines.flow.MutableStateFlow<Set<Int>>(emptySet())

internal suspend fun NoteDatabase.refreshReviews() = withTransaction {
    val sql = openHelper.writableDatabase
    sql.prepareReviews()
    val ids = mutableSetOf<Int>()
    sql.query("SELECT local FROM pending_edits").use { while (it.moveToNext()) ids.add(it.getInt(0)) }
    reviewIds.value = ids
}
