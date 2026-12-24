package com.sawaransh.lilacnotes.presentation.screens.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sawaransh.lilacnotes.presentation.screens.edit.model.EditViewModel
import com.sawaransh.lilacnotes.sync.Alternative

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Review(model: EditViewModel) {
    val other = model.alternatives.firstOrNull() ?: return
    val remaining = model.alternatives.size
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    Surface(
        onClick = { open = true },
        color = colors.primaryContainer.copy(alpha = 0.85f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Rounded.Difference, null, tint = colors.primary, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (remaining == 1) "Overlapping edit to review" else "$remaining overlapping edits to review",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onPrimaryContainer
                )
                Text(
                    "Tap to compare both versions and pick what to keep.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
            Text("Review", style = MaterialTheme.typography.labelLarge, color = colors.primary, fontWeight = FontWeight.SemiBold)
        }
    }

    if (!open) return
    val current = remember(other) { Alternative(model.noteName.value.text, model.noteDescription.value.text) }
    var draft by remember(other) { mutableStateOf(current) }
    val combined = remember(current, other) {
        val mergedTitle = current.title.ifBlank { other.title }
        val mergedBody = listOf(current.body.trimEnd(), other.body.trimEnd())
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("\n\n---\n\n")
        Alternative(mergedTitle, mergedBody)
    }

    ModalBottomSheet(
        onDismissRequest = { open = false },
        containerColor = colors.surfaceContainerLow
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                if (remaining == 1) "Resolve conflict" else "Resolve conflict ($remaining remaining)",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Both devices changed the same part of this note offline. Pick one version, keep both, or edit the result below.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { draft = current }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("Keep mine", maxLines = 1)
                }
                FilledTonalButton(onClick = { draft = other }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("Keep theirs", maxLines = 1)
                }
                FilledTonalButton(onClick = { draft = combined }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("Keep both", maxLines = 1)
                }
            }
            DiffVersionCard(
                label = "This device",
                version = current,
                other = other,
                highlightColor = Color(0xFF2F9E62).copy(alpha = 0.14f),
                selected = draft == current,
                onPick = { draft = current }
            )
            DiffVersionCard(
                label = "Other device",
                version = other,
                other = current,
                highlightColor = colors.primary.copy(alpha = 0.14f),
                selected = draft == other,
                onPick = { draft = other }
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
            Text("Final result", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.primary)
            OutlinedTextField(
                value = draft.title,
                onValueChange = { draft = draft.copy(title = it) },
                label = { Text("Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )
            OutlinedTextField(
                value = draft.body,
                onValueChange = { draft = draft.copy(body = it) },
                label = { Text("Note") },
                minLines = 4,
                maxLines = 10,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { open = false }, modifier = Modifier.weight(1f)) {
                    Text("Later")
                }
                Button(onClick = { model.resolve(draft, current); open = false }, modifier = Modifier.weight(1f)) {
                    Text("Save resolution")
                }
            }
        }
    }
}

@Composable
private fun DiffVersionCard(
    label: String,
    version: Alternative,
    other: Alternative,
    highlightColor: Color,
    selected: Boolean,
    onPick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val otherLines = remember(other.body) { other.body.replace("\r\n", "\n").split('\n').toSet() }
    val lines = remember(version.body) { version.body.replace("\r\n", "\n").split('\n') }

    Surface(
        onClick = onPick,
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (selected) Modifier.border(1.8.dp, colors.primary, RoundedCornerShape(16.dp))
                else Modifier
            )
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = colors.primary, modifier = Modifier.weight(1f))
                if (selected) Text("Selected", style = MaterialTheme.typography.labelSmall, color = colors.primary)
            }
            if (version.title.isNotBlank()) {
                Text(
                    version.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = if (version.title != other.title) Modifier.background(highlightColor, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp) else Modifier
                )
            }
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    lines.forEach { line ->
                        val differs = line.isNotEmpty() && line !in otherLines
                        Text(
                            line.ifEmpty { " " },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (differs) Modifier.background(highlightColor, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp)
                                    else Modifier.padding(horizontal = 4.dp)
                                )
                        )
                    }
                }
            }
        }
    }
}
