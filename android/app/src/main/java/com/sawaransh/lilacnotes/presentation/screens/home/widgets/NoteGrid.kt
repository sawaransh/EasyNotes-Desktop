package com.sawaransh.lilacnotes.presentation.screens.home.widgets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sawaransh.lilacnotes.R
import com.sawaransh.lilacnotes.domain.model.Note
import com.sawaransh.lilacnotes.presentation.components.getNoteEnterAnimation
import com.sawaransh.lilacnotes.presentation.components.getNoteExitAnimation
import com.sawaransh.lilacnotes.presentation.screens.settings.model.SettingsViewModel

@Composable
fun NotesGrid(
    settingsViewModel: SettingsViewModel,
    containerColor: Color,
    onNoteClicked: (Int) -> Unit,
    shape : RoundedCornerShape,
    notes: List<Note>,
    reorder: ((Int, Int) -> Unit)? = null,
    onNoteUpdate: (Note) -> Unit,
    selectedNotes: MutableList<Note>,
    viewMode: Boolean,
    isDeleteClicked: Boolean,
    animationFinished: (Int) -> Unit
) {
    val targets = remember { com.sawaransh.lilacnotes.presentation.components.DropTargets() }
    val (pinnedNotes, otherNotes) = remember(notes) { notes.partition { it.pinned } }

    @Composable
    fun Note(note: Note, index: Int) {
        val isAnimationVisible = rememberTransitionState()
        AnimatedVisibility(
            visibleState = isAnimationVisible,
            enter = getNoteEnterAnimation(),
            exit = getNoteExitAnimation(if (index % 2 == 0) -1 else 1)
        ) {
            NoteCard(
                settingsViewModel = settingsViewModel,
                containerColor = when {
                    containerColor == Color.Black -> containerColor
                    note.pinned -> MaterialTheme.colorScheme.secondaryContainer
                    note.description.contains("[ ]") -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> containerColor
                },
                note = note,
                drag = reorder?.let { targets.row(note.id, it) },
                shape = shape,
                isBorderEnabled = selectedNotes.contains(note),
                onShortClick = { handleShortClick(selectedNotes, note, onNoteClicked) },
                onNoteUpdate = onNoteUpdate,
                onLongClick = { handleLongClick(selectedNotes, note) }
            )
            if (isDeleteClicked && selectedNotes.contains(note)) {
                isAnimationVisible.targetState = false
            }
        }
        handleDeleteAnimation(selectedNotes, note, isAnimationVisible, animationFinished)
    }

    LazyVerticalStaggeredGrid(
        columns = when(viewMode) {
            true -> StaggeredGridCells.Fixed(2)
            false -> StaggeredGridCells.Fixed(1)
        },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 92.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = {
            if (pinnedNotes.isNotEmpty()) {
                item(span = StaggeredGridItemSpan.FullLine) {
                    Text(
                        modifier = Modifier.padding(bottom = 16.dp),
                        text = stringResource(id = R.string.pinned).uppercase(),
                        style = TextStyle(fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                    )
                }
                itemsIndexed(pinnedNotes, key = { _, item -> item.id }) { index, note ->
                    Note(note, index)
                }
                if (otherNotes.isNotEmpty()) {
                    item(span = StaggeredGridItemSpan.FullLine) {
                        Text(
                            modifier = Modifier.padding(vertical = 16.dp),
                            text = stringResource(id = R.string.others).uppercase(),
                            style = TextStyle(fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                        )
                    }
                }
            }
            itemsIndexed(otherNotes, key = { _, item -> item.id }) { index, note ->
                Note(note, index)
            }
        },
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}


@Composable
private fun rememberTransitionState(): MutableTransitionState<Boolean> {
    return remember { MutableTransitionState(false).apply { targetState = true } }
}

private fun handleShortClick(
    selectedNotes: MutableList<Note>,
    note: Note,
    onNoteClicked: (Int) -> Unit
) {
    if (selectedNotes.isNotEmpty()) {
        if (selectedNotes.contains(note)) {
            selectedNotes.remove(note)
        } else {
            selectedNotes.add(note)
        }
    } else {
        onNoteClicked(note.id)
    }
}

private fun handleLongClick(selectedNotes: MutableList<Note>, note: Note) {
    if (!selectedNotes.contains(note)) {
        selectedNotes.add(note)
    }
}

private fun handleDeleteAnimation(
    selectedNotes: MutableList<Note>,
    note: Note,
    isAnimationVisible: MutableTransitionState<Boolean>,
    animationFinished: (Int) -> Unit
) {
    if (!isAnimationVisible.targetState && !isAnimationVisible.currentState && selectedNotes.contains(note)) {
        selectedNotes.remove(note)
        isAnimationVisible.targetState = true
        animationFinished(note.id)
    }
}
