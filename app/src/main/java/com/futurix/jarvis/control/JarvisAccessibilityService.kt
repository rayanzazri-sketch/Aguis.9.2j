package com.futurix.jarvis.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** Screen control for the agent. Does nothing by itself: only ControlTools call it, and each call needs user approval. */
class JarvisAccessibilityService : AccessibilityService() {
    companion object { @Volatile var instance: JarvisAccessibilityService? = null }
    private class Item(val node: AccessibilityNodeInfo, val cx: Int, val cy: Int)
    private var items: List<Item> = emptyList()

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    /** Numbered list of visible, useful nodes. Password fields are never read. */
    fun dump(): String {
        val root = rootInActiveWindow ?: return "No active window (screen locked or app blocks access)."
        val out = ArrayList<Item>(); val sb = StringBuilder("package=${root.packageName}\n")
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 40 || out.size >= 120) return
            val r = Rect(); n.getBoundsInScreen(r)
            val label = if (n.isPassword) "[password field hidden]" else listOfNotNull(n.text?.toString(), n.contentDescription?.toString()).joinToString(" | ")
            if (n.isVisibleToUser && (label.isNotBlank() || n.isClickable || n.isEditable) && r.width() > 0) {
                out.add(Item(n, r.centerX(), r.centerY()))
                sb.append("[${out.size - 1}] ${label.take(80)} (${n.className?.toString()?.substringAfterLast('.')}${if (n.isClickable) ", clickable" else ""}${if (n.isEditable) ", editable" else ""}) @${r.centerX()},${r.centerY()}\n")
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0); items = out
        return sb.toString().take(3800)
    }

    private fun clickUp(n: AccessibilityNodeInfo?): Boolean {
        var c = n; var i = 0
        while (c != null && i++ < 6) { if (c.isClickable && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true; c = c.parent }
        return false
    }
    suspend fun tapIndex(i: Int): Boolean { val it = items.getOrNull(i) ?: return false; return clickUp(it.node) || tapXY(it.cx, it.cy) }
    suspend fun tapText(t: String): Boolean {
        val n = rootInActiveWindow?.findAccessibilityNodeInfosByText(t)?.firstOrNull { it.isVisibleToUser } ?: return false
        val r = Rect(); n.getBoundsInScreen(r)
        return clickUp(n) || tapXY(r.centerX(), r.centerY())
    }
    suspend fun tapXY(x: Int, y: Int): Boolean = gesture(Path().apply { moveTo(x.toFloat(), y.toFloat()) }, 60)
    suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int): Boolean = gesture(Path().apply { moveTo(x1.toFloat(), y1.toFloat()); lineTo(x2.toFloat(), y2.toFloat()) }, 350)
    suspend fun scroll(dir: String): Boolean {
        val d = resources.displayMetrics; val w = d.widthPixels; val h = d.heightPixels
        return when (dir.lowercase()) {
            "down" -> swipe(w / 2, h * 7 / 10, w / 2, h * 3 / 10)      // content moves up = see lower content
            "up" -> swipe(w / 2, h * 3 / 10, w / 2, h * 7 / 10)
            "left" -> swipe(w * 8 / 10, h / 2, w * 2 / 10, h / 2)
            "right" -> swipe(w * 2 / 10, h / 2, w * 8 / 10, h / 2)
            else -> false }
    }
    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: items.map { it.node }.firstOrNull { it.isEditable && it.isVisibleToUser } ?: return false
        if (f.isPassword) return false
        f.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })
    }
    fun global(name: String): Boolean {
        val action = when (name.lowercase()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return false
        }
        return performGlobalAction(action)
    }

    private suspend fun gesture(p: Path, ms: Long): Boolean {
        val done = CompletableDeferred<Boolean>()
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, ms)).build()
        val ok = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { done.complete(true) }
            override fun onCancelled(d: GestureDescription?) { done.complete(false) } }, null)
        return ok && (withTimeoutOrNull(3000) { done.await() } ?: false)
    }
}
