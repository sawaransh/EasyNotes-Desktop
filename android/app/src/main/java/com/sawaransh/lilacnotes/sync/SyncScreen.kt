package com.sawaransh.lilacnotes.sync

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.sawaransh.lilacnotes.presentation.screens.settings.settings.shapeManager
import com.sawaransh.lilacnotes.presentation.screens.settings.widgets.ActionType
import com.sawaransh.lilacnotes.presentation.screens.settings.widgets.SettingsBox
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.sawaransh.lilacnotes.presentation.screens.settings.SettingsScaffold
import com.sawaransh.lilacnotes.presentation.screens.settings.model.SettingsViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SyncModel @Inject constructor(val service: DesktopSync) : ViewModel()

@Composable
fun AutoSync(model: SyncModel = hiltViewModel()) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as com.sawaransh.lilacnotes.App
    LaunchedEffect(lifecycle) {
        model.service.watchNetwork()
        app.notes.instance().refreshReviews()
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Check immediately on every return to the library, and keep polling smoothly.
            while (true) {
                try { if (!BackgroundSync.editing) model.service.sync() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* StateFlow surfaces the error cleanly on the status pill. */ }
                delay(12000)
            }
        }
    }
}

@Composable
fun SyncScreen(settings: SettingsViewModel, nav: NavController, model: SyncModel = hiltViewModel()) {
    val service = model.service
    val scope = rememberCoroutineScope()
    var paired by remember { mutableStateOf(service.current()) }
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { code = it }
    }
    val proposed = remember(code) { runCatching { Pairing(code.trim()) }.getOrNull() }
    val candidate = proposed?.address
    var verified by remember(code) { mutableStateOf(false) }
    val window = (androidx.compose.ui.platform.LocalContext.current as? android.app.Activity)?.window
    DisposableEffect(window) {
        val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
        val wasSecure = window?.attributes?.flags?.and(flag) != 0
        window?.addFlags(flag)
        onDispose { if (!wasSecure && !settings.settings.value.screenProtection) window?.clearFlags(flag) }
    }
    val cloud = remember(paired) { service.cloudEnabled() }
    val gdrive = remember(paired) { service.gdriveEnabled() }
    val address = remember(paired) { runCatching { Pairing(paired).address }.getOrNull() }
    val syncState by service.state.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    var gdriveClientId by remember { mutableStateOf("") }
    LaunchedEffect(syncState) {
        if (syncState is SyncState.Synced) paired = service.current()
    }
    val radius = settings.settings.value.cornerRadius
    val colors = MaterialTheme.colorScheme
    SettingsScaffold(settings, "Sync", { nav.navigateUp() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (address != null) {
                val isError = syncState is SyncState.Error
                val isBusy = syncState is SyncState.Syncing
                val statusLabel = when (val st = syncState) {
                    is SyncState.Syncing -> "Syncing notes…"
                    is SyncState.Error -> st.message
                    is SyncState.Synced -> "Up to date"
                    else -> when {
                        gdrive -> "Google Drive connected"
                        cloud -> "Private relay connected"
                        else -> "Local Wi-Fi paired"
                    }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                    shape = shapeManager(isBoth = true, radius = radius),
                    color = if (isError) colors.errorContainer.copy(alpha = 0.7f) else colors.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            Modifier.size(10.dp).background(
                                when {
                                    isError -> colors.error
                                    isBusy -> colors.primary
                                    else -> Color(0xFF2F9E62)
                                },
                                CircleShape
                            )
                        )
                        Column(Modifier.weight(1f)) {
                            Text(statusLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                (when {
                                    gdrive -> "Google Drive · "
                                    cloud -> "Private relay · "
                                    else -> "Wi-Fi · "
                                }) + address,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            if (!gdrive) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                    shape = shapeManager(isBoth = true, radius = radius),
                    color = colors.surfaceContainerHigh
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Google Drive sync", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Sign in with Google to sync seamlessly across Mac and Android using your private Drive app folder. Works on any network even when your Mac is off.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        if (!GoogleDriveAuth.hasDefaultClient()) {
                            OutlinedTextField(
                                value = gdriveClientId,
                                onValueChange = { gdriveClientId = it },
                                label = { Text("Android OAuth Client ID") },
                                placeholder = { Text("xxxx.apps.googleusercontent.com") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy && (GoogleDriveAuth.hasDefaultClient() || gdriveClientId.isNotBlank()),
                            onClick = {
                                if (!GoogleDriveAuth.startSignIn(context, gdriveClientId)) {
                                    com.sawaransh.lilacnotes.presentation.Status.show("Enter a Google OAuth Client ID first.", error = true)
                                }
                            }
                        ) { Text("Sign in with Google") }
                    }
                }
            }
            SettingsBox(
                radius = shapeManager(isFirst = true, radius = radius),
                title = address?.let { "Paired with $it" } ?: "Connect a computer",
                description = "On your computer, open Settings → Device sync. Choose cloud sync to use any internet connection.",
                icon = Icons.Rounded.Computer,
                actionType = ActionType.TEXT
            )
            SettingsBox(
                radius = shapeManager(isLast = true, radius = radius),
                title = "Scan QR code",
                description = "Use the private code shown on your computer",
                icon = Icons.Rounded.QrCodeScanner,
                actionType = ActionType.CUSTOM,
                customAction = { close ->
                    LaunchedEffect(Unit) {
                        if (!busy) scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setBeepEnabled(false).setPrompt("Scan the Lilac Notes QR code").setOrientationLocked(false))
                        close()
                    }
                }
            )
            Spacer(Modifier.height(18.dp))
            TextField(
                value = code, onValueChange = { code = it }, singleLine = true,
                enabled = !busy, label = { Text("Pairing code") },
                placeholder = { Text("Or paste a code here") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                shape = shapeManager(isBoth = true, radius = radius),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceContainer,
                    unfocusedContainerColor = colors.surfaceContainer,
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent
                )
            )
            Spacer(Modifier.height(12.dp))
            Text("Sync shares regular notes and deletions. Vault entries stay on this device. Moving a shared note to the vault leaves a copy in desktop Trash.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            if (proposed != null) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Verify $candidate", style = MaterialTheme.typography.titleMedium)
                        Text(proposed.verification, style = MaterialTheme.typography.headlineLarge, color = colors.primary)
                        Text("Compare with your other device. Only pair with a library you trust. This merges regular notes.")
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(verified, { verified = it })
                            Text("The six digits match")
                        }
                    }
                }
            }
            if (service.needsPairing()) Text("Android can’t open the saved pairing. Scan the code again.", color = colors.error)
            if (code.isNotBlank() && candidate == null) Text("Invalid pairing code")
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(modifier = Modifier.weight(1f).height(48.dp), enabled = !busy && ((candidate != null && verified) || (code.isBlank() && address != null)), onClick = {
                    busy = true
                    message = "Syncing…"
                    scope.launch {
                        try {
                            service.sync(code.trim().ifEmpty { null })
                            paired = service.current()
                            code = ""
                            message = ""
                            com.sawaransh.lilacnotes.presentation.Status.show("Notes synced")
                        } catch (e: CancellationException) { throw e }
                        catch (e: LibraryTooLarge) {
                            message = e.message.orEmpty()
                        }
                        catch (_: Exception) {
                            message = ""
                            com.sawaransh.lilacnotes.presentation.Status.show("Sync failed. Check your connection and pairing code, then retry.", error = true)
                        } finally { busy = false }
                    }
                }) { Text(if (candidate != null) "Pair and sync" else "Sync now") }
                if (paired.isNotEmpty()) TextButton(enabled = !busy, onClick = {
                    scope.launch { service.forget(); paired = service.current(); code = ""; message = ""; com.sawaransh.lilacnotes.presentation.Status.show("Disconnected") }
                }) { Text("Disconnect") }
            }
            if (message.isNotBlank()) Text(message, color = colors.primary, modifier = Modifier.padding(12.dp))
            if (cloud && service.lastSync()>0) Text("Last synced " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(service.lastSync())),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            Text(if(cloud) "Pull down on the notes list to sync now. Cloud sync also runs after saves and in the background. Your computer can be off. Android may delay background checks."
                else "Local sync uses the same Wi-Fi and an open Mac app. If a paired Mac changes address, Android looks for its Bonjour service and checks its saved certificate.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
    }
}
