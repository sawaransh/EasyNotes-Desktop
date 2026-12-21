package com.sawaransh.lilacnotes.sync

import android.widget.Toast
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
    var paired by remember { mutableStateOf(model.service.cloudEnabled()) }
    var busy by remember { mutableStateOf(false) }
    LifecycleResumeEffect(model) {
        paired = model.service.cloudEnabled()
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
                        Toast.makeText(context, "Notes synced", Toast.LENGTH_SHORT).show()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        Toast.makeText(context, "Couldn’t sync. Pull down to retry.", Toast.LENGTH_SHORT).show()
                    } finally {
                        busy = false
                    }
                }
            }
        }
    ) { content() }
}
