package com.example.system

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.model.RemoteAction
import com.example.model.RemoteKeyboardKey

class PulseAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Passive listener: only performs explicit user-initiated remote actions.
    }

    override fun onInterrupt() {
        // No continuous feedback active.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) {
            instance = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun executeNavigationAction(action: RemoteAction): Boolean {
        return when (action) {
            RemoteAction.NAV_BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            RemoteAction.NAV_HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            RemoteAction.NAV_RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            RemoteAction.NAV_NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            RemoteAction.NAV_LOCK -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                } else {
                    false
                }
            }
            else -> false
        }
    }

    fun dispatchNormalizedTap(
        nx: Float,
        ny: Float,
        longPress: Boolean = false
    ): Pair<Boolean, String> {
        if (!nx.isFinite() || !ny.isFinite()) {
            return false to "Invalid tap coordinates"
        }
        val (screenW, screenH) = readDisplayDimensions(applicationContext)
        val clampedX = (nx.coerceIn(0.01f, 0.99f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
        val clampedY = (ny.coerceIn(0.01f, 0.99f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
        val path = Path().apply {
            moveTo(clampedX, clampedY)
        }
        val durationMs = if (longPress) 580L else 70L
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = dispatchGesture(gesture, null, null)
        return if (dispatched) {
            true to if (longPress) {
                "Long-pressed (${(nx * 100).toInt()}%, ${(ny * 100).toInt()}%)"
            } else {
                "Tapped (${(nx * 100).toInt()}%, ${(ny * 100).toInt()}%)"
            }
        } else {
            false to "Accessibility gesture rejected by OS (enable gesture control)"
        }
    }

    fun dispatchNormalizedSwipe(
        nx1: Float,
        ny1: Float,
        nx2: Float,
        ny2: Float,
        durationMs: Long = 280L
    ): Pair<Boolean, String> {
        if (!nx1.isFinite() || !ny1.isFinite() || !nx2.isFinite() || !ny2.isFinite()) {
            return false to "Invalid swipe coordinates"
        }
        val (screenW, screenH) = readDisplayDimensions(applicationContext)
        val x1 = (nx1.coerceIn(0.01f, 0.99f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
        val y1 = (ny1.coerceIn(0.01f, 0.99f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
        val x2 = (nx2.coerceIn(0.01f, 0.99f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
        val y2 = (ny2.coerceIn(0.01f, 0.99f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val safeDuration = durationMs.coerceIn(100L, 1200L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, safeDuration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = dispatchGesture(gesture, null, null)
        return if (dispatched) {
            true to "Swiped (${(nx1 * 100).toInt()}%,${(ny1 * 100).toInt()}%) -> (${(nx2 * 100).toInt()}%,${(ny2 * 100).toInt()}%)"
        } else {
            false to "Accessibility swipe rejected by OS"
        }
    }

    fun typeTextIntoFocusedField(text: String, append: Boolean = false): Pair<Boolean, String> {
        if (text.isEmpty()) return false to "Nothing to type"
        val node = findFocusedEditableNode()
            ?: return false to "Tap an editable text box on Target screen first"
        val currentText = readEditableText(node)
        val combined = if (append && currentText.isNotEmpty()) currentText + text else text
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, combined.take(1000))
        }
        val setOk = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (setOk) {
            return true to "Typed ${text.length} chars into focused field"
        }
        val cm = applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("PulseLinkType", text.take(1000)))
            if (node.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
                return true to "Pasted ${text.length} chars into focused field"
            }
        }
        return false to "Target field blocked programmatic text entry"
    }

    fun performInputKey(key: RemoteKeyboardKey): Pair<Boolean, String> {
        val node = findFocusedEditableNode()
            ?: return false to "Tap an editable text box on Target screen first"
        return when (key) {
            RemoteKeyboardKey.ENTER -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                ) {
                    true to "Pressed Enter / Submit"
                } else {
                    false to "IME Enter requires Android 11+ or tapping the on-screen keyboard button"
                }
            }
            RemoteKeyboardKey.BACKSPACE -> {
                val cur = readEditableText(node)
                if (cur.isEmpty()) {
                    true to "Field already empty"
                } else {
                    val args = Bundle().apply {
                        putCharSequence(
                            AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                            cur.dropLast(1)
                        )
                    }
                    if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                        true to "Deleted last character"
                    } else {
                        false to "Field blocked backspace edit"
                    }
                }
            }
            RemoteKeyboardKey.CLEAR -> {
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
                }
                if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    true to "Cleared focused field"
                } else {
                    false to "Field blocked clearing text"
                }
            }
            RemoteKeyboardKey.SELECT_ALL -> {
                val len = readEditableText(node).length
                val args = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
                }
                if (node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)) {
                    true to "Selected all ($len chars)"
                } else {
                    false to "Field blocked text selection"
                }
            }
            RemoteKeyboardKey.PASTE -> {
                if (node.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
                    true to "Pasted clipboard into focused field"
                } else {
                    false to "Nothing to paste or field blocked paste"
                }
            }
        }
    }

    private fun readEditableText(node: AccessibilityNodeInfo): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isShowingHintText) {
            return ""
        }
        return node.text?.toString().orEmpty()
    }

    private fun findFocusedEditableNode(): AccessibilityNodeInfo? {
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && focused.isEditable) return focused
        val root = rootInActiveWindow ?: return focused
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var fallbackEditable: AccessibilityNodeInfo? = null
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (current.isEditable && current.isFocused) return current
            if (fallbackEditable == null && current.isEditable && current.isVisibleToUser) {
                fallbackEditable = current
            }
            for (i in 0 until current.childCount) {
                current.getChild(i)?.let { queue.addLast(it) }
            }
        }
        return focused ?: fallbackEditable
    }

    companion object {
        @Volatile
        var instance: PulseAccessibilityService? = null
            private set

        fun isServiceEnabled(context: Context): Boolean {
            if (instance != null) return true
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return enabledServices.contains(PulseAccessibilityService::class.java.name)
        }

        fun readDisplayDimensions(context: Context): Pair<Int, Int> {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.maximumWindowMetrics.bounds
                if (bounds.width() > 0 && bounds.height() > 0) {
                    return bounds.width() to bounds.height()
                }
            }
            val dm: DisplayMetrics = context.resources.displayMetrics
            return dm.widthPixels.coerceAtLeast(360) to dm.heightPixels.coerceAtLeast(640)
        }
    }
}
