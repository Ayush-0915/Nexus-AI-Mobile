package com.nexusai.mobile.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import com.nexusai.mobile.AssistActivity

/**
 * Registers Nexus AI in Android's Default Digital Assistant picker (Settings -> Default apps -> Digital assistant).
 * Long-pressing Power or swiping up from a bottom corner opens Nexus AI straight into listening mode.
 */
class NexusVoiceInteractionService : VoiceInteractionService()

class NexusVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        NexusVoiceInteractionSession(this)
}

class NexusVoiceInteractionSession(context: Context) : VoiceInteractionSession(context) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        context.startActivity(
            Intent(context, AssistActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        hide()
    }
}
