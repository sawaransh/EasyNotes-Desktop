package com.sawaransh.lilacnotes.presentation.screens.settings.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.sawaransh.lilacnotes.*
import com.sawaransh.lilacnotes.R
import com.sawaransh.lilacnotes.core.constant.ConnectionConst
import com.sawaransh.lilacnotes.presentation.Status
import com.sawaransh.lilacnotes.presentation.screens.settings.SettingsScaffold
import com.sawaransh.lilacnotes.presentation.screens.settings.model.SettingsViewModel
import com.sawaransh.lilacnotes.sync.*
import kotlinx.coroutines.launch

@Composable private fun Heading(value: String) {
    Text(value,Modifier.padding(top=18.dp,bottom=8.dp,start=12.dp),color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.titleSmall)
}

@Composable private fun Link(label: String, url: String) {
    val ctx = LocalContext.current
    FilledTonalButton({
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) }
            .onFailure { Status.show("No app available to open this link.",true) }
    },Modifier.fillMaxWidth()) {
        Text(label,Modifier.weight(1f))
        Icon(Icons.Rounded.OpenInNew,null)
    }
}

@Composable fun AboutScreen(navController: NavController, settingsViewModel: SettingsViewModel) {
    SettingsScaffold(settingsViewModel,"About",{ navController.navigateUp() }) {
        LazyColumn(contentPadding=PaddingValues(bottom=32.dp)) {
            item {
                Text("Lilac Notes " + BuildConfig.VERSION_NAME.substringBefore('-') + " · Android",Modifier.padding(12.dp))
                Heading("What’s new in this version")
                Text("Removed the legacy relay completely, added a guided self-hosted/Wi-Fi sync setup with side-by-side diff conflict resolution, redesigned the Mac app to match Android with zero jitter, and improved update error reporting.",Modifier.padding(horizontal=12.dp))
                Heading("GitHub updates")
                Card { UpdateSettings() }
                Link("View release on GitHub",ConnectionConst.GITHUB_SOURCE_CODE + "/releases/latest")
                Link("Open-source notices",ConnectionConst.GITHUB_SOURCE_CODE + "/blob/main/NOTICE.md")
            }
        }
    }
}

@Composable fun SupportScreen(nav: NavController, model: SettingsViewModel) {
    val ctx = LocalContext.current
    val id = "mittal.sawaransh@okicici"
    SettingsScaffold(model,"Support Lilac Notes",{ nav.navigateUp() }) {
        LazyColumn(contentPadding=PaddingValues(bottom=32.dp)) {
            item {
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Text("Your support helps keep Lilac Notes free.")
                        Link("Donate with UPI","upi://pay?pa=$id&pn=Sawaransh%20Mittal&aid=uGICAgKCEl92rQQ")
                        Text("Choose any amount in your UPI app. Verify the recipient is Sawaransh Mittal.",style=MaterialTheme.typography.bodyMedium)
                        Image(painterResource(R.drawable.support_qr),"UPI code for Sawaransh Mittal",Modifier.size(200.dp))
                        Text(id)
                        TextButton({
                            ctx.getSystemService(android.content.ClipboardManager::class.java)
                                .setPrimaryClip(android.content.ClipData.newPlainText("UPI ID",id))
                            Status.show("UPI ID copied")
                        }) { Text("Copy UPI ID") }
                    }
                }
                Link("Buy Me a Coffee","https://buymeacoffee.com/sawaransh")
                Heading("Other ways to help")
                Link("Star the project on GitHub",ConnectionConst.GITHUB_SOURCE_CODE)
                Link("Share feedback",ConnectionConst.GITHUB_FEATURE_REQUEST)
            }
        }
    }
}

@Composable fun TrashScreen(nav: NavController, model: SettingsViewModel) {
    val app = LocalContext.current.applicationContext as App
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<Deleted>?>(null) }
    LaunchedEffect(Unit) { entries = app.notes.instance().bin() }
    SettingsScaffold(model,"Trash",{ nav.navigateUp() }) {
        LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=32.dp)) {
            item { Text("Deleted notes stay on this device for 30 days. Restored regular notes sync with paired devices.",Modifier.padding(12.dp)) }
            if (entries?.isEmpty()==true) item { Text("Trash is empty.",Modifier.padding(12.dp)) }
            items(entries.orEmpty(),key={it.id}) { row ->
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(row.title.ifBlank { "Untitled" },style=MaterialTheme.typography.titleMedium,maxLines=2)
                        if(row.body.isNotBlank()) Text(row.body,maxLines=3)
                        Text("Expires " + java.text.DateFormat.getDateInstance().format(java.util.Date(row.until)),style=MaterialTheme.typography.labelMedium)
                        TextButton({ scope.launch {
                            entries = app.notes.instance().bin(row.id)
                            BackgroundSync.soon(app)
                            com.sawaransh.lilacnotes.widget.NotesWidget.refresh(app)
                        } }) { Text("Restore") }
                    }
                }
            }
        }
    }
}
