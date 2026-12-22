package com.sawaransh.lilacnotes.presentation.screens.edit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sawaransh.lilacnotes.presentation.screens.edit.model.EditViewModel
import com.sawaransh.lilacnotes.sync.Alternative

@Composable
internal fun Review(model: EditViewModel) {
    val other = model.alternatives.firstOrNull() ?: return
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Text("Review conflicting edits · ${model.alternatives.size}")
    }
    if (!open) return
    val current = remember { Alternative(model.noteName.value.text, model.noteDescription.value.text) }
    var draft by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Review edits") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Both devices edited the same text. Choose a version or combine them below.")
                for ((label, version) in listOf("Keep current" to current,"Use other edit" to other)) {
                    TextButton(onClick = { draft = version }) { Text(label) }
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(version.title + "\n" + version.body) }
                }
                OutlinedTextField(value = draft.title, onValueChange = { draft = draft.copy(title = it) }, label = { Text("Final title") })
                OutlinedTextField(value = draft.body, onValueChange = { draft = draft.copy(body = it) }, label = { Text("Final note") })
            }
        },
        confirmButton = { TextButton(onClick = { model.resolve(draft,current); open = false }) { Text("Save resolution") } },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Later") } }
    )
}
