package dev.fqinglars.hugin.system

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.view.Display
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class HuginAccessibilityService : AccessibilityService() {
    private val snapshotLock = Any()
    private var snapshotNodes: Map<String, AccessibilityNodeInfo> = emptyMap()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        synchronized(snapshotLock) { snapshotNodes = emptyMap() }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        synchronized(snapshotLock) { snapshotNodes = emptyMap() }
        super.onDestroy()
    }

    suspend fun observe(maxNodes: Int = DEFAULT_MAX_NODES): UiObservation? =
        withContext(Dispatchers.Main.immediate) {
            val root = rootInActiveWindow ?: return@withContext null
            val nodes = ArrayList<UiNodeInfo>()
            val refs = HashMap<String, AccessibilityNodeInfo>()
            var truncated = false

            fun visit(node: AccessibilityNodeInfo, depth: Int) {
                if (nodes.size >= maxNodes) {
                    truncated = true
                    return
                }
                if (depth > MAX_DEPTH) return
                if (depth > 0 && !node.isVisibleToUser) return

                val className = node.className?.toString()?.substringAfterLast('.')?.takeIf { it.isNotBlank() }
                val text = cleanText(node.text?.toString())
                val description = cleanText(node.contentDescription?.toString())
                val hint = cleanText(node.hintText?.toString())
                val editable = node.isEditable || className?.contains("EditText") == true
                val bounds = nodeBounds(node)
                val flags = ObservableFlags(
                    clickable = node.isClickable,
                    longClickable = node.isLongClickable,
                    editable = editable,
                    scrollable = node.isScrollable,
                    checkable = node.isCheckable,
                    checked = node.isChecked,
                    focused = node.isFocused,
                    selected = node.isSelected,
                )
                val info = UiNodeInfo(
                    id = "n" + (nodes.size + 1),
                    depth = depth,
                    className = className,
                    text = text,
                    description = description,
                    hint = hint,
                    bounds = bounds,
                    clickable = flags.clickable,
                    longClickable = flags.longClickable,
                    editable = flags.editable,
                    scrollable = flags.scrollable,
                    checkable = flags.checkable,
                    checked = flags.checked,
                    enabled = node.isEnabled,
                    focused = flags.focused,
                    selected = flags.selected,
                )
                if (depth == 0 || info.hasSemanticContent) {
                    refs[info.id] = node
                    nodes += info
                }

                for (index in 0 until node.childCount) {
                    if (nodes.size >= maxNodes) {
                        truncated = true
                        break
                    }
                    val child = node.getChild(index) ?: continue
                    visit(child, depth + 1)
                }
            }

            visit(root, 0)
            synchronized(snapshotLock) { snapshotNodes = refs }
            UiObservation(
                packageName = root.packageName?.toString(),
                nodes = nodes,
                truncated = truncated,
            )
        }

    suspend fun clickNode(nodeId: String): Boolean = withContext(Dispatchers.Main.immediate) {
        val node = nodeFor(nodeId) ?: return@withContext false
        if (!node.refresh()) return@withContext false
        val clickable = findClickableAncestor(node)
        if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return@withContext true
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return@withContext true
        tapCenter(node)
    }

    suspend fun longClickNode(nodeId: String): Boolean = withContext(Dispatchers.Main.immediate) {
        val node = nodeFor(nodeId) ?: return@withContext false
        if (!node.refresh()) return@withContext false
        val longClickable = findAncestor(node) { it.isLongClickable }
        if (longClickable != null && longClickable.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
            return@withContext true
        }
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return@withContext false
        swipe(bounds.centerX().toFloat(), bounds.centerY().toFloat(), bounds.centerX().toFloat(), bounds.centerY().toFloat(), 650L)
    }

    suspend fun setTextNode(nodeId: String, text: String): Boolean = withContext(Dispatchers.Main.immediate) {
        val node = nodeFor(nodeId) ?: return@withContext false
        if (!node.refresh()) return@withContext false
        val target = findEditableNode(node) ?: return@withContext false
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    suspend fun focusNode(nodeId: String): Boolean = withContext(Dispatchers.Main.immediate) {
        val node = nodeFor(nodeId) ?: return@withContext false
        if (!node.refresh()) return@withContext false
        if (node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) return@withContext true
        val clickable = findClickableAncestor(node)
        if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return@withContext true
        }
        tapCenter(node)
    }

    suspend fun scrollNode(nodeId: String, forward: Boolean): Boolean = withContext(Dispatchers.Main.immediate) {
        val node = nodeFor(nodeId) ?: return@withContext false
        if (!node.refresh()) return@withContext false
        val scrollable = findAncestor(node) { it.isScrollable }
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        if (scrollable != null && scrollable.performAction(action)) return@withContext true
        scrollByGesture(scrollable ?: node, forward)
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

    suspend fun captureScreenshot(): Bitmap? = withTimeoutOrNull(SCREENSHOT_TIMEOUT_MS) {
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                try {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        mainExecutor,
                        object : AccessibilityService.TakeScreenshotCallback {
                            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                                var copy: Bitmap? = null
                                var hardware: Bitmap? = null
                                val buffer = result.hardwareBuffer
                                try {
                                    hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                                    copy = hardware?.copy(Bitmap.Config.ARGB_8888, false)
                                } catch (_: Exception) {
                                    copy = null
                                } finally {
                                    runCatching { buffer.close() }
                                    runCatching { hardware?.recycle() }
                                }
                                if (continuation.isActive) continuation.resume(copy)
                            }

                            override fun onFailure(errorCode: Int) {
                                if (continuation.isActive) continuation.resume(null)
                            }
                        },
                    )
                } catch (_: Exception) {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        }
    }

    private suspend fun tapCenter(node: AccessibilityNodeInfo): Boolean {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return false
        return tap(bounds.centerX().toFloat(), bounds.centerY().toFloat())
    }

    private suspend fun scrollByGesture(node: AccessibilityNodeInfo, forward: Boolean): Boolean {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty) {
            val root = rootInActiveWindow ?: return false
            root.getBoundsInScreen(bounds)
        }
        if (bounds.isEmpty) return false
        val centerX = bounds.centerX().toFloat()
        val centerY = bounds.centerY().toFloat()
        val marginX = bounds.width() * 0.2f
        val marginY = bounds.height() * 0.2f
        return if (bounds.width() > bounds.height()) {
            val left = bounds.left + marginX
            val right = bounds.right - marginX
            if (forward) swipe(right, centerY, left, centerY, 300L) else swipe(left, centerY, right, centerY, 300L)
        } else {
            val top = bounds.top + marginY
            val bottom = bounds.bottom - marginY
            if (forward) swipe(centerX, bottom, centerX, top, 300L) else swipe(centerX, top, centerX, bottom, 300L)
        }
    }

    private fun nodeFor(nodeId: String): AccessibilityNodeInfo? =
        synchronized(snapshotLock) { snapshotNodes[nodeId.trim()] }

    private fun findEditableNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue += node
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (current.isEditable) return current
            for (index in 0 until current.childCount) {
                current.getChild(index)?.let { queue += it }
            }
        }
        return null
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

    private fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        findAncestor(node) { it.isClickable }

    private fun findAncestor(
        node: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 12) {
            if (predicate(current)) return current
            current = current.parent
            depth++
        }
        return null
    }

    private fun nodeBounds(node: AccessibilityNodeInfo): String? {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return null
        return bounds.left.toString() + "," + bounds.top + "-" + bounds.right + "," + bounds.bottom
    }

    private fun cleanText(value: String?): String? {
        if (value == null) return null
        val normalized = value.replace(Regex("\\s+"), " ").trim()
        if (normalized.isEmpty()) return null
        return normalized.take(MAX_TEXT_LENGTH)
    }

    private data class ObservableFlags(
        val clickable: Boolean,
        val longClickable: Boolean,
        val editable: Boolean,
        val scrollable: Boolean,
        val checkable: Boolean,
        val checked: Boolean,
        val focused: Boolean,
        val selected: Boolean,
    )

    companion object {
        private const val DEFAULT_MAX_NODES = 120
        private const val MAX_DEPTH = 40
        private const val MAX_TEXT_LENGTH = 160
        private const val SCREENSHOT_TIMEOUT_MS = 3_000L

        @Volatile
        var instance: HuginAccessibilityService? = null
            private set

        val isConnected: Boolean
            get() = instance != null
    }
}
