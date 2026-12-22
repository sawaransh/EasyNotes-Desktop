package com.sawaransh.lilacnotes.sync

import android.app.Application
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.sawaransh.lilacnotes.data.local.database.NoteDatabaseProvider
import com.sawaransh.lilacnotes.domain.model.Note
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

private data class Mapping(val local: Int, val id: String, val rev: Int, val hash: String)
private data class Snapshot(val notes: Map<Int, Note>, val links: List<Mapping>)

private fun Note.content() = JSONObject().put("title", name).put("body", description)
    .put("created", createdAt).put("pinned", pinned)
    .also { if (rank != 0L) it.put("rank", rank) }
private fun Note.hash() = digest(content().toString().toByteArray())

// Keep the identity map in the same SQLite transaction as the note mutations.
// The original Room entity stays compatible with LilacNotes v4 backups.
private fun SupportSQLiteDatabase.snapshot(host: String): Snapshot {
    execSQL("""CREATE TABLE IF NOT EXISTS desktop_links (
        host TEXT, local INTEGER, uuid TEXT, revision INTEGER, hash TEXT,
        PRIMARY KEY(host,local))""")
    val rows = mutableMapOf<Int,Note>()
    query("SELECT id, `note-name`, `note-description`, pinned, created_at, rank, modified FROM `notes-table` WHERE encrypted=0").use {
        while (it.moveToNext()) {
            val note = Note(it.getInt(0), it.getString(1), it.getString(2), it.getInt(3)!=0,
                false, it.getLong(4), it.getLong(5), it.getLong(6))
            rows[note.id] = note
        }
    }
    val links = mutableListOf<Mapping>()
    query("SELECT local,uuid,revision,hash FROM desktop_links WHERE host=? ORDER BY local", arrayOf(host)).use {
        while (it.moveToNext()) links.add(Mapping(it.getInt(0), it.getString(1), it.getInt(2), it.getString(3)))
    }
    val known = links.map { it.local }.toSet()
    for (local in rows.keys - known) {
        val id = UUID.randomUUID().toString()
        execSQL("INSERT INTO desktop_links VALUES(?,?,?,0,'')", arrayOf<Any>(host,local,id))
        links.add(Mapping(local,id,0,""))
    }
    return Snapshot(rows, links.sortedBy { it.local })
}

private fun Snapshot.request(): JSONObject {
    val changes = JSONArray()
    for (link in links) {
        val note = notes[link.local]
        val hash = note?.hash() ?: "deleted"
        if (hash == link.hash) continue
        val op = digest("${link.id}:${link.rev}:$hash".toByteArray())
        val data = note?.content()?.put("modified", note.modified.takeIf { it > 0 } ?: note.createdAt) ?: JSONObject().put("title","").put("body","")
            .put("pinned",false).put("created",0)
        changes.put(data.put("id",link.id).put("rev",link.rev).put("op",op).put("deleted",note == null))
    }
    return JSONObject().put("changes", changes)
}

private fun SupportSQLiteDatabase.merge(host: String, before: Snapshot, result: JSONArray) {
    val byId = before.links.associateBy { it.id }
    for (i in 0 until result.length()) {
        val item = result.getJSONObject(i)
        val id = item.getString("id")
        val local = byId[id]?.local
        val old = before.notes[local]
        if (item.getBoolean("deleted")) {
            if (old != null) execSQL("DELETE FROM `notes-table` WHERE id=? AND encrypted=0", arrayOf(old.id))
            if (local != null) execSQL("DELETE FROM desktop_links WHERE host=? AND local=?", arrayOf<Any>(host,local))
            continue
        }
        val note = Note(old?.id ?: 0, item.getString("title"), item.getString("body"),
            item.getBoolean("pinned"), false, item.getLong("created"), item.optLong("rank"), item.optLong("modified"))
        val values = arrayOf<Any>(note.name, note.description, if (note.pinned) 1 else 0, note.createdAt, note.rank, note.modified)
        val target = if (old == null) {
            if (local != null) execSQL("DELETE FROM desktop_links WHERE host=? AND local=?", arrayOf<Any>(host,local))
            execSQL("""INSERT INTO `notes-table` (`note-name`,`note-description`,pinned,created_at,rank,modified,encrypted)
                VALUES(?,?,?,?,?,?,0)""", values)
            query("SELECT last_insert_rowid()").use { it.moveToFirst(); it.getInt(0) }
        } else {
            if (old != note) execSQL("""UPDATE `notes-table` SET `note-name`=?,`note-description`=?,
                pinned=?,created_at=?,rank=?,modified=? WHERE id=? AND encrypted=0""", values + old.id)
            old.id
        }
        val revision = item.getInt("rev")
        if (byId[id]?.rev != revision || old != note) {
            execSQL("INSERT OR REPLACE INTO desktop_links VALUES(?,?,?,?,?)",
                arrayOf<Any>(host, target, id, revision, note.hash()))
        }
    }
}

@Singleton
class DesktopSync @Inject constructor(
    private val app: Application,
    private val provider: NoteDatabaseProvider,
    private val mutex: Mutex
) {
    private val file = File(app.noBackupFilesDir, "desktop.json")
    fun current() = if (file.exists()) file.readText() else ""
    fun cloudEnabled() = runCatching { current().let { it.isNotBlank() && Pairing(it).cloud != null } }.getOrDefault(false)
    private val status = app.getSharedPreferences("sync-status",0)
    fun lastSync() = status.getLong("last",0)
    suspend fun forget() = mutex.withLock {
        file.delete()
        status.edit().clear().apply()
        BackgroundSync.periodic(app,false)
    }

    suspend fun sync(newConfig: String? = null, background: Boolean = false) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val config = newConfig ?: current().ifBlank { return@withLock }
            val host = Pairing(config)
            if(background && (host.cloud == null || BackgroundSync.editing)) return@withLock
            val db = provider.instance()
            synchronize(db, host)
            com.sawaransh.lilacnotes.widget.NotesWidget.refresh(app)
            status.edit().putLong("last",System.currentTimeMillis()).apply()
            if (newConfig != null) {
                file.writeText(config)
                BackgroundSync.periodic(app,host.cloud!=null)
            }
        }
    }
}

internal suspend fun synchronize(db: com.sawaransh.lilacnotes.data.local.database.NoteDatabase, host: Pairing) {
    val before = db.withTransaction { db.openHelper.writableDatabase.snapshot(host.pin) }
    val previous = if(host.cloud != null) db.withTransaction {
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TABLE IF NOT EXISTS cloud_versions (host TEXT PRIMARY KEY, version TEXT)")
        sql.query("SELECT version FROM cloud_versions WHERE host=?",arrayOf(host.pin)).use {
            if(it.moveToFirst())it.getString(0) else null
        }
    } else null
    val response = host.cloud?.exchange(before.request(),previous) ?: host.exchange(before.request())
    if(!response.has("notes"))return
    val result = response.getJSONArray("notes")
    coroutineContext.ensureActive()
    db.withTransaction {
        val sql = db.openHelper.writableDatabase
        check(before == sql.snapshot(host.pin)) { "Notes changed. Retry sync." }
        check(host.cloud == null || !BackgroundSync.editing) { "Editor opened" }
        sql.merge(host.pin, before, result)
        if(host.cloud != null)sql.execSQL("INSERT OR REPLACE INTO cloud_versions VALUES (?,?)",
            arrayOf(host.pin,response.getString("version")))
    }
}
