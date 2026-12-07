package com.tragem.app

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper

/**
 * التقاط مستمر للشاشة عبر MediaProjection. أندرويد 14 يسمح بـ VirtualDisplay واحد لكل جلسة،
 * لذلك نُبقيه حياً ونحتفظ بآخر إطار فقط.
 */
class ScreenCapture(
    private val projection: MediaProjection,
    private val onStopped: () -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var reader: ImageReader? = null
    private var vd: VirtualDisplay? = null
    private var latest: Image? = null
    private var w = 0
    private var h = 0
    private var released = false

    init {
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                release()
            }
        }, handler)
    }

    @Synchronized
    fun ensure(width: Int, height: Int, dpi: Int) {
        if (released) return
        if (vd != null && width == w && height == h) return
        val newReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        newReader.setOnImageAvailableListener({ r ->
            val img = try { r.acquireLatestImage() } catch (e: Exception) { null }
            if (img != null) {
                synchronized(this) {
                    latest?.close()
                    latest = img
                }
            }
        }, handler)
        if (vd == null) {
            vd = projection.createVirtualDisplay(
                "tragem", width, height, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                newReader.surface, null, handler
            )
        } else {
            vd!!.resize(width, height, dpi)
            vd!!.surface = newReader.surface
        }
        latest?.close()
        latest = null
        reader?.close()
        reader = newReader
        w = width
        h = height
    }

    @Synchronized
    fun grab(): Bitmap? {
        val img = latest ?: return null
        val plane = img.planes[0]
        val buf = plane.buffer
        buf.rewind()
        val rowW = plane.rowStride / plane.pixelStride
        val bmp = Bitmap.createBitmap(rowW, img.height, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(buf)
        return if (rowW == img.width) bmp else Bitmap.createBitmap(bmp, 0, 0, img.width, img.height)
    }

    fun release() {
        synchronized(this) {
            if (released) return
            released = true
            latest?.close(); latest = null
        }
        runCatching { vd?.release() }
        vd = null
        runCatching { reader?.close() }
        reader = null
        runCatching { projection.stop() }
        onStopped()
    }
}
