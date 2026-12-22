package com.sawaransh.lilacnotes.presentation.screens.settings.widgets

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class SettingSection(val title: String, val icon: ImageVector, val onClick: () -> Unit)

@Composable
fun SectionBlock(title: String, sections: List<SettingSection>, radius: Int) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, modifier = Modifier.padding(start = 10.dp, bottom = 6.dp), color = colors.primary,
            fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        sections.forEachIndexed { index, section ->
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val scale by animateFloatAsState(if (pressed) .975f else 1f, label = "Row press")
            val outer = radius.coerceIn(0, 27).dp
            val inner = minOf(outer, 8.dp)
            val top = if (index == 0) outer else inner
            val bottom = if (index == sections.lastIndex) outer else inner
            Surface(
                modifier = Modifier.scale(scale),
                shape = RoundedCornerShape(top, top, bottom, bottom),
                color = settingsSurface()
            ) {
                Row(Modifier.fillMaxWidth().clickable(interactionSource = interaction,
                    indication = ripple(), onClick = section.onClick)
                    .heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    Icon(section.icon, null, Modifier.size(22.dp))
                    Text(section.title, Modifier.weight(1f), fontSize = 15.sp)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun settingsSurface() = with(MaterialTheme.colorScheme) {
    onSurface.copy(alpha = if (background.luminance() < .5f) .105f else .067f).compositeOver(background)
}
