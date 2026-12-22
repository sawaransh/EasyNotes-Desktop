package com.sawaransh.lilacnotes.presentation.screens.settings.settings

import android.content.SharedPreferences
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sawaransh.lilacnotes.sync.MarkdownFiles
import kotlinx.coroutines.launch

@Composable internal fun MarkdownFolder() {
    val context = LocalContext.current
    val prefs = remember { MarkdownFiles.preferences(context) }
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(prefs.contains("folder")) }
    var status by remember { mutableStateOf(prefs.getString("status","")) }
    DisposableEffect(prefs) {
        val observer = SharedPreferences.OnSharedPreferenceChangeListener { _,_ ->
            enabled = prefs.contains("folder")
            status = prefs.getString("status","")
        }
        prefs.registerOnSharedPreferenceChangeListener(observer)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(observer) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            runCatching { MarkdownFiles.choose(context,tree) }.onFailure { status = "Choose a writable folder." }
        }
    }
    Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Markdown folder",style = MaterialTheme.typography.titleMedium)
        Text("Keep plain .md files for regular notes in a Lilac Notes subfolder. Files are unencrypted and follow deletions. Vault notes and image files are excluded. Outside edits stay in the folder.",style = MaterialTheme.typography.bodyMedium)
        if (!status.isNullOrEmpty()) Text(status.orEmpty(),color = MaterialTheme.colorScheme.primary)
        if (enabled) {
            OutlinedButton(onClick = { MarkdownFiles.enqueue(context) }) { Text("Refresh files") }
            TextButton(onClick = { scope.launch { MarkdownFiles.choose(context,null); enabled = false; status = "" } }) {
                Text("Stop and keep files")
            }
        } else Button(onClick = { picker.launch(null) }) { Text("Choose folder") }
    }
}
