package com.tragem.app

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class OverlayService : Service() {

    companion object {
        const val ACTION_STOP = "com.tragem.app.STOP"
        const val ACTION_CAPTURE = "com.tragem.app.CAPTURE"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL = "tragem"

        @Volatile var running = false
        @Volatile var captureActive = false

        private val SENSITIVE = listOf(
            "bank", "banque", "wallet", "pay", "authenticator", "keepass", "bitwarden",
            "lastpass", "1password", "password", "vault", "nbe", "cib", "qnb", "banquemisr"
        )
    }

    private lateinit var wm: WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var bubble: TextView? = null
    private var bubbleLp: WindowManager.LayoutParams? = null
    private var layer: FrameLayout? = null
    private var selector: RegionView? = null
    private var capture: ScreenCapture? = null
    private var busy = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val wantsCapture = intent?.action == ACTION_CAPTURE
        goForeground(wantsCapture || capture != null)
        if (!::wm.isInitialized) wm = getSystemService(WINDOW_SERVICE) as WindowManager
        if (bubble == null) showBubble()
        if (wantsCapture && intent != null) startCapture(intent)
        running = true
        return START_STICKY
    }

    private fun goForeground(projection: Boolean) {
        val n = buildNotification()
        when {
            Build.VERSION.SDK_INT >= 34 -> {
                var t = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                if (projection) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                startForeground(1, n, t)
            }
            Build.VERSION.SDK_INT >= 29 && projection ->
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            else -> startForeground(1, n)
        }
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
            .setContentText("اضغط الفقاعة للترجمة · اضغط مطولاً لتحديد منطقة")
            .addAction(Notification.Action.Builder(null, "إيقاف", stop).build())
            .setOngoing(true)
            .build()
    }

    @Suppress("DEPRECATION")
    private fun realMetrics(): DisplayMetrics =
        DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }

    private fun startCapture(intent: Intent) {
        val code = intent.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED)
        val data = IntentCompat.getParcelableExtra(intent, EXTRA_DATA, Intent::class.java) ?: return
        try {
            val mp = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
            capture?.release()
            val c = ScreenCapture(mp) { captureActive = false; capture = null }
            val m = realMetrics()
            c.ensure(m.widthPixels, m.heightPixels, m.densityDpi)
            capture = c
            captureActive = true
            toast("تم تفعيل ترجمة الصور")
        } catch (e: Exception) {
            toast("تعذّر تفعيل التقاط الشاشة: ${e.message}")
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---------------------------------------------------------------- الفقاعة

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
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var moved = false; var longFired = false
        val longPress = Runnable {
            longFired = true
            startRegionMode()
        }
        tv.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y
                    moved = false; longFired = false
                    handler.postDelayed(longPress, 600)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) {
                        moved = true
                        handler.removeCallbacks(longPress)
                    }
                    if (moved) {
                        lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt()
                        wm.updateViewLayout(v, lp)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPress)
                    if (!moved && !longFired) toggle()
                }
                MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(longPress)
            }
            true
        }
        bubble = tv; bubbleLp = lp
        wm.addView(tv, lp)
    }

    // ---------------------------------------------------------------- الترجمة

    private fun toggle() {
        if (layer != null) { clearLayer(); return }
        startTranslate(null)
    }

    private fun startRegionMode() {
        if (selector != null || busy) return
        clearLayer()
        val sel = RegionView(this) { rect ->
            selector?.let { runCatching { wm.removeView(it) } }
            selector = null
            if (rect != null) startTranslate(rect)
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        wm.addView(sel, lp)
        selector = sel
    }

    private fun isSensitive(pkg: String?): Boolean {
        if (pkg == null) return false
        val p = pkg.lowercase()
        return SENSITIVE.any { p.contains(it) }
    }

    private fun startTranslate(region: Rect?) {
        val svc = TragemAccessibilityService.instance
        if (svc == null && capture == null) {
            toast("فعّل خدمة إمكانية الوصول لتراجم أولاً")
            return
        }
        if (busy) return
        busy = true
        bubble?.text = "…"
        scope.launch {
            try {
                val pkg = svc?.foregroundPackage()
                if (Prefs.excludeSensitive(this@OverlayService) && isSensitive(pkg)) {
                    toast("تطبيق حساس: تم تجاهله حمايةً لخصوصيتك")
                    return@launch
                }
                val blocks = gather(svc, region).take(150)
                val results = blocks.map { b ->
                    async(Dispatchers.Default) {
                        b to runCatching { TranslatorEngine.translate(b.text) }.getOrNull()
                    }
                }.awaitAll().filter { it.second != null }
                if (results.isEmpty()) {
                    toast("لا يوجد نص عربي أو إنجليزي للترجمة")
                } else {
                    drawLayer(results)
                    if (region != null) saveToHistory(results)
                }
            } catch (e: Exception) {
                toast("تعذّرت الترجمة: تحقق من الإنترنت لتنزيل النموذج أول مرة")
            } finally {
                busy = false
                bubble?.visibility = View.VISIBLE
                bubble?.text = if (layer != null) "✕" else "ت"
            }
        }
    }

    private suspend fun gather(svc: TragemAccessibilityService?, region: Rect?): List<TextBlock> {
        val a11y = withContext(Dispatchers.Default) { svc?.collect().orEmpty() }
            .filter { region == null || Rect.intersects(it.bounds, region) }
        val cap = capture
        if (cap == null || (region == null && !Prefs.ocrOnTap(this))) return a11y

        bubble?.visibility = View.INVISIBLE
        val m = realMetrics()
        cap.ensure(m.widthPixels, m.heightPixels, m.densityDpi)
        delay(350)
        val bmp = withContext(Dispatchers.Default) { cap.grab() }
        bubble?.visibility = View.VISIBLE
        if (bmp == null) return a11y

        val crop = region?.let { Rect(it).apply { intersect(0, 0, bmp.width, bmp.height) } }
        val ocr = try {
            withContext(Dispatchers.Default) { OcrEngine.recognize(this@OverlayService, bmp, crop) }
        } catch (e: Exception) {
            toast("تعذّرت قراءة الصور: ${e.message}")
            emptyList()
        }
        return a11y + ocr.filter { o -> a11y.none { overlapRatio(o.bounds, it.bounds) > 0.4f } }
    }

    private fun overlapRatio(a: Rect, b: Rect): Float {
        val i = Rect()
        if (!i.setIntersect(a, b)) return 0f
        val area = (a.width().toLong() * a.height()).coerceAtLeast(1)
        return (i.width().toLong() * i.height()).toFloat() / area
    }

    private fun saveToHistory(items: List<Pair<TextBlock, String?>>) {
        val src = items.joinToString("\n") { it.first.text }.take(800)
        val dst = items.joinToString("\n") { it.second.orEmpty() }.take(800)
        scope.launch(Dispatchers.IO) { runCatching { HistoryDb.get(this@OverlayService).add(src, dst) } }
    }

    // ---------------------------------------------------------------- الرسم

    private fun drawLayer(items: List<Pair<TextBlock, String?>>) {
        val root = FrameLayout(this)
        for ((b, t) in items) {
            val w = b.bounds.width().coerceAtLeast(dp(24))
            val h = b.bounds.height().coerceAtLeast(dp(16))
            val bg = b.bg?.let { it or 0xFF000000.toInt() } ?: 0xF5FFFFFF.toInt()
            val lum = (0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg)) / 255.0
            val tv = TextView(this).apply {
                text = t
                setTextColor(if (lum > 0.5) 0xFF202124.toInt() else Color.WHITE)
                setBackgroundColor(bg)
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
        bubble?.let { runCatching { wm.removeView(it) }; wm.addView(it, bubbleLp) }
    }

    private fun clearLayer() {
        layer?.let { runCatching { wm.removeView(it) } }
        layer = null
        bubble?.text = "ت"
    }

    override fun onDestroy() {
        running = false
        captureActive = false
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        capture?.release(); capture = null
        selector?.let { runCatching { wm.removeView(it) } }; selector = null
        clearLayer()
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null
        super.onDestroy()
    }
}
