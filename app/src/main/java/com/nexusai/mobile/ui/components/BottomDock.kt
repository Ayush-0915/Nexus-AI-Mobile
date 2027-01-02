package com.nexusai.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexusai.mobile.core.EyeTheme
import com.nexusai.mobile.ui.theme.NexusColors
import com.nexusai.mobile.ui.theme.OxaniumFont

enum class NexusTab(val route: String, val label: String, val icon: ImageVector) {
    COCKPIT("cockpit", "COCKPIT", Icons.Rounded.GraphicEq),
    CHAT("chat", "CHAT", Icons.Rounded.ChatBubbleOutline),
    SYNC("sync", "SYNC", Icons.Rounded.Sync),
    SETTINGS("settings", "SETTINGS", Icons.Rounded.Settings)
}

/**
 * Approved sleek chamfered floating dock with active glowing top indicator bar (Concept 1).
 */
@Composable
fun BottomDock(
    current: NexusTab,
    eyeTheme: EyeTheme,
    onSelect: (NexusTab) -> Unit
) {
    val accent = NexusColors.accentFor(eyeTheme)
    val tint = NexusColors.glassTintFor(eyeTheme)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(NexusColors.BgDeep.copy(alpha = 0.85f))
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .drawBehind {
                val c = 12.dp.toPx()
                val path = Path().apply {
                    moveTo(c, 0f)
                    lineTo(size.width - c, 0f)
                    lineTo(size.width, c)
                    lineTo(size.width, size.height - c)
                    lineTo(size.width - c, size.height)
                    lineTo(c, size.height)
                    lineTo(0f, size.height - c)
                    lineTo(0f, c)
                    close()
                }
                drawPath(
                    path = path,
                    brush = Brush.verticalGradient(
                        colors = listOf(tint.copy(alpha = 0.90f), NexusColors.BgDeep.copy(alpha = 0.96f))
                    )
                )
                drawPath(
                    path = path,
                    color = accent.copy(alpha = 0.36f),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NexusTab.entries.forEach { tab ->
                val selected = tab == current
                val color = if (selected) accent else NexusColors.InkDim.copy(alpha = 0.65f)
                Column(
                    modifier = Modifier
                        .clickable { onSelect(tab) }
                        .padding(horizontal = 14.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .width(24.dp)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(if (selected) accent else androidx.compose.ui.graphics.Color.Transparent)
                    )
                    Spacer(Modifier.height(5.dp))
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = color,
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = tab.label,
                        fontFamily = OxaniumFont,
                        fontSize = 9.sp,
                        letterSpacing = 0.9.sp,
                        color = color
                    )
                }
            }
        }
    }
}
