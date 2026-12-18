package com.suraj.vaani

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView

/**
 * Small floating mic shown on top of other apps while Vaani is active.
 * It shows that Vaani is listening, lets the user tap to stop, and (because the app then has a
 * visible window) lets Vaani open the next app even while WhatsApp or YouTube is in front.
 * Needs the "Display over other apps" permission; without it nothing is shown.
 */
class OverlayBubble(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: ImageView? = null
    private var pulse: ObjectAnimator? = null

    private fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun show(onTap: () -> Unit) {
        if (view != null) return
        if (!Settings.canDrawOverlays(ctx)) return

        val v = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_mic)
            setBackgroundResource(R.drawable.bg_mic)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            elevation = dp(6).toFloat()
            setOnClickListener { onTap() }
        }
        val type = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val lp = WindowManager.LayoutParams(
            dp(56),
            dp(56),
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(12)
            y = dp(140)
        }
        try {
            wm.addView(v, lp)
            view = v
        } catch (_: Exception) {
            view = null
        }
    }

    fun setState(state: VoiceSession.State) {
        val v = view ?: return
        pulse?.cancel()
        pulse = null
        v.scaleX = 1f
        v.scaleY = 1f
        when (state) {
            VoiceSession.State.LISTENING -> {
                v.alpha = 1f
                pulse = ObjectAnimator.ofPropertyValuesHolder(
                    v,
                    PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.18f),
                    PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.18f),
                ).apply {
                    duration = 650
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    start()
                }
            }
            VoiceSession.State.SPEAKING -> v.alpha = 0.9f
            VoiceSession.State.THINKING -> v.alpha = 0.6f
            VoiceSession.State.IDLE -> v.alpha = 0.4f
        }
    }

    fun hide() {
        pulse?.cancel()
        pulse = null
        view?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        view = null
    }
}
