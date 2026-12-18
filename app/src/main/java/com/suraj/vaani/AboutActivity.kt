package com.suraj.vaani

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** About screen: app info and the developer's name and email. */
class AboutActivity : AppCompatActivity() {

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun text(
        s: String,
        sizeSp: Float,
        color: Int,
        bold: Boolean = false,
        topDp: Int = 0,
    ): TextView = TextView(this).apply {
        text = s
        textSize = sizeSp
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(topDp) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val soft = colorOf(R.color.text_soft)
        val main = colorOf(R.color.text_main)
        val brand = colorOf(R.color.vaani_primary)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(40), dp(24), dp(40))
        }

        col.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_logo)
            layoutParams = LinearLayout.LayoutParams(dp(110), dp(110))
        })
        col.addView(text("Vaani  •  वाणी", 30f, brand, bold = true, topDp = 16))
        col.addView(text("Version " + versionName(), 14f, soft, topDp = 4))
        col.addView(
            text(
                "घर के बड़ों के लिए बनाया गया आवाज़ वाला साथी। बोलिए, और काम हो जाएगा।",
                16f, main, topDp = 20
            )
        )

        col.addView(divider())

        col.addView(text("About Developer", 14f, soft, topDp = 20))
        col.addView(text(getString(R.string.dev_name), 26f, main, bold = true, topDp = 6))
        col.addView(text("App Developer", 14f, soft, topDp = 2))

        val email = text(getString(R.string.dev_email), 17f, brand, topDp = 12)
        email.paintFlags = email.paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
        email.setOnClickListener {
            val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + getString(R.string.dev_email)))
            i.putExtra(Intent.EXTRA_SUBJECT, "Vaani app")
            try {
                startActivity(i)
            } catch (_: Exception) {
            }
        }
        col.addView(email)

        col.addView(text("Made with ❤ for family", 13f, soft, topDp = 28))

        setContentView(ScrollView(this).apply {
            setBackgroundColor(colorOf(R.color.bg_warm))
            isFillViewport = true
            addView(col)
        })
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(Color.parseColor("#22000000"))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).also {
            it.topMargin = dp(24)
        }
    }

    private fun colorOf(res: Int): Int = androidx.core.content.ContextCompat.getColor(this, res)

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"
    } catch (_: Exception) {
        "1.0"
    }
}
