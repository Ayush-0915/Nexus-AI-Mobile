package com.nexusai.mobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import com.nexusai.mobile.overlay.FloatingGlobeService
import com.nexusai.mobile.ui.NexusRoot
import com.nexusai.mobile.voice.SoundFx
import com.nexusai.mobile.voice.WakeWordService

data class SharedPayload(val text: String? = null, val uri: Uri? = null, val id: Long = System.currentTimeMillis())

class MainActivity : ComponentActivity() {
    private var pendingMicAction: (() -> Unit)? = null
    private var pendingContactsAction: (() -> Unit)? = null
    private val incomingShare = mutableStateOf<SharedPayload?>(null)

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingMicAction?.invoke()
        }
        pendingMicAction = null
    }

    private val contactsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingContactsAction?.invoke()
        }
        pendingContactsAction = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as NexusApp
        app.soundFx.play(SoundFx.Cue.START)
        app.voiceController.onRequestContactsPermission = { onGranted ->
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_CONTACTS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                onGranted()
            } else {
                pendingContactsAction = onGranted
                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
            }
        }
        captureShareIntent(intent)

        setContent {
            NexusRoot(
                app = app,
                incomingShare = incomingShare.value,
                onShareConsumed = { incomingShare.value = null },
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

        handleWakeIntent(intent, app)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        captureShareIntent(intent)
        handleWakeIntent(intent, application as NexusApp)
    }

    private fun captureShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotEmpty() }
        if (streamUri != null || sharedText != null) {
            incomingShare.value = SharedPayload(text = sharedText, uri = streamUri)
        }
    }

    private fun handleWakeIntent(intent: Intent?, app: NexusApp) {
        if (intent?.getBooleanExtra(WakeWordService.EXTRA_AUTO_LISTEN, false) != true) return
        intent.removeExtra(WakeWordService.EXTRA_AUTO_LISTEN)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            app.voiceController.startListening()
        }
    }
}
