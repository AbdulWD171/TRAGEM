package com.tragem.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class OverlayService : Service() {

    companion object {
        const val ACTION_STOP = "com.tragem.app.STOP"
        private const val CHANNEL = "tragem"
        @Volatile var running = false
    }

    private lateinit var wm: WindowManager
    private var bubble: TextView? = null
    private var bubbleLp: WindowManager.LayoutParams? = null
    private var layer: FrameLayout? = null
    private var busy = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
        if (bubble == null) {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            showBubble()
        }
        running = true
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "تراجم", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("تراجم يعمل")
            .setContentText("اضغط الفقاعة لترجمة ما على الشاشة")
            .addAction(Notification.Action.Builder(null, "إيقاف", stop).build())
            .setOngoing(true)
            .build()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun showBubble() {
        val size = dp(56)
        val tv = TextView(this).apply {
            text = "ت"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 22f
            elevation = 8f
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF1A73E8.toInt())
            }
        }
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(8); y = dp(240)
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        tv.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) moved = true
                    if (moved) { lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt(); wm.updateViewLayout(v, lp) }
                }
                MotionEvent.ACTION_UP -> if (!moved) toggle()
            }
            true
        }
        bubble = tv; bubbleLp = lp
        wm.addView(tv, lp)
    }

    private fun toggle() {
        if (layer != null) { clearLayer(); return }
        val svc = TragemAccessibilityService.instance
        if (svc == null) {
            Toast.makeText(this, "فعّل خدمة إمكانية الوصول لتراجم أولاً", Toast.LENGTH_LONG).show()
            return
        }
        if (busy) return
        busy = true
        bubble?.text = "…"
        scope.launch {
            try {
                val blocks = withContext(Dispatchers.Default) { svc.collect() }.take(120)
                val results = blocks.map { b ->
                    async(Dispatchers.Default) {
                        b to runCatching { TranslatorEngine.translate(b.text) }.getOrNull()
                    }
                }.awaitAll().filter { it.second != null }
                if (results.isEmpty()) {
                    Toast.makeText(this@OverlayService, "لا يوجد نص عربي أو إنجليزي للترجمة", Toast.LENGTH_SHORT).show()
                } else {
                    drawLayer(results)
                }
            } catch (e: Exception) {
                Toast.makeText(this@OverlayService, "تعذّرت الترجمة: تحقق من الإنترنت لتنزيل النموذج أول مرة", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
                bubble?.text = if (layer != null) "✕" else "ت"
            }
        }
    }

    private fun drawLayer(items: List<Pair<TextBlock, String?>>) {
        val root = FrameLayout(this)
        for ((b, t) in items) {
            val w = b.bounds.width().coerceAtLeast(dp(24))
            val h = b.bounds.height().coerceAtLeast(dp(16))
            val tv = TextView(this).apply {
                text = t
                setTextColor(0xFF202124.toInt())
                setBackgroundColor(0xF5FFFFFF.toInt())
                setPadding(dp(2), 0, dp(2), 0)
                gravity = Gravity.CENTER_VERTICAL
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                setAutoSizeTextTypeUniformWithConfiguration(8, 18, 1, TypedValue.COMPLEX_UNIT_SP)
            }
            root.addView(tv, FrameLayout.LayoutParams(w, h).apply {
                leftMargin = b.bounds.left; topMargin = b.bounds.top
            })
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        wm.addView(root, lp)
        layer = root
        // أعد إضافة الفقاعة لتبقى فوق طبقة الترجمة
        bubble?.let { wm.removeView(it); wm.addView(it, bubbleLp) }
    }

    private fun clearLayer() {
        layer?.let { runCatching { wm.removeView(it) } }
        layer = null
        bubble?.text = "ت"
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        clearLayer()
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null
        super.onDestroy()
    }
}
