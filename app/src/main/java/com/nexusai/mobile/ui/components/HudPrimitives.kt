package com.nexusai.mobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nexusai.mobile.core.EyeTheme
import com.nexusai.mobile.ui.theme.NexusColors
import kotlin.math.abs
import kotlin.math.sin

/**
 * Exact Nexus AI obsidian backdrop + top radial volt halo + 48px blueprint grid
 * matching `website/styles.css` (`.grain` + `body` background).
 */
@Composable
fun BlueprintBackdrop(
    eyeTheme: EyeTheme,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val accent = NexusColors.accentFor(eyeTheme)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(NexusColors.Bg, NexusColors.BgDeep)
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Subtle top radial atmosphere glow matching website hero
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(size.width * 0.5f, -size.height * 0.04f),
                    radius = size.width * 0.95f
                ),
                radius = size.width * 0.95f,
                center = Offset(size.width * 0.5f, -size.height * 0.04f)
            )

            // 48dp blueprint grid lines
            val step = 48.dp.toPx()
            val gridColor = accent.copy(alpha = 0.045f)
            var x = 0f
            while (x < size.width) {
                drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                x += step
            }
            var y = 0f
            while (y < size.height) {
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += step
            }
        }
        content()
    }
}

/**
 * Chamfered holographic glass panel directly modeled after `Fx.hlsl` (`ps_glass`):
 * four 45° cut corners, deep tinted translucent fill, luminous border, and bright top/bottom rail highlights.
 */
@Composable
fun ChamferGlassCard(
    eyeTheme: EyeTheme,
    modifier: Modifier = Modifier,
    chamfer: Dp = 14.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val accent = NexusColors.accentFor(eyeTheme)
    val pale = NexusColors.paleFor(eyeTheme)
    val tint = NexusColors.glassTintFor(eyeTheme)

    val clickableMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(clickableMod)
            .drawWithContent {
                val c = chamfer.toPx().coerceAtMost(size.minDimension * 0.35f)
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
                        colors = listOf(tint.copy(alpha = 0.86f), NexusColors.BgDeep.copy(alpha = 0.92f))
                    )
                )
                drawPath(
                    path = path,
                    color = accent.copy(alpha = 0.42f),
                    style = Stroke(width = 1.2.dp.toPx())
                )
                // Signature hot edge bars along top & bottom (matching ps_glass in Fx.hlsl)
                drawLine(
                    color = pale.copy(alpha = 0.85f),
                    start = Offset(size.width * 0.22f, 0.8f),
                    end = Offset(size.width * 0.44f, 0.8f),
                    strokeWidth = 2.dp.toPx()
                )
                drawLine(
                    color = accent.copy(alpha = 0.72f),
                    start = Offset(size.width * 0.64f, size.height - 0.8f),
                    end = Offset(size.width * 0.84f, size.height - 0.8f),
                    strokeWidth = 2.dp.toPx()
                )
                drawContent()
            }
            .padding(14.dp),
        content = content
    )
}

/**
 * Symmetrical glowing voice level bars matching the Voice Assistant panel in `docs/images/cockpit.jpg`.
 */
@Composable
fun VoiceWaveformBars(
    amplitude: Float,
    isActive: Boolean,
    phase: Float,
    color: Color,
    modifier: Modifier = Modifier,
    barCount: Int = 21
) {
    Row(
        modifier = modifier.height(28.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val mid = barCount / 2f
        for (i in 0 until barCount) {
            val dist = abs(i - mid) / mid
            val envelope = (1f - dist * dist).coerceIn(0.1f, 1f)
            val wave = if (isActive) {
                (0.28f + 0.72f * abs(sin(phase * 4.2f + i * 0.65f))) * (0.35f + amplitude * 0.9f)
            } else {
                0.08f
            }
            val barH = (3f + 24f * envelope * wave).dp
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(barH)
                    .clip(RoundedCornerShape(99.dp))
                    .background(color.copy(alpha = if (isActive) 0.55f + 0.45f * envelope else 0.25f))
            )
        }
    }
}
