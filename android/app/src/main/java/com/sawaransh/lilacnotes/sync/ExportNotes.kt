package com.sawaransh.lilacnotes.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sawaransh.lilacnotes.domain.model.Note
import com.sawaransh.lilacnotes.presentation.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class ExportFormat(val mime: String, val extension: String) {
    ZIP("application/zip", "zip"),
    MARKDOWN("text/markdown", "md"),
    JSON("application/json", "json")
}

internal fun safeFileName(note: Note): String {
    val raw = note.name.trim().ifEmpty { "Untitled" }
    return raw.take(72).map { if (it.isLetterOrDigit() || it in " _-") it else '_' }.joinToString("").trim().ifEmpty { "Untitled" }
}

internal fun renderCombinedMarkdown(notes: List<Note>): String =
    notes.joinToString("\n\n---\n\n") { it.markdown() }

internal fun renderJsonExport(notes: List<Note>): String {
    val items = JSONArray()
    for (n in notes) {
        items.put(
            JSONObject()
                .put("title", n.name)
                .put("body", n.description)
                .put("pinned", n.pinned)
                .put("created", n.createdAt)
                .put("modified", n.modified.takeIf { it > 0 } ?: n.createdAt)
                .put("rank", n.rank)
        )
    }
    return JSONObject()
        .put("app", "Lilac Notes")
        .put("format", 1)
        .put("exportedAt", System.currentTimeMillis())
        .put("count", notes.size)
        .put("notes", items)
        .toString(2)
}

internal suspend fun writeExport(context: Context, uri: Uri, notes: List<Note>, format: ExportFormat) =
    withContext(Dispatchers.IO) {
        val out = checkNotNull(context.contentResolver.openOutputStream(uri))
        out.use { stream ->
            when (format) {
                ExportFormat.ZIP -> {
                    val used = hashSetOf<String>()
                    ZipOutputStream(stream).use { zip ->
                        for (note in notes) {
                            val base = safeFileName(note)
                            var file = "$base.md"
                            var index = 1
                            while (!used.add(file.lowercase(Locale.ROOT))) {
                                index++
                                file = "$base ($index).md"
                            }
                            zip.putNextEntry(ZipEntry(file))
                            zip.write(note.markdown().toByteArray(Charsets.UTF_8))
                            zip.closeEntry()
                        }
                    }
                }
                ExportFormat.MARKDOWN -> stream.write(renderCombinedMarkdown(notes).toByteArray(Charsets.UTF_8))
                ExportFormat.JSON -> stream.write(renderJsonExport(notes).toByteArray(Charsets.UTF_8))
            }
        }
    }

internal fun shareNoteMarkdown(context: Context, note: Note) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, note.name.ifBlank { "Untitled note" })
        putExtra(Intent.EXTRA_TEXT, note.markdown())
    }
    runCatching {
        context.startActivity(Intent.createChooser(send, "Share note"))
    }.onFailure {
        Status.show("No app available to share this note.", error = true)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportNotesSheet(
    notes: List<Note>,
    title: String = "Export notes",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingFormat by remember { mutableStateOf<ExportFormat?>(null) }
    val stamp = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val ordered = remember(notes) {
        notes.filter { !it.encrypted }
            .sortedWith(compareByDescending<Note> { it.pinned }.thenByDescending { it.modified.takeIf { m -> m > 0 } ?: it.createdAt })
    }

    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val fmt = pendingFormat ?: return@rememberLauncherForActivityResult
        pendingFormat = null
        if (uri != null && ordered.isNotEmpty()) {
            scope.launch {
                runCatching { writeExport(context, uri, ordered, fmt) }
                    .onSuccess {
                        Status.show(if (ordered.size == 1) "Exported 1 note" else "Exported ${ordered.size} notes")
                        onDismiss()
                    }
                    .onFailure { Status.show("Couldn’t export notes. Choose another location.", error = true) }
            }
        }
    }

    fun launch(format: ExportFormat) {
        if (ordered.isEmpty()) {
            Status.show("No regular notes to export.", error = true)
            return
        }
        pendingFormat = format
        val fileName = if (ordered.size == 1) {
            "${safeFileName(ordered.first())}.${format.extension}"
        } else {
            "LilacNotes-$stamp.${format.extension}"
        }
        createDoc.launch(fileName)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(
                if (ordered.isEmpty()) "No regular notes available to export. Vault notes stay encrypted on this device."
                else "${ordered.size} regular ${if (ordered.size == 1) "note" else "notes"} ready to save. Vault notes are excluded.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            ExportOptionCard(
                icon = Icons.Rounded.FolderZip,
                title = "Markdown ZIP",
                description = "One readable .md file per note, great for backups & other apps",
                enabled = ordered.isNotEmpty(),
                onClick = { launch(ExportFormat.ZIP) }
            )
            ExportOptionCard(
                icon = Icons.Rounded.Description,
                title = "Single Markdown file",
                description = "All notes combined into one .md document",
                enabled = ordered.isNotEmpty(),
                onClick = { launch(ExportFormat.MARKDOWN) }
            )
            ExportOptionCard(
                icon = Icons.Rounded.DataObject,
                title = "JSON archive",
                description = "Structured export with titles, pins, order & timestamps",
                enabled = ordered.isNotEmpty(),
                onClick = { launch(ExportFormat.JSON) }
            )
        }
    }
}

@Composable
private fun ExportOptionCard(
    icon: ImageVector,
    title: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Icon(
                    icon,
                    null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(10.dp).size(22.dp)
                )
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
