package com.nexusai.mobile.voice

import android.content.Context
import android.media.MediaPlayer
import com.nexusai.mobile.R
import com.nexusai.mobile.core.SecurePrefs

/**
 * Plays the exact Nexus AI v2 synthesized sound cues bundled in `res/raw/`,
 * matching `assets/sounds/v2/` and synchronized with `assets/cues.json`.
 */
class SoundFx(
    private val context: Context,
    private val prefs: SecurePrefs
) {
    enum class Cue(val resId: Int) {
        START(R.raw.startup),
        SHUTDOWN(R.raw.shutdown),
        LISTEN(R.raw.listen),
        HEARD(R.raw.heard),
        WAKE(R.raw.wake),
        DONE(R.raw.done),
        WARN(R.raw.warning),
        ERROR(R.raw.warning),
        DISMISS(R.raw.dismiss),
        TICK(R.raw.tick),
        OPEN(R.raw.panel),
        CLOSE(R.raw.dismiss),
        REVEAL(R.raw.reveal),
        SHIFT(R.raw.shift),
        ACTIVATE(R.raw.activate),
        ADVANCED(R.raw.advanced), // Sharingan deepening transition (3.9s synced to cues.json)
        LATTICE(R.raw.lattice),   // Deep Focus 12-point lattice transition
        RELAX(R.raw.relax),       // Return to Nexus Blue (0.9s synced to cues.json)
        RESEARCH(R.raw.research),
        TASK(R.raw.task),
        CURSOR(R.raw.cursor)
    }

    private var activeTransition: MediaPlayer? = null

    fun play(cue: Cue) {
        if (!prefs.soundEffectsEnabled) return
        runCatching {
            val mp = MediaPlayer.create(context, cue.resId) ?: return
            mp.setOnCompletionListener { it.release() }
            if (cue == Cue.ADVANCED || cue == Cue.RELAX || cue == Cue.LATTICE || cue == Cue.START) {
                activeTransition?.runCatching {
                    if (isPlaying) stop()
                    release()
                }
                activeTransition = mp
            }
            mp.start()
        }
    }
}
