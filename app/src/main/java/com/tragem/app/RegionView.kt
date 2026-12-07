package com.tragem.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/** طبقة تحديد منطقة بالإصبع. تُرجع null عند الإلغاء (نقرة قصيرة). */
class RegionView(ctx: Context, private val onResult: (Rect?) -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val dim = Paint().apply { color = 0x55000000 }
    private val fill = Paint().apply { color = 0x331A73E8; style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1A73E8.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f * d
    }
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 18f * d; textAlign = Paint.Align.CENTER
    }
    private var sx = 0f
    private var sy = 0f
    private var r: RectF? = null

    override fun onDraw(c: Canvas) {
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dim)
        val rr = r
        if (rr != null) {
            c.drawRect(rr, fill)
            c.drawRect(rr, stroke)
        } else {
            c.drawText("اسحب لتحديد المنطقة المراد ترجمتها", width / 2f, height / 2f, hint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { sx = e.x; sy = e.y; r = RectF(sx, sy, sx, sy) }
            MotionEvent.ACTION_MOVE -> {
                r = RectF(minOf(sx, e.x), minOf(sy, e.y), maxOf(sx, e.x), maxOf(sy, e.y))
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val rr = r
                if (rr != null && rr.width() > 24 * d && rr.height() > 16 * d) {
                    onResult(Rect(rr.left.toInt(), rr.top.toInt(), rr.right.toInt(), rr.bottom.toInt()))
                } else onResult(null)
            }
            MotionEvent.ACTION_CANCEL -> onResult(null)
        }
        return true
    }
}
