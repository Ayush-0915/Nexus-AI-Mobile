package com.nexusai.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.nexusai.mobile.NexusApp
import com.nexusai.mobile.SharedPayload
import com.nexusai.mobile.core.AiProvider
import com.nexusai.mobile.core.EyeTheme
import com.nexusai.mobile.core.PcSyncClient
import com.nexusai.mobile.ui.components.BottomDock
import com.nexusai.mobile.ui.components.NexusTab
import com.nexusai.mobile.ui.screens.ChatScreen
import com.nexusai.mobile.ui.screens.CockpitScreen
import com.nexusai.mobile.ui.screens.SettingsScreen
import com.nexusai.mobile.ui.screens.SyncScreen
import com.nexusai.mobile.ui.theme.NexusTheme
import com.nexusai.mobile.voice.SoundFx
import kotlinx.coroutines.launch

@Composable
fun NexusRoot(
    app: NexusApp,
    incomingShare: SharedPayload? = null,
    onShareConsumed: () -> Unit = {},
    onRequestMicPermission: (onGranted: () -> Unit) -> Unit,
    onMinimizeToGlobe: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(NexusTab.COCKPIT) }
    var eyeTheme by remember { mutableStateOf(app.prefs.eyeTheme) }
    var languageMode by remember { mutableStateOf(app.prefs.languageMode) }
    var messages by remember { mutableStateOf(app.chatStore.listRecent(200)) }
    var searchQuery by remember { mutableStateOf("") }
    var snapshot by remember { mutableStateOf(app.prefs.loadSnapshot()) }
    var queue by remember { mutableStateOf(app.prefs.loadSyncQueue()) }
    var syncStatus by remember { mutableStateOf("") }
    var isPaired by remember { mutableStateOf(app.syncClient.isPaired) }

    val voiceUi by app.voiceController.ui.collectAsState()
    val chatRefreshTick by app.chatRefresh.collectAsState()

    fun switchTheme(next: EyeTheme) {
        if (next == eyeTheme) return
        eyeTheme = next
        app.prefs.eyeTheme = next
        when (next) {
            EyeTheme.SHARINGAN -> app.soundFx.play(SoundFx.Cue.ADVANCED)
            EyeTheme.DEEP_FOCUS -> app.soundFx.play(SoundFx.Cue.LATTICE)
            EyeTheme.ICE_BLUE -> app.soundFx.play(SoundFx.Cue.RELAX)
        }
    }

    LaunchedEffect(chatRefreshTick, searchQuery) {
        messages = app.chatStore.listRecent(200, searchQuery)
    }

    LaunchedEffect(incomingShare?.id) {
        if (incomingShare != null) {
            tab = NexusTab.CHAT
            app.soundFx.play(SoundFx.Cue.OPEN)
        }
    }

    NexusTheme(eyeTheme = eyeTheme) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f)) {
                when (tab) {
                    NexusTab.COCKPIT -> CockpitScreen(
                        ui = voiceUi,
                        eyeTheme = eyeTheme,
                        languageMode = languageMode,
                        providerLabel = AiProvider.byId(app.prefs.activeProviderId).name,
                        hasApiKey = app.prefs.hasAnyKey(),
                        onTalkClick = {
                            onRequestMicPermission { app.voiceController.toggleListening() }
                        },
                        onPauseClick = { app.voiceController.pauseListening() },
                        onToggleVoiceReply = {
                            app.voiceController.setVoiceRepliesEnabled(!voiceUi.voiceRepliesEnabled)
                        },
                        onCycleTheme = {
                            val entries = EyeTheme.entries
                            switchTheme(entries[(entries.indexOf(eyeTheme) + 1) % entries.size])
                        },
                        onSubmitText = { text -> app.voiceController.submitText(text, fromVoice = false) },
                        onOpenSettings = { tab = NexusTab.SETTINGS; app.soundFx.play(SoundFx.Cue.OPEN) },
                        onMinimizeToGlobe = onMinimizeToGlobe,
                        onConfirmPendingAction = { app.voiceController.confirmPendingAction() },
                        onCancelPendingAction = { app.voiceController.cancelPendingAction() }
                    )

                    NexusTab.CHAT -> ChatScreen(
                        messages = messages,
                        eyeTheme = eyeTheme,
                        incomingShare = incomingShare,
                        onShareConsumed = onShareConsumed,
                        onSearch = { searchQuery = it },
                        onSend = { prompt, display -> app.voiceController.submitText(prompt, fromVoice = false, displayText = display) },
                        onExportMarkdown = { app.chatStore.exportAll(markdown = true) },
                        onClearAll = {
                            app.chatStore.clearAll()
                            app.notifyChatUpdated()
                            app.soundFx.play(SoundFx.Cue.DISMISS)
                        }
                    )

                    NexusTab.SYNC -> SyncScreen(
                        isPaired = isPaired,
                        syncUrl = app.prefs.syncUrl,
                        snapshot = snapshot,
                        queue = queue,
                        statusMessage = syncStatus,
                        eyeTheme = eyeTheme,
                        onPair = { link ->
                            val ok = app.syncClient.pair(link)
                            if (ok) {
                                isPaired = true
                                app.soundFx.play(SoundFx.Cue.ACTIVATE)
                                syncStatus = "Paired. Syncing…"
                                scope.launch {
                                    when (val r = app.syncClient.syncNow()) {
                                        is PcSyncClient.SyncResult.Ok -> {
                                            snapshot = r.snapshot
                                            queue = app.prefs.loadSyncQueue()
                                            syncStatus = "Up to date."
                                        }
                                        is PcSyncClient.SyncResult.Unauthorized -> syncStatus = r.message
                                        is PcSyncClient.SyncResult.Error -> syncStatus = r.message
                                    }
                                }
                            }
                            ok
                        },
                        onUnpair = {
                            app.syncClient.unpair()
                            isPaired = false
                            snapshot = null
                            queue = emptyList()
                            syncStatus = "Unpaired."
                            app.soundFx.play(SoundFx.Cue.DISMISS)
                        },
                        onSyncNow = {
                            scope.launch {
                                syncStatus = "Syncing…"
                                when (val r = app.syncClient.syncNow()) {
                                    is PcSyncClient.SyncResult.Ok -> {
                                        snapshot = r.snapshot
                                        queue = app.prefs.loadSyncQueue()
                                        syncStatus = if (r.flushed > 0) "Sent ${r.flushed} item(s) to PC." else "Up to date."
                                    }
                                    is PcSyncClient.SyncResult.Unauthorized -> syncStatus = r.message
                                    is PcSyncClient.SyncResult.Error -> syncStatus = r.message
                                }
                            }
                        },
                        onAddTask = { text ->
                            app.syncClient.enqueueTask(text)
                            app.soundFx.play(SoundFx.Cue.TASK)
                            queue = app.prefs.loadSyncQueue()
                            scope.launch { app.syncClient.syncNow(); queue = app.prefs.loadSyncQueue() }
                        },
                        onAddNote = { text ->
                            app.syncClient.enqueueNote(text)
                            app.soundFx.play(SoundFx.Cue.TASK)
                            queue = app.prefs.loadSyncQueue()
                            scope.launch { app.syncClient.syncNow(); queue = app.prefs.loadSyncQueue() }
                        },
                        onMarkDone = { id, title ->
                            app.syncClient.enqueueDone(id, title)
                            app.soundFx.play(SoundFx.Cue.DONE)
                            queue = app.prefs.loadSyncQueue()
                            scope.launch { app.syncClient.syncNow(); queue = app.prefs.loadSyncQueue() }
                        }
                    )

                    NexusTab.SETTINGS -> SettingsScreen(
                        prefs = app.prefs,
                        eyeTheme = eyeTheme,
                        languageMode = languageMode,
                        onThemeChange = { switchTheme(it) },
                        onLanguageChange = {
                            languageMode = it
                            app.prefs.languageMode = it
                            app.soundFx.play(SoundFx.Cue.SHIFT)
                        },
                        onVoiceRepliesChange = { enabled ->
                            app.voiceController.setVoiceRepliesEnabled(enabled)
                        }
                    )
                }
            }
            BottomDock(
                current = tab,
                eyeTheme = eyeTheme,
                onSelect = { next ->
                    if (next != tab) {
                        tab = next
                        app.soundFx.play(SoundFx.Cue.TICK)
                    }
                }
            )
        }
    }
}
