package com.nexusai.mobile

import android.app.Application
import com.nexusai.mobile.ai.CloudChatClient
import com.nexusai.mobile.core.ChatStore
import com.nexusai.mobile.core.PcSyncClient
import com.nexusai.mobile.core.SecurePrefs
import com.nexusai.mobile.voice.SoundFx
import com.nexusai.mobile.voice.VoiceController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class NexusApp : Application() {
    lateinit var prefs: SecurePrefs
        private set
    lateinit var chatStore: ChatStore
        private set
    lateinit var cloudChat: CloudChatClient
        private set
    lateinit var syncClient: PcSyncClient
        private set
    lateinit var soundFx: SoundFx
        private set
    lateinit var voiceController: VoiceController
        private set

    private val _chatRefresh = MutableStateFlow(0L)
    val chatRefresh: StateFlow<Long> = _chatRefresh.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        prefs = SecurePrefs(this)
        chatStore = ChatStore(this)
        cloudChat = CloudChatClient(prefs)
        syncClient = PcSyncClient(prefs)
        soundFx = SoundFx(this, prefs)
        voiceController = VoiceController(
            context = this,
            prefs = prefs,
            chatStore = chatStore,
            cloudChat = cloudChat,
            sfx = soundFx,
            onChatUpdated = { notifyChatUpdated() }
        )
    }

    fun notifyChatUpdated() {
        _chatRefresh.value = System.currentTimeMillis()
    }

    override fun onTerminate() {
        voiceController.release()
        super.onTerminate()
    }
}
