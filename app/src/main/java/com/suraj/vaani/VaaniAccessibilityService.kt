package com.suraj.vaani

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Lets Vaani see the text on the screen and press buttons, only when Vaani asks for it.
 * It does nothing on its own: no events are processed, so it costs almost no battery.
 * All helper methods block, so call them from a background thread (VoiceSession's worker does).
 */
class VaaniAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: VaaniAccessibilityService? = null

        /** Apps Vaani will never read or press buttons in (banking / UPI / wallets / OTP). */
        private val BLOCKED_WORDS = listOf(
            "bank", "paytm", "phonepe", "paisa", "bhim", "upi", "sbi", "hdfc", "icici", "kotak",
            "wallet", "mobikwik", "freecharge", "authenticator"
        )

        fun isProtectedPackage(pkg: String?): Boolean {
            if (pkg == null) return false
            val p = pkg.lowercase()
            return BLOCKED_WORDS.any { p.contains(it) }
        }

        private const val MAX_DEPTH = 40
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally empty. We only pull the screen when asked.
    }

    override fun onInterrupt() {}

    // ------------------------------------------------------------ the screen

    /** The front window; falls back to any other app's window if the active one is not available. */
    private fun frontRoot(): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { return it }
        return try {
            windows.asSequence().mapNotNull { it.root }.firstOrNull { it.packageName?.toString() != packageName }
        } catch (_: Exception) {
            null
        }
    }

    fun currentPackage(): String? = frontRoot()?.packageName?.toString()

    /** Waits until one of [packages] is in front. */
    fun waitForPackage(packages: Set<String>, timeoutMs: Long): Boolean {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            val p = currentPackage()
            if (p != null && p in packages) return true
            SystemClock.sleep(250)
        }
        return false
    }

    /** All visible text (and content descriptions) of the front window, top to bottom. */
    fun screenText(maxChars: Int): String {
        val root = frontRoot() ?: return ""
        val sb = StringBuilder()
        var last = ""
        fun visit(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > MAX_DEPTH || sb.length >= maxChars) return
            if (n.isVisibleToUser) {
                val t = (n.text?.toString() ?: n.contentDescription?.toString() ?: "").trim()
                if (t.isNotEmpty() && t != last) {
                    sb.append(t).append('\n')
                    last = t
                }
            }
            for (i in 0 until n.childCount) visit(n.getChild(i), depth + 1)
        }
        visit(root, 0)
        return sb.toString().take(maxChars)
    }

    fun scrollForward(): Boolean {
        val root = frontRoot() ?: return false
        var done = false
        fun visit(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || done || depth > MAX_DEPTH) return
            if (n.isScrollable) {
                done = n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                if (done) return
            }
            for (i in 0 until n.childCount) visit(n.getChild(i), depth + 1)
        }
        visit(root, 0)
        return done
    }

    fun press(key: String): Boolean = when (key.lowercase()) {
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        else -> false
    }

    // -------------------------------------------------------------- pressing

    /** Presses a view by its resource id, e.g. "com.whatsapp:id/send". */
    fun clickViewId(ids: List<String>): Boolean {
        val root = frontRoot() ?: return false
        if (isProtectedPackage(root.packageName?.toString())) return false
        for (id in ids) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id) ?: continue
            for (n in nodes) if (clickUp(n)) return true
        }
        return false
    }

    /**
     * Presses the first view whose text or content description equals one of [labels] (ignoring case).
     * [matchText] / [matchDesc] choose which of the two is compared.
     */
    fun clickLabel(labels: List<String>, matchText: Boolean, matchDesc: Boolean): Boolean {
        val root = frontRoot() ?: return false
        if (isProtectedPackage(root.packageName?.toString())) return false
        val wanted = labels.map { it.lowercase() }
        var found: AccessibilityNodeInfo? = null
        fun visit(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || found != null || depth > MAX_DEPTH) return
            val t = n.text?.toString()?.trim()?.lowercase()
            val d = n.contentDescription?.toString()?.trim()?.lowercase()
            if ((matchText && t != null && t in wanted) || (matchDesc && d != null && d in wanted)) {
                found = n
                return
            }
            for (i in 0 until n.childCount) visit(n.getChild(i), depth + 1)
        }
        visit(root, 0)
        val n = found ?: return false
        return clickUp(n)
    }

    /**
     * Presses the first view whose content description contains one of [parts] (and none of [skip]).
     * Used for YouTube's video results, whose description is a long sentence ending in "play video".
     */
    fun clickDescContains(parts: List<String>, skip: List<String>): Boolean {
        val root = frontRoot() ?: return false
        if (isProtectedPackage(root.packageName?.toString())) return false
        val wanted = parts.map { it.lowercase() }
        val no = skip.map { it.lowercase() }
        var found: AccessibilityNodeInfo? = null
        fun visit(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || found != null || depth > MAX_DEPTH) return
            val d = n.contentDescription?.toString()?.lowercase()
            if (d != null && wanted.any { d.contains(it) } && no.none { d.contains(it) }) {
                found = n
                return
            }
            for (i in 0 until n.childCount) visit(n.getChild(i), depth + 1)
        }
        visit(root, 0)
        val n = found ?: return false
        return clickUp(n)
    }

    fun waitAndClickDescContains(parts: List<String>, skip: List<String>, timeoutMs: Long): Boolean {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (clickDescContains(parts, skip)) return true
            SystemClock.sleep(400)
        }
        return false
    }

    /** Waits up to [timeoutMs] for a view with one of [labels] and presses it. */
    fun waitAndClickLabel(labels: List<String>, matchText: Boolean, matchDesc: Boolean, timeoutMs: Long): Boolean {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (clickLabel(labels, matchText, matchDesc)) return true
            SystemClock.sleep(300)
        }
        return false
    }

    fun waitAndClickViewId(ids: List<String>, timeoutMs: Long): Boolean {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (clickViewId(ids)) return true
            SystemClock.sleep(300)
        }
        return false
    }

    /** Clicks the node, or the nearest clickable parent. */
    private fun clickUp(start: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = start
        var hops = 0
        while (n != null && hops < 6) {
            if (n.isClickable && n.isEnabled) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            n = n.parent
            hops++
        }
        return false
    }
}
