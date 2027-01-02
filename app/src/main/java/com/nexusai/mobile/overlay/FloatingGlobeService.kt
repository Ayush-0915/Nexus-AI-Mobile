package com.nexusai.mobile.overlay

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.nexusai.mobile.MainActivity
import com.nexusai.mobile.NexusApp
import com.nexusai.mobile.core.VoiceState
import com.nexusai.mobile.core.VoiceUiState
import com.nexusai.mobile.voice.SoundFx
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Floating Siri-style Nexus AI home-screen globe overlay (`SYSTEM_ALERT_WINDOW`).
 * - Tap globe: immediately activates Siri-style 4-edge iridescent screen glow + compact floating
 *   voice capsule right on top of the home screen / any app and starts live Groq Whisper listening.
 * - Drag globe: smoothly snaps to any corner.
 * - Long-press globe: quick menu (See screen / Open full HUD / Hide).
 */
class FloatingGlobeService : Service() {
    companion object {
        const val ACTION_SHOW = "com.nexusai.mobile.overlay.SHOW"
        const val ACTION_HIDE = "com.nexusai.mobile.overlay.HIDE"
        const val ACTION_INVOKE_SIRI = "com.nexusai.mobile.overlay.INVOKE"
        private const val CHANNEL_ID = "nexus_globe_overlay"
        private const val NOTIF_ID = 4107
        private const val PREF = "nexus_globe_prefs"
        private const val KEY_CORNER = "corner"
        private const val KEY_SEEING = "seeing"

        @Volatile var isRunning = false
            private set

        fun canDraw(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun show(context: Context): Boolean {
            if (!canDraw(context)) return false
            val intent = Intent(context, FloatingGlobeService::class.java).setAction(ACTION_SHOW)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            return true
        }

        fun hide(context: Context) {
            context.stopService(Intent(context, FloatingGlobeService::class.java))
        }
    }

    private lateinit var wm: WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var globeView: GlobeView? = null
    private var edgeGlowView: SiriEdgeGlowView? = null
    private var siriSheet: LinearLayout? = null
    private var menuView: LinearLayout? = null

    private var siriStateLabel: TextView? = null
    private var siriUserLine: TextView? = null
    private var siriReplyLine: TextView? = null
    private var siriWaveView: SiriWaveView? = null
    private var siriConfirmRow: LinearLayout? = null
    private var siriMicBtn: TextView? = null

    private lateinit var globeParams: WindowManager.LayoutParams
    private var seeing = false
    private var siriOpen = false

    private val app: NexusApp get() = application as NexusApp

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        seeing = getSharedPreferences(PREF, MODE_PRIVATE).getBoolean(KEY_SEEING, false)
        startAsForeground()
        showGlobe()
        observeVoiceState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_INVOKE_SIRI -> invokeSiri()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        scope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        dismissSiri(stopVoice = false)
        removeMenu()
        globeView?.stopAnim()
        globeView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        globeView = null
        super.onDestroy()
    }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun observeVoiceState() {
        scope.launch {
            app.voiceController.ui.collectLatest { ui ->
                globeView?.updateVoice(ui.state, ui.amplitude)
                edgeGlowView?.updateVoice(ui.state, ui.amplitude)
                siriWaveView?.updateVoice(ui.state, ui.amplitude)
                updateSiriText(ui)
            }
        }
    }

    private fun startAsForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Nexus Corner Globe", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows when Nexus AI Siri-style globe is active over other apps"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val hideIntent = PendingIntent.getService(
            this, 1,
            Intent(this, FloatingGlobeService::class.java).setAction(ACTION_HIDE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notifBuilder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        val notif = notifBuilder
            .setContentTitle(if (seeing) "Nexus AI · Screen Watch Active" else "Nexus AI · Ready (Tap Globe)")
            .setContentText("Tap the floating globe anywhere to talk like Siri.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openIntent)
            .addAction(0, "Hide", hideIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showGlobe() {
        val density = resources.displayMetrics.density
        val sizePx = (66 * density).toInt()
        val marginPx = (14 * density).toInt()
        globeParams = WindowManager.LayoutParams(
            sizePx, sizePx, overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        val dm = resources.displayMetrics
        val savedCorner = getSharedPreferences(PREF, MODE_PRIVATE).getString(KEY_CORNER, "br") ?: "br"
        globeParams.x = if (savedCorner.contains("l")) marginPx else dm.widthPixels - sizePx - marginPx
        globeParams.y = if (savedCorner.contains("t")) (92 * density).toInt() else dm.heightPixels - sizePx - (112 * density).toInt()

        val gv = GlobeView(this).apply { setSeeing(seeing) }
        globeView = gv

        var startX = 0; var startY = 0
        var touchX = 0f; var touchY = 0f
        var moved = false
        var longPressed = false
        val longPressRunnable = Runnable {
            if (!moved) {
                longPressed = true
                toggleQuickMenu()
            }
        }

        gv.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = globeParams.x; startY = globeParams.y
                    touchX = ev.rawX; touchY = ev.rawY
                    moved = false
                    longPressed = false
                    mainHandler.postDelayed(longPressRunnable, 520L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - touchX).toInt()
                    val dy = (ev.rawY - touchY).toInt()
                    if (!moved && (abs(dx) > 12 || abs(dy) > 12)) {
                        moved = true
                        mainHandler.removeCallbacks(longPressRunnable)
                        removeMenu()
                    }
                    if (moved) {
                        globeParams.x = (startX + dx).coerceIn(0, dm.widthPixels - sizePx)
                        globeParams.y = (startY + dy).coerceIn((32 * density).toInt(), dm.heightPixels - sizePx - (42 * density).toInt())
                        try { wm.updateViewLayout(gv, globeParams) } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    if (longPressed) return@setOnTouchListener true
                    if (!moved) {
                        removeMenu()
                        invokeSiri()
                    } else {
                        val isLeft = globeParams.x + sizePx / 2 < dm.widthPixels / 2
                        val isTop = globeParams.y + sizePx / 2 < dm.heightPixels / 2
                        val corner = (if (isTop) "t" else "b") + (if (isLeft) "l" else "r")
                        globeParams.x = if (isLeft) marginPx else dm.widthPixels - sizePx - marginPx
                        globeParams.y = if (isTop) (92 * density).toInt() else dm.heightPixels - sizePx - (112 * density).toInt()
                        getSharedPreferences(PREF, MODE_PRIVATE).edit().putString(KEY_CORNER, corner).apply()
                        try { wm.updateViewLayout(gv, globeParams) } catch (_: Exception) {}
                    }
                    true
                }
                else -> false
            }
        }

        wm.addView(gv, globeParams)
    }

    private fun invokeSiri() {
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            return
        }
        if (!siriOpen) {
            showSiriOverlay()
            app.soundFx.play(SoundFx.Cue.WAKE)
        }
        app.voiceController.toggleListening()
    }

    private fun showSiriOverlay() {
        if (siriOpen) return
        siriOpen = true
        val d = resources.displayMetrics.density
        val dm = resources.displayMetrics

        // 1. Full-screen touch-passthrough iridescent Siri 4-edge glow
        val glow = SiriEdgeGlowView(this)
        val glowParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        edgeGlowView = glow
        runCatching { wm.addView(glow, glowParams) }

        // 2. Compact floating frosted Siri glass capsule
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * d).toInt(), (13 * d).toInt(), (16 * d).toInt(), (12 * d).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E80A101D"))
                cornerRadius = 24 * d
                setStroke((1.2f * d).toInt().coerceAtLeast(1), Color.parseColor("#757DD3FC"))
            }
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val stateLbl = TextView(this).apply {
            text = "NEXUS · LISTENING"
            setTextColor(Color.parseColor("#7DD3FC"))
            textSize = 10.5f
            letterSpacing = 0.14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = TextView(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#98AEBC"))
            textSize = 15f
            setPadding((8 * d).toInt(), (2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt())
            setOnClickListener { dismissSiri(stopVoice = true) }
        }
        headerRow.addView(stateLbl)
        headerRow.addView(closeBtn)

        val userLine = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor("#9BB0C2"))
            textSize = 12.5f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
            setPadding(0, (5 * d).toInt(), 0, 0)
        }

        val replyLine = TextView(this).apply {
            text = "Listening…"
            setTextColor(Color.parseColor("#F1F6F9"))
            textSize = 16.5f
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, (3 * d).toInt(), 0, (6 * d).toInt())
        }

        val wave = SiriWaveView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (26 * d).toInt())
        }

        // Inline Confirm / Cancel row for Call / SMS / WhatsApp right on home screen
        val confirmRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, (8 * d).toInt(), 0, (2 * d).toInt())
        }
        fun confirmPill(label: String, bgHex: String, fgHex: String, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 11.5f
            setTextColor(Color.parseColor(fgHex))
            setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = 10 * d
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { onClick() }
        }
        confirmRow.addView(confirmPill("CANCEL", "#1E293B", "#CBD5E1") { app.voiceController.cancelPendingAction() })
        confirmRow.addView(confirmPill("CONFIRM", "#34D399", "#05070B") { app.voiceController.confirmPendingAction() })

        // Compact Siri action row
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (8 * d).toInt(), 0, 0)
        }
        fun actionBtn(label: String, fgHex: String, bgHex: String, weight: Float = 1f, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 11f
            setTextColor(Color.parseColor(fgHex))
            setPadding((6 * d).toInt(), (7 * d).toInt(), (6 * d).toInt(), (7 * d).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = 999f
                setStroke((1 * d).toInt().coerceAtLeast(1), Color.parseColor("#387DD3FC"))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { onClick() }
        }
        val micBtn = actionBtn("🎙 LISTEN", "#05070B", "#7DD3FC", 1.25f) { app.voiceController.toggleListening() }
        val pauseBtn = actionBtn("⏸ PAUSE", "#CBD5E1", "#162032", 1f) { app.voiceController.pauseListening() }
        val openBtn = actionBtn("↗ HUD", "#7DD3FC", "#101A2B", 0.9f) {
            dismissSiri(stopVoice = false)
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        btnRow.addView(micBtn)
        btnRow.addView(pauseBtn)
        btnRow.addView(openBtn)

        card.addView(headerRow)
        card.addView(userLine)
        card.addView(replyLine)
        card.addView(wave)
        card.addView(confirmRow)
        card.addView(btnRow)

        siriStateLabel = stateLbl
        siriUserLine = userLine
        siriReplyLine = replyLine
        siriWaveView = wave
        siriConfirmRow = confirmRow
        siriMicBtn = micBtn
        siriSheet = card

        val sideMargin = (14 * d).toInt()
        val sheetParams = WindowManager.LayoutParams(
            dm.widthPixels - sideMargin * 2,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (188 * d).toInt()
        }
        runCatching { wm.addView(card, sheetParams) }
        updateSiriText(app.voiceController.ui.value)
    }

    private fun updateSiriText(ui: VoiceUiState) {
        if (!siriOpen) return
        siriStateLabel?.text = when {
            ui.pendingAction != null -> "CONFIRM ${ui.pendingAction.channel.label}"
            else -> "NEXUS · ${ui.state.label.uppercase()}"
        }
        if (ui.liveCaption.isNotBlank()) {
            siriUserLine?.visibility = View.VISIBLE
            siriUserLine?.text = ui.liveCaption
        } else {
            siriUserLine?.visibility = View.GONE
        }
        siriReplyLine?.text = when {
            !ui.errorText.isNullOrBlank() -> ui.errorText
            ui.assistantCaption.isNotBlank() && ui.state != VoiceState.LISTENING -> ui.assistantCaption
            ui.state == VoiceState.LISTENING -> "Listening…"
            ui.state == VoiceState.THINKING -> "Thinking…"
            ui.state == VoiceState.PAUSED -> "Paused — tap Listen to continue."
            else -> "How can I help?"
        }
        siriConfirmRow?.visibility = if (ui.pendingAction != null) View.VISIBLE else View.GONE
        siriMicBtn?.text = when (ui.state) {
            VoiceState.LISTENING -> "● STOP"
            VoiceState.SPEAKING -> "⚡ INTERRUPT"
            else -> "🎙 LISTEN"
        }
    }

    private fun dismissSiri(stopVoice: Boolean) {
        if (!siriOpen && edgeGlowView == null && siriSheet == null) return
        siriOpen = false
        if (stopVoice) app.voiceController.pauseListening()
        edgeGlowView?.stopAnim()
        edgeGlowView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        edgeGlowView = null
        siriWaveView?.stopAnim()
        siriSheet?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        siriSheet = null
        siriStateLabel = null
        siriUserLine = null
        siriReplyLine = null
        siriWaveView = null
        siriConfirmRow = null
        siriMicBtn = null
    }

    private fun toggleQuickMenu() {
        if (menuView != null) {
            removeMenu()
            return
        }
        val d = resources.displayMetrics.density
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EB0B121B"))
                cornerRadius = 14 * d
                setStroke((1 * d).toInt().coerceAtLeast(1), Color.parseColor("#7080DBED"))
            }
        }

        val status = TextView(this).apply {
            text = if (seeing) "Nexus AI · SEEING" else "Nexus AI · Quick Menu"
            setTextColor(if (seeing) Color.parseColor("#5CD698") else Color.parseColor("#80DBED"))
            textSize = 12f
            setPadding(0, 0, 0, (6 * d).toInt())
        }
        panel.addView(status)

        fun pill(label: String, colorHex: String, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            setTextColor(Color.parseColor(colorHex))
            textSize = 13f
            setPadding((10 * d).toInt(), (7 * d).toInt(), (10 * d).toInt(), (7 * d).toInt())
            setOnClickListener { onClick() }
        }

        panel.addView(pill(if (seeing) "See screen: ON" else "See screen: OFF", "#F1F6F9") {
            seeing = !seeing
            getSharedPreferences(PREF, MODE_PRIVATE).edit().putBoolean(KEY_SEEING, seeing).apply()
            globeView?.setSeeing(seeing)
            startAsForeground()
            removeMenu()
        })
        panel.addView(pill("Open full HUD", "#80DBED") {
            removeMenu()
            dismissSiri(stopVoice = false)
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        })
        panel.addView(pill("Hide globe", "#98AEBC") {
            removeMenu()
            stopSelf()
        })

        val dm = resources.displayMetrics
        val mp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val onRight = globeParams.x > dm.widthPixels / 2
            x = if (onRight) (globeParams.x - (168 * d).toInt()).coerceAtLeast((12 * d).toInt()) else globeParams.x
            y = if (globeParams.y > dm.heightPixels / 2) globeParams.y - (142 * d).toInt() else globeParams.y + (72 * d).toInt()
        }
        menuView = panel
        wm.addView(panel, mp)
    }

    private fun removeMenu() {
        menuView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        menuView = null
    }

    /** Full-screen touch-passthrough iridescent 4-edge glow mimicking Apple Intelligence / Siri. */
    private class SiriEdgeGlowView(context: Context) : View(context) {
        private var phase = 0f
        private var amp = 0f
        private var active = true
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            maskFilter = BlurMaskFilter(38f, BlurMaskFilter.Blur.NORMAL)
        }
        private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val anim = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 3200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
        }

        init {
            setLayerType(LAYER_TYPE_SOFTWARE, null)
            anim.start()
        }

        fun updateVoice(state: VoiceState, level: Float) {
            active = state == VoiceState.LISTENING || state == VoiceState.THINKING || state == VoiceState.SPEAKING
            amp = level.coerceIn(0f, 1f)
            invalidate()
        }

        fun stopAnim() { anim.cancel() }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val colors = intArrayOf(
                Color.parseColor("#38BDF8"),
                Color.parseColor("#818CF8"),
                Color.parseColor("#C084FC"),
                Color.parseColor("#F472B6"),
                Color.parseColor("#22D3EE"),
                Color.parseColor("#38BDF8")
            )
            val mat = android.graphics.Matrix().apply { setRotate(phase, w / 2f, h / 2f) }
            val shader = SweepGradient(w / 2f, h / 2f, colors, null).apply { setLocalMatrix(mat) }
            val glowW = (if (active) 28f else 14f) + amp * 24f
            strokePaint.shader = shader
            strokePaint.strokeWidth = glowW
            strokePaint.alpha = if (active) (185 + (amp * 65).toInt()).coerceAtMost(250) else 105
            canvas.drawRoundRect(glowW * 0.35f, glowW * 0.35f, w - glowW * 0.35f, h - glowW * 0.35f, 76f, 76f, strokePaint)

            innerPaint.shader = shader
            innerPaint.strokeWidth = 5f + amp * 4f
            innerPaint.alpha = if (active) 220 else 120
            canvas.drawRoundRect(4f, 4f, w - 4f, h - 4f, 78f, 78f, innerPaint)
        }
    }

    /** Multi-ribbon Siri audio wave reacting smoothly to real microphone & Charon amplitude. */
    private class SiriWaveView(context: Context) : View(context) {
        private var phase = 0f
        private var amp = 0.08f
        private var state = VoiceState.IDLE
        private val path = Path()
        private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val anim = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
            duration = 1400L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
        }

        init { anim.start() }

        fun updateVoice(nextState: VoiceState, level: Float) {
            state = nextState
            amp = level.coerceIn(0f, 1f)
            invalidate()
        }

        fun stopAnim() { anim.cancel() }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val midY = h / 2f
            val active = state == VoiceState.LISTENING || state == VoiceState.SPEAKING || state == VoiceState.THINKING
            val strength = if (active) (0.28f + amp * 0.72f) else 0.12f

            val ribbons = listOf(
                Triple("#38BDF8", 1.0f, 0f),
                Triple("#A78BFA", 0.78f, 1.8f),
                Triple("#F472B6", 0.62f, 3.6f)
            )
            ribbons.forEachIndexed { idx, (hex, scale, offset) ->
                path.reset()
                val steps = 48
                for (i in 0..steps) {
                    val u = i.toFloat() / steps
                    val x = u * w
                    val env = sin(u * Math.PI).toFloat()
                    val y = midY + sin((u * 9.5 + phase * (1.2 + idx * 0.35) + offset)).toFloat() * (midY * 0.85f * env * scale * strength)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                wavePaint.shader = LinearGradient(
                    0f, 0f, w, 0f,
                    intArrayOf(Color.TRANSPARENT, Color.parseColor(hex), Color.TRANSPARENT),
                    null,
                    Shader.TileMode.CLAMP
                )
                wavePaint.strokeWidth = 3.5f - idx * 0.6f
                wavePaint.alpha = if (active) 235 else 110
                canvas.drawPath(path, wavePaint)
            }
        }
    }

    private class GlobeView(context: Context) : View(context) {
        private var phase = 0f
        private var seeing = false
        private var voiceState = VoiceState.IDLE
        private var amp = 0f
        private val clipPath = Path()
        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dotRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CC070B12") }

        private val pulse = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
            duration = 3800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
        }

        init { pulse.start() }

        fun setSeeing(on: Boolean) {
            seeing = on
            invalidate()
        }

        fun updateVoice(state: VoiceState, level: Float) {
            voiceState = state
            amp = level.coerceIn(0f, 1f)
            invalidate()
        }

        fun stopAnim() { pulse.cancel() }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val maxR = minOf(w, h) * 0.44f
            val active = voiceState == VoiceState.LISTENING || voiceState == VoiceState.SPEAKING || voiceState == VoiceState.THINKING
            val breathe = 1f + 0.045f * sin(phase.toDouble()).toFloat() + (if (active) amp * 0.12f else 0f)
            val r = maxR * 0.78f * breathe

            val auraColor = when {
                active -> Color.parseColor("#99A78BFA")
                seeing -> Color.parseColor("#6634D399")
                else -> Color.parseColor("#6638BDF8")
            }
            auraPaint.shader = RadialGradient(
                cx, cy, maxR * (if (active || seeing) 1.15f else 1.04f),
                intArrayOf(auraColor, Color.parseColor("#336366F1"), Color.TRANSPARENT),
                floatArrayOf(0.2f, 0.65f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, maxR * 1.12f, auraPaint)

            shadowPaint.shader = RadialGradient(
                cx, cy + r * 0.16f, r * 1.15f,
                intArrayOf(Color.parseColor("#70000000"), Color.TRANSPARENT),
                floatArrayOf(0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy + r * 0.12f, r * 1.15f, shadowPaint)

            clipPath.reset()
            clipPath.addCircle(cx, cy, r, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipPath)

            basePaint.shader = RadialGradient(
                cx - r * 0.2f, cy - r * 0.28f, r * 1.25f,
                if (seeing) intArrayOf(Color.parseColor("#0D3B3E"), Color.parseColor("#071C2E"), Color.parseColor("#040914"))
                else intArrayOf(Color.parseColor("#112D58"), Color.parseColor("#0A1533"), Color.parseColor("#050914")),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r, basePaint)

            val speedMul = if (active) 2.2f else 1.0f
            val s1 = sin((phase * speedMul).toDouble()).toFloat()
            val c1 = cos((phase * speedMul).toDouble()).toFloat()
            val s2 = sin((phase * speedMul * 1.3f + 2.1f).toDouble()).toFloat()
            val c2 = cos((phase * speedMul * 1.3f + 2.1f).toDouble()).toFloat()
            val s3 = sin((phase * speedMul * 0.85f + 4.2f).toDouble()).toFloat()
            val c3 = cos((phase * speedMul * 0.85f + 4.2f).toDouble()).toFloat()

            fun drawBloom(bx: Float, by: Float, br: Float, inner: Int, mid: Int) {
                blobPaint.shader = RadialGradient(
                    bx, by, br,
                    intArrayOf(inner, mid, Color.TRANSPARENT),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(bx, by, br, blobPaint)
            }

            if (active) {
                // Full Siri / Apple Intelligence electric cyan + violet + magenta aurora when listening/speaking
                drawBloom(cx + c1 * r * 0.44f, cy + s1 * r * 0.36f, r * 0.96f, Color.parseColor("#EE38BDF8"), Color.parseColor("#990EA5E9"))
                drawBloom(cx + c2 * r * 0.40f, cy + s2 * r * 0.42f, r * 0.92f, Color.parseColor("#EEC084FC"), Color.parseColor("#887C3AED"))
                drawBloom(cx + c3 * r * 0.36f, cy + s3 * r * 0.38f, r * 0.82f, Color.parseColor("#CCF472B6"), Color.parseColor("#66EC4899"))
            } else if (seeing) {
                drawBloom(cx + c1 * r * 0.42f, cy + s1 * r * 0.36f, r * 0.92f, Color.parseColor("#EE6EE7B7"), Color.parseColor("#9910B981"))
                drawBloom(cx + c2 * r * 0.40f, cy + s2 * r * 0.40f, r * 0.88f, Color.parseColor("#DD7DD3FC"), Color.parseColor("#880284C7"))
                drawBloom(cx + c3 * r * 0.34f, cy + s3 * r * 0.38f, r * 0.78f, Color.parseColor("#CCECFEFF"), Color.parseColor("#6638BDF8"))
            } else {
                drawBloom(cx + c1 * r * 0.42f, cy + s1 * r * 0.34f, r * 0.95f, Color.parseColor("#EE7DD3FC"), Color.parseColor("#990EA5E9"))
                drawBloom(cx + c2 * r * 0.38f, cy + s2 * r * 0.42f, r * 0.90f, Color.parseColor("#CCA78BFA"), Color.parseColor("#776366F1"))
                drawBloom(cx + c3 * r * 0.34f, cy + s3 * r * 0.36f, r * 0.76f, Color.parseColor("#DDE0F2FE"), Color.parseColor("#6638BDF8"))
            }

            glassPaint.shader = RadialGradient(
                cx - r * 0.30f, cy - r * 0.36f, r * 0.65f,
                intArrayOf(Color.parseColor("#A8FFFFFF"), Color.parseColor("#24FFFFFF"), Color.TRANSPARENT),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx - r * 0.24f, cy - r * 0.28f, r * 0.62f, glassPaint)
            canvas.restore()

            rimPaint.strokeWidth = r * 0.055f
            rimPaint.color = when {
                active -> Color.parseColor("#CCF0ABFC")
                seeing -> Color.parseColor("#88A7F3D0")
                else -> Color.parseColor("#88BAE6FD")
            }
            canvas.drawCircle(cx, cy, r, rimPaint)

            val dx = cx + r * 0.72f
            val dy = cy - r * 0.70f
            canvas.drawCircle(dx, dy, r * 0.16f, dotRingPaint)
            dotPaint.color = when {
                voiceState == VoiceState.LISTENING -> Color.parseColor("#F472B6")
                active -> Color.parseColor("#A78BFA")
                seeing -> Color.parseColor("#38BDF8")
                else -> Color.parseColor("#34D399")
            }
            canvas.drawCircle(dx, dy, r * 0.105f, dotPaint)
        }
    }
}
