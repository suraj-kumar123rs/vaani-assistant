package com.suraj.vaani

/**
 * Shared state between VaaniService (which owns the conversation) and MainActivity (which only shows it).
 * Everything here is touched on the main thread only.
 */
object SessionBridge {
    @Volatile
    var active = false

    var state: VoiceSession.State = VoiceSession.State.IDLE
    var userText = ""
    var replyText = ""
    var debug = ""

    /** The visible screen, if any. */
    var listener: VoiceSession.Ui? = null
}
