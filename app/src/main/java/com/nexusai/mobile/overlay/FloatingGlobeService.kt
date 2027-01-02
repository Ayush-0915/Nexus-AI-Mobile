package com.nexusai.mobile.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import com.nexusai.mobile.MainActivity
import kotlin.math.abs

/**
 * Floating corner Nexus AI mini-globe overlay (SYSTEM_ALERT_WINDOW).
 * Stays visible as a compact draggable globe in any screen corner when the user is on the normal
 * Android home screen or inside another app, showing Online / Seeing status at a glance.
 */
class FloatingGlobeService : Service() {
    companion object {
        const val ACTION_SHOW = "com.nexusai.mobile.overlay.SHOW"
        const val ACTION_HIDE = "com.nexusai.mobile.overlay.HIDE"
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
    private var globeView: GlobeView? = null
    private var menuView: LinearLayout? = null
    private lateinit var globeParams: WindowManager.LayoutParams
    private var seeing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        seeing = getSharedPreferences(PREF, MODE_PRIVATE).getBoolean(KEY_SEEING, false)
        startAsForeground()
        showGlobe()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_HIDE) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        removeMenu()
        globeView?.stopAnim()
        globeView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        globeView = null
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Nexus Corner Globe", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows when Nexus AI mini-globe is active over other apps"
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
            .setContentTitle(if (seeing) "Nexus AI · Screen Watch Active" else "Nexus AI · Online")
            .setContentText("Floating corner globe is active. Tap to open Nexus AI.")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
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
        val sizePx = (64 * density).toInt()
        val marginPx = (14 * density).toInt()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }
        globeParams = WindowManager.LayoutParams(
            sizePx, sizePx, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        val dm = resources.displayMetrics
        val savedCorner = getSharedPreferences(PREF, MODE_PRIVATE).getString(KEY_CORNER, "br") ?: "br"
        globeParams.x = if (savedCorner.contains("l")) marginPx else dm.widthPixels - sizePx - marginPx
        globeParams.y = if (savedCorner.contains("t")) (92 * density).toInt() else dm.heightPixels - sizePx - (110 * density).toInt()

        val gv = GlobeView(this).apply { setSeeing(seeing) }
        globeView = gv

        var startX = 0; var startY = 0
        var touchX = 0f; var touchY = 0f
        var moved = false

        gv.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = globeParams.x; startY = globeParams.y
                    touchX = ev.rawX; touchY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - touchX).toInt()
                    val dy = (ev.rawY - touchY).toInt()
                    if (!moved && (abs(dx) > 10 || abs(dy) > 10)) {
                        moved = true
                        removeMenu()
                    }
                    if (moved) {
                        globeParams.x = (startX + dx).coerceIn(0, dm.widthPixels - sizePx)
                        globeParams.y = (startY + dy).coerceIn((32 * density).toInt(), dm.heightPixels - sizePx - (42 * density).toInt())
                        try { wm.updateViewLayout(gv, globeParams) } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleMenu()
                    } else {
                        val isLeft = globeParams.x + sizePx / 2 < dm.widthPixels / 2
                        val isTop = globeParams.y + sizePx / 2 < dm.heightPixels / 2
                        val corner = (if (isTop) "t" else "b") + (if (isLeft) "l" else "r")
                        globeParams.x = if (isLeft) marginPx else dm.widthPixels - sizePx - marginPx
                        globeParams.y = if (isTop) (92 * density).toInt() else dm.heightPixels - sizePx - (110 * density).toInt()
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

    private fun toggleMenu() {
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
                cornerRadius = 12 * d
                setStroke((1 * d).toInt().coerceAtLeast(1), Color.parseColor("#7080DBED"))
            }
        }

        val status = TextView(this).apply {
            text = if (seeing) "Nexus AI · SEEING" else "Nexus AI · ONLINE"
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
        panel.addView(pill("Open Nexus AI", "#80DBED") {
            removeMenu()
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        })
        panel.addView(pill("Hide globe", "#98AEBC") {
            removeMenu()
            stopSelf()
        })

        val dm = resources.displayMetrics
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }
        val mp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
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

    private class GlobeView(context: Context) : View(context) {
        private var phase = 0f
        private var seeing = false
        private val clipPath = android.graphics.Path()
        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dotRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CC070B12") }

        private val pulse = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
            duration = 4200L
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

        fun stopAnim() { pulse.cancel() }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val maxR = minOf(w, h) * 0.44f
            val breathe = 1f + 0.045f * kotlin.math.sin(phase.toDouble()).toFloat()
            val r = maxR * 0.78f * breathe

            // Soft outer Siri / Gemini ambient bloom (no hard circle border)
            val auraColor = if (seeing) Color.parseColor("#6634D399") else Color.parseColor("#6638BDF8")
            auraPaint.shader = RadialGradient(
                cx, cy, maxR * (if (seeing) 1.12f else 1.04f),
                intArrayOf(auraColor, Color.parseColor("#246366F1"), Color.TRANSPARENT),
                floatArrayOf(0.2f, 0.65f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, maxR * 1.1f, auraPaint)

            // Subtle drop shadow for floating depth
            shadowPaint.shader = RadialGradient(
                cx, cy + r * 0.16f, r * 1.15f,
                intArrayOf(Color.parseColor("#70000000"), Color.TRANSPARENT),
                floatArrayOf(0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy + r * 0.12f, r * 1.15f, shadowPaint)

            // Clip inside the smooth luminous sphere
            clipPath.reset()
            clipPath.addCircle(cx, cy, r, android.graphics.Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipPath)

            // Deep glossy core backdrop
            basePaint.shader = RadialGradient(
                cx - r * 0.2f, cy - r * 0.28f, r * 1.25f,
                if (seeing) intArrayOf(Color.parseColor("#0D3B3E"), Color.parseColor("#071C2E"), Color.parseColor("#040914"))
                else intArrayOf(Color.parseColor("#112D58"), Color.parseColor("#0A1533"), Color.parseColor("#050914")),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r, basePaint)

            // Flowing Siri / Gemini silk aurora ribbons (3 softly orbiting color blooms)
            val s1 = kotlin.math.sin(phase.toDouble()).toFloat()
            val c1 = kotlin.math.cos(phase.toDouble()).toFloat()
            val s2 = kotlin.math.sin((phase * 1.3f + 2.1f).toDouble()).toFloat()
            val c2 = kotlin.math.cos((phase * 1.3f + 2.1f).toDouble()).toFloat()
            val s3 = kotlin.math.sin((phase * 0.85f + 4.2f).toDouble()).toFloat()
            val c3 = kotlin.math.cos((phase * 0.85f + 4.2f).toDouble()).toFloat()

            fun drawBloom(bx: Float, by: Float, br: Float, inner: Int, mid: Int) {
                blobPaint.shader = RadialGradient(
                    bx, by, br,
                    intArrayOf(inner, mid, Color.TRANSPARENT),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(bx, by, br, blobPaint)
            }

            if (seeing) {
                drawBloom(cx + c1 * r * 0.42f, cy + s1 * r * 0.36f, r * 0.92f, Color.parseColor("#EE6EE7B7"), Color.parseColor("#9910B981"))
                drawBloom(cx + c2 * r * 0.40f, cy + s2 * r * 0.40f, r * 0.88f, Color.parseColor("#DD7DD3FC"), Color.parseColor("#880284C7"))
                drawBloom(cx + c3 * r * 0.34f, cy + s3 * r * 0.38f, r * 0.78f, Color.parseColor("#CCECFEFF"), Color.parseColor("#6638BDF8"))
            } else {
                // Signature Gemini/Siri electric cyan + sapphire + soft violet plasma swirl
                drawBloom(cx + c1 * r * 0.42f, cy + s1 * r * 0.34f, r * 0.95f, Color.parseColor("#EE7DD3FC"), Color.parseColor("#990EA5E9"))
                drawBloom(cx + c2 * r * 0.38f, cy + s2 * r * 0.42f, r * 0.90f, Color.parseColor("#CCA78BFA"), Color.parseColor("#776366F1"))
                drawBloom(cx + c3 * r * 0.34f, cy + s3 * r * 0.36f, r * 0.76f, Color.parseColor("#DDE0F2FE"), Color.parseColor("#6638BDF8"))
            }

            // Soft specular glass sheen near top-left
            glassPaint.shader = RadialGradient(
                cx - r * 0.30f, cy - r * 0.36f, r * 0.65f,
                intArrayOf(Color.parseColor("#A8FFFFFF"), Color.parseColor("#24FFFFFF"), Color.TRANSPARENT),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx - r * 0.24f, cy - r * 0.28f, r * 0.62f, glassPaint)
            canvas.restore()

            // Delicate iridescent rim (whisper-thin, like Siri / Gemini glass orb)
            rimPaint.strokeWidth = r * 0.055f
            rimPaint.color = if (seeing) Color.parseColor("#88A7F3D0") else Color.parseColor("#88BAE6FD")
            canvas.drawCircle(cx, cy, r, rimPaint)

            // Tiny minimal status dot on the rim (emerald = online, bright cyan = seeing screen)
            val dx = cx + r * 0.72f
            val dy = cy - r * 0.70f
            canvas.drawCircle(dx, dy, r * 0.16f, dotRingPaint)
            dotPaint.color = if (seeing) Color.parseColor("#38BDF8") else Color.parseColor("#34D399")
            canvas.drawCircle(dx, dy, r * 0.105f, dotPaint)
        }
    }
}
