package com.sawaransh.lilacnotes.presentation.screens.home.widgets

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sawaransh.lilacnotes.R
import com.sawaransh.lilacnotes.domain.model.Note
import com.sawaransh.lilacnotes.presentation.components.markdown.MarkdownText
import com.sawaransh.lilacnotes.presentation.screens.settings.model.SettingsViewModel
import com.sawaransh.lilacnotes.presentation.theme.FontUtils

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
            width = 1.5.dp,
            color = MaterialTheme.colorScheme.primary,
            shape = shape
        )
    } else {
        if (containerColor != Color.Black) Modifier else
            Modifier.border(
                width = 1.5.dp,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = shape
            )
    }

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
            modifier = Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 12.dp)
        ) {
            if (!note.encrypted && note.id in com.sawaransh.lilacnotes.sync.reviewIds.collectAsState().value) {
                androidx.compose.material3.Text("Review edits", color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 6.dp))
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
                                Modifier.padding(bottom = 9.dp)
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
                MarkdownText(
                    isPreview = true,
                    markdown = note.description,
                    isEnabled = settingsViewModel.settings.value.isMarkdownEnabled,
                    spacing = 0.dp,
                    modifier = Modifier
                        .heightIn(max = dimensionResource(R.dimen.max_description_height)),
                    onContentChange = { onNoteUpdate(note.copy(description = it)) },
                    fontSize = FontUtils.getBodyFontSize(settingsViewModel),
                    radius = settingsViewModel.settings.value.cornerRadius,
                    settingsViewModel = settingsViewModel
                )
            }
        }
    }
}
