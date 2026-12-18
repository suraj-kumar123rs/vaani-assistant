package com.suraj.vaani

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * The screen only shows what is happening and has the big mic button.
 * The conversation itself runs in VaaniService, so it keeps going when another app is in front.
 */
class MainActivity : AppCompatActivity(), VoiceSession.Ui {

    companion object {
        /** Sent by the home-screen widget: start listening right away. */
        const val ACTION_LISTEN = "com.suraj.vaani.LISTEN"
    }

    private lateinit var titleView: TextView
    private lateinit var status: TextView
    private lateinit var userText: TextView
    private lateinit var replyText: TextView
    private lateinit var debugText: TextView
    private lateinit var footer: TextView
    private lateinit var micButton: ImageButton
    private lateinit var ring: View
    private var pulse: ObjectAnimator? = null
    private var startAfterPermission = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (startAfterPermission) {
                startAfterPermission = false
                if (hasMic()) {
                    startSession()
                } else {
                    status.text = "माइक की इजाज़त चाहिए"
                    replyText.text = "कृपया फ़ोन की सेटिंग में Vaani को माइक की इजाज़त दीजिए।"
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        titleView = findViewById(R.id.title)
        status = findViewById(R.id.status)
        userText = findViewById(R.id.userText)
        replyText = findViewById(R.id.replyText)
        debugText = findViewById(R.id.debugText)
        footer = findViewById(R.id.footer)
        micButton = findViewById(R.id.micButton)
        ring = findViewById(R.id.ring)

        micButton.setOnClickListener {
            if (SessionBridge.active) stopSession() else begin()
        }
        // Hidden on purpose: elders should not see settings. Long-press the title.
        titleView.setOnLongClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
            true
        }
        footer.setOnClickListener {
            startActivity(Intent(this, AboutActivity::class.java))
        }

        if (Prefs(this).geminiKey.isBlank()) {
            // First run: the developer has to enter the key once.
            startActivity(Intent(this, SettingsActivity::class.java))
        } else {
            handleIntent(intent)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // Show whatever the service is doing right now.
        SessionBridge.listener = this
        onState(SessionBridge.state)
        onUserText(SessionBridge.userText)
        onReplyText(SessionBridge.replyText)
        onDebug(SessionBridge.debug)
    }

    override fun onStop() {
        if (SessionBridge.listener === this) SessionBridge.listener = null
        super.onStop()
    }

    override fun onDestroy() {
        stopPulse()
        super.onDestroy()
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == ACTION_LISTEN) {
            setIntent(Intent(this, MainActivity::class.java)) // so a recreate does not restart it
            if (!SessionBridge.active) begin()
        }
    }

    private fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    private fun begin() {
        if (hasMic()) {
            startSession()
        } else {
            startAfterPermission = true
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.CALL_PHONE,
                    Manifest.permission.POST_NOTIFICATIONS,
                )
            )
        }
    }

    private fun startSession() {
        val i = Intent(this, VaaniService::class.java).setAction(VaaniService.ACTION_START)
        ContextCompat.startForegroundService(this, i)
    }

    private fun stopSession() {
        startService(Intent(this, VaaniService::class.java).setAction(VaaniService.ACTION_STOP))
    }

    // ------------------------------------------------------ VoiceSession.Ui

    override fun onState(state: VoiceSession.State) {
        when (state) {
            VoiceSession.State.IDLE -> {
                status.text = "बोलने के लिए माइक दबाइए"
                stopPulse()
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            VoiceSession.State.LISTENING -> {
                status.text = "बोलिए…"
                startPulse()
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            VoiceSession.State.THINKING -> {
                status.text = "ज़रा रुकिए…"
                stopPulse()
            }
            VoiceSession.State.SPEAKING -> {
                status.text = "सुनिए…"
                stopPulse()
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    override fun onUserText(text: String) {
        userText.text = if (text.isEmpty()) "" else "“$text”"
    }

    override fun onReplyText(text: String) {
        replyText.text = text
    }

    override fun onDebug(text: String) {
        // Shown small under the reply, only when something is wrong. Useful while testing.
        debugText.text = text
    }

    // ------------------------------------------------------------ animation

    private fun startPulse() {
        if (pulse?.isRunning == true) return
        pulse = ObjectAnimator.ofPropertyValuesHolder(
            ring,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.12f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.12f),
        ).apply {
            duration = 700
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun stopPulse() {
        pulse?.cancel()
        pulse = null
        ring.scaleX = 1f
        ring.scaleY = 1f
    }
}
