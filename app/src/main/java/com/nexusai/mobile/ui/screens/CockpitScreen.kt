package com.nexusai.mobile.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexusai.mobile.core.EyeTheme
import com.nexusai.mobile.core.LanguageMode
import com.nexusai.mobile.core.VoiceState
import com.nexusai.mobile.core.VoiceUiState
import com.nexusai.mobile.ui.components.BlueprintBackdrop
import com.nexusai.mobile.ui.components.ChamferGlassCard
import com.nexusai.mobile.ui.components.NexusHeaderLogo
import com.nexusai.mobile.ui.components.NexusOrb
import com.nexusai.mobile.ui.components.VoiceWaveformBars
import com.nexusai.mobile.ui.theme.AnekFont
import com.nexusai.mobile.ui.theme.NexusColors
import com.nexusai.mobile.ui.theme.OxaniumFont

/**
 * Approved next-gen Nexus AI Mobile Cockpit combining Concepts 1 & 2:
 * - Siri-style animated 4-edge ambient glow pulsing with real voice amplitude
 * - Compact chamfered top header with GROQ · CHARON status & mode toggle pill
 * - Larger glowing Oculus eye + taller 31-bar symmetrical audio waveform
 * - Frameless editorial two-line transcript (dim user quote above, bold white reply below)
 * - Compact Pause · Glowing Mic · Keyboard pill dock (expandable input bar on tap)
 */
@Composable
fun CockpitScreen(
    ui: VoiceUiState,
    eyeTheme: EyeTheme,
    languageMode: LanguageMode,
    providerLabel: String,
    hasApiKey: Boolean,
    onTalkClick: () -> Unit,
    onPauseClick: () -> Unit,
    onToggleVoiceReply: () -> Unit,
    onCycleTheme: () -> Unit,
    onSubmitText: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onMinimizeToGlobe: () -> Unit,
    onConfirmPendingAction: () -> Unit = {},
    onCancelPendingAction: () -> Unit = {}
) {
    val accent = NexusColors.accentFor(eyeTheme)
    val core = NexusColors.coreFor(eyeTheme)
    val pale = NexusColors.paleFor(eyeTheme)
    var typed by remember { mutableStateOf("") }
    var showKeyboard by remember { mutableStateOf(false) }
    var wavePhase by remember { mutableFloatStateOf(0f) }

    val isActiveVoice = ui.state == VoiceState.LISTENING || ui.state == VoiceState.SPEAKING

    LaunchedEffect(isActiveVoice) {
        var prev = 0L
        while (isActiveVoice) {
            withFrameNanos { nanos ->
                val dt = if (prev == 0L) 0.016f else ((nanos - prev) / 1_000_000_000f).coerceAtMost(0.05f)
                prev = nanos
                wavePhase += dt
            }
        }
    }

    val shortThemeLabel = when (eyeTheme) {
        EyeTheme.ICE_BLUE -> "ICE"
        EyeTheme.DEEP_FOCUS -> "FOCUS"
        EyeTheme.SHARINGAN -> "SHARINGAN"
    }

    BlueprintBackdrop(
        eyeTheme = eyeTheme,
        edgeGlowActive = isActiveVoice || ui.state == VoiceState.THINKING,
        amplitude = ui.amplitude
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Sleek chamfered top status pill (Concept 1)
            ChamferGlassCard(eyeTheme = eyeTheme, chamfer = 10.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NexusHeaderLogo(
                            eyeTheme = eyeTheme,
                            isActive = isActiveVoice,
                            size = 34.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "NEXUS AI",
                                fontFamily = OxaniumFont,
                                fontSize = 14.sp,
                                letterSpacing = 2.2.sp,
                                color = NexusColors.Ice
                            )
                            Text(
                                text = "GROQ · CHARON · ${ui.state.label.uppercase()}",
                                fontFamily = OxaniumFont,
                                fontSize = 9.sp,
                                letterSpacing = 0.9.sp,
                                color = accent
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(accent.copy(alpha = 0.14f))
                                .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(99.dp))
                                .clickable { onMinimizeToGlobe() }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "HOME",
                                fontFamily = OxaniumFont,
                                fontSize = 9.5.sp,
                                letterSpacing = 1.sp,
                                color = pale
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(accent.copy(alpha = 0.14f))
                                .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(99.dp))
                                .clickable { onCycleTheme() }
                                .padding(horizontal = 11.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = shortThemeLabel,
                                fontFamily = OxaniumFont,
                                fontSize = 9.5.sp,
                                letterSpacing = 1.sp,
                                color = pale
                            )
                        }
                        IconButton(onClick = onToggleVoiceReply, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = if (ui.voiceRepliesEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                                contentDescription = "Toggle voice reply",
                                tint = if (ui.voiceRepliesEnabled) accent else NexusColors.InkDim,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }

            if (!hasApiKey) {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(NexusColors.Surface.copy(alpha = 0.85f))
                        .border(1.dp, NexusColors.Amber.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .clickable { onOpenSettings() }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "Add Groq + Gemini (Charon) keys in Settings. Offline IST time, math & units already work.",
                        fontFamily = AnekFont,
                        fontSize = 12.sp,
                        color = NexusColors.Amber
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            // Larger centerpiece Oculus eye
            NexusOrb(
                state = ui.state,
                eyeTheme = eyeTheme,
                amplitude = ui.amplitude,
                size = 286.dp,
                onClick = onTalkClick
            )

            Spacer(Modifier.height(6.dp))

            // Taller glowing symmetrical 31-bar audio waveform (Concepts 1 & 2)
            VoiceWaveformBars(
                amplitude = ui.amplitude,
                isActive = isActiveVoice,
                phase = wavePhase,
                color = accent
            )

            Spacer(Modifier.height(14.dp))

            // Frameless two-line transcript readout (Concept 2 — no boxy clutter!)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (ui.liveCaption.isNotBlank() && ui.errorText.isNullOrBlank()) {
                    Text(
                        text = ui.liveCaption,
                        fontFamily = AnekFont,
                        fontWeight = FontWeight.Normal,
                        fontSize = 15.sp,
                        color = NexusColors.InkDim,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    text = when {
                        !ui.errorText.isNullOrBlank() -> ui.errorText
                        ui.assistantCaption.isNotBlank() && ui.state != VoiceState.LISTENING -> ui.assistantCaption
                        ui.state == VoiceState.LISTENING -> "Listening…"
                        ui.state == VoiceState.THINKING -> "Thinking…"
                        ui.state == VoiceState.PAUSED -> "Paused locally."
                        else -> "How can I help?"
                    },
                    fontFamily = AnekFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    color = if (!ui.errorText.isNullOrBlank()) NexusColors.Amber else NexusColors.Ice,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    text = (ui.activeEngineLabel.ifBlank { "${languageMode.label} · $providerLabel" }).uppercase(),
                    fontFamily = OxaniumFont,
                    fontSize = 9.5.sp,
                    letterSpacing = 1.2.sp,
                    color = accent.copy(alpha = 0.78f)
                )
            }

            Spacer(Modifier.weight(1f))

            // Safety-first Confirm / Cancel card for voice Call, SMS & WhatsApp
            ui.pendingAction?.let { pending ->
                ChamferGlassCard(eyeTheme = eyeTheme, chamfer = 12.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "CONFIRM ${pending.channel.label}",
                                fontFamily = OxaniumFont,
                                fontSize = 10.sp,
                                letterSpacing = 1.4.sp,
                                color = accent
                            )
                            Text(
                                text = pending.phoneNumber,
                                fontFamily = OxaniumFont,
                                fontSize = 9.5.sp,
                                color = NexusColors.InkDim
                            )
                        }
                        Text(
                            text = if (pending.message.isNotBlank()) "${pending.contactName}: \"${pending.message}\"" else "Dial ${pending.contactName}",
                            fontFamily = AnekFont,
                            fontSize = 14.sp,
                            color = NexusColors.Ice,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(NexusColors.Surface2)
                                    .border(1.dp, NexusColors.borderFor(eyeTheme), RoundedCornerShape(8.dp))
                                    .clickable { onCancelPendingAction() }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("CANCEL", fontFamily = OxaniumFont, fontSize = 11.sp, color = NexusColors.InkDim)
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(NexusColors.Green)
                                    .clickable { onConfirmPendingAction() }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("CONFIRM", fontFamily = OxaniumFont, fontSize = 11.sp, color = NexusColors.BgDeep)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            // Compact quick-action chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                QuickChip("Time IST", accent) { onSubmitText("what time is it") }
                QuickChip("Weather", accent) { onSubmitText("weather") }
                QuickChip("128 * 45", accent) { onSubmitText("128 * 45") }
            }

            Spacer(Modifier.height(14.dp))

            // Approved compact voice pill dock: Pause · Luminous Mic · Keyboard (Concept 2)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(NexusColors.glassTintFor(eyeTheme).copy(alpha = 0.88f))
                    .border(1.dp, accent.copy(alpha = 0.34f), RoundedCornerShape(99.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(NexusColors.Surface2.copy(alpha = 0.9f))
                        .clickable { onPauseClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Pause,
                        contentDescription = "Pause",
                        tint = NexusColors.InkDim,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = if (ui.state == VoiceState.LISTENING) {
                                    listOf(pale, accent, core)
                                } else {
                                    listOf(accent.copy(alpha = 0.92f), core.copy(alpha = 0.85f))
                                }
                            )
                        )
                        .border(1.5.dp, pale.copy(alpha = 0.65f), CircleShape)
                        .clickable { onTalkClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (ui.state == VoiceState.PAUSED) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        contentDescription = "Talk",
                        tint = NexusColors.BgDeep,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(if (showKeyboard) accent.copy(alpha = 0.22f) else NexusColors.Surface2.copy(alpha = 0.9f))
                        .clickable { showKeyboard = !showKeyboard },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Keyboard,
                        contentDescription = "Type command",
                        tint = if (showKeyboard) accent else NexusColors.InkDim,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Expandable rounded text bar (cleanly hidden until keyboard icon tapped!)
            AnimatedVisibility(visible = showKeyboard) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { typed = it },
                        placeholder = {
                            Text(
                                "Ask in English, Hindi, or Hinglish…",
                                fontFamily = AnekFont,
                                fontSize = 14.sp,
                                color = NexusColors.InkFaint
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(99.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accent,
                            unfocusedBorderColor = NexusColors.borderFor(eyeTheme),
                            focusedContainerColor = NexusColors.Surface,
                            unfocusedContainerColor = NexusColors.Surface,
                            focusedTextColor = NexusColors.Ice,
                            unfocusedTextColor = NexusColors.Ice,
                            cursorColor = accent
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = if (typed.isBlank()) 0.3f else 1f))
                            .clickable(enabled = typed.isNotBlank()) {
                                onSubmitText(typed)
                                typed = ""
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Send,
                            contentDescription = "Send",
                            tint = NexusColors.BgDeep,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickChip(
    label: String,
    accent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(NexusColors.Surface.copy(alpha = 0.78f))
            .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(99.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            fontFamily = AnekFont,
            fontSize = 12.sp,
            color = accent.copy(alpha = 0.94f)
        )
    }
}
