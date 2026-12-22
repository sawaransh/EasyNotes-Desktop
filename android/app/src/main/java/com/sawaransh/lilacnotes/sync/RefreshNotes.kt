package com.sawaransh.lilacnotes.sync

import com.sawaransh.lilacnotes.presentation.Status
import com.sawaransh.lilacnotes.R
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefreshNotes(enabled: Boolean, model: SyncModel = hiltViewModel(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var paired by remember { mutableStateOf(model.service.current().isNotBlank()) }
    var busy by remember { mutableStateOf(false) }
    LifecycleResumeEffect(model) {
        paired = model.service.current().isNotBlank()
        onPauseOrDispose { }
    }
    if (!paired) {
        content()
        return
    }
    PullToRefreshBox(
        modifier = Modifier.fillMaxSize(),
        isRefreshing = busy,
        onRefresh = {
            if (enabled && !busy) {
                busy = true
                scope.launch {
                    try {
                        model.service.sync()
                        Status.show(context.getString(R.string.notes_synced))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: LibraryTooLarge) {
                        Status.show(e.message.orEmpty(),error = true)
                    } catch (_: Exception) {
                        Status.show(context.getString(R.string.sync_failed), error = true)
                    } finally {
                        busy = false
                    }
                }
            }
        }
    ) { content() }
}
