package com.nexusai.mobile

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.nexusai.mobile.overlay.FloatingGlobeService
import com.nexusai.mobile.voice.SoundFx
import com.nexusai.mobile.voice.WakeWordService

/**
 * Invoked by Android when the user triggers their Default Digital Assistant
 * (long-press Power button, swipe from bottom corner, or hardware assist button).
 */
class AssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val app = application as? NexusApp
        app?.soundFx?.play(SoundFx.Cue.WAKE)

        if (FloatingGlobeService.canDraw(this) && !FloatingGlobeService.isRunning) {
            FloatingGlobeService.show(this)
        }

        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(WakeWordService.EXTRA_AUTO_LISTEN, true)
        }
        startActivity(launch)
        finish()
        overridePendingTransition(0, 0)
    }
}
