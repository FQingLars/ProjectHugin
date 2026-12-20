package dev.fqinglars.hugin.system

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

class HuginAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    suspend fun tap(x: Float, y: Float): Boolean = swipe(x, y, x, y, 1L)

    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean =
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                val path = Path().apply {
                    moveTo(x1, y1)
                    lineTo(x2, y2)
                }
                val gesture = GestureDescription.Builder()
                    .addStroke(
                        GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(1L, 60_000L)),
                    )
                    .build()
                val callback = object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) continuation.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) continuation.resume(false)
                    }
                }
                val dispatched = runCatching { dispatchGesture(gesture, callback, null) }.getOrDefault(false)
                if (!dispatched && continuation.isActive) continuation.resume(false)
            }
        }

    suspend fun clickText(query: String): Boolean = withContext(Dispatchers.Main.immediate) {
        val root = rootInActiveWindow ?: return@withContext false
        val target = findNode(root, query) ?: return@withContext false
        val clickable = findClickableAncestor(target)
        clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            ?: target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    suspend fun setText(text: String): Boolean = withContext(Dispatchers.Main.immediate) {
        val root = rootInActiveWindow ?: return@withContext false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return@withContext false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    suspend fun globalAction(action: Int): Boolean = withContext(Dispatchers.Main.immediate) {
        performGlobalAction(action)
    }

    private fun findNode(node: AccessibilityNodeInfo, query: String): AccessibilityNodeInfo? {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return null
        val texts = listOfNotNull(
            node.text?.toString(),
            node.contentDescription?.toString(),
            node.hintText?.toString(),
        )
        if (texts.any { it.lowercase().contains(needle) }) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findNode(child, query)?.let { return it }
        }
        return null
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 12) {
            if (current.isClickable) return current
            current = current.parent
            depth++
        }
        return null
    }

    companion object {
        @Volatile
        var instance: HuginAccessibilityService? = null
            private set

        val isConnected: Boolean
            get() = instance != null
    }
}
