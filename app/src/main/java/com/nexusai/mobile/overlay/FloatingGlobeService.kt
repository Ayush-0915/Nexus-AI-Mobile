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
import android.graphics.RectF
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
        private var angle = 0f
        private var seeing = false
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dotBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#070A0F") }
        private val arc = RectF()

        private val spin = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                angle = it.animatedValue as Float
                invalidate()
            }
        }

        init { spin.start() }

        fun setSeeing(on: Boolean) {
            seeing = on
            invalidate()
        }

        fun stopAnim() { spin.cancel() }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val r = minOf(w, h) * 0.44f

            // Outer ambient sphere
            bgPaint.shader = RadialGradient(
                cx - r * 0.25f, cy - r * 0.25f, r,
                intArrayOf(Color.parseColor("#183247"), Color.parseColor("#09111B"), Color.parseColor("#05080D")),
                floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r, bgPaint)

            // Outer rim border
            ringPaint.strokeWidth = r * 0.08f
            ringPaint.color = if (seeing) Color.parseColor("#A05CD698") else Color.parseColor("#7080DBED")
            canvas.drawCircle(cx, cy, r * 0.96f, ringPaint)

            // Rotating arc ring
            val rr = r * 0.74f
            arc.set(cx - rr, cy - rr, cx + rr, cy + rr)
            ringPaint.strokeWidth = r * 0.075f
            ringPaint.color = if (seeing) Color.parseColor("#5CD698") else Color.parseColor("#80DBED")
            canvas.drawArc(arc, angle, 110f, false, ringPaint)

            // Reverse radar arc when seeing screen
            if (seeing) {
                val sr = r * 0.56f
                arc.set(cx - sr, cy - sr, cx + sr, cy + sr)
                ringPaint.strokeWidth = r * 0.06f
                ringPaint.color = Color.parseColor("#38BDF8")
                canvas.drawArc(arc, -angle * 1.4f, 130f, false, ringPaint)
            }

            // Glowing core orb
            val cr = r * 0.36f
            corePaint.shader = RadialGradient(
                cx - cr * 0.3f, cy - cr * 0.3f, cr,
                intArrayOf(Color.WHITE, Color.parseColor("#80DBED"), Color.parseColor("#2494FF")),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, cr, corePaint)

            // Top-right status dot (green = online, blue = seeing)
            val dx = cx + r * 0.66f
            val dy = cy - r * 0.66f
            canvas.drawCircle(dx, dy, r * 0.22f, dotBorder)
            dotPaint.color = if (seeing) Color.parseColor("#38BDF8") else Color.parseColor("#5CD698")
            canvas.drawCircle(dx, dy, r * 0.15f, dotPaint)
        }
    }
}
