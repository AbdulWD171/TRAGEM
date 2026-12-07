package com.tragem.app

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("tragem", Context.MODE_PRIVATE)

    fun dark(c: Context) = sp(c).getBoolean("dark", false)
    fun setDark(c: Context, v: Boolean) = sp(c).edit().putBoolean("dark", v).apply()

    fun excludeSensitive(c: Context) = sp(c).getBoolean("exclude_sensitive", true)
    fun setExcludeSensitive(c: Context, v: Boolean) = sp(c).edit().putBoolean("exclude_sensitive", v).apply()

    fun ocrOnTap(c: Context) = sp(c).getBoolean("ocr_on_tap", true)
    fun setOcrOnTap(c: Context, v: Boolean) = sp(c).edit().putBoolean("ocr_on_tap", v).apply()
}
