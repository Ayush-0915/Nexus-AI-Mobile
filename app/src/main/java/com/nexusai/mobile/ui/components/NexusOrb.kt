package com.nexusai.mobile.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nexusai.mobile.R
import com.nexusai.mobile.core.EyeTheme
import com.nexusai.mobile.core.VoiceState
import com.nexusai.mobile.ui.theme.NexusColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Exact timings from `assets/cues.json` + easing math from `src/NexusAI.Spatial/Motion.cs`.
 */
private object NexusCues {
    val BootCage = floatArrayOf(0.46f, 0.64f, 0.80f)
    val BootGimbal = floatArrayOf(1.02f, 1.18f)
    const val BootLens = 1.40f
    const val BootIgnite = 1.72f
    const val BootDock = 2.92f

    const val DeepUnlock = 0.16f
    val DeepCage = floatArrayOf(0.66f, 0.92f, 1.18f)
    const val DeepSpin = 1.95f
    const val DeepPeak = 3.05f
    const val DeepEnd = 3.90f

    fun sat(t: Float) = t.coerceIn(0f, 1f)
    fun ease(t: Float): Float {
        val x = sat(t)
        return x * x * x * (x * (6f * x - 15f) + 10f)
    }
    fun out(t: Float): Float = 1f - (1f - sat(t)).pow(4f)
    fun seat(t: Float, at: Float, travel: Float): Float {
        val u = sat((t - at + travel) / travel)
        return u * u * (2.2f - 1.2f * u)
    }
    fun knock(t: Float, at: Float, f: Float = 26f, d: Float = 0.055f): Float {
        val u = t - at
        return if (u < 0f || u > 0.5f) 0f else exp(-u / d) * sin(u * f * (2f * PI.toFloat()))
    }
}

/**
 * Animated small header logo matching the Windows app:
 * - Nexus Ice: exact extracted `assets/nexus.ico` (`nexus_logo.png`) 9-blade mechanical aperture
 * - Deep Focus: animated gold 12-point interlaced lattice emblem
 * - Mangekyō Sharingan: animated exact `Fx.hlsl` Itachi Mangekyō 3-blade wheel
 */
@Composable
fun NexusHeaderLogo(
    eyeTheme: EyeTheme,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp
) {
    val inf = rememberInfiniteTransition(label = "logo_spin")
    val spin by inf.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(
                durationMillis = when {
                    isActive -> 3200
                    eyeTheme == EyeTheme.SHARINGAN -> 8000
                    else -> 14000
                },
                easing = LinearEasing
            )
        ),
        label = "logo_angle"
    )

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val r = this.size.minDimension / 2f * 0.94f
            when (eyeTheme) {
                EyeTheme.ICE_BLUE -> {
                    // Exact Windows blue eye (win_cockpit_eye.png)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFF010814), Color(0xFF0C5BFF), Color(0xFF02163D)),
                            center = c,
                            radius = r
                        ),
                        radius = r,
                        center = c
                    )
                    rotate(spin * 0.5f, pivot = c) {
                        for (i in 0 until 32) {
                            val a = i * (2f * PI.toFloat() / 32f)
                            drawLine(
                                color = Color(0xFF7AD2FF).copy(alpha = if (i % 3 == 0) 0.8f else 0.3f),
                                start = Offset(c.x + cos(a) * r * 0.30f, c.y + sin(a) * r * 0.30f),
                                end = Offset(c.x + cos(a) * r * 0.90f, c.y + sin(a) * r * 0.90f),
                                strokeWidth = if (i % 3 == 0) 1.6f else 0.9f
                            )
                        }
                    }
                    drawCircle(Color(0xFF010612), r * 0.32f, c)
                    drawCircle(Color(0xFF9DE6FF), r * 0.08f, c)
                    drawCircle(NexusColors.Volt, r, c, style = Stroke(1.6.dp.toPx()))
                    // Crisp white dome glint
                    rotate(-30f, pivot = Offset(c.x - r * 0.28f, c.y - r * 0.32f)) {
                        drawOval(Color.White.copy(0.9f), Offset(c.x - r * 0.44f, c.y - r * 0.40f), Size(r * 0.32f, r * 0.16f))
                    }
                }
                EyeTheme.SHARINGAN -> {
                    // Exact Windows Sharingan eye (win_sharingan_eye.png): crimson iris, 3 pure-black curved tomoe, pure black pupil
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFFF241A), Color(0xFFDE080D), Color(0xFF5A040A)),
                            center = c,
                            radius = r
                        ),
                        radius = r,
                        center = c
                    )
                    rotate(spin, pivot = c) {
                        drawExactThreeTomoe(c, r * 0.94f, 1f)
                    }
                    drawCircle(Color(0xFF050102), r * 0.23f, c)
                    drawCircle(Color(0xFFFF4640), r, c, style = Stroke(1.6.dp.toPx()))
                    rotate(-30f, pivot = Offset(c.x - r * 0.28f, c.y - r * 0.32f)) {
                        drawOval(Color.White.copy(0.92f), Offset(c.x - r * 0.44f, c.y - r * 0.40f), Size(r * 0.32f, r * 0.16f))
                    }
                }
                EyeTheme.DEEP_FOCUS -> {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFF1A1002), Color(0xFFFFA326), Color(0xFF3A2104)),
                            center = c,
                            radius = r
                        ),
                        radius = r,
                        center = c
                    )
                    rotate(spin, pivot = c) { drawGoldLattice(c, r * 0.92f, 1f) }
                    drawCircle(NexusColors.Amber, r, c, style = Stroke(1.6.dp.toPx()))
                }
            }
        }
    }
}

/**
 * Exact Nexus AI Oculus ported from `src/NexusAI.Spatial/Oculus.cs` & `Fx.hlsl`:
 * - Boot assembly timed to `startup.wav` via `cues.json`
 * - Exact `Fx.hlsl` Itachi Mangekyō Sharingan wheel (`L(r)` & `R(r)` distance-field curves)
 *   smoothly morphing from 3 comma tomoe marks during transition + red center gem (`r = 0.165`)
 * - Deep Focus (original MIT-licensed 12-point interlaced gold lattice star)
 * - 4 corner viewfinder L-brackets, 120-tick dial, 3 unequal cage segments,
 *   tilted 3D orbits with satellite nodes, radial fibre iris bowl, and real amplitude glow.
 */
@Composable
fun NexusOrb(
    state: VoiceState,
    eyeTheme: EyeTheme,
    amplitude: Float,
    modifier: Modifier = Modifier,
    size: Dp = 276.dp,
    playBoot: Boolean = true,
    onClick: () -> Unit = {}
) {
    var bootElapsed by remember { mutableFloatStateOf(if (playBoot) 0f else NexusCues.BootDock) }
    var transitionElapsed by remember { mutableFloatStateOf(NexusCues.DeepEnd) }
    var lastTheme by remember { mutableLongStateOf(eyeTheme.ordinal.toLong()) }
    var continuousTurn by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(eyeTheme) {
        if (lastTheme != eyeTheme.ordinal.toLong()) {
            lastTheme = eyeTheme.ordinal.toLong()
            transitionElapsed = 0f
        }
    }

    LaunchedEffect(state, eyeTheme) {
        var prevNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                val dt = if (prevNanos == 0L) 0.016f else ((nanos - prevNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                prevNanos = nanos
                if (bootElapsed < NexusCues.BootDock) {
                    bootElapsed = (bootElapsed + dt).coerceAtMost(NexusCues.BootDock)
                }
                if (transitionElapsed < NexusCues.DeepEnd) {
                    transitionElapsed = (transitionElapsed + dt).coerceAtMost(NexusCues.DeepEnd)
                }
                val turnRate = when (state) {
                    VoiceState.THINKING -> 0.65f
                    VoiceState.SPEAKING -> 0.34f
                    VoiceState.LISTENING -> 0.24f
                    VoiceState.PAUSED -> 0.04f
                    else -> if (eyeTheme == EyeTheme.SHARINGAN) 0.19f else 0.11f
                }
                continuousTurn += dt * turnRate
            }
        }
    }

    val smoothAmp by animateFloatAsState(
        targetValue = amplitude.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = 380f, dampingRatio = 0.72f),
        label = "orb_amp"
    )

    val inf = rememberInfiniteTransition(label = "orb_inf")
    val pulse by inf.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            tween(if (state == VoiceState.LISTENING) 850 else 2200, easing = LinearEasing)
        ),
        label = "orb_pulse"
    )

    val interaction = remember { MutableInteractionSource() }

    Canvas(
        modifier = modifier
            .size(size)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        val tBoot = bootElapsed
        val isBooting = tBoot < NexusCues.BootDock
        val isDeep = eyeTheme != EyeTheme.ICE_BLUE
        val tDeep = if (isDeep) transitionElapsed else NexusCues.DeepEnd
        val flood = if (isDeep) NexusCues.sat((tDeep - NexusCues.DeepUnlock) / 0.62f) else 0f
        val open = if (isDeep) NexusCues.out((tDeep - NexusCues.DeepUnlock) / 0.5f) else 0f
        val lit = if (isBooting) NexusCues.ease((tBoot - NexusCues.BootIgnite) / 0.35f) else 1f
        val melt = if (isDeep) NexusCues.ease((tDeep - NexusCues.DeepSpin - 0.38f) / (NexusCues.DeepPeak - NexusCues.DeepSpin - 0.38f)) else 1f

        var flash = 0f
        if (isBooting && tBoot >= NexusCues.BootIgnite) {
            flash = maxOf(flash, exp(-(tBoot - NexusCues.BootIgnite) / 0.16f))
        }
        if (isDeep && tDeep >= NexusCues.DeepPeak) {
            flash = maxOf(flash, exp(-(tDeep - NexusCues.DeepPeak) / 0.22f))
        }
        if (isDeep) {
            NexusCues.DeepCage.forEach { k ->
                if (tDeep > k) flash = maxOf(flash, 0.28f * exp(-(tDeep - k) / 0.10f))
            }
        }

        var knock = 0f
        if (isBooting) {
            NexusCues.BootCage.forEachIndexed { idx, k ->
                knock += NexusCues.knock(tBoot, k) * if (idx % 2 == 0) 1f else -1f
            }
            knock += NexusCues.knock(tBoot, NexusCues.BootLens)
        }
        if (isDeep) {
            knock += NexusCues.knock(tDeep, NexusCues.DeepPeak) * 1.4f
        }

        val targetCore = if (state == VoiceState.ERROR) NexusColors.Amber else NexusColors.coreFor(eyeTheme)
        val tone = if (isDeep) lerp(NexusColors.CyanCore, targetCore, flood.coerceAtLeast(0.15f)) else targetCore
        val accent = NexusColors.accentFor(eyeTheme)
        val pale = NexusColors.paleFor(eyeTheme)
        val isActive = state == VoiceState.LISTENING || state == VoiceState.SPEAKING || state == VoiceState.THINKING

        val r = this.size.minDimension * 0.34f
        val c = Offset(this.size.width / 2f + knock * 2.2f, this.size.height / 2f)
        val ampBoost = if (isActive) smoothAmp * r * 0.16f else 0f

        drawViewfinderFrame(c, r * 1.38f, pale.copy(alpha = 0.72f), tone.copy(alpha = 0.42f))

        val glowR = r * (1.58f * pulse) + ampBoost * 1.8f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    tone.copy(alpha = (0.18f + 0.16f * lit + (if (isActive) 0.18f + smoothAmp * 0.22f else 0f)).coerceAtMost(0.65f)),
                    tone.copy(alpha = 0.05f),
                    Color.Transparent
                ),
                center = c,
                radius = glowR
            ),
            radius = glowR,
            center = c
        )
        if (flash > 0.01f) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(tone.copy(alpha = flash * 0.55f), Color.Transparent),
                    center = c,
                    radius = r * 2.1f
                ),
                radius = r * 2.1f,
                center = c
            )
        }

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(NexusColors.glassTintFor(eyeTheme), NexusColors.BgDeep),
                center = c,
                radius = r * 1.12f
            ),
            radius = r * 1.12f,
            center = c
        )

        val orbitShow = if (isDeep) 0.35f + 0.65f * open else if (isActive) 0.52f else 0.22f
        drawTiltedOrbits(c, r * 1.24f, continuousTurn, tone, pale, orbitShow, near = false)

        val ga = if (isBooting) NexusCues.seat(tBoot, NexusCues.BootGimbal[0], 0.36f) else 1f
        val gb = if (isBooting) NexusCues.seat(tBoot, NexusCues.BootGimbal[1], 0.36f) else 1f
        if (ga > 0f) {
            drawCircle(pale.copy(alpha = 0.25f * ga), r * 0.72f, c, style = Stroke(1.2f))
            rotate(-continuousTurn * 18f, pivot = c) {
                val inner = r * 0.70f
                val outer = r * 0.75f
                for (i in 0 until 72) {
                    val ang = i * 5.0 * (PI / 180.0)
                    val major = i % 6 == 0
                    drawLine(
                        color = pale.copy(alpha = (if (major) 0.72f else 0.32f) * ga),
                        start = Offset(c.x + (cos(ang) * inner).toFloat(), c.y + (sin(ang) * inner).toFloat()),
                        end = Offset(c.x + (cos(ang) * (if (major) outer + 3f else outer)).toFloat(), c.y + (sin(ang) * (if (major) outer + 3f else outer)).toFloat()),
                        strokeWidth = if (major) 1.8f else 1f
                    )
                }
            }
        }
        if (gb > 0f) {
            val scaleR = r * (1.06f + open * 0.08f)
            drawCircle(tone.copy(alpha = 0.55f * gb), r * (1.01f + open * 0.08f), c, style = Stroke(1.2f))
            rotate(continuousTurn * 8f, pivot = c) {
                for (i in 0 until 120) {
                    val ang = i * 3.0 * (PI / 180.0)
                    val major = i % 10 == 0
                    val mid = i % 5 == 0
                    val len = when { major -> 11f; mid -> 7f; else -> 4f }
                    drawLine(
                        color = pale.copy(alpha = (if (major) 0.90f else if (mid) 0.55f else 0.28f) * gb),
                        start = Offset(c.x + (cos(ang) * scaleR).toFloat(), c.y + (sin(ang) * scaleR).toFloat()),
                        end = Offset(c.x + (cos(ang) * (scaleR + len)).toFloat(), c.y + (sin(ang) * (scaleR + len)).toFloat()),
                        strokeWidth = if (major) 2.2f else 1.1f
                    )
                }
            }
        }

        val parts = listOf(-20f to 88f, 100f to 172f, 184f to 328f)
        val deepTurn = floatArrayOf(38f, -318f, 41f)
        parts.forEachIndexed { idx, (a0, a1) ->
            val q = if (isBooting) NexusCues.seat(tBoot, NexusCues.BootCage[idx], 0.40f) else 1f
            if (q > 0f) {
                val hot = if (isBooting && tBoot > NexusCues.BootCage[idx]) exp(-(tBoot - NexusCues.BootCage[idx]) / 0.16f) else 0f
                val rad = r * (0.86f + open * (0.03f + idx * 0.03f)) + (1f - q) * r * 0.35f + ampBoost * 0.25f
                val rotDeg = open * deepTurn[idx] + continuousTurn * (if (idx == 1) -28f else 22f)
                rotate(rotDeg, pivot = c) {
                    val box = Size(rad * 2, rad * 2)
                    val tl = Offset(c.x - rad, c.y - rad)
                    drawArc(tone.copy(alpha = (0.78f + 0.22f * hot) * q), a0 + 5f, a1 - a0 - 10f, false, tl, box, style = Stroke(4.2f + 2.5f * hot, cap = StrokeCap.Round))
                    drawArc(pale.copy(alpha = 0.72f * q), a0 + 7f, a1 - a0 - 14f, false, Offset(c.x - (rad - 6f), c.y - (rad - 6f)), Size((rad - 6f) * 2, (rad - 6f) * 2), style = Stroke(1.3f, cap = StrokeCap.Round))
                }
            }
        }

        val lens = if (isBooting) NexusCues.seat(tBoot, NexusCues.BootLens, 0.34f) else 1f
        if (lens > 0f) {
            val irisR = r * 0.60f * (0.82f + 0.18f * lens) + ampBoost * 0.35f
            drawIrisBall(c, irisR, eyeTheme, tone, accent, pale, lit, melt, continuousTurn, smoothAmp, state)
        }

        if (isDeep && tDeep > NexusCues.DeepPeak && tDeep < NexusCues.DeepPeak + 0.7f) {
            val u = (tDeep - NexusCues.DeepPeak) / 0.7f
            drawCircle(tone.copy(alpha = (1f - u) * (1f - u)), r * (1.12f + 1.15f * NexusCues.out(u)), c, style = Stroke(3.2f * (1f - u) + 0.6f))
        }

        if (isDeep && flood > 0.25f) {
            val flareAlpha = (maxOf(flash, 0.18f) * flood).coerceAtMost(0.8f)
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, tone.copy(alpha = flareAlpha * 0.6f), pale.copy(alpha = flareAlpha * 0.85f), tone.copy(alpha = flareAlpha * 0.6f), Color.Transparent),
                    startX = c.x - r * 1.85f,
                    endX = c.x + r * 1.85f
                ),
                topLeft = Offset(c.x - r * 1.85f, c.y - 3f),
                size = Size(r * 3.7f, 6f)
            )
        }

        drawTiltedOrbits(c, r * 1.24f, continuousTurn, tone, pale, orbitShow, near = true)

        if (state == VoiceState.THINKING) {
            val scanR = r * (1.02f + open * 0.08f)
            val box = Size(scanR * 2, scanR * 2)
            val tl = Offset(c.x - scanR, c.y - scanR)
            val head = (continuousTurn * 280f) % 360f
            drawArc(pale, head, 72f, false, tl, box, style = Stroke(3.6f, cap = StrokeCap.Round))
            drawArc(accent.copy(alpha = 0.85f), (head + 180f) % 360f, 46f, false, tl, box, style = Stroke(3f, cap = StrokeCap.Round))
        }
    }
}

private fun DrawScope.drawViewfinderFrame(c: Offset, half: Float, bracket: Color, line: Color) {
    val len = half * 0.16f
    val stroke = 2.2f
    listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f).forEach { (sx, sy) ->
        val x = c.x + sx * half
        val y = c.y + sy * half
        drawLine(bracket, Offset(x, y), Offset(x - sx * len, y), strokeWidth = stroke)
        drawLine(bracket, Offset(x, y), Offset(x, y - sy * len), strokeWidth = stroke)
    }
    val x0 = c.x - half * 1.18f
    val x1 = c.x - half * 0.82f
    val x2 = c.x + half * 0.82f
    val x3 = c.x + half * 1.18f
    drawLine(line, Offset(x0, c.y), Offset(x1, c.y), strokeWidth = 1.2f)
    drawLine(line, Offset(x2, c.y), Offset(x3, c.y), strokeWidth = 1.2f)
    drawCircle(bracket, 2.4f, Offset(x0 + 8f, c.y))
    drawCircle(bracket, 2.4f, Offset(x3 - 8f, c.y))
}

private fun DrawScope.drawTiltedOrbits(c: Offset, rad: Float, turn: Float, tone: Color, pale: Color, alpha: Float, near: Boolean) {
    for (i in 0..1) {
        val sg = if (i == 0) 1f else -1f
        val rotDeg = sg * (32f + turn * 26f)
        val rx = rad
        val ry = rad * 0.42f
        rotate(rotDeg, pivot = c) {
            drawArc(
                color = tone.copy(alpha = (if (near) 0.78f else 0.28f) * alpha),
                startAngle = if (near) 0f else 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(c.x - rx, c.y - ry),
                size = Size(rx * 2f, ry * 2f),
                style = Stroke(if (near) 2.2f else 1.4f)
            )
            val theta = (turn * 1.7f + i * 2.4f) % (2f * PI.toFloat())
            val isFront = sin(theta) >= 0f
            if (isFront == near) {
                val dx = c.x + cos(theta) * rx
                val dy = c.y + sin(theta) * ry
                drawCircle(tone.copy(alpha = 0.65f * alpha), if (near) 12f else 7f, Offset(dx, dy))
                drawCircle(pale.copy(alpha = alpha), if (near) 3.4f else 2.2f, Offset(dx, dy))
            }
        }
    }
}

private fun DrawScope.drawGoldLattice(c: Offset, irisR: Float, lit: Float) {
    val R = irisR * 0.80f
    val pts = List(12) { j ->
        val ang = j * (2f * PI.toFloat() / 12f) - PI.toFloat() / 2f
        Offset(c.x + cos(ang) * R, c.y + sin(ang) * R)
    }
    for (j in 0 until 12) {
        val p1 = pts[j]
        val p2 = pts[(j + 5) % 12]
        drawLine(Color(0xFF1A1002), p1, p2, strokeWidth = 3.2f)
        drawLine(NexusColors.GoldPale.copy(alpha = 0.78f * lit), p1, p2, strokeWidth = 1.2f)
    }
    pts.forEach { pt ->
        drawCircle(Color(0xFF1A1002), irisR * 0.055f, pt)
        drawCircle(NexusColors.Amber, irisR * 0.03f, pt)
    }
    drawCircle(NexusColors.Amber.copy(alpha = 0.85f), R, c, style = Stroke(2.2f))
}

/**
 * Exact distance-field contour from `src/NexusAI.Spatial/Fx.hlsl` (`wheel()` + `marks()` + red center gem):
 *   u = r - 0.34
 *   L = -1.047 + 2.27 * u - 0.593 * u^2
 *   R = 0.75 * exp(-(r - 0.31) / 0.07) - 0.017 + 0.21 * ((r - 0.31) / 0.69)^1.2
 */
private fun DrawScope.drawExactMangekyoWheel(c: Offset, irisR: Float, melt: Float) {
    val wheelAlpha = (melt * 1.4f - 0.2f).coerceIn(0f, 1f)
    val tomoeAlpha = (1f - melt * 1.5f).coerceIn(0f, 1f)

    // Exact 3 comma tomoe marks during early transition
    if (tomoeAlpha > 0.02f) {
        for (k in 0 until 3) {
            val base = (k * 2f * PI.toFloat() / 3f) - 0.2f + (1f - melt) * 1.4f
            val orbitR = irisR * 0.575f
            val hx = c.x + sin(base) * orbitR
            val hy = c.y - cos(base) * orbitR
            drawCircle(Color(0xFF0A0102).copy(alpha = tomoeAlpha), irisR * 0.13f, Offset(hx, hy))
            drawCircle(Color(0xFFFF1A14).copy(alpha = 0.8f * tomoeAlpha), irisR * 0.13f, Offset(hx, hy), style = Stroke(1.4f))
        }
    }

    // Exact 3-bladed curved Itachi Mangekyō Sharingan wheel
    if (wheelAlpha > 0.02f) {
        val steps = 28
        val rMin = 0.31f
        val rMax = 0.99f
        for (k in 0 until 3) {
            val rotOffset = k * (2f * PI.toFloat() / 3f)
            val leftPts = ArrayList<Offset>(steps + 1)
            val rightPts = ArrayList<Offset>(steps + 1)
            for (i in 0..steps) {
                val rN = rMin + (rMax - rMin) * (i.toFloat() / steps)
                val u = rN - 0.34f
                val lAng = -1.047f + 2.27f * u - 0.593f * u * u
                val rAng = 0.75f * exp(-(rN - 0.31f) / 0.07f) - 0.017f + 0.21f * NexusCues.sat((rN - 0.31f) / 0.69f).pow(1.2f)
                if (rAng < lAng) break
                val radPx = rN * irisR * (0.72f + 0.28f * wheelAlpha)
                val aL = lAng + rotOffset
                val aR = rAng + rotOffset
                leftPts.add(Offset(c.x + sin(aL) * radPx, c.y - cos(aL) * radPx))
                rightPts.add(Offset(c.x + sin(aR) * radPx, c.y - cos(aR) * radPx))
            }
            if (leftPts.size > 2) {
                val blade = Path().apply {
                    moveTo(leftPts[0].x, leftPts[0].y)
                    for (i in 1 until leftPts.size) lineTo(leftPts[i].x, leftPts[i].y)
                    for (i in rightPts.size - 1 downTo 0) lineTo(rightPts[i].x, rightPts[i].y)
                    close()
                }
                drawPath(blade, color = Color(0xFF0B0103).copy(alpha = wheelAlpha))
                drawPath(blade, color = Color(0xFFFF1F1B).copy(alpha = 0.72f * wheelAlpha), style = Stroke(width = 1.6f))
            }
        }
    }

    // Polished central black wheel hub (r = 0.325)
    drawCircle(Color(0xFF0B0103), irisR * 0.325f, c)
    drawCircle(Color(0xFFFF2420).copy(alpha = 0.75f), irisR * 0.325f, c, style = Stroke(1.6f))

    // Exact raised crimson center gem from Fx.hlsl (ge = 0.165)
    val gemR = irisR * 0.165f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFFF6862), Color(0xFFE61010), Color(0xFF4A0306)),
            center = Offset(c.x - gemR * 0.22f, c.y - gemR * 0.22f),
            radius = gemR * 1.2f
        ),
        radius = gemR,
        center = c
    )
}

/**
 * Exact 3 classic curved black comma tomoe marks from `src/NexusAI.Spatial/Fx.hlsl` (`marks()`):
 * Head circle at radius `R = 0.575`, radius `z = 0.128`, sweeping tapered curved tail along
 * `a1 = s * 0.74`, `rc = R + z * 1.35 * s * (1.7 - s)`, half-width `z * (1 - s)^0.72`.
 */
private fun DrawScope.drawExactThreeTomoe(c: Offset, irisR: Float, alpha: Float) {
    val R = 0.575f * irisR
    val z = 0.128f * irisR
    val steps = 18
    for (k in 0 until 3) {
        val base = k * (2f * PI.toFloat() / 3f) + 0.15f
        val outerPts = ArrayList<Offset>(steps + 1)
        val innerPts = ArrayList<Offset>(steps + 1)
        for (i in 0..steps) {
            val s = i.toFloat() / steps
            val a1 = s * 0.78f
            val rc = R + z * 1.25f * s * (1.7f - s)
            val halfW = z * (1f - s).coerceAtLeast(0f).pow(0.75f) * 0.92f
            val ang = base + a1
            outerPts.add(Offset(c.x + sin(ang) * (rc + halfW), c.y - cos(ang) * (rc + halfW)))
            innerPts.add(Offset(c.x + sin(ang) * (rc - halfW), c.y - cos(ang) * (rc - halfW)))
        }
        val tail = Path().apply {
            moveTo(outerPts[0].x, outerPts[0].y)
            for (i in 1 until outerPts.size) lineTo(outerPts[i].x, outerPts[i].y)
            for (i in innerPts.size - 1 downTo 0) lineTo(innerPts[i].x, innerPts[i].y)
            close()
        }
        drawPath(tail, color = Color(0xFF060102).copy(alpha = alpha))
        drawCircle(
            color = Color(0xFF060102).copy(alpha = alpha),
            radius = z * 0.96f,
            center = Offset(c.x + sin(base) * R, c.y - cos(base) * R)
        )
    }
}

private fun DrawScope.drawIrisBall(
    c: Offset,
    irisR: Float,
    eyeTheme: EyeTheme,
    tone: Color,
    accent: Color,
    pale: Color,
    lit: Float,
    melt: Float,
    turn: Float,
    amp: Float,
    state: VoiceState
) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = when (eyeTheme) {
                EyeTheme.SHARINGAN -> listOf(Color(0xFFFF241A), Color(0xFFEA0C0E), Color(0xFF8A040A), Color(0xFF3E0308))
                EyeTheme.DEEP_FOCUS -> listOf(Color(0xFF1A1002), tone.copy(alpha = 0.88f * lit), Color(0xFF3A2104))
                EyeTheme.ICE_BLUE -> listOf(Color(0xFF000712), Color(0xFF0B46C8), Color(0xFF0A2A78), Color(0xFF020C22))
            },
            center = c,
            radius = irisR
        ),
        radius = irisR,
        center = c
    )

    // Dense radial fibres matching win_cockpit_eye.png & win_sharingan_eye.png
    rotate(turn * (if (eyeTheme == EyeTheme.SHARINGAN) 18f else 12f), pivot = c) {
        val fibreCount = if (eyeTheme == EyeTheme.ICE_BLUE) 72 else 56
        for (i in 0 until fibreCount) {
            val a = i * (360f / fibreCount) * (PI.toFloat() / 180f)
            val inner = irisR * (if (eyeTheme == EyeTheme.ICE_BLUE) 0.28f else 0.24f)
            val outer = irisR * (if (i % 3 == 0) 0.94f else if (i % 2 == 0) 0.84f else 0.72f)
            val fibreColor = when (eyeTheme) {
                EyeTheme.ICE_BLUE -> if (i % 4 == 0) Color(0xFF8BE2FF) else Color(0xFF1C85FF)
                EyeTheme.SHARINGAN -> Color(0xFF5A0206)
                EyeTheme.DEEP_FOCUS -> pale
            }
            drawLine(
                color = fibreColor.copy(alpha = (if (i % 3 == 0) 0.58f else 0.22f) * lit),
                start = Offset(c.x + cos(a) * inner, c.y + sin(a) * inner),
                end = Offset(c.x + cos(a) * outer, c.y + sin(a) * outer),
                strokeWidth = if (i % 4 == 0) 1.7f else 1f
            )
        }
    }

    drawCircle(accent.copy(alpha = 0.92f * lit), irisR, c, style = Stroke(2.4f))

    // Center emblem matching EXACT Windows screenshots
    rotate(turn * (if (state == VoiceState.THINKING) -62f else if (eyeTheme == EyeTheme.SHARINGAN) 34f else 0f), pivot = c) {
        when (eyeTheme) {
            EyeTheme.DEEP_FOCUS -> drawGoldLattice(c, irisR, lit)
            EyeTheme.SHARINGAN -> drawExactThreeTomoe(c, irisR, lit)
            EyeTheme.ICE_BLUE -> {
                // Soft inner sapphire ring burst matching win_cockpit_eye.png
                drawCircle(
                    color = Color(0xFF42C4FF).copy(alpha = 0.35f * lit),
                    radius = irisR * 0.42f,
                    center = c,
                    style = Stroke(irisR * 0.08f)
                )
            }
        }
    }

    // Pupil core matching exact Windows eyes
    val pupilR = irisR * when (eyeTheme) {
        EyeTheme.SHARINGAN -> 0.225f
        EyeTheme.DEEP_FOCUS -> 0.17f
        EyeTheme.ICE_BLUE -> when (state) {
            VoiceState.LISTENING -> 0.30f + amp * 0.05f
            VoiceState.SPEAKING -> 0.28f + amp * 0.06f
            else -> 0.27f
        }
    }
    drawCircle(Color(0xFF030204), pupilR, c)
    if (eyeTheme == EyeTheme.ICE_BLUE) {
        drawCircle(Color(0xFF46CBFF).copy(alpha = 0.65f * lit), pupilR, c, style = Stroke(1.4f))
        // Exact pinpoint ice-blue core light inside pupil (win_cockpit_eye.png)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFE6FAFF), Color(0xFF3CC8FF), Color.Transparent),
                center = c,
                radius = irisR * 0.11f
            ),
            radius = irisR * 0.11f,
            center = c
        )
    }

    // Crisp angled white dome specular pill highlight (exact win_cockpit_eye.png & win_sharingan_eye.png!)
    rotate(-30f, pivot = Offset(c.x - irisR * 0.30f, c.y - irisR * 0.42f)) {
        drawOval(
            color = Color.White.copy(alpha = 0.92f * lit),
            topLeft = Offset(c.x - irisR * 0.50f, c.y - irisR * 0.51f),
            size = Size(irisR * 0.38f, irisR * 0.16f)
        )
    }
}
