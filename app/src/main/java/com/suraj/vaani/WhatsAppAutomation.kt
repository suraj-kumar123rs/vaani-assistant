package com.suraj.vaani

import android.os.SystemClock

/**
 * Presses WhatsApp's buttons through the accessibility service.
 * WhatsApp can change its screens any time, so every step is best-effort: if a button is not
 * found, the caller tells the user which button to press themselves.
 */
object WhatsAppAutomation {

    private val PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")
    private val SEND_IDS = listOf("com.whatsapp:id/send", "com.whatsapp.w4b:id/send")
    private val SEND_LABELS = listOf("send", "भेजें", "भेजे")

    private val VOICE_LABELS = listOf("voice call", "audio call", "वॉइस कॉल", "वॉयस कॉल", "ऑडियो कॉल")
    private val VIDEO_LABELS = listOf("video call", "वीडियो कॉल")
    private val CALL_MENU_LABELS = listOf("call", "कॉल")
    private val VOICE_MENU_LABELS = listOf("voice", "voice call", "audio", "audio call", "वॉइस", "वॉयस", "ऑडियो", "वॉइस कॉल")
    private val VIDEO_MENU_LABELS = listOf("video", "video call", "वीडियो", "वीडियो कॉल")
    private val CONFIRM_LABELS = listOf("call", "video call", "voice call", "start call", "कॉल", "वीडियो कॉल", "कॉल करें")

    /** A chat with the message already typed is open: press the green Send button. */
    fun sendTyped(svc: VaaniAccessibilityService): Boolean {
        if (!svc.waitForPackage(PACKAGES, 9000)) return false
        // The Send button only appears once the typed text is there, so wait for it.
        val ok = svc.waitAndClickViewId(SEND_IDS, 7000) ||
            svc.waitAndClickLabel(SEND_LABELS, matchText = false, matchDesc = true, timeoutMs = 3000)
        if (ok) SystemClock.sleep(900) // let the message leave before anything else happens
        return ok
    }

    /** A chat is open: start a voice or video call. */
    fun startCall(svc: VaaniAccessibilityService, video: Boolean): Boolean {
        if (!svc.waitForPackage(PACKAGES, 9000)) return false
        SystemClock.sleep(1200) // let the chat screen finish drawing

        val direct = if (video) VIDEO_LABELS else VOICE_LABELS
        var started = svc.waitAndClickLabel(direct, matchText = false, matchDesc = true, timeoutMs = 4000)

        if (!started) {
            // Newer WhatsApp: one "Call" icon that opens a small menu.
            if (svc.waitAndClickLabel(CALL_MENU_LABELS, matchText = false, matchDesc = true, timeoutMs = 2500)) {
                val menu = if (video) VIDEO_MENU_LABELS else VOICE_MENU_LABELS
                started = svc.waitAndClickLabel(menu, matchText = true, matchDesc = true, timeoutMs = 3000)
            }
        }
        if (!started) return false

        // Some versions ask "Call <name>?" first.
        svc.waitAndClickLabel(CONFIRM_LABELS, matchText = true, matchDesc = false, timeoutMs = 2500)
        return true
    }
}
