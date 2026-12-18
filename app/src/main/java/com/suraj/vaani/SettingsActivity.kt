package com.suraj.vaani

import android.Manifest
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * Developer / caretaker settings. Built in code (no XML) to keep it compact.
 * Opened by long-pressing the "Vaani" title on the main screen.
 */
class SettingsActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var prefs: Prefs
    private lateinit var keyEdit: EditText
    private lateinit var modelEdit: EditText
    private lateinit var ytEdit: EditText
    private lateinit var nameEdit: EditText
    private lateinit var nickEdit: EditText
    private lateinit var femaleRadio: RadioButton
    private lateinit var maleRadio: RadioButton
    private lateinit var voiceInfo: TextView
    private lateinit var rateInfo: TextView
    private lateinit var rateBar: SeekBar
    private lateinit var a11yInfo: TextView

    private var tts: TextToSpeech? = null
    private var voices: List<Voice> = emptyList()
    private var voiceIndex = -1
    private var chosenVoice = ""

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun colorOf(res: Int): Int = ContextCompat.getColor(this, res)

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).also { it.topMargin = dp(top) }

    private fun label(s: String) = TextView(this).apply {
        text = s
        textSize = 14f
        setTextColor(colorOf(R.color.text_soft))
        layoutParams = lp(18)
    }

    private fun edit(hint: String, value: String, lines: Int = 1) = EditText(this).apply {
        this.hint = hint
        setText(value)
        textSize = 16f
        setTextColor(colorOf(R.color.text_main))
        inputType = if (lines > 1) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        if (lines > 1) {
            minLines = lines
            gravity = Gravity.TOP
        }
        layoutParams = lp(2)
    }

    private fun button(s: String, onClick: () -> Unit) = Button(this).apply {
        text = s
        isAllCaps = false
        layoutParams = lp(10)
        setOnClickListener { onClick() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        chosenVoice = prefs.voiceName
        tts = TextToSpeech(this, this)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(40))
        }

        col.addView(TextView(this).apply {
            text = "Vaani Settings"
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorOf(R.color.vaani_primary))
        })
        col.addView(TextView(this).apply {
            text = "Ye screen sirf aapke liye hai. Main screen par \"Vaani\" title ko dabaakar rakhne se khulti hai."
            textSize = 13f
            setTextColor(colorOf(R.color.text_soft))
            layoutParams = lp(4)
        })

        // --- AI keys
        col.addView(label("Gemini API key (zaroori) - aistudio.google.com/apikey se free milti hai"))
        keyEdit = edit("AIza...", prefs.geminiKey)
        col.addView(keyEdit)

        col.addView(label("Gemini model"))
        modelEdit = edit(Prefs.DEFAULT_MODEL, prefs.model)
        col.addView(modelEdit)

        col.addView(label("YouTube Data API key (optional) - isse pehla video seedha chalega, warna sirf search khulega"))
        ytEdit = edit("optional", prefs.youtubeKey)
        col.addView(ytEdit)

        col.addView(button("Gemini connection test") { testGemini() })

        // --- name + voice
        col.addView(label("Assistant ka naam"))
        nameEdit = edit("Vaani", prefs.assistantName)
        col.addView(nameEdit)

        for (rowItems in Prefs.NAME_PRESETS.chunked(3)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (p in rowItems) {
                val b = Button(this).apply {
                    text = p.name
                    isAllCaps = false
                    setOnClickListener {
                        nameEdit.setText(p.name)
                        if (p.female) {
                            femaleRadio.isChecked = true
                        } else {
                            maleRadio.isChecked = true
                        }
                    }
                }
                row.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
            col.addView(row)
        }

        col.addView(label("Bolne ka andaaz (Hindi grammar isi se banti hai)"))
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        femaleRadio = RadioButton(this).apply {
            text = "Female (स्त्री)"
            id = View.generateViewId()
        }
        maleRadio = RadioButton(this).apply {
            text = "Male (पुरुष)"
            id = View.generateViewId()
        }
        group.addView(femaleRadio)
        group.addView(maleRadio)
        if (prefs.female) femaleRadio.isChecked = true else maleRadio.isChecked = true
        col.addView(group)

        col.addView(label("Awaaz (phone ki Hindi voices mein se chuniye)"))
        voiceInfo = TextView(this).apply {
            textSize = 15f
            setTextColor(colorOf(R.color.text_main))
            text = "Awaaz load ho rahi hai..."
        }
        col.addView(voiceInfo)
        col.addView(button("Awaaz badlo (sunkar chuniye)") { nextVoice() })

        rateInfo = TextView(this).apply {
            textSize = 15f
            setTextColor(colorOf(R.color.text_main))
            layoutParams = lp(14)
        }
        col.addView(rateInfo)
        rateBar = SeekBar(this).apply {
            max = 80
            progress = ((prefs.speechRate * 100).toInt() - 50).coerceIn(0, 80)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) = updateRateInfo()
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) = speakSample()
            })
        }
        col.addView(rateBar)
        updateRateInfo()

        // --- nicknames
        col.addView(label("Nicknames (har line mein ek):  बेटा = Rahul Kumar"))
        nickEdit = edit("बेटा = Rahul\nबहू = Priya", prefs.nicknames, lines = 4)
        col.addView(nickEdit)

        // --- permissions, about, save
        col.addView(button("Permissions do (mic, contacts, call, notification)") {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.CALL_PHONE,
                    Manifest.permission.POST_NOTIFICATIONS,
                ),
                1
            )
        })
        a11yInfo = TextView(this).apply {
            textSize = 14f
            setTextColor(colorOf(R.color.text_soft))
            layoutParams = lp(14)
        }
        col.addView(a11yInfo)
        col.addView(button("Accessibility chalu karo (WhatsApp Send, call, screen padhna)") {
            try {
                startActivity(android.content.Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (_: Exception) {
                toast("Phone Settings > Accessibility > Vaani chalu kijiye")
            }
        })
        col.addView(button("Overlay permission do (floating mic + dusre app ke upar kaam)") {
            try {
                startActivity(
                    android.content.Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (_: Exception) {
                toast("Phone Settings > Apps > Vaani > Display over other apps mein allow kijiye")
            }
        })
        col.addView(button("About developer") {
            startActivity(android.content.Intent(this, AboutActivity::class.java))
        })
        col.addView(button("Save") { save() })

        col.addView(TextView(this).apply {
            text = "Developed by ${getString(R.string.dev_name)} · ${getString(R.string.dev_email)}"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(colorOf(R.color.text_soft))
            layoutParams = lp(24)
        })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(colorOf(R.color.bg_warm))
            isFillViewport = true
            addView(col)
        })
    }

    // ---------------------------------------------------------------- voice

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            voiceInfo.text = "Text-to-speech start nahi hua"
            return
        }
        val t = tts ?: return
        t.setLanguage(Locale("hi", "IN"))
        voices = (t.voices ?: emptySet<Voice>())
            .filter { it.locale.language == "hi" }
            .sortedBy { it.name }
        voiceIndex = voices.indexOfFirst { it.name == chosenVoice }
        if (voiceIndex >= 0) t.setVoice(voices[voiceIndex])
        updateVoiceInfo()
    }

    private fun updateVoiceInfo() {
        voiceInfo.text = when {
            voices.isEmpty() ->
                "Hindi awaaz nahi mili. Phone Settings > Text-to-speech mein Hindi voice install kijiye."
            voiceIndex >= 0 ->
                "Awaaz ${voiceIndex + 1} / ${voices.size}   (${voices[voiceIndex].name})"
            else ->
                "Default awaaz   (${voices.size} Hindi awaaz mili hain)"
        }
    }

    private fun nextVoice() {
        if (voices.isEmpty()) {
            toast("Hindi awaaz nahi mili. Phone Settings > Text-to-speech mein Hindi voice install kijiye.")
            return
        }
        voiceIndex = (voiceIndex + 1) % voices.size
        val v = voices[voiceIndex]
        chosenVoice = v.name
        tts?.setVoice(v)
        updateVoiceInfo()
        speakSample()
    }

    private fun rateValue(): Float = (50 + rateBar.progress) / 100f

    private fun updateRateInfo() {
        rateInfo.text = "Bolne ki speed: ${(rateValue() * 100).toInt()}%  (kam = dheere)"
    }

    private fun speakSample() {
        val t = tts ?: return
        t.setSpeechRate(rateValue())
        val name = nameEdit.text.toString().trim().ifEmpty { "Vaani" }
        t.speak("नमस्ते, मैं $name हूँ। बताइए, मैं आपकी क्या मदद करूँ?", TextToSpeech.QUEUE_FLUSH, null, "sample")
    }

    // ----------------------------------------------------------------- misc

    private fun testGemini() {
        val key = keyEdit.text.toString().trim()
        val model = modelEdit.text.toString().trim().ifEmpty { Prefs.DEFAULT_MODEL }
        if (key.isEmpty()) {
            toast("Pehle Gemini API key daaliye")
            return
        }
        toast("Test ho raha hai...")
        Thread {
            val msg = try {
                val out = Gemini.generate(
                    key, model,
                    "Reply with a JSON object like {\"say\":\"ok\"}",
                    listOf(Gemini.Turn("user", "hi"))
                )
                "Chal raha hai: " + out.take(60)
            } catch (e: Exception) {
                "Error: " + (e.message ?: e.toString()).take(200)
            }
            runOnUiThread { toast(msg) }
        }.start()
    }

    private fun save() {
        prefs.geminiKey = keyEdit.text.toString()
        prefs.model = modelEdit.text.toString()
        prefs.youtubeKey = ytEdit.text.toString()
        prefs.assistantName = nameEdit.text.toString().trim().ifEmpty { "Vaani" }
        prefs.female = femaleRadio.isChecked
        prefs.voiceName = chosenVoice
        prefs.speechRate = rateValue()
        prefs.nicknames = nickEdit.text.toString()
        toast("Save ho gaya")
        finish()
    }

    override fun onResume() {
        super.onResume()
        a11yInfo.text = if (VaaniAccessibilityService.instance != null) {
            "Accessibility: CHALU hai"
        } else {
            "Accessibility: band hai. Android 13+ par pehle Phone Settings > Apps > Vaani > upar teen bindu > \"Allow restricted settings\" dabaiye, phir yahan se chalu kijiye."
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }
}
