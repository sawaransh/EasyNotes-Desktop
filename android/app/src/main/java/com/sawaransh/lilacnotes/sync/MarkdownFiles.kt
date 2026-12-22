package com.sawaransh.lilacnotes.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract as Docs
import androidx.work.*
import com.sawaransh.lilacnotes.App
import com.sawaransh.lilacnotes.domain.model.Note
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit
import java.security.MessageDigest

private val legacyTask = Regex("""^([ \t]*)\[([ xX])\]($|\s.*)$""")
private val desktopImage = Regex("""!\(desktop:([0-9a-f-]{36})\)""")
internal fun Note.markdown(): String {
    val heading = if (name.isEmpty()) "" else "# " + name.replace('\n',' ').replace('\r',' ') + "\n\n"
    var fence: String? = null
    return heading + description.split('\n').joinToString("\n") { line ->
        val value = line.trim()
        val task = legacyTask.matchEntire(line)?.groupValues
        val photo = desktopImage.matchEntire(value)
        when {
            fence != null -> line.also { if (value == fence) fence = null }
            value.startsWith("```") || value.startsWith("~~~") -> line.also { fence = value.take(3) }
            task != null -> task[1] + "- [" + task[2].lowercase() + "]" + task[3]
            photo != null -> "![Image](attachments/" + photo.groupValues[1] + ".png)"
            value.startsWith("!(/") && value.endsWith(')') -> "![Image](" + value.substring(2)
            else -> line
        }
    }
}

// The user grants access to a directory. Keep document IDs instead of scanning
// unrelated files. Never replace or delete a document edited by another app.
class MarkdownFiles(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object {
        private val lock = Mutex()
        fun preferences(context: Context) = context.getSharedPreferences("markdown-files",0)
        fun enqueue(context: Context) {
            if (!preferences(context).contains("folder")) return
            WorkManager.getInstance(context).enqueueUniqueWork("markdown-files",ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<MarkdownFiles>().setInitialDelay(1,TimeUnit.SECONDS).build())
        }

        suspend fun choose(context: Context, tree: Uri?) = withContext(Dispatchers.IO) {
            lock.withLock {
                val prefs = preferences(context)
                val old = prefs.getString("tree",null)
                val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                val edit = prefs.edit().clear()
                if (tree != null) {
                    val resolver = context.contentResolver
                    val root = Docs.buildDocumentUriUsingTree(tree,Docs.getTreeDocumentId(tree))
                    resolver.takePersistableUriPermission(tree,flags)
                    val dir = checkNotNull(Docs.createDocument(resolver,root,Docs.Document.MIME_TYPE_DIR,"Lilac Notes"))
                    edit.putString("folder",dir.toString()).putString("tree",tree.toString()).putString("status","Preparing files…")
                }
                check(edit.commit())
                if (old != null && old != tree?.toString()) runCatching {
                    context.contentResolver.releasePersistableUriPermission(Uri.parse(old),flags)
                }
            }
            enqueue(context)
        }
    }

    private val app = applicationContext as App
    private val prefs = preferences(app)
    private val resolver = app.contentResolver

    private fun unchanged(uri: Uri, hash: String?): Boolean {
        val md = MessageDigest.getInstance("SHA-256")
        checkNotNull(resolver.openInputStream(uri)).use { input ->
            val buf = ByteArray(8192)
            var size = 0L
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                size += n
                if (size > 32L*1024*1024) return false
                md.update(buf,0,n)
            }
        }
        return android.util.Base64.encodeToString(md.digest(),android.util.Base64.NO_WRAP) == hash
    }

    private suspend fun writeFiles(folder: Uri) {
        val notes = app.notes.noteDao().widgetChoices().first().associateBy { it.id }
        val tracked = prefs.all.keys.mapNotNull { it.removePrefix("uri.").toIntOrNull() }
        var skipped = 0
        for (id in notes.keys + tracked) {
            currentCoroutineContext().ensureActive()
            val note = notes[id]
            val bytes = note?.markdown()?.toByteArray()
            val previous = prefs.getString("hash.$id",null)
            val hash = bytes?.let { android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(it),android.util.Base64.NO_WRAP) }
            val uri = prefs.getString("uri.$id",null)?.let(Uri::parse)
            if (uri != null && hash == previous) continue
            try {
                if (uri != null && !unchanged(uri,previous)) { skipped++; continue }
                if (note == null || bytes == null) {
                    if (uri != null) check(Docs.deleteDocument(resolver,uri))
                    prefs.edit().remove("uri.$id").remove("hash.$id").commit()
                    continue
                }
                val name = note.name.ifBlank { "Untitled" }.take(42).replace(Regex("[^\\p{L}\\p{N} _-]"),"_")
                val target = uri ?: checkNotNull(Docs.createDocument(resolver,folder,"text/markdown","$name--$id.md"))
                if (uri == null) check(prefs.edit().putString("uri.$id",target.toString()).commit())
                checkNotNull(resolver.openOutputStream(target,"wt")).use { it.write(bytes) }
                check(prefs.edit().putString("hash.$id",hash).commit())
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { skipped++ }
        }
        val status = if (skipped == 0) "Tracking ${notes.size} regular notes."
            else "$skipped files edited outside the app or unavailable. Check the folder."
        prefs.edit().putString("status",status).apply()
    }

    override suspend fun doWork() = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                prefs.getString("folder",null)?.let { writeFiles(Uri.parse(it)) }
                Result.success()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                prefs.edit().putString("status","Check folder access and try again.").apply()
                if (runAttemptCount < 2) Result.retry() else Result.failure()
            }
        }
    }
}
