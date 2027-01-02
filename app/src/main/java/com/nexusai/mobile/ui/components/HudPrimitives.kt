package com.nexusai.mobile.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.getValue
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
 * Exact Nexus AI obsidian backdrop + blueprint grid + Siri-style ambient 4-edge glow
 * (approved from Concept 2 — softly visible at rest, pulsing brighter during active voice).
 */
@Composable
fun BlueprintBackdrop(
    eyeTheme: EyeTheme,
    modifier: Modifier = Modifier,
    edgeGlowActive: Boolean = false,
    amplitude: Float = 0f,
    content: @Composable BoxScope.() -> Unit
) {
    val accent = NexusColors.accentFor(eyeTheme)
    val core = NexusColors.coreFor(eyeTheme)
    val inf = rememberInfiniteTransition(label = "edge_glow")
    val pulse by inf.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(if (edgeGlowActive) 900 else 2800, easing = LinearEasing), RepeatMode.Reverse),
        label = "edge_pulse"
    )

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
            // Soft top radial atmosphere glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(core.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(size.width * 0.5f, -size.height * 0.04f),
                    radius = size.width * 0.95f
                ),
                radius = size.width * 0.95f,
                center = Offset(size.width * 0.5f, -size.height * 0.04f)
            )

            // 48dp blueprint grid lines
            val step = 48.dp.toPx()
            val gridColor = accent.copy(alpha = 0.04f)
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

            // Siri-style 4-edge ambient glow
            val edgeAlpha = (if (edgeGlowActive) 0.34f + amplitude * 0.28f else 0.11f) * pulse
            val spread = if (edgeGlowActive) 64.dp.toPx() else 30.dp.toPx()

            // Top edge
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(core.copy(alpha = edgeAlpha), Color.Transparent),
                    startY = 0f, endY = spread
                ),
                topLeft = Offset.Zero,
                size = androidx.compose.ui.geometry.Size(size.width, spread)
            )
            // Bottom edge
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, core.copy(alpha = edgeAlpha * 0.85f)),
                    startY = size.height - spread, endY = size.height
                ),
                topLeft = Offset(0f, size.height - spread),
                size = androidx.compose.ui.geometry.Size(size.width, spread)
            )
            // Left edge
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(core.copy(alpha = edgeAlpha * 0.9f), Color.Transparent),
                    startX = 0f, endX = spread * 0.72f
                ),
                topLeft = Offset.Zero,
                size = androidx.compose.ui.geometry.Size(spread * 0.72f, size.height)
            )
            // Right edge
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, core.copy(alpha = edgeAlpha * 0.9f)),
                    startX = size.width - spread * 0.72f, endX = size.width
                ),
                topLeft = Offset(size.width - spread * 0.72f, 0f),
                size = androidx.compose.ui.geometry.Size(spread * 0.72f, size.height)
            )
        }
        content()
    }
}

/**
 * Chamfered holographic glass panel modeled after `Fx.hlsl` (`ps_glass`).
 */
@Composable
fun ChamferGlassCard(
    eyeTheme: EyeTheme,
    modifier: Modifier = Modifier,
    chamfer: Dp = 12.dp,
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
                        colors = listOf(tint.copy(alpha = 0.82f), NexusColors.BgDeep.copy(alpha = 0.90f))
                    )
                )
                drawPath(
                    path = path,
                    color = accent.copy(alpha = 0.38f),
                    style = Stroke(width = 1.1.dp.toPx())
                )
                drawLine(
                    color = pale.copy(alpha = 0.78f),
                    start = Offset(size.width * 0.22f, 0.8f),
                    end = Offset(size.width * 0.44f, 0.8f),
                    strokeWidth = 1.8.dp.toPx()
                )
                drawLine(
                    color = accent.copy(alpha = 0.65f),
                    start = Offset(size.width * 0.64f, size.height - 0.8f),
                    end = Offset(size.width * 0.84f, size.height - 0.8f),
                    strokeWidth = 1.8.dp.toPx()
                )
                drawContent()
            }
            .padding(14.dp),
        content = content
    )
}

/**
 * Upgraded taller 31-bar glowing symmetrical voice equalizer (approved from Concepts 1 & 2).
 */
@Composable
fun VoiceWaveformBars(
    amplitude: Float,
    isActive: Boolean,
    phase: Float,
    color: Color,
    modifier: Modifier = Modifier,
    barCount: Int = 31
) {
    Row(
        modifier = modifier.height(42.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val mid = (barCount - 1) / 2f
        for (i in 0 until barCount) {
            val dist = abs(i - mid) / mid
            val envelope = (1f - dist * dist * 0.92f).coerceIn(0.12f, 1f)
            val secondary = 0.65f + 0.35f * sin(phase * 2.1f + i * 1.15f)
            val wave = if (isActive) {
                (0.24f + 0.76f * abs(sin(phase * 4.8f + i * 0.55f)) * secondary) * (0.42f + amplitude * 0.95f)
            } else {
                0.08f + 0.04f * abs(sin(i * 0.7f))
            }
            val barH = (3.5f + 37f * envelope * wave).dp
            Box(
                modifier = Modifier
                    .width(2.6.dp)
                    .height(barH)
                    .clip(RoundedCornerShape(99.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = if (isActive) 0.88f * envelope else 0.14f),
                                color.copy(alpha = if (isActive) 0.92f else 0.28f)
                            )
                        )
                    )
            )
        }
    }
}
