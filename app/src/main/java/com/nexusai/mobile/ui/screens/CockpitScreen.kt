package com.nexusai.mobile.ui.screens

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
    onOpenSettings: () -> Unit
) {
    val accent = NexusColors.accentFor(eyeTheme)
    val pale = NexusColors.paleFor(eyeTheme)
    var typed by remember { mutableStateOf("") }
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

    BlueprintBackdrop(eyeTheme = eyeTheme) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top HUD rail matching Windows cockpit.jpg with exact animated logo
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
                            size = 36.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "NEXUS AI",
                                fontFamily = OxaniumFont,
                                fontSize = 14.sp,
                                letterSpacing = 2.4.sp,
                                color = accent
                            )
                            Text(
                                text = "${ui.state.label.uppercase()} · ${languageMode.label.uppercase()}",
                                fontFamily = OxaniumFont,
                                fontSize = 9.sp,
                                letterSpacing = 0.8.sp,
                                color = NexusColors.InkDim
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                .clickable { onCycleTheme() }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = eyeTheme.label.uppercase(),
                                fontFamily = OxaniumFont,
                                fontSize = 9.5.sp,
                                letterSpacing = 0.8.sp,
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
                ChamferGlassCard(
                    eyeTheme = EyeTheme.DEEP_FOCUS,
                    chamfer = 8.dp,
                    onClick = onOpenSettings
                ) {
                    Text(
                        text = "Add a Gemini, Groq, or OpenRouter key in Settings to unlock AI voice replies. Offline math, units & world clock already work.",
                        fontFamily = AnekFont,
                        fontSize = 12.5.sp,
                        color = NexusColors.Amber
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            // Authentic Nexus AI Oculus orb with boot assembly & exact transition animations
            NexusOrb(
                state = ui.state,
                eyeTheme = eyeTheme,
                amplitude = ui.amplitude,
                size = 276.dp,
                onClick = onTalkClick
            )

            Spacer(Modifier.height(4.dp))

            // Symmetrical Voice Waveform Bars (exact match to Voice Assistant panel in cockpit.jpg)
            VoiceWaveformBars(
                amplitude = ui.amplitude,
                isActive = isActiveVoice,
                phase = wavePhase,
                color = accent
            )

            Spacer(Modifier.height(8.dp))

            // Answer / Caption readout inside subtle chamfered glass pill
            ChamferGlassCard(eyeTheme = eyeTheme, chamfer = 10.dp) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = when {
                            !ui.errorText.isNullOrBlank() -> ui.errorText
                            ui.assistantCaption.isNotBlank() && ui.state != VoiceState.LISTENING -> ui.assistantCaption
                            ui.liveCaption.isNotBlank() -> "\"${ui.liveCaption}\""
                            ui.state == VoiceState.LISTENING -> "Listening in English, Hindi, or Hinglish…"
                            ui.state == VoiceState.PAUSED -> "Paused locally. Say \"listen\" or tap Talk."
                            else -> "Tap the Oculus or ask anything."
                        },
                        fontFamily = AnekFont,
                        fontWeight = FontWeight.Light,
                        fontSize = 18.sp,
                        lineHeight = 24.sp,
                        color = when {
                            !ui.errorText.isNullOrBlank() -> NexusColors.Amber
                            ui.state == VoiceState.LISTENING -> accent
                            else -> NexusColors.Ice
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = ui.activeEngineLabel.ifBlank { providerLabel }.uppercase(),
                        fontFamily = OxaniumFont,
                        fontSize = 9.sp,
                        letterSpacing = 1.1.sp,
                        color = NexusColors.InkFaint
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            // Quick chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)
            ) {
                QuickChip("Time in Tokyo", accent) { onSubmitText("time in tokyo") }
                QuickChip("15 km in miles", accent) { onSubmitText("15 km in miles") }
                QuickChip("128 * 45", accent) { onSubmitText("128 * 45") }
            }

            Spacer(Modifier.height(10.dp))

            // Talk / Pause controls
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(NexusColors.Surface)
                        .border(1.dp, accent.copy(0.32f), CircleShape)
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
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(if (ui.state == VoiceState.LISTENING) accent else NexusColors.glassTintFor(eyeTheme))
                        .border(1.8.dp, accent, CircleShape)
                        .clickable { onTalkClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (ui.state == VoiceState.PAUSED) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        contentDescription = "Talk",
                        tint = if (ui.state == VoiceState.LISTENING) NexusColors.BgDeep else pale,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Command bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    placeholder = {
                        Text(
                            "Type in English, Hindi, or Hinglish…",
                            fontFamily = AnekFont,
                            fontSize = 14.sp,
                            color = NexusColors.InkFaint
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(6.dp),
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
                        .size(48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = if (typed.isBlank()) 0.25f else 1f))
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
                        modifier = Modifier.size(20.dp)
                    )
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
            .clip(RoundedCornerShape(4.dp))
            .background(NexusColors.Surface)
            .border(1.dp, accent.copy(0.32f), RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            fontFamily = AnekFont,
            fontSize = 11.5.sp,
            color = accent
        )
    }
}
