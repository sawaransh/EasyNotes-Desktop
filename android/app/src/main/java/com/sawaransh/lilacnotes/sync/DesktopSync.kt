package com.sawaransh.lilacnotes.sync

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.sawaransh.lilacnotes.data.local.database.NoteDatabaseProvider
import com.sawaransh.lilacnotes.domain.model.Note
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

sealed class SyncState {
    data object Unpaired : SyncState()
    data class Idle(val lastSync: Long) : SyncState()
    data object Syncing : SyncState()
    data class Synced(val lastSync: Long) : SyncState()
    data class Error(val message: String, val lastSync: Long) : SyncState()
}

private data class Mapping(val local: Int, val id: String, val rev: Int, val hash: String)
private data class Common(val revision: Int, val json: String)
private data class Snapshot(val notes: Map<Int, Note>, val links: List<Mapping>,
    val base: Map<String,Common>, val reviews: Map<Int,String>)

private fun Note.content() = JSONObject().put("title", name).put("body", description)
    .put("created", createdAt).put("pinned", pinned)
    .also { if (rank != 0L) it.put("rank", rank) }
private fun Note.hash(reviews: String?) = digest((content().toString() + reviews.orEmpty()).toByteArray())

private fun Snapshot.validateRemote(rows: JSONArray) {
    val seen = hashSetOf<String>()
    for (i in 0 until rows.length()) {
        val row = rows.getJSONObject(i)
        val id = row.getString("id")
        require(id.matches(Regex("[a-fA-F0-9-]{36}")) && seen.add(id) && row.getInt("rev") > 0)
        if (!row.getBoolean("deleted")) {
            require(row.get("title") is String && row.get("body") is String && row.get("pinned") is Boolean)
            require(row.getLong("created") >= 0)
        }
        val last = base[id] ?: continue
        require(row.getInt("rev") >= last.revision) { "Older snapshot rejected" }
        if (row.getInt("rev") == last.revision && last.json.isNotEmpty())
            require(sameContent(row, JSONObject(last.json))) { "Changed known revision" }
    }
    require(seen.containsAll(base.keys)) { "Missing remote notes" }
}

// Keep the identity map in the same SQLite transaction as the note mutations.
// The original Room entity stays compatible with LilacNotes v4 backups.
private fun SupportSQLiteDatabase.snapshot(host: String, scope: String): Snapshot {
    execSQL("""CREATE TABLE IF NOT EXISTS desktop_links (
        host TEXT, local INTEGER, uuid TEXT, revision INTEGER, hash TEXT,
        PRIMARY KEY(host,local))""")
    prepareReviews()
    val base = mutableMapOf<String,Common>()
    query("SELECT uuid,revision,data FROM sync_base WHERE host=?", arrayOf(scope)).use {
        while (it.moveToNext()) base[it.getString(0)] = Common(it.getInt(1),it.getString(2))
    }
    val pending = mutableMapOf<Int,String>()
    query("SELECT local,versions FROM pending_edits").use {
        while (it.moveToNext()) pending[it.getInt(0)] = it.getString(1)
    }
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
    return Snapshot(rows, links.sortedBy { it.local }, base, pending)
}

private fun Snapshot.request(): JSONObject {
    val changes = JSONArray()
    for (link in links) {
        val note = notes[link.local]
        val hash = note?.hash(reviews[link.local]) ?: "deleted"
        if (hash == link.hash) continue
        val revision = base[link.id]?.revision ?: link.rev
        val op = digest("${link.id}:$revision:$hash".toByteArray())
        val data = note?.content()?.put("modified", note.modified.takeIf { it > 0 } ?: note.createdAt) ?: JSONObject().put("title","").put("body","")
            .put("pinned",false).put("created",0)
        if (note != null) data.put("rank",note.rank).put("reviews",JSONArray(reviews[link.local] ?: "[]"))
        base[link.id]?.json?.takeIf { it.isNotEmpty() && note != null }?.let { data.put("base", JSONObject(it)) }
        changes.put(data.put("id",link.id).put("rev",revision).put("op",op).put("deleted",note == null))
    }
    return JSONObject().put("changes", changes)
}

private fun SupportSQLiteDatabase.merge(host: String, scope: String, before: Snapshot, result: JSONArray) {
    prepareTrash()
    val byId = before.links.associateBy { it.id }
    val localByFp = mutableMapOf<Triple<String, String, Long>, Int>()
    for ((localId, n) in before.notes) {
        noteFingerprint(n.name, n.description, n.createdAt)?.let { fp ->
            localByFp.putIfAbsent(fp, localId)
        }
    }
    for (i in 0 until result.length()) {
        val item = result.getJSONObject(i)
        val id = item.getString("id")
        val mappedLocal = byId[id]?.local
        val fpMatch = if (mappedLocal == null && !item.getBoolean("deleted")) {
            noteFingerprint(item.optString("title"), item.optString("body"), item.optLong("created"))?.let { localByFp.remove(it) }
        } else null
        val local = mappedLocal ?: fpMatch
        val old = before.notes[local]
        if (before.base[id]?.revision != item.getInt("rev")) {
            execSQL("INSERT OR REPLACE INTO sync_base VALUES (?,?,?,?)",
                arrayOf(scope,id,item.getInt("rev"),item.toString()))
        }
        if (item.getBoolean("deleted")) {
            if (local != null) reviews(local,emptyList())
            if (old != null) archive(old.id)
            if (old != null) execSQL("DELETE FROM `notes-table` WHERE id=? AND encrypted=0", arrayOf(old.id))
            if (local != null) execSQL("UPDATE desktop_links SET revision=?,hash='deleted' WHERE host=? AND local=?",arrayOf(item.getInt("rev"),host,local))
            continue
        }
        val note = Note(old?.id ?: 0, item.getString("title"), item.getString("body"),
            item.getBoolean("pinned"), false, item.getLong("created"), item.optLong("rank"), item.optLong("modified"))
        val values = arrayOf<Any>(note.name, note.description, if (note.pinned) 1 else 0, note.createdAt, note.rank, note.modified)
        val restored = local != null && old == null && query("SELECT id FROM trash WHERE id=?",arrayOf(local)).use { it.moveToFirst() }
        val target = if (restored && local != null) {
            execSQL("""INSERT INTO `notes-table` (`note-name`,`note-description`,pinned,created_at,rank,modified,encrypted,id)
                VALUES(?,?,?,?,?,?,0,?)""",values + local)
            execSQL("DELETE FROM trash WHERE id=?",arrayOf(local))
            local
        } else if (old == null) {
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
        val alternatives = item.optJSONArray("reviews")?.alternatives().orEmpty()
        val versions = alternatives.takeIf { it.isNotEmpty() }?.encode()?.toString()
        if (before.reviews[target] != versions) reviews(target,alternatives)
        if (byId[id]?.rev != revision || old != note || before.reviews[target] != versions) {
            execSQL("INSERT OR REPLACE INTO desktop_links VALUES(?,?,?,?,?)",
                arrayOf<Any>(host, target, id, revision, note.hash(versions)))
        }
    }
}

@Singleton
class DesktopSync @Inject constructor(
    private val app: Application,
    private val provider: NoteDatabaseProvider,
    private val mutex: Mutex
) {
    private val credentials = PairingStore(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resyncPending = AtomicBoolean(false)
    private var debounceJob: Job? = null
    private var networkRegistered = false
    fun current() = runCatching { credentials.read() }.getOrDefault("")
    fun needsPairing() = runCatching { credentials.read() }.isFailure
    fun cloudEnabled() = runCatching { current().let { it.isNotBlank() && Pairing(it).let { p -> p.cloud != null || p.gdrive != null } } }.getOrDefault(false)
    fun gdriveEnabled() = runCatching { current().let { it.isNotBlank() && Pairing(it).gdrive != null } }.getOrDefault(false)
    private val status = app.getSharedPreferences("sync-status",0)
    fun lastSync() = status.getLong("last",0)

    private val _state = MutableStateFlow<SyncState>(
        if (current().isBlank()) SyncState.Unpaired else SyncState.Idle(lastSync())
    )
    val state: StateFlow<SyncState> = _state.asStateFlow()

    fun refreshState() {
        if (mutex.isLocked) return
        _state.value = if (current().isBlank()) SyncState.Unpaired else {
            when (val cur = _state.value) {
                is SyncState.Error -> cur
                is SyncState.Synced -> SyncState.Synced(lastSync())
                else -> SyncState.Idle(lastSync())
            }
        }
    }

    fun watchNetwork() {
        if (networkRegistered) return
        networkRegistered = true
        runCatching {
            val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (cloudEnabled() && !BackgroundSync.editing) requestSoon(400L)
                }
            })
        }
    }

    fun requestSoon(delayMs: Long = 650L) {
        if (!cloudEnabled()) return
        watchNetwork()
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(delayMs)
            if (BackgroundSync.editing) return@launch
            if (mutex.isLocked) {
                resyncPending.set(true)
                return@launch
            }
            runCatching { sync(background = false) }
        }
    }

    suspend fun forget() = mutex.withLock {
        debounceJob?.cancel()
        resyncPending.set(false)
        credentials.clear()
        status.edit().clear().apply()
        _state.value = SyncState.Unpaired
        BackgroundSync.periodic(app,false)
    }

    suspend fun sync(newConfig: String? = null, background: Boolean = false) = withContext(Dispatchers.IO) {
        if (newConfig == null && mutex.isLocked) {
            resyncPending.set(true)
        }
        mutex.withLock {
            do {
                resyncPending.set(false)
                val config = newConfig ?: current().ifBlank {
                    _state.value = SyncState.Unpaired
                    return@withLock
                }
                val host = Pairing(config)
                val isRemote = host.cloud != null || host.gdrive != null
                if (background && (!isRemote || BackgroundSync.editing)) return@withLock
                _state.value = SyncState.Syncing
                try {
                    val db = provider.instance()
                    var effective = config
                    val changed = try {
                        synchronizeWithRetry(db, host)
                    } catch (e: java.io.IOException) {
                        if (isRemote || newConfig != null || background) throw e
                        val address = discover(app, host) ?: throw e
                        effective = JSONObject(config).put("address", address).toString()
                        synchronizeWithRetry(db, Pairing(effective))
                    }
                    if (host.gdrive != null) {
                        effective = host.gdrive.updatedConfigJson()
                    }
                    if (changed) {
                        db.refreshReviews()
                        com.sawaransh.lilacnotes.widget.NotesWidget.refresh(app)
                        MarkdownFiles.enqueue(app)
                    }
                    val now = System.currentTimeMillis()
                    status.edit().putLong("last", now).apply()
                    if (newConfig != null || effective != config) {
                        credentials.save(effective)
                        BackgroundSync.periodic(app, isRemote)
                        watchNetwork()
                    }
                    _state.value = SyncState.Synced(now)
                } catch (e: CancellationException) {
                    refreshState()
                    throw e
                } catch (e: LibraryTooLarge) {
                    _state.value = SyncState.Error(e.message ?: "Library exceeds 12 MiB limit", lastSync())
                    throw e
                } catch (e: Exception) {
                    val msg = if (e is java.io.IOException) "Offline · retrying automatically" else "Sync failed · tap to retry"
                    _state.value = SyncState.Error(msg, lastSync())
                    throw e
                }
            } while (newConfig == null && resyncPending.get() && !BackgroundSync.editing)
        }
    }
}

private suspend fun synchronizeWithRetry(
    db: com.sawaransh.lilacnotes.data.local.database.NoteDatabase,
    host: Pairing
): Boolean {
    repeat(6) { attempt ->
        try {
            return synchronize(db, host)
        } catch (e: IllegalStateException) {
            if (e.message == "Notes changed. Retry sync." && attempt < 5) {
                delay(100L * (attempt + 1))
                return@repeat
            }
            throw e
        }
    }
    return synchronize(db, host)
}

internal suspend fun synchronize(db: com.sawaransh.lilacnotes.data.local.database.NoteDatabase, host: Pairing): Boolean {
    val before = db.withTransaction { db.openHelper.writableDatabase.snapshot(host.pin,host.scope) }
    val isRemote = host.cloud != null || host.gdrive != null
    val previous = if (isRemote) db.withTransaction {
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TABLE IF NOT EXISTS cloud_versions (host TEXT PRIMARY KEY, version TEXT)")
        sql.query("SELECT version FROM cloud_versions WHERE host=?",arrayOf(host.scope)).use {
            if(it.moveToFirst())it.getString(0) else null
        }
    } else null
    val request = before.request()
    val response = when {
        host.gdrive != null -> host.gdrive.exchange(request, previous?.takeIf { before.base.isNotEmpty() })
        host.cloud != null -> host.cloud.exchange(request, previous?.takeIf { before.base.isNotEmpty() }, before::validateRemote)
        else -> host.exchange(request)
    }
    if(!response.has("notes"))return false
    val result = response.getJSONArray("notes")
    coroutineContext.ensureActive()
    db.withTransaction {
        val sql = db.openHelper.writableDatabase
        check(before == sql.snapshot(host.pin,host.scope)) { "Notes changed. Retry sync." }
        check(!BackgroundSync.editing) { "Editor opened" }
        sql.merge(host.pin,host.scope, before, result)
        if (isRemote) sql.execSQL("INSERT OR REPLACE INTO cloud_versions VALUES (?,?)",
            arrayOf(host.scope, response.getString("version")))
    }
    return (0 until result.length()).any {
        val item = result.getJSONObject(it)
        before.base[item.getString("id")]?.revision != item.getInt("rev")
    } || request.getJSONArray("changes").length() > 0
}
