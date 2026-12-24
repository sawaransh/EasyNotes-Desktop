package com.sawaransh.lilacnotes.presentation.screens.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Search
import com.sawaransh.lilacnotes.presentation.screens.edit.ExportFormatSheet
import com.sawaransh.lilacnotes.presentation.screens.edit.rememberNoteExporter
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.foundation.background
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.sawaransh.lilacnotes.R
import com.sawaransh.lilacnotes.domain.model.Note
import com.sawaransh.lilacnotes.presentation.components.CloseButton
import com.sawaransh.lilacnotes.presentation.components.DeleteButton
import com.sawaransh.lilacnotes.presentation.components.NotesButton
import com.sawaransh.lilacnotes.presentation.components.material.MaterialScaffold
import com.sawaransh.lilacnotes.presentation.components.material.MaterialButton
import com.sawaransh.lilacnotes.presentation.components.PinButton
import com.sawaransh.lilacnotes.presentation.components.SelectAllButton
import com.sawaransh.lilacnotes.presentation.components.SettingsButton
import com.sawaransh.lilacnotes.presentation.components.TitleText
import com.sawaransh.lilacnotes.presentation.components.VaultButton
import com.sawaransh.lilacnotes.presentation.components.defaultScreenEnterAnimation
import com.sawaransh.lilacnotes.presentation.components.defaultScreenExitAnimation
import com.sawaransh.lilacnotes.presentation.screens.home.viewmodel.HomeViewModel
import com.sawaransh.lilacnotes.presentation.screens.home.widgets.NoteFilter
import com.sawaransh.lilacnotes.presentation.screens.settings.model.SettingsViewModel
import com.sawaransh.lilacnotes.presentation.screens.settings.settings.PasswordPrompt
import com.sawaransh.lilacnotes.presentation.screens.settings.settings.shapeManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch


@Composable
fun HomeView (
    viewModel: HomeViewModel = hiltViewModel(),
    settingsModel: SettingsViewModel,
    onSettingsClicked: () -> Unit,
    onNoteClicked: (Int, Boolean) -> Unit
) {
    val context = LocalContext.current
    if (viewModel.isPasswordPromptVisible.value) {
        PasswordPrompt(
            context = context,
            text = stringResource(id = R.string.password_continue),
            settingsViewModel = settingsModel,
            onExit = { password ->
                if (password != null) {
                    if (password.text.isNotBlank()) {
                        viewModel.encryptionHelper.setPassword(password.text)
                        viewModel.noteUseCase.observe()
                    }
                }
                viewModel.toggleIsPasswordPromptVisible(false)
            }
        )
    }

    LaunchedEffect(settingsModel.databaseUpdate.value) {
        if (settingsModel.databaseUpdate.value) {
            viewModel.noteUseCase.observe()
            settingsModel.databaseUpdate.value = false
        }
    }
    val containerColor = getContainerColor(settingsModel)
    val syncModel: com.sawaransh.lilacnotes.sync.SyncModel = hiltViewModel()
    val syncState by syncModel.service.state.collectAsState()
    val scope = rememberCoroutineScope()
    var filter by rememberSaveable { mutableStateOf(0) }
    val all = viewModel.getAllNotes()
    val pinnedCount = remember(all) { all.count { it.pinned } }
    val listsCount = remember(all) { all.count { checklist.containsMatchIn(it.description) } }
    val descending = settingsModel.settings.value.sortDescending
    val storage = remember { context.getSharedPreferences("note_sort", 0) }
    var sort by remember { mutableStateOf(storage.getString("mode", "Created") ?: "Created") }
    val custom = compareBy<Note> { if (it.rank == 0L) Long.MAX_VALUE else it.rank }
        .thenByDescending { it.createdAt }.thenBy { it.id }
    val ordered = remember(all, descending, filter, sort) {
        all.filter { when (filter) {
            1 -> it.pinned
            2 -> checklist.containsMatchIn(it.description)
            else -> true
        } }.sortedWith(when (sort) {
            "Custom" -> custom
            "Modified" -> compareByDescending<Note> { it.modified.takeIf { time -> time > 0 } ?: it.createdAt }
            "Title" -> compareBy<Note> { it.name.lowercase() }
            else -> sorter(descending)
        })
    }
    val query = viewModel.searchQuery.value
    val visible = remember(ordered, query) {
        if (query.isBlank()) ordered else ordered.filter {
            it.name.contains(query, true) || it.description.contains(query, true)
        }
    }
    var showExportSheet by remember { mutableStateOf(false) }
    val exportSelected = rememberNoteExporter(onSuccess = { viewModel.selectedNotes.clear() })
    if (showExportSheet && viewModel.selectedNotes.isNotEmpty() && !viewModel.isVaultMode.value && viewModel.selectedNotes.none { it.encrypted }) {
        val snapshot = viewModel.selectedNotes.toList()
        ExportFormatSheet(
            title = if (snapshot.size == 1) stringResource(R.string.export_note_title) else "Export ${snapshot.size} notes (ZIP)",
            cornerRadius = settingsModel.settings.value.cornerRadius,
            onDismiss = { showExportSheet = false },
            onSelect = { format ->
                exportSelected(snapshot.map { it.name to it.description }, format)
            }
        )
    }
    MaterialScaffold(
        floatingActionButton = { NewNoteButton { onNoteClicked(it, viewModel.isVaultMode.value) } },
        topBar = {
            AnimatedVisibility(
                visible = viewModel.selectedNotes.isNotEmpty(),
                enter = defaultScreenEnterAnimation(),
                exit = defaultScreenExitAnimation()
            ) {
                SelectedNotesTopAppBar(
                    selectedNotes = viewModel.selectedNotes,
                    allNotes = visible,
                    settingsModel = settingsModel,
                    canExport = !viewModel.isVaultMode.value && viewModel.selectedNotes.none { it.encrypted },
                    onExportClick = { showExportSheet = true },
                    onPinClick = { viewModel.pinOrUnpinNotes() },
                    onDeleteClick = { viewModel.toggleIsDeleteMode(true) },
                    onSelectAllClick = { selectAllNotes(viewModel, visible) },
                    onCloseClick = { viewModel.selectedNotes.clear() }
                )
            }
            AnimatedVisibility(
                viewModel.selectedNotes.isEmpty(),
                enter = defaultScreenEnterAnimation(),
                exit = defaultScreenExitAnimation()
            ) {
                NotesSearchBar(
                    sort = sort,
                    onSort = { sort = it; storage.edit().putString("mode", it).apply() },
                    filter = filter,
                    onFilter = { filter = it },
                    counts = listOf(all.size, pinnedCount, listsCount),
                    syncState = if (viewModel.isVaultMode.value) com.sawaransh.lilacnotes.sync.SyncState.Unpaired else syncState,
                    onSyncClick = {
                        scope.launch {
                            runCatching { syncModel.service.sync() }
                                .onSuccess { com.sawaransh.lilacnotes.presentation.Status.show(context.getString(R.string.notes_synced)) }
                                .onFailure { com.sawaransh.lilacnotes.presentation.Status.show(context.getString(R.string.sync_failed), error = true) }
                        }
                    },
                    settingsModel = settingsModel,
                    query = viewModel.searchQuery.value,
                    onQueryChange = { viewModel.changeSearchQuery(it) },
                    onSettingsClick = onSettingsClicked,
                    onClearClick = { viewModel.changeSearchQuery("") },
                    viewModel = viewModel,
                    onVaultClicked = {
                        if (!viewModel.isVaultMode.value) {
                            viewModel.toggleIsPasswordPromptVisible(true)
                        } else {
                            viewModel.toggleIsVaultMode(false)
                            viewModel.encryptionHelper.removePassword()
                        }
                    }
                )
            }
        },
        content = {
            com.sawaransh.lilacnotes.sync.RefreshNotes(
                enabled = !viewModel.isVaultMode.value && viewModel.selectedNotes.isEmpty()
            ) {
                NoteFilter(
                    settingsViewModel = settingsModel,
                    containerColor = containerColor,
                    shape = shapeManager(
                        radius = settingsModel.settings.value.cornerRadius / 2,
                        isBoth = true
                    ),
                    onNoteClicked = { onNoteClicked(it, viewModel.isVaultMode.value)  },
                    notes = visible,
                    reorder = if (sort != "Custom" || viewModel.selectedNotes.isNotEmpty()) null else { from, to ->
                        val pinned = all.firstOrNull { it.id == from }?.pinned
                        val group = all.filter { it.pinned == pinned }.sortedWith(custom).toMutableList()
                        val a = group.indexOfFirst { it.id == from }
                        val b = group.indexOfFirst { it.id == to }
                        if (a >= 0 && b >= 0 && a != b) {
                            group.add(b, group.removeAt(a))
                            viewModel.noteUseCase.reorder(group.mapIndexedNotNull { i, row ->
                                if (row.rank == i + 1L) null else row.id to i + 1L
                            }.toMap())
                        }
                    },
                    selectedNotes = viewModel.selectedNotes,
                    viewMode = settingsModel.settings.value.viewMode,
                    searchText = viewModel.searchQuery.value.ifBlank { null },
                    isDeleteMode = viewModel.isDeleteMode.value,
                    onNoteUpdate = { note -> CoroutineScope(Dispatchers.IO).launch {viewModel.noteUseCase.addNote(note) } },
                    onDeleteNote = {
                        viewModel.toggleIsDeleteMode(false)
                        viewModel.noteUseCase.deleteNoteById(it)
                    },
                )
            }
        }
    )
}

@Composable
fun getContainerColor(settingsModel: SettingsViewModel): Color {
    return if (settingsModel.settings.value.extremeAmoledMode) Color.Black else MaterialTheme.colorScheme.surfaceContainer
}

@Composable
private fun NewNoteButton(onNoteClicked: (Int) -> Unit) {
    NotesButton(text = stringResource(R.string.new_note)) {
        onNoteClicked(0)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectedNotesTopAppBar(
    selectedNotes: List<Note>,
    allNotes: List<Note>,
    settingsModel: SettingsViewModel,
    canExport: Boolean = true,
    onExportClick: () -> Unit = {},
    onPinClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onSelectAllClick: () -> Unit,
    onCloseClick: () -> Unit
) {
    var deletelaert by remember {
        mutableStateOf(false)
    }
    AnimatedVisibility(visible = deletelaert) {
        AlertDialog(onDismissRequest = { deletelaert = false }, title = {
            Text(
                text = stringResource(id = R.string.alert_text)
            )
        }, confirmButton = {
            TextButton(onClick = { deletelaert=false
                onDeleteClick()
            }) {
                Text(text = stringResource(id = R.string.yes), color = MaterialTheme.colorScheme.error )
            }
        },
            dismissButton = {
                TextButton(onClick = { deletelaert = false }) {
                    Text(text =stringResource(id = R.string.cancel))
                }
            })

    }
    TopAppBar(
        modifier = Modifier.padding(bottom = 36.dp),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent
        ),
        title = { TitleText(titleText = selectedNotes.size.toString()) },
        navigationIcon = { CloseButton(onCloseClicked = onCloseClick) },
        actions = {
            Row {
                PinButton(isPinned = selectedNotes.all { it.pinned }, onClick = onPinClick)
                if (canExport) {
                    IconButton(onClick = onExportClick) {
                        Icon(Icons.Rounded.FileDownload, contentDescription = "Export")
                    }
                }
                DeleteButton(onClick =  {deletelaert = true})
                SelectAllButton(
                    enabled = selectedNotes.size != allNotes.size,
                    onClick = onSelectAllClick
                )
            }
        }
    )
}

private val checklist = Regex("""(?m)^\s*(?:[-*]\s+)?\[[ xX]\]""")

@Composable
private fun NotesSearchBar(
    sort: String,
    onSort: (String) -> Unit,
    filter: Int,
    onFilter: (Int) -> Unit,
    counts: List<Int>,
    syncState: com.sawaransh.lilacnotes.sync.SyncState,
    onSyncClick: () -> Unit,
    settingsModel: SettingsViewModel,
    viewModel: HomeViewModel,
    query: String,
    onQueryChange: (String) -> Unit,
    onSettingsClick: () -> Unit,
    onVaultClicked: () -> Unit,
    onClearClick: () -> Unit
) {
    var searching by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val closeSearch = { onClearClick(); searching = false }
    BackHandler(searching) { closeSearch() }
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = if (settingsModel.settings.value.makeSearchBarLonger) 12.dp else 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (searching || query.isNotEmpty()) {
                Surface(shape = CircleShape, color = colors.surfaceContainerLow, modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Search, null, modifier = Modifier.padding(horizontal = 14.dp))
                        BasicTextField(value = query, onValueChange = onQueryChange, singleLine = true,
                            modifier = Modifier.weight(1f).focusRequester(focus),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.primary),
                            decorationBox = { field ->
                                if (query.isEmpty()) Text(stringResource(R.string.search), color = colors.onSurfaceVariant)
                                field()
                            })
                        IconButton(onClick = closeSearch) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
                    }
                }
                LaunchedEffect(Unit) { focus.requestFocus() }
            } else {
                Icon(painterResource(R.drawable.lilac_petals), null, tint = colors.primary, modifier = Modifier.size(29.dp))
                Text("Lilac Notes", Modifier.weight(1f).padding(start = 10.dp), fontWeight = FontWeight.Medium,
                    fontSize = 23.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Surface(shape = CircleShape, color = colors.surfaceContainerLow) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { searching = true }) { Icon(Icons.Rounded.Search, stringResource(R.string.search)) }
                        if (settingsModel.settings.value.vaultSettingEnabled) VaultButton(viewModel.isVaultMode.value, onVaultClicked)
                        SettingsButton(onSettingsClicked = onSettingsClick)
                    }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (syncState !is com.sawaransh.lilacnotes.sync.SyncState.Unpaired) {
                val isError = syncState is com.sawaransh.lilacnotes.sync.SyncState.Error
                val isBusy = syncState is com.sawaransh.lilacnotes.sync.SyncState.Syncing
                Surface(
                    onClick = onSyncClick,
                    enabled = !isBusy,
                    shape = CircleShape,
                    color = if (isError) colors.errorContainer else colors.surfaceContainerHigh,
                    contentColor = if (isError) colors.onErrorContainer else colors.onSurfaceVariant
                ) {
                    Row(Modifier.padding(horizontal = 11.dp).heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(7.dp).background(
                            when {
                                isError -> colors.error
                                isBusy -> colors.primary
                                else -> Color(0xFF2F9E62)
                            }, CircleShape
                        ))
                        Text(
                            when {
                                isBusy -> "Syncing…"
                                isError -> "Retry"
                                else -> "Synced"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            val titles = listOf("All", stringResource(R.string.pinned), "Lists")
            val icons = listOf(Icons.Rounded.Notes, Icons.Rounded.PushPin, Icons.Rounded.Checklist)
            titles.forEachIndexed { index, title ->
                val count = counts.getOrElse(index) { 0 }
                Surface(selected = filter == index, onClick = { onFilter(index) },
                    shape = CircleShape,
                    color = if (filter == index) colors.primary else colors.surfaceContainerHigh,
                    contentColor = if (filter == index) colors.onPrimary else colors.onSurface) {
                    Row(Modifier.padding(horizontal = 13.dp).heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(icons[index], null, Modifier.size(16.dp))
                        Text(title, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge)
                        if (count > 0) {
                            Text(
                                count.toString(),
                                Modifier.padding(start = 5.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (filter == index) colors.onPrimary.copy(alpha = 0.85f) else colors.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            var expanded by remember { mutableStateOf(false) }
            androidx.compose.foundation.layout.Box {
                Surface(
                    onClick = { expanded = true },
                    shape = CircleShape,
                    color = colors.surfaceContainerHigh
                ) {
                    Text(
                        "Sort · $sort ▾",
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant
                    )
                }
                androidx.compose.material3.DropdownMenu(expanded, { expanded = false }) {
                    listOf("Created", "Modified", "Title", "Custom").forEach { mode ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(if (mode == "Custom") "Custom · hold to drag" else mode) },
                            onClick = { onSort(mode); expanded = false }
                        )
                    }
                }
            }
            val gridMode = settingsModel.settings.value.viewMode
            Surface(
                onClick = { settingsModel.update(settingsModel.settings.value.copy(viewMode = !gridMode)) },
                shape = CircleShape,
                color = colors.surfaceContainerHigh
            ) {
                Icon(
                    if (gridMode) Icons.Rounded.ViewAgenda else Icons.Rounded.GridView,
                    if (gridMode) "Switch to list view" else "Switch to grid view",
                    Modifier.padding(8.dp).size(18.dp),
                    tint = colors.onSurfaceVariant
                )
            }
        }
    }
}

private fun selectAllNotes(viewModel: HomeViewModel, allNotes: List<Note>) {
    allNotes.forEach {
        if (!viewModel.selectedNotes.contains(it)) {
            viewModel.selectedNotes.add(it)
        }
    }
}

fun sorter(descending: Boolean): Comparator<Note> {
    return if (descending) {
        compareByDescending { it.createdAt }
    } else {
        compareBy { it.createdAt }
    }
}
