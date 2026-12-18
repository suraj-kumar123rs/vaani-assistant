package com.suraj.vaani

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.Executors

/**
 * One conversation: listen -> think (Gemini) -> confirm -> act -> tell the result.
 * Everything except the network/action work runs on the main thread.
 * There is no background service: a session lives only while the screen is open.
 */
class VoiceSession(private val activity: Activity, private val ui: Ui) {

    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    interface Ui {
        fun onState(state: State)
        fun onUserText(text: String)
        fun onReplyText(text: String)

        /** Technical detail for the developer (shown small on screen). */
        fun onDebug(text: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private val prefs = Prefs(activity)
    private val worker = Executors.newSingleThreadExecutor()

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsFailed = false
    private var afterTtsReady: (() -> Unit)? = null
    private var utterSeq = 0
    private val doneCallbacks = HashMap<String, () -> Unit>()

    private var recognizer: SpeechRecognizer? = null

    private val history = mutableListOf<Gemini.Turn>()
    private var pending: Action? = null

    @Volatile
    private var contacts: List<Contacts.Contact> = emptyList()

    private var gen = 0
    private var silentTurns = 0
    private var busyRetries = 0
    private var turns = 0

    var isActive = false
        private set

    /** True once an action has been launched: we must finish speaking even if our screen goes away. */
    private var acting = false

    var state: State = State.IDLE
        private set

    init {
        tts = TextToSpeech(activity.applicationContext) { status ->
            main.post {
                if (status == TextToSpeech.SUCCESS) {
                    configureTts()
                    ttsReady = true
                    afterTtsReady?.invoke()
                    afterTtsReady = null
                } else {
                    ttsFailed = true
                    ui.onDebug("Text-to-speech engine start nahi hua")
                    afterTtsReady?.invoke()
                    afterTtsReady = null
                }
            }
        }
    }

    // ------------------------------------------------------------ public API

    fun start() {
        stopInternal()
        isActive = true
        gen++
        history.clear()
        pending = null
        silentTurns = 0
        busyRetries = 0
        turns = 0
        acting = false
        ui.onUserText("")
        ui.onReplyText("")
        ui.onDebug("")

        if (prefs.geminiKey.isBlank()) {
            ui.onDebug("Gemini API key nahi hai. 'Vaani' title ko dabaakar rakhiye -> Settings.")
            speakAndFinish("अभी सेटिंग पूरी नहीं हुई है।")
            return
        }
        worker.execute { contacts = Contacts.load(activity) }
        speak("जी, बोलिए।") { listenSoon() }
    }

    /** User tapped the mic while a session is running. */
    fun stop() {
        stopInternal()
        setState(State.IDLE)
    }

    /** Screen went away. Keep going only if we are just announcing the result of an action. */
    fun pause() {
        if (!acting) stop()
    }

    fun destroy() {
        stopInternal()
        tts?.shutdown()
        tts = null
        recognizer?.destroy()
        recognizer = null
        worker.shutdownNow()
    }

    // ----------------------------------------------------------------- flow

    private fun handleUser(text: String) {
        silentTurns = 0
        ui.onUserText(text)
        turns++

        val p = pending
        if (p != null) {
            pending = null
            when (YesNo.parse(text)) {
                YesNo.Answer.YES -> {
                    runAction(p)
                    return
                }
                YesNo.Answer.NO -> {
                    history.add(Gemini.Turn("user", text))
                    history.add(
                        Gemini.Turn(
                            "model",
                            "{\"say\":\"ठीक है, रहने देते हैं।\",\"action\":null,\"ask_confirm\":false,\"end\":false}"
                        )
                    )
                    speak("ठीक है, रहने देते हैं। और कुछ बताइए?") { listenSoon() }
                    return
                }
                YesNo.Answer.UNKNOWN -> { /* let the AI handle it as a normal sentence */ }
            }
        }

        if (turns > 12) {
            speakAndFinish("अब आराम करते हैं। जब ज़रूरत हो, माइक दबा दीजिए।")
            return
        }
        askModel(text)
    }

    private fun askModel(text: String) {
        history.add(Gemini.Turn("user", text))
        setState(State.THINKING)
        val myGen = gen
        val key = prefs.geminiKey
        val model = prefs.model
        val snapshot = history.toList()

        worker.execute {
            val result: Result<String> = try {
                val system = Brain.systemPrompt(prefs, contacts)
                Result.success(Gemini.generate(key, model, system, snapshot))
            } catch (e: Exception) {
                Result.failure(e)
            }
            main.post { if (myGen == gen && isActive) onModelResult(result) }
        }
    }

    private fun onModelResult(result: Result<String>) {
        val err = result.exceptionOrNull()
        if (err != null) {
            ui.onDebug("Gemini: ${err.message}")
            val say = when {
                err is Gemini.GeminiException && err.code in listOf(400, 401, 403, 404) ->
                    "सेटिंग में कुछ गड़बड़ है। कृपया ऐप बनाने वाले को बताइए।"
                err is java.io.IOException -> "इंटरनेट नहीं चल रहा है। थोड़ी देर बाद फिर से कोशिश कीजिए।"
                else -> "माफ़ कीजिए, अभी जवाब नहीं मिल पाया। फिर से कोशिश कीजिए।"
            }
            speakAndFinish(say)
            return
        }

        val cleaned = Brain.clean(result.getOrDefault(""))
        val reply = try {
            Brain.parse(cleaned)
        } catch (e: Exception) {
            ui.onDebug("Jawab samajh nahi aaya: " + cleaned.take(200))
            speak("माफ़ कीजिए, बात ठीक से समझ नहीं आई। कृपया फिर से बोलिए।") { listenSoon() }
            return
        }
        history.add(Gemini.Turn("model", cleaned))

        val action = reply.action
        if (action != null) {
            if (action.type in Brain.CONFIRM_TYPES) {
                val missing = action.contact.isNullOrBlank() ||
                    (action.type == "whatsapp_message" && action.message.isNullOrBlank())
                if (missing) {
                    speak(reply.say.ifBlank { "किसे और क्या भेजना है?" }) { listenSoon() }
                    return
                }
                pending = action
                val question = if (reply.askConfirm && reply.say.isNotBlank()) reply.say else defaultConfirm(action)
                speak(question) { listenSoon() }
                return
            }
            runAction(action)
            return
        }

        val say = reply.say.ifBlank { "जी?" }
        if (reply.end) speakAndFinish(say) else speak(say) { listenSoon() }
    }

    private fun defaultConfirm(a: Action): String = when (a.type) {
        "call" -> "${a.contact} को कॉल लगाऊँ?"
        else -> "${a.contact} को यह संदेश भेजूँ: ${a.message}?"
    }

    private fun runAction(action: Action) {
        setState(State.THINKING)
        acting = true // from here on we keep talking even if another app comes to the front
        val myGen = gen
        worker.execute {
            val outcome = Actions.execute(activity, action, contacts, prefs)
            main.post { if (myGen == gen && isActive) speakAndFinish(outcome.say) }
        }
    }

    // ------------------------------------------------------------ listening

    private fun listenSoon() {
        val g = gen
        main.postDelayed({ if (g == gen && isActive) listen() }, 300)
    }

    private fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) {
            ui.onDebug("Speech recognition nahi mila. Google app / Speech services install karein.")
            speakAndFinish("इस फ़ोन में बोलकर समझाने की सुविधा नहीं मिली।")
            return
        }
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(activity).also {
            it.setRecognitionListener(listener)
            recognizer = it
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, activity.packageName)
            // Elders speak slowly: wait a little longer before deciding they are done.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
        }
        setState(State.LISTENING)
        r.startListening(i)
    }

    private fun onNoSpeech() {
        silentTurns++
        if (silentTurns >= 3) {
            speakAndFinish("ठीक है। जब ज़रूरत हो, माइक दबा दीजिए।")
        } else {
            speak("मुझे सुनाई नहीं दिया। कृपया फिर से बोलिए।") { listenSoon() }
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            if (state != State.LISTENING) return
            val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!t.isNullOrBlank()) ui.onUserText(t)
        }

        override fun onResults(results: Bundle?) {
            if (!isActive || state != State.LISTENING) return
            busyRetries = 0
            val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
            if (t.isNullOrEmpty()) onNoSpeech() else handleUser(t)
        }

        override fun onError(error: Int) {
            if (!isActive || state != State.LISTENING) return
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> onNoSpeech()

                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    if (busyRetries++ < 2) {
                        recognizer?.destroy()
                        recognizer = null
                        listenSoon()
                    } else {
                        speakAndFinish("माफ़ कीजिए, अभी सुनने में दिक्कत आ रही है। थोड़ी देर बाद कोशिश कीजिए।")
                    }
                }

                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                SpeechRecognizer.ERROR_SERVER ->
                    speakAndFinish("इंटरनेट में कुछ दिक्कत है। थोड़ी देर बाद फिर से कोशिश कीजिए।")

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    ui.onDebug("Mic ki permission nahi hai")
                    speakAndFinish("माइक की इजाज़त नहीं मिली है।")
                }

                else -> {
                    ui.onDebug("Speech error code $error")
                    onNoSpeech()
                }
            }
        }
    }

    // -------------------------------------------------------------- speaking

    private fun configureTts() {
        val t = tts ?: return
        t.setLanguage(Locale("hi", "IN"))
        val wanted = prefs.voiceName
        if (wanted.isNotBlank()) {
            t.voices?.firstOrNull { it.name == wanted }?.let { t.setVoice(it) }
        }
        t.setSpeechRate(prefs.speechRate)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onDone(utteranceId: String?) {
                main.post { utteranceFinished(utteranceId) }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                main.post { utteranceFinished(utteranceId) }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                main.post { utteranceFinished(utteranceId) }
            }
        })
    }

    private fun utteranceFinished(id: String?) {
        if (id == null) return
        doneCallbacks.remove(id)?.invoke()
    }

    private fun speak(text: String, then: (() -> Unit)?) {
        ui.onReplyText(text)
        setState(State.SPEAKING)

        val g = gen
        if (ttsFailed) {
            // No voice available: show the text for a moment and carry on.
            if (then != null) main.postDelayed({ if (g == gen) then() }, 1500)
            return
        }
        val t = tts
        if (t == null || !ttsReady) {
            afterTtsReady = { speak(text, then) }
            return
        }
        val id = "u" + (++utterSeq)
        if (then != null) doneCallbacks[id] = then
        val rc = t.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id)
        if (rc != TextToSpeech.SUCCESS) {
            doneCallbacks.remove(id)
            if (then != null) main.postDelayed({ if (g == gen) then() }, 1500)
        }
    }

    private fun speakAndFinish(text: String) {
        speak(text) { finish() }
    }

    private fun finish() {
        isActive = false
        acting = false
        pending = null
        setState(State.IDLE)
    }

    // ---------------------------------------------------------------- state

    private fun stopInternal() {
        gen++
        isActive = false
        acting = false
        pending = null
        afterTtsReady = null
        doneCallbacks.clear()
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
        try {
            recognizer?.cancel()
        } catch (_: Exception) {
        }
    }

    private fun setState(s: State) {
        state = s
        ui.onState(s)
    }
}
