package com.sawaransh.lilacnotes.presentation.components

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.zIndex

class DropTargets {
    private val rows = mutableMapOf<Int, LayoutCoordinates>()
    fun row(id: Int, move: (Int, Int) -> Unit): Modifier = Modifier.composed {
        var delta by remember(id) { mutableStateOf(Offset.Zero) }
        val commit by rememberUpdatedState(move)
        DisposableEffect(id) { onDispose { rows.remove(id) } }
        Modifier.onGloballyPositioned { rows[id] = it }
            .zIndex(if (delta == Offset.Zero) 0f else 2f)
            .pointerInput(id) {
                var point = Offset.Zero
                detectDragGesturesAfterLongPress(
                    onDragStart = { point = (rows[id]?.positionInRoot() ?: Offset.Zero) + it },
                    onDragCancel = { delta = Offset.Zero },
                    onDragEnd = {
                        val target = rows.entries.firstOrNull { (key, coords) ->
                            if (key == id || !coords.isAttached) false else {
                                val p = point - coords.positionInRoot()
                                p.x in 0f..coords.size.width.toFloat() && p.y in 0f..coords.size.height.toFloat()
                            }
                        }?.key
                        delta = Offset.Zero
                        if (target != null) commit(id, target)
                    }
                ) { event, step ->
                    event.consume()
                    point += step
                    delta += step
                }
            }.graphicsLayer {
                translationX = delta.x
                translationY = delta.y
                alpha = if (delta == Offset.Zero) 1f else .78f
            }
    }
}
