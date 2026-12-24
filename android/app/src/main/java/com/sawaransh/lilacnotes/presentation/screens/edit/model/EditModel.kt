package com.sawaransh.lilacnotes.presentation.screens.edit.model

import androidx.compose.runtime.State
import com.sawaransh.lilacnotes.sync.refreshReviews
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sawaransh.lilacnotes.domain.model.Note
import com.sawaransh.lilacnotes.domain.usecase.NoteUseCase
import com.sawaransh.lilacnotes.presentation.components.DecryptionResult
import com.sawaransh.lilacnotes.presentation.components.EncryptionHelper
import com.sawaransh.lilacnotes.presentation.screens.edit.components.UndoRedoState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CoroutineScope
import javax.inject.Inject
import androidx.room.withTransaction
import com.sawaransh.lilacnotes.sync.*
import com.sawaransh.lilacnotes.presentation.Status
import com.sawaransh.lilacnotes.widget.NotesWidget
import com.sawaransh.lilacnotes.App

@HiltViewModel
class EditViewModel @Inject constructor(
    private val noteUseCase: NoteUseCase,
    private val applicationScope: CoroutineScope,
    private val application: android.app.Application,
    private val encryption: EncryptionHelper
) : ViewModel() {
    private val _noteName = mutableStateOf(TextFieldValue())
    val noteName: State<TextFieldValue> get() = _noteName

    private val _isDescriptionInFocus = mutableStateOf(false)
    val isDescriptionInFocus: State<Boolean> get() = _isDescriptionInFocus

    private val _isEncrypted = mutableStateOf(false)
    val isEncrypted: State<Boolean> get() = _isEncrypted

    private val _noteDescription = mutableStateOf(TextFieldValue())
    val noteDescription: State<TextFieldValue> get() = _noteDescription

    private val _noteId = mutableIntStateOf(0)
    val noteId: State<Int> get() = _noteId

    private val _noteCreatedTime = mutableLongStateOf(System.currentTimeMillis())
    val noteCreatedTime: State<Long> get() = _noteCreatedTime

    private val _isNoteInfoVisible = mutableStateOf(false)
    val isNoteInfoVisible: State<Boolean> get() = _isNoteInfoVisible

    private val _isEditMenuVisible = mutableStateOf(false)
    val isEditMenuVisible: State<Boolean> get() = _isEditMenuVisible

    private val _isPinned = mutableStateOf(false)
    val isPinned: State<Boolean> get() = _isPinned

    private val undoRedoState = UndoRedoState()

    internal var alternatives by mutableStateOf(emptyList<Alternative>())
        private set

    internal fun resolve(draft: Alternative, original: Alternative) {
        val id = noteId.value
        val expected = alternatives
        val db = (application as App).notes.instance()
        applicationScope.launch {
            saves.withLock {
                val ok = db.withTransaction {
                    val sql = db.openHelper.writableDatabase
                    sql.prepareReviews()
                    val note = db.noteDao().widgetNote(id) ?: return@withTransaction false
                    if (Alternative(note.name,note.description) != original || sql.reviews(id) != expected || expected.isEmpty()) return@withTransaction false
                    db.noteDao().edit(id, draft.title, draft.body, isPinned.value, false, System.currentTimeMillis())
                    sql.reviews(id, expected.drop(1))
                    true
                }
                if (ok) {
                    updateNoteName(TextFieldValue(draft.title))
                    updateNoteDescription(TextFieldValue(draft.body))
                    alternatives = expected.drop(1)
                    db.refreshReviews()
                    BackgroundSync.soon(application)
                    NotesWidget.refresh(application)
                    Status.show("Edits resolved")
                } else Status.show("Note changed. Open it again to review.", true)
            }
        }
    }

    private val saves = Mutex()
    private var deleted = false

    fun saveNote() {
        if (deleted || (noteName.value.text.isEmpty() && noteDescription.value.text.isBlank())) return
        val draft = Note(
            name = noteName.value.text,
            description = noteDescription.value.text,
            pinned = isPinned.value,
            encrypted = isEncrypted.value,
            createdAt = noteCreatedTime.value
        )
        // Navigation may clear the editor before Room finishes. Serialize overlapping stops
        // and use the insert result even if a sync or another editor adds a note meanwhile.
        applicationScope.launch {
            saves.withLock {
                if (deleted) return@withLock
                val id = noteUseCase.addNote(draft.copy(id = noteId.value))
                if (noteId.value == 0 && id > 0) updateNoteId(id)
            }
        }
    }

    fun deleteNote(id: Int) {
        deleted = true
        noteUseCase.deleteNoteById(id)
    }

    private fun syncNote(note: Note) {
        if (note.encrypted) {
            val (name, nameStatus) = encryption.decrypt(note.name)
            val (description, descriptionStatus) = encryption.decrypt(note.description)
            if (nameStatus == DecryptionResult.SUCCESS && descriptionStatus == DecryptionResult.SUCCESS) {
                val safeName = name.orEmpty()
                val safeDesc = description.orEmpty()
                updateNoteName(TextFieldValue(safeName, selection = TextRange(safeName.length)))
                updateNoteDescription(TextFieldValue(safeDesc, selection = TextRange(safeDesc.length)))
            }
        } else {
            updateNoteName(TextFieldValue(note.name, selection = TextRange(note.name.length)))
            updateNoteDescription(TextFieldValue(note.description, selection = TextRange(note.description.length)))
        }
        updateNoteCreatedTime(note.createdAt)
        updateNoteId(note.id)
        updateNotePin(note.pinned)
        updateIsEncrypted(note.encrypted)
    }

    fun setupNoteData(id : Int = noteId.value) {
        if (id != 0) {
            viewModelScope.launch {
                noteUseCase.getNoteById(id).collectLatest { note ->
                    if (note != null) {
                        if (!note.encrypted) alternatives = (application as App).notes.instance().pending(id)
                        syncNote(note)
                    }
                }
            }
        }
    }

    fun toggleEditMenuVisibility(value: Boolean) {
        _isEditMenuVisible.value = value
    }

    fun toggleNoteInfoVisibility(value: Boolean) {
        _isNoteInfoVisible.value = value
    }

    fun toggleIsDescriptionInFocus(value: Boolean) {
        _isDescriptionInFocus.value = value
    }

    fun toggleNotePin(value: Boolean) {
        _isPinned.value = value
        if (noteId.value != 0) saveNote()
    }

    fun updateNoteName(newName: TextFieldValue) {
        _noteName.value = newName
        undoRedoState.onInput(newName)
    }

    fun updateIsEncrypted(value: Boolean) {
        _isEncrypted.value = value
    }

    fun updateNoteDescription(newDescription: TextFieldValue) {
        _noteDescription.value = newDescription
        undoRedoState.onInput(newDescription)
    }

    private fun updateNoteCreatedTime(newTime: Long) {
        _noteCreatedTime.longValue = newTime
    }

    private fun updateNotePin(pinned: Boolean) {
        _isPinned.value = pinned
    }

    fun updateNoteId(newId: Int) {
        _noteId.intValue = newId
    }

    fun undo() {
        undoRedoState.undo()
        _noteDescription.value = undoRedoState.input
    }

    fun redo() {
        undoRedoState.redo()
        _noteDescription.value = undoRedoState.input
    }

    private fun isSelectorAtStartOfNonEmptyLine(): Boolean {
        val text = _noteDescription.value.text
        val selectionStart = _noteDescription.value.selection.start

        if (selectionStart == 0) {
            return true
        }
        return text[selectionStart - 1] == '\n'
    }


    private fun getIntRangeForCurrentLine(): IntRange {
        val text = _noteDescription.value.text
        val selectionStart = _noteDescription.value.selection.start
        val selectionEnd = _noteDescription.value.selection.end
        var lineStart = selectionStart
        var lineEnd = selectionEnd

        while (lineStart > 0 && text[lineStart - 1] != '\n') {
            lineStart--
        }

        while (lineEnd < text.length && text[lineEnd] != '\n') {
            lineEnd++
        }
        return IntRange(lineStart, lineEnd - 1);
    }

    fun insertText(insertText: String, offset: Int = 1, newLine: Boolean = true) {
        val currentText = _noteDescription.value.text
        val resultSelectionIndex: Int
        val rangeOfCurrentLine = getIntRangeForCurrentLine()
        val updatedText = if (!rangeOfCurrentLine.isEmpty()) {
            val currentLineContents = currentText.substring(rangeOfCurrentLine)
            val newLine = if (isSelectorAtStartOfNonEmptyLine()) {
                insertText + currentLineContents
            } else {
                if (newLine) {
                    currentLineContents + "\n" + insertText
                } else {
                    currentLineContents + insertText
                }
            }
            resultSelectionIndex = rangeOfCurrentLine.first + newLine.length - 1
            currentText.replaceRange(rangeOfCurrentLine, newLine)
        } else {
            resultSelectionIndex = (currentText + insertText).length
            currentText + insertText
        }

        _noteDescription.value = TextFieldValue(
            text = updatedText,
            selection = TextRange(resultSelectionIndex + offset)
        )
    }
}