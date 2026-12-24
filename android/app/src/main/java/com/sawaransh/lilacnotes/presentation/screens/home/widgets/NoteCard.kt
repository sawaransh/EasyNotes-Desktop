package com.sawaransh.lilacnotes.presentation.screens.home.widgets

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sawaransh.lilacnotes.R
import com.sawaransh.lilacnotes.domain.model.Note
import com.sawaransh.lilacnotes.presentation.components.markdown.MarkdownText
import com.sawaransh.lilacnotes.presentation.screens.settings.model.SettingsViewModel
import com.sawaransh.lilacnotes.presentation.theme.FontUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val taskLineRegex = Regex("""(?m)^\s*(?:[-+*]\s+)?\[([ xX])\](?:\s|$)""")

private fun relativeTime(ts: Long): String {
    if (ts <= 0L) return ""
    val diff = (System.currentTimeMillis() - ts).coerceAtLeast(0L)
    val mins = diff / 60_000L
    if (mins < 1L) return "Just now"
    if (mins < 60L) return "${mins}m"
    val hours = mins / 60L
    if (hours < 24L) return "${hours}h"
    val days = hours / 24L
    if (days < 7L) return "${days}d"
    return SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(ts))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteCard(
    settingsViewModel: SettingsViewModel,
    containerColor: Color,
    note: Note,
    drag: Modifier? = null,
    isBorderEnabled: Boolean,
    shape: RoundedCornerShape,
    onShortClick: () -> Unit,
    onLongClick: () -> Unit,
    onNoteUpdate: (Note) -> Unit
) {
    val borderModifier = if (isBorderEnabled) {
        Modifier.border(
            width = 1.8.dp,
            color = MaterialTheme.colorScheme.primary,
            shape = shape
        )
    } else if (containerColor == Color.Black) {
        Modifier.border(
            width = 1.5.dp,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shape = shape
        )
    } else {
        Modifier.border(
            width = 1.dp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
            shape = shape
        )
    }
    val tasks = remember(note.description) {
        val matches = taskLineRegex.findAll(note.description).toList()
        if (matches.isEmpty()) null else matches.count { it.groupValues[1] != " " } to matches.size
    }
    val timestamp = remember(note.modified, note.createdAt) {
        relativeTime(note.modified.takeIf { it > 0L } ?: note.createdAt)
    }
    val pendingReview = !note.encrypted && note.id in com.sawaransh.lilacnotes.sync.reviewIds.collectAsState().value
    val maxDescHeight = dimensionResource(R.dimen.max_description_height)

    Box(
        modifier = (drag ?: Modifier)
            .padding(bottom = 12.dp)
            .clip(shape)
            .background(containerColor)
            .combinedClickable(
                onClick = { onShortClick() },
                onLongClick = if (drag == null) onLongClick else null
            )
            .then(borderModifier)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(15.dp, 13.dp, 15.dp, 11.dp)
        ) {
            if (pendingReview || note.pinned || tasks != null) {
                Row(
                    modifier = Modifier.padding(bottom = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (pendingReview) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(
                                "Review edits",
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (note.pinned) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)) {
                            Icon(
                                Icons.Rounded.PushPin,
                                "Pinned",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(4.dp).size(12.dp)
                            )
                        }
                    }
                    if (tasks != null) {
                        val (done, total) = tasks
                        val allDone = done == total
                        Surface(
                            shape = CircleShape,
                            color = if (allDone) Color(0xFF2F9E62).copy(alpha = 0.16f)
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    if (allDone) Icons.Rounded.TaskAlt else Icons.Rounded.CheckBox,
                                    null,
                                    tint = if (allDone) Color(0xFF247A4C) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    "$done/$total",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (allDone) Color(0xFF247A4C) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            if (note.name.isNotBlank()) {
                MarkdownText(
                    isPreview = true,
                    isEnabled = settingsViewModel.settings.value.isMarkdownEnabled,
                    markdown = note.name.replaceFirstChar { it.uppercase() },
                    modifier = Modifier
                        .heightIn(max = dimensionResource(R.dimen.max_name_height))
                        .then(
                            if (note.description.isNotBlank() && !settingsViewModel.settings.value.showOnlyTitle) {
                                Modifier.padding(bottom = 7.dp)
                            } else {
                                Modifier
                            }
                        ),
                    weight = FontWeight.Bold,
                    spacing = 0.dp,
                    onContentChange = { onNoteUpdate(note.copy(name = it)) },
                    fontSize = FontUtils.getTitleFontSize(settingsViewModel),
                    radius = settingsViewModel.settings.value.cornerRadius,
                    settingsViewModel = settingsViewModel
                )
            }
            if (note.description.isNotBlank() && !settingsViewModel.settings.value.showOnlyTitle) {
                Box(modifier = Modifier.fillMaxWidth().heightIn(max = maxDescHeight)) {
                    MarkdownText(
                        isPreview = true,
                        markdown = note.description,
                        isEnabled = settingsViewModel.settings.value.isMarkdownEnabled,
                        spacing = 0.dp,
                        modifier = Modifier.heightIn(max = maxDescHeight),
                        onContentChange = { onNoteUpdate(note.copy(description = it)) },
                        fontSize = FontUtils.getBodyFontSize(settingsViewModel),
                        radius = settingsViewModel.settings.value.cornerRadius,
                        settingsViewModel = settingsViewModel
                    )
                    if (note.description.length > 180 || note.description.count { it == '\n' } >= 6) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(26.dp)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, containerColor)
                                    )
                                )
                        )
                    }
                }
            }
            if (tasks != null || timestamp.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (tasks != null) {
                        val (done, total) = tasks
                        val progress = if (total > 0) done.toFloat() / total.toFloat() else 0f
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.5.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progress)
                                    .height(3.5.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    if (timestamp.isNotEmpty()) {
                        Text(
                            timestamp,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }
    }
}
