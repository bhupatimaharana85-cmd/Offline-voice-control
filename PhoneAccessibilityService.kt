package com.example.offlinevoice

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Gives the assistant hands: global buttons, tapping by label, scrolling, flipping a settings switch. */
class PhoneAccessibilityService : AccessibilityService() {
    companion object { @Volatile var instance: PhoneAccessibilityService? = null }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}   // we never read screen content passively
    override fun onInterrupt() {}

    fun global(name: String): Boolean = performGlobalAction(when (name) {
        "home" -> GLOBAL_ACTION_HOME
        "back" -> GLOBAL_ACTION_BACK
        "recents" -> GLOBAL_ACTION_RECENTS
        "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
        "quick" -> GLOBAL_ACTION_QUICK_SETTINGS
        "lock" -> GLOBAL_ACTION_LOCK_SCREEN
        "screenshot" -> GLOBAL_ACTION_TAKE_SCREENSHOT
        "power" -> GLOBAL_ACTION_POWER_DIALOG
        else -> return false
    })

    private fun clickUp(n: AccessibilityNodeInfo?): Boolean {
        var x = n
        while (x != null && !x.isClickable) x = x.parent
        return x?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    fun clickByText(label: String): Boolean {
        val root = rootInActiveWindow ?: return false
        return root.findAccessibilityNodeInfosByText(label).any { clickUp(it) }
    }

    fun scroll(forward: Boolean): Boolean {
        fun find(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (n.isScrollable) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { c -> find(c)?.let { return it } }
            return null
        }
        val node = rootInActiveWindow?.let { find(it) } ?: return false
        return node.performAction(
            if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
    }

    /** Best effort: after a Settings screen opens, set its first switch to [on]. */
    fun toggleFirstSwitch(on: Boolean): Boolean {
        fun find(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (n.isCheckable) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { c -> find(c)?.let { return it } }
            return null
        }
        val sw = rootInActiveWindow?.let { find(it) } ?: return false
        if (sw.isChecked != on) clickUp(sw)
        return true
    }
}
