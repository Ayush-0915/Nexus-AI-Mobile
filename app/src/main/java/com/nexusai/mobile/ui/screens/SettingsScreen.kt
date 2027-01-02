package com.nexusai.mobile.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexusai.mobile.R
import com.nexusai.mobile.core.AiProvider
import com.nexusai.mobile.core.EyeTheme
import com.nexusai.mobile.core.LanguageMode
import com.nexusai.mobile.core.SecurePrefs
import com.nexusai.mobile.core.VoiceEngine
import com.nexusai.mobile.ui.components.BlueprintBackdrop
import com.nexusai.mobile.ui.components.ChamferGlassCard
import com.nexusai.mobile.ui.theme.AnekFont
import com.nexusai.mobile.ui.theme.NexusColors
import com.nexusai.mobile.ui.theme.OxaniumFont

@Composable
fun SettingsScreen(
    prefs: SecurePrefs,
    eyeTheme: EyeTheme,
    languageMode: LanguageMode,
    onThemeChange: (EyeTheme) -> Unit,
    onLanguageChange: (LanguageMode) -> Unit,
    onVoiceRepliesChange: (Boolean) -> Unit
) {
    val accent = NexusColors.accentFor(eyeTheme)
    var selectedProviderId by remember { mutableStateOf(prefs.activeProviderId) }
    val provider = AiProvider.byId(selectedProviderId)
    var apiKey by remember(selectedProviderId) { mutableStateOf(prefs.getApiKey(selectedProviderId)) }
    var model by remember(selectedProviderId) { mutableStateOf(prefs.getModel(selectedProviderId)) }
    var customUrl by remember { mutableStateOf(prefs.customBaseUrl) }
    var voiceEngine by remember { mutableStateOf(prefs.voiceEngine) }
    var charonKey by remember { mutableStateOf(prefs.getApiKey("gemini")) }
    var charonSavedMsg by remember { mutableStateOf("") }
    var sfxEnabled by remember { mutableStateOf(prefs.soundEffectsEnabled) }
    var repliesEnabled by remember { mutableStateOf(prefs.voiceRepliesEnabled) }
    var savedBanner by remember { mutableStateOf("") }

    BlueprintBackdrop(eyeTheme = eyeTheme) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("SETTINGS", fontFamily = OxaniumFont, fontSize = 15.sp, letterSpacing = 2.sp, color = accent)

            // AI Provider & Key
            ChamferGlassCard(eyeTheme = eyeTheme) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("CHAT PROVIDER (GEMINI IS TTS-ONLY)", fontFamily = OxaniumFont, fontSize = 10.sp, letterSpacing = 1.2.sp, color = accent)
                    AiProvider.ALL.filter { it.id != "gemini" }.chunked(3).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { p ->
                                val active = p.id == selectedProviderId
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (active) accent.copy(0.18f) else NexusColors.Bg)
                                        .border(1.dp, if (active) accent else NexusColors.LineDim, RoundedCornerShape(4.dp))
                                        .clickable {
                                            selectedProviderId = p.id
                                            prefs.activeProviderId = p.id
                                            savedBanner = ""
                                        }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(p.name.substringBefore(" "), fontFamily = OxaniumFont, fontSize = 10.sp, color = if (active) accent else NexusColors.InkDim)
                                }
                            }
                        }
                    }

                    Text(provider.note, fontFamily = AnekFont, fontSize = 12.sp, color = NexusColors.InkDim)

                    if (provider.id == "custom") {
                        OutlinedTextField(
                            value = customUrl,
                            onValueChange = { customUrl = it },
                            label = { Text("HTTPS Base URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(6.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = accent,
                                unfocusedBorderColor = NexusColors.borderFor(eyeTheme),
                                focusedTextColor = NexusColors.Ice,
                                unfocusedTextColor = NexusColors.Ice
                            )
                        )
                    }

                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("${provider.name} API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accent,
                            unfocusedBorderColor = NexusColors.borderFor(eyeTheme),
                            focusedTextColor = NexusColors.Ice,
                            unfocusedTextColor = NexusColors.Ice
                        )
                    )

                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("Model ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accent,
                            unfocusedBorderColor = NexusColors.borderFor(eyeTheme),
                            focusedTextColor = NexusColors.Ice,
                            unfocusedTextColor = NexusColors.Ice
                        )
                    )

                    Button(
                        onClick = {
                            prefs.activeProviderId = selectedProviderId
                            prefs.setApiKey(selectedProviderId, apiKey)
                            prefs.setModel(selectedProviderId, model)
                            if (selectedProviderId == "custom") prefs.customBaseUrl = customUrl
                            savedBanner = "Saved ${provider.name} locally."
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = NexusColors.BgDeep),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("SAVE PROVIDER KEY", fontFamily = OxaniumFont)
                    }
                    if (savedBanner.isNotBlank()) Text(savedBanner, fontFamily = AnekFont, fontSize = 12.sp, color = NexusColors.Green)
                }
            }

            // Voice & Language Lock
            ChamferGlassCard(eyeTheme = eyeTheme) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("VOICE & LANGUAGE LOCK", fontFamily = OxaniumFont, fontSize = 10.sp, letterSpacing = 1.2.sp, color = accent)
                    Text(
                        "STT + Brain: Groq (Whisper + Llama 3.3) · Voice ONLY: Gemini Charon TTS",
                        fontFamily = AnekFont,
                        fontSize = 12.sp,
                        color = NexusColors.InkDim
                    )
                    OutlinedTextField(
                        value = charonKey,
                        onValueChange = { charonKey = it; charonSavedMsg = "" },
                        label = { Text("Gemini API Key (Charon voice ONLY)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accent,
                            unfocusedBorderColor = NexusColors.borderFor(eyeTheme),
                            focusedTextColor = NexusColors.Ice,
                            unfocusedTextColor = NexusColors.Ice
                        )
                    )
                    Button(
                        onClick = {
                            prefs.setApiKey("gemini", charonKey)
                            if (prefs.getApiKey("groq").isNotEmpty()) {
                                prefs.activeProviderId = "groq"
                                selectedProviderId = "groq"
                            }
                            charonSavedMsg = if (charonKey.isNotBlank()) "Saved Gemini key for Charon TTS ONLY." else "Cleared Charon key."
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = NexusColors.BgDeep),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("SAVE CHARON VOICE KEY", fontFamily = OxaniumFont)
                    }
                    if (charonSavedMsg.isNotBlank()) Text(charonSavedMsg, fontFamily = AnekFont, fontSize = 12.sp, color = NexusColors.Green)
                    VoiceEngine.entries.filter { it != VoiceEngine.GEMINI_LIVE }.forEach { engine ->
                        val selected = engine == voiceEngine
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (selected) accent.copy(0.14f) else NexusColors.Bg)
                                .border(1.dp, if (selected) accent else NexusColors.LineDim, RoundedCornerShape(4.dp))
                                .clickable { voiceEngine = engine; prefs.voiceEngine = engine }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(engine.label, fontFamily = AnekFont, fontSize = 14.sp, color = if (selected) accent else NexusColors.Ice)
                        }
                    }

                    Spacer(Modifier.height(2.dp))
                    Text("LANGUAGE LOCK", fontFamily = OxaniumFont, fontSize = 10.sp, color = NexusColors.InkDim)
                    LanguageMode.entries.forEach { lang ->
                        val selected = lang == languageMode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (selected) accent.copy(0.14f) else NexusColors.Bg)
                                .border(1.dp, if (selected) accent else NexusColors.LineDim, RoundedCornerShape(4.dp))
                                .clickable { onLanguageChange(lang) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(lang.label, fontFamily = AnekFont, fontSize = 14.sp, color = if (selected) accent else NexusColors.Ice)
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Spoken replies", fontFamily = AnekFont, fontSize = 14.sp, color = NexusColors.Ice)
                        Switch(
                            checked = repliesEnabled,
                            onCheckedChange = { repliesEnabled = it; onVoiceRepliesChange(it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = NexusColors.BgDeep, checkedTrackColor = accent)
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Original Nexus v2 sound cues", fontFamily = AnekFont, fontSize = 14.sp, color = NexusColors.Ice)
                        Switch(
                            checked = sfxEnabled,
                            onCheckedChange = { sfxEnabled = it; prefs.soundEffectsEnabled = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = NexusColors.BgDeep, checkedTrackColor = accent)
                        )
                    }
                }
            }

            // Hey Nexus background wake-word listener
            ChamferGlassCard(eyeTheme = eyeTheme) {
                val context = androidx.compose.ui.platform.LocalContext.current
                var wakeOn by remember { mutableStateOf(com.nexusai.mobile.voice.WakeWordService.isRunning || com.nexusai.mobile.voice.WakeWordService.isEnabled(context)) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("“HEY NEXUS” WAKE WORD", fontFamily = OxaniumFont, fontSize = 10.sp, letterSpacing = 1.2.sp, color = accent)
                    Text(
                        "Listens locally in the background (no Groq cost while waiting). Say “Hey Nexus” or “Nexus” — or speak a full action like “Hey Nexus turn on flashlight” without opening the app.",
                        fontFamily = AnekFont,
                        fontSize = 12.sp,
                        color = NexusColors.InkDim
                    )
                    Button(
                        onClick = {
                            if (wakeOn || com.nexusai.mobile.voice.WakeWordService.isRunning) {
                                com.nexusai.mobile.voice.WakeWordService.stop(context)
                                wakeOn = false
                            } else {
                                val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                                    context,
                                    android.Manifest.permission.RECORD_AUDIO
                                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                                if (hasMic) {
                                    com.nexusai.mobile.voice.WakeWordService.start(context)
                                    wakeOn = true
                                } else {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            android.net.Uri.parse("package:${context.packageName}")
                                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = NexusColors.BgDeep),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (wakeOn) "STOP “HEY NEXUS” LISTENER" else "ENABLE “HEY NEXUS”", fontFamily = OxaniumFont)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, NexusColors.borderFor(eyeTheme), RoundedCornerShape(6.dp))
                            .clickable {
                                val intent = android.content.Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS)
                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { context.startActivity(intent) }
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text("Set as Default Assistant (Power / corner swipe)", fontFamily = AnekFont, fontSize = 12.sp, color = accent)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, NexusColors.borderFor(eyeTheme), RoundedCornerShape(6.dp))
                            .clickable {
                                val intent = android.content.Intent(
                                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    android.net.Uri.parse("package:${context.packageName}")
                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { context.startActivity(intent) }
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text("Keep active in background (Battery exemption)", fontFamily = AnekFont, fontSize = 12.sp, color = accent)
                    }
                }
            }

            // Floating corner globe overlay (over normal Android home screen & other apps)
            ChamferGlassCard(eyeTheme = eyeTheme) {
                val context = androidx.compose.ui.platform.LocalContext.current
                var globeOn by remember { mutableStateOf(com.nexusai.mobile.overlay.FloatingGlobeService.isRunning) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("FLOATING CORNER GLOBE", fontFamily = OxaniumFont, fontSize = 10.sp, letterSpacing = 1.2.sp, color = accent)
                    Text(
                        "Shows a small draggable Nexus AI globe in any corner over your normal phone home screen and other apps (Online / Seeing indicator).",
                        fontFamily = AnekFont,
                        fontSize = 12.sp,
                        color = NexusColors.InkDim
                    )
                    Button(
                        onClick = {
                            if (globeOn || com.nexusai.mobile.overlay.FloatingGlobeService.isRunning) {
                                com.nexusai.mobile.overlay.FloatingGlobeService.hide(context)
                                globeOn = false
                            } else if (com.nexusai.mobile.overlay.FloatingGlobeService.canDraw(context)) {
                                globeOn = com.nexusai.mobile.overlay.FloatingGlobeService.show(context)
                            } else {
                                val intent = android.content.Intent(
                                    android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    android.net.Uri.parse("package:${context.packageName}")
                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = NexusColors.BgDeep),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (globeOn) "HIDE CORNER GLOBE" else if (com.nexusai.mobile.overlay.FloatingGlobeService.canDraw(context)) "SHOW CORNER GLOBE" else "ALLOW OVERLAY PERMISSION",
                            fontFamily = OxaniumFont
                        )
                    }
                }
            }

            // Aperture Mode selector with real desktop Nexus AI preview screenshots
            ChamferGlassCard(eyeTheme = eyeTheme) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("OCULUS THEME & TRANSITIONS", fontFamily = OxaniumFont, fontSize = 10.sp, letterSpacing = 1.2.sp, color = accent)
                    EyeTheme.entries.forEach { t ->
                        val selected = t == eyeTheme
                        val tAccent = NexusColors.accentFor(t)
                        val previewRes = when (t) {
                            EyeTheme.ICE_BLUE -> R.drawable.hud_cockpit
                            EyeTheme.DEEP_FOCUS -> R.drawable.hud_deep_focus
                            EyeTheme.SHARINGAN -> R.drawable.hud_sharingan
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) tAccent.copy(0.14f) else NexusColors.Bg)
                                .border(1.dp, if (selected) tAccent else NexusColors.LineDim, RoundedCornerShape(6.dp))
                                .clickable { onThemeChange(t) }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(previewRes),
                                contentDescription = t.label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 76.dp, height = 46.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .border(0.8.dp, tAccent.copy(0.45f), RoundedCornerShape(4.dp))
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(t.label, fontFamily = OxaniumFont, fontSize = 12.sp, color = if (selected) tAccent else NexusColors.Ice)
                                Text(t.note, fontFamily = AnekFont, fontSize = 11.5.sp, color = NexusColors.InkDim)
                            }
                        }
                    }
                }
            }

            // Direct GitHub Releases updater & in-app APK installer
            ChamferGlassCard(eyeTheme = eyeTheme) {
                val context = androidx.compose.ui.platform.LocalContext.current
                val updateScope = androidx.compose.runtime.rememberCoroutineScope()
                var checking by remember { mutableStateOf(false) }
                var downloading by remember { mutableStateOf(false) }
                var progress by remember { mutableStateOf(0) }
                var updateInfo by remember { mutableStateOf<com.nexusai.mobile.core.AppUpdater.UpdateInfo?>(null) }
                var statusText by remember { mutableStateOf("Installed version: v${com.nexusai.mobile.BuildConfig.VERSION_NAME}") }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("APP UPDATES (GITHUB)", fontFamily = OxaniumFont, fontSize = 10.sp, letterSpacing = 1.2.sp, color = accent)
                    Text(statusText, fontFamily = AnekFont, fontSize = 12.sp, color = if (updateInfo?.isNewer == true) NexusColors.Green else NexusColors.InkDim)
                    Button(
                        enabled = !checking && !downloading,
                        onClick = {
                            checking = true
                            statusText = "Checking GitHub Releases…"
                            updateScope.launch {
                                val res = com.nexusai.mobile.core.AppUpdater.checkForUpdate(context)
                                checking = false
                                res.onSuccess { info ->
                                    updateInfo = info
                                    statusText = if (info.isNewer) {
                                        "Update available: ${info.tag} (${com.nexusai.mobile.core.DocumentReader.formatBytes(info.apkSize)})"
                                    } else {
                                        "You have ${info.tag} (latest). Tap below to reinstall if needed."
                                    }
                                }.onFailure { err ->
                                    statusText = "Update check failed: ${err.message}"
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = NexusColors.BgDeep),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (checking) "CHECKING…" else "CHECK FOR UPDATES", fontFamily = OxaniumFont)
                    }
                    updateInfo?.let { info ->
                        Button(
                            enabled = !downloading,
                            onClick = {
                                downloading = true
                                progress = 0
                                statusText = "Downloading ${info.apkName}… 0%"
                                updateScope.launch {
                                    val res = com.nexusai.mobile.core.AppUpdater.downloadAndInstall(context, info) { pct ->
                                        progress = pct
                                        statusText = "Downloading ${info.apkName}… $pct%"
                                    }
                                    downloading = false
                                    res.onSuccess { msg -> statusText = msg }
                                        .onFailure { err -> statusText = "Install failed: ${err.message}" }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NexusColors.Green, contentColor = NexusColors.BgDeep),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (downloading) "DOWNLOADING $progress%" else "DOWNLOAD & INSTALL ${info.tag}", fontFamily = OxaniumFont)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, NexusColors.borderFor(eyeTheme), RoundedCornerShape(6.dp))
                            .clickable {
                                val intent = android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(com.nexusai.mobile.core.AppUpdater.RELEASES_URL)
                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { context.startActivity(intent) }
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text("Open GitHub Releases Page", fontFamily = AnekFont, fontSize = 12.sp, color = accent)
                    }
                }
            }

            // Live Weather & Optional Web Search
            ChamferGlassCard(eyeTheme = eyeTheme) {
                var weatherCity by remember { mutableStateOf(prefs.defaultWeatherCity) }
                var tavilyKey by remember { mutableStateOf(prefs.tavilyApiKey) }
                var liveSavedMsg by remember { mutableStateOf("") }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("LIVE WEATHER & WEB SEARCH", fontFamily = OxaniumFont, fontSize = 10.sp, letterSpacing = 1.2.sp, color = accent)
                    Text(
                        "Weather uses free keyless Open-Meteo for any Indian city. Optional free Tavily key unlocks live news, cricket scores & prices (otherwise DuckDuckGo / Wikipedia fallback is used).",
                        fontFamily = AnekFont,
                        fontSize = 12.sp,
                        color = NexusColors.InkDim
                    )
                    OutlinedTextField(
                        value = weatherCity,
                        onValueChange = { weatherCity = it; liveSavedMsg = "" },
                        label = { Text("Default Weather City (e.g., New Delhi, Mumbai)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accent,
                            unfocusedBorderColor = NexusColors.borderFor(eyeTheme),
                            focusedTextColor = NexusColors.Ice,
                            unfocusedTextColor = NexusColors.Ice
                        )
                    )
                    OutlinedTextField(
                        value = tavilyKey,
                        onValueChange = { tavilyKey = it; liveSavedMsg = "" },
                        label = { Text("Optional Tavily API Key (Live Web Search)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accent,
                            unfocusedBorderColor = NexusColors.borderFor(eyeTheme),
                            focusedTextColor = NexusColors.Ice,
                            unfocusedTextColor = NexusColors.Ice
                        )
                    )
                    Button(
                        onClick = {
                            prefs.defaultWeatherCity = weatherCity
                            prefs.tavilyApiKey = tavilyKey
                            liveSavedMsg = "Saved weather city & live search settings."
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = NexusColors.BgDeep),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("SAVE LIVE INFO SETTINGS", fontFamily = OxaniumFont)
                    }
                    if (liveSavedMsg.isNotBlank()) Text(liveSavedMsg, fontFamily = AnekFont, fontSize = 12.sp, color = NexusColors.Green)
                }
            }

            Text(
                text = "Nexus AI Android v${com.nexusai.mobile.BuildConfig.VERSION_NAME} · Zero telemetry · MIT License · Developed by Ayushh",
                fontFamily = OxaniumFont,
                fontSize = 10.sp,
                color = NexusColors.InkFaint
            )
        }
    }
}
