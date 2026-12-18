package com.suraj.vaani

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder

/**
 * Owns the conversation. It runs as a short-lived foreground (microphone) service, so Vaani can keep
 * listening while WhatsApp / YouTube is in front. It stops itself when the conversation ends.
 */
class VaaniService : Service(), VoiceSession.Ui {

    companion object {
        const val ACTION_START = "com.suraj.vaani.START"
        const val ACTION_STOP = "com.suraj.vaani.STOP"
        private const val CHANNEL_ID = "vaani_session"
        private const val NOTIF_ID = 42
    }

    private var session: VoiceSession? = null
    private var bubble: OverlayBubble? = null
    private var ended = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            session?.stop()
            ended = false
            endSession()
            return START_NOT_STICKY
        }

        ended = false
        enterForeground()
        SessionBridge.active = true

        val s = session ?: VoiceSession(applicationContext, this).also { session = it }
        if (bubble == null) {
            bubble = OverlayBubble(this).also {
                it.show {
                    s.stop()
                    endSession()
                }
            }
        }
        s.start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        bubble?.hide()
        bubble = null
        session?.destroy()
        session = null
        SessionBridge.active = false
        super.onDestroy()
    }

    private fun endSession() {
        if (ended) return
        ended = true
        SessionBridge.active = false
        bubble?.hide()
        bubble = null
        stopForeground(true)
        stopSelf()
    }

    private fun enterForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Vaani session", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(
            this, 2, Intent(this, VaaniService::class.java).setAction(ACTION_STOP), flags
        )

        val b = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        b.setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Vaani चालू है")
            .setContentText("बोलिए। रोकने के लिए नीचे दबाइए।")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_mic), "रोकें", stop
                ).build()
            )
        val n = b.build()

        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    // ------------------------------------------------------ VoiceSession.Ui

    override fun onState(state: VoiceSession.State) {
        SessionBridge.state = state
        SessionBridge.listener?.onState(state)
        bubble?.setState(state)
        if (state == VoiceSession.State.IDLE && session?.isActive != true) endSession()
    }

    override fun onUserText(text: String) {
        SessionBridge.userText = text
        SessionBridge.listener?.onUserText(text)
    }

    override fun onReplyText(text: String) {
        SessionBridge.replyText = text
        SessionBridge.listener?.onReplyText(text)
    }

    override fun onDebug(text: String) {
        SessionBridge.debug = text
        SessionBridge.listener?.onDebug(text)
    }
}
