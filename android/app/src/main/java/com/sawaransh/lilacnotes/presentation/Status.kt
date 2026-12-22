package com.sawaransh.lilacnotes.presentation

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest

object Status {
    private data class Message(val text: String, val error: Boolean)
    private val events = MutableSharedFlow<Message>(extraBufferCapacity = 4)
    fun show(text: String, error: Boolean = false) { events.tryEmit(Message(text, error)) }

    @Composable
    fun Host() {
        val accessibility = LocalAccessibilityManager.current
        var message by remember { mutableStateOf(Message("", false)) }
        var visible by remember { mutableStateOf(false) }
        LaunchedEffect(accessibility) {
            events.collectLatest {
                message = it
                visible = true
                val duration = if (it.error) 4800L else 2400L
                delay(accessibility?.calculateRecommendedTimeoutMillis(duration, containsIcons = true, containsText = true) ?: duration)
                visible = false
            }
        }
        Box(Modifier.fillMaxSize().navigationBarsPadding().imePadding().padding(horizontal = 20.dp, vertical = 26.dp),
            contentAlignment = Alignment.BottomCenter) {
            AnimatedVisibility(visible, enter = fadeIn() + slideInVertically { it / 3 },
                exit = fadeOut() + slideOutVertically { it / 3 }) {
                val colors = MaterialTheme.colorScheme
                Surface(Modifier.widthIn(max = 400.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    shape = RoundedCornerShape(28.dp), shadowElevation = 5.dp,
                    color = colors.inverseSurface, contentColor = colors.inverseOnSurface) {
                    Row(Modifier.padding(start = 10.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(shape = CircleShape, color = if (message.error) colors.errorContainer else colors.primaryContainer) {
                            Icon(if (message.error) Icons.Rounded.ErrorOutline else Icons.Rounded.Check,
                                null, Modifier.padding(5.dp).size(18.dp))
                        }
                        Text(message.text, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}
