package com.tragem.app

import android.graphics.Rect

/** bg: لون الخلفية المقتبس من لقطة الشاشة (للنصوص المستخرجة بـ OCR فقط). */
data class TextBlock(val text: String, val bounds: Rect, val bg: Int? = null)
