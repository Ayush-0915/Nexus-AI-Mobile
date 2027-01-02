package com.nexusai.mobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.nexusai.mobile.overlay.FloatingGlobeService
import com.nexusai.mobile.ui.NexusRoot
import com.nexusai.mobile.voice.SoundFx

class MainActivity : ComponentActivity() {
    private var pendingMicAction: (() -> Unit)? = null

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingMicAction?.invoke()
        }
        pendingMicAction = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as NexusApp
        app.soundFx.play(SoundFx.Cue.START)

        setContent {
            NexusRoot(
                app = app,
                onRequestMicPermission = { onGranted ->
                    val granted = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        onGranted()
                    } else {
                        pendingMicAction = onGranted
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onMinimizeToGlobe = {
                    if (FloatingGlobeService.canDraw(this)) {
                        FloatingGlobeService.show(this)
                        moveTaskToBack(true)
                    } else {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                        )
                    }
                }
            )
        }
    }
}
