package com.tragem.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

/** OCR عربي/إنجليزي عبر Tesseract. ملفات اللغة تُنزَّل أثناء البناء إلى assets/tessdata. */
object OcrEngine {
    private var api: TessBaseAPI? = null
    private const val SCALE = 0.75f

    private fun ensure(ctx: Context): TessBaseAPI {
        api?.let { return it }
        val root = File(ctx.filesDir, "tess")
        val td = File(root, "tessdata").also { it.mkdirs() }
        for (name in listOf("ara", "eng")) {
            val f = File(td, "$name.traineddata")
            if (!f.exists() || f.length() == 0L) {
                ctx.assets.open("tessdata/$name.traineddata").use { i ->
                    f.outputStream().use { o -> i.copyTo(o) }
                }
            }
        }
        val a = TessBaseAPI()
        check(a.init(root.absolutePath, "ara+eng")) { "تعذّر تهيئة Tesseract" }
        a.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
        api = a
        return a
    }

    /** يرجع الأسطر المقروءة بإحداثيات الشاشة. crop اختياري لمنطقة محددة. */
    @Synchronized
    fun recognize(ctx: Context, bmp: Bitmap, crop: Rect?): List<TextBlock> {
        val region = crop ?: Rect(0, 0, bmp.width, bmp.height)
        if (region.width() < 8 || region.height() < 8) return emptyList()
        val src = if (crop != null)
            Bitmap.createBitmap(bmp, region.left, region.top, region.width(), region.height())
        else bmp
        val scaled = Bitmap.createScaledBitmap(
            src,
            (src.width * SCALE).toInt().coerceAtLeast(1),
            (src.height * SCALE).toInt().coerceAtLeast(1),
            true
        )
        val a = ensure(ctx)
        a.setImage(scaled)
        a.getUTF8Text()
        val out = mutableListOf<TextBlock>()
        val iter = a.getResultIterator()
        if (iter != null) {
            iter.begin()
            do {
                val text = iter.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)?.trim()
                val r = iter.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)
                if (!text.isNullOrBlank() && text.count { it.isLetter() } >= 2 && r != null) {
                    val l = (r.left / SCALE).toInt()
                    val t = (r.top / SCALE).toInt()
                    val rr = (r.right / SCALE).toInt()
                    val b = (r.bottom / SCALE).toInt()
                    val px = (l + 2).coerceIn(0, src.width - 1)
                    val py = (t + 2).coerceIn(0, src.height - 1)
                    out.add(
                        TextBlock(
                            text,
                            Rect(region.left + l, region.top + t, region.left + rr, region.top + b),
                            src.getPixel(px, py)
                        )
                    )
                }
            } while (iter.next(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE))
            iter.delete()
        }
        a.clear()
        return out
    }
}
