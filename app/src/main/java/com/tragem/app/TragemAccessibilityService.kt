package com.tragem.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class TragemAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: TragemAccessibilityService? = null

        /** تطبيقات حساسة يتم تجاهلها دائماً (أضف حزماً هنا). */
        val blockedPackages = mutableSetOf<String>()
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    /** يجمع كل النصوص الظاهرة في النافذة النشطة مع مواضعها على الشاشة. */
    fun collect(): List<TextBlock> {
        val root = rootInActiveWindow ?: return emptyList()
        val pkg = root.packageName?.toString()
        if (pkg == packageName || pkg in blockedPackages) return emptyList()
        val out = mutableListOf<TextBlock>()

        fun walk(n: AccessibilityNodeInfo) {
            if (!n.isVisibleToUser || n.isPassword) return
            val t = n.text?.toString() ?: n.contentDescription?.toString()
            if (!t.isNullOrBlank() && n.childCount == 0) {
                val r = Rect()
                n.getBoundsInScreen(r)
                if (!r.isEmpty) out.add(TextBlock(t, r))
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it) }
        }
        walk(root)
        return out
    }
}
