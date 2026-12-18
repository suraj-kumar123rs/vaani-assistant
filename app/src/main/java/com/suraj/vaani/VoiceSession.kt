package com.suraj.vaani

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors

/**
 * One conversation: listen -> think (Gemini) -> confirm -> act -> tell the result -> ask "anything else?".
 * It stays open for a few minutes after the last thing the user said, then ends by itself.
 * Lives inside VaaniService. Everything except the network/action work runs on the main thread.
 */
class VoiceSession(private val ctx: Context, private val ui: Ui) {

    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    interface Ui {
        fun onState(state: State)
        fun onUserText(text: String)
        fun onReplyText(text: String)

        /** Technical detail for the developer (shown small on screen). */
        fun onDebug(text: String)
    }

    companion object {
        /** If the user never says anything after opening Vaani. */
        private const val FIRST_WINDOW_MS = 20_000L

        /** After the last thing the user said or did, Vaani keeps listening this long. */
        private const val ACTIVE_WINDOW_MS = 180_000L

        /** Say "I am here" once if it has been quiet this long. */
        private const val NUDGE_AFTER_MS = 25_000L

        private const val MAX_TURNS = 80
        private const val FOLLOW_UP = "और कुछ चाहिए आपको? बताइए, मैं यहीं हूँ। या मैं जाऊँ?"
        private const val BYE = "ठीक है। जब ज़रूरत हो, बुला लीजिए।"
    }

    private val main = Handler(Looper.getMainLooper())
    private val prefs = Prefs(ctx)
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
    private var pendingNote: String? = null

    @Volatile
    private var contacts: List<Contacts.Contact> = emptyList()

    private var gen = 0
    private var busyRetries = 0
    private var turns = 0
    private var lastActivity = 0L
    private var nudged = false
    private var askedMore = false

    var isActive = false
        private set

    var state: State = State.IDLE
        private set

    init {
        tts = TextToSpeech(ctx.applicationContext) { status ->
            main.post {
                if (status == TextToSpeech.SUCCESS) {
                    configureTts()
                    ttsReady = true
                } else {
                    ttsFailed = true
                    ui.onDebug("Text-to-speech engine start nahi hua")
                }
                afterTtsReady?.invoke()
                afterTtsReady = null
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
        pendingNote = null
        busyRetries = 0
        turns = 0
        nudged = false
        askedMore = false
        lastActivity = SystemClock.elapsedRealtime()
        ui.onUserText("")
        ui.onReplyText("")
        ui.onDebug("")

        if (prefs.geminiKey.isBlank()) {
            ui.onDebug("Gemini API key nahi hai. 'Vaani' title ko dabaakar rakhiye -> Settings.")
            speakAndFinish("अभी सेटिंग पूरी नहीं हुई है।")
            return
        }
        worker.execute { contacts = Contacts.load(ctx) }
        speak("जी, बोलिए।") { listenSoon() }
    }

    /** User tapped stop (mic button, bubble or notification). */
    fun stop() {
        stopInternal()
        setState(State.IDLE)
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

    private fun touch() {
        lastActivity = SystemClock.elapsedRealtime()
        nudged = false
    }

    private fun handleUser(text: String) {
        touch()
        ui.onUserText(text)
        turns++

        if (askedMore) {
            askedMore = false
            val yn = YesNo.parse(text)
            if (yn == YesNo.Answer.NO || isGoodbye(text)) {
                speakAndFinish(BYE)
                return
            }
            if (yn == YesNo.Answer.YES) {
                speak("जी, बताइए।") { listenSoon() }
                return
            }
        }

        val p = pending
        if (p != null) {
            val note = pendingNote
            pending = null
            pendingNote = null
            when (YesNo.parse(text)) {
                YesNo.Answer.YES -> {
                    runAction(p, note, text)
                    return
                }
                YesNo.Answer.NO -> {
                    history.add(Gemini.Turn("user", text))
                    history.add(Gemini.Turn("model", replyJson("ठीक है, रहने देते हैं।")))
                    speak("ठीक है, रहने देते हैं। और कुछ बताइए?") { touch(); listenSoon() }
                    return
                }
                YesNo.Answer.UNKNOWN -> { /* let the AI handle it as a normal sentence */ }
            }
        }

        if (turns > MAX_TURNS) {
            speakAndFinish("अब आराम करते हैं। जब ज़रूरत हो, बुला लीजिए।")
            return
        }
        askModel(text)
    }

    private fun isGoodbye(text: String): Boolean {
        val t = text.lowercase()
        if (listOf("कुछ नहीं", "kuch nahi", "kuch nahin", "जा सकते", "जा सकती", "जा सकत").any { t.contains(it) }) return true
        val words = setOf(
            "bas", "बस", "jao", "जाओ", "jaiye", "जाइए", "bye", "बाय", "thanks", "thankyou",
            "धन्यवाद", "शुक्रिया", "आराम"
        )
        return t.split(Regex("[\\s,.!?।\"']+")).any { it in words }
    }

    private fun replyJson(say: String): String =
        JSONObject().put("say", say).put("action", JSONObject.NULL)
            .put("ask_confirm", false).put("end", false).toString()

    private fun askModel(text: String) {
        history.add(Gemini.Turn("user", text))
        while (history.size > 16) history.removeAt(0)
        while (history.isNotEmpty() && history[0].role != "user") history.removeAt(0)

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

    private fun dropLastUserTurn() {
        if (history.isNotEmpty() && history[history.lastIndex].role == "user") {
            history.removeAt(history.lastIndex)
        }
    }

    private fun onModelResult(result: Result<String>) {
        val err = result.exceptionOrNull()
        if (err != null) {
            dropLastUserTurn()
            ui.onDebug("Gemini: ${err.message}")
            val say = when {
                err is Gemini.GeminiException && err.code in listOf(400, 401, 403, 404) ->
                    "सेटिंग में कुछ गड़बड़ है। कृपया ऐप बनाने वाले को बताइए।"
                err is java.io.IOException -> "इंटरनेट नहीं चल रहा है। थोड़ी देर बाद फिर से कोशिश कीजिए।"
                else -> "माफ़ कीजिए, अभी जवाब नहीं मिल पाया। फिर से कोशिश कीजिए।"
            }
            if (err is Gemini.GeminiException && err.code in listOf(400, 401, 403, 404)) {
                speakAndFinish(say)
            } else {
                speak(say) { touch(); listenSoon() }
            }
            return
        }

        val cleaned = Brain.clean(result.getOrDefault(""))
        val reply = try {
            Brain.parse(cleaned)
        } catch (e: Exception) {
            dropLastUserTurn()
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
                pendingNote = reply.note
                val question = if (reply.askConfirm && reply.say.isNotBlank()) reply.say else defaultConfirm(action)
                speak(question) { listenSoon() }
                return
            }
            runAction(action, reply.note, null)
            return
        }

        val say = reply.say.ifBlank { "जी?" }
        if (reply.end) speakAndFinish(say) else speak(say) { touch(); listenSoon() }
    }

    private fun defaultConfirm(a: Action): String = when (a.type) {
        "call" -> "${a.contact} को कॉल लगाऊँ?"
        "whatsapp_call" ->
            if (a.video) "${a.contact} को व्हाट्सऐप वीडियो कॉल लगाऊँ?" else "${a.contact} को व्हाट्सऐप कॉल लगाऊँ?"
        else -> "${a.contact} को यह संदेश भेजूँ: ${a.message}?"
    }

    /** confirmText is what the user said ("haan") when this action was waiting for a confirmation. */
    private fun runAction(action: Action, note: String?, confirmText: String?) {
        setState(State.THINKING)
        val myGen = gen
        worker.execute {
            val outcome = Actions.execute(ctx, action, contacts, prefs)
            main.post {
                if (myGen != gen || !isActive) return@post
                if (confirmText != null) {
                    history.add(Gemini.Turn("user", confirmText))
                    history.add(Gemini.Turn("model", replyJson(outcome.say)))
                }
                touch()
                askedMore = true
                val spoken = listOfNotNull(outcome.say, note?.takeIf { it.isNotBlank() }, FOLLOW_UP)
                    .joinToString(" ")
                speak(spoken) { touch(); listenSoon() }
            }
        }
    }

    // ------------------------------------------------------------ listening

    private fun listenSoon(delayMs: Long = 300) {
        val g = gen
        main.postDelayed({ if (g == gen && isActive) listen() }, delayMs)
    }

    private fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            ui.onDebug("Speech recognition nahi mila. Google app / Speech services install karein.")
            speakAndFinish("इस फ़ोन में बोलकर समझाने की सुविधा नहीं मिली।")
            return
        }
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(ctx).also {
            it.setRecognitionListener(listener)
            recognizer = it
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
            // Elders speak slowly: wait a little longer before deciding they are done.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
        }
        setState(State.LISTENING)
        r.startListening(i)
    }

    /** Nothing was heard. Keep quietly listening until the active window is over. */
    private fun onNoSpeech() {
        val idle = SystemClock.elapsedRealtime() - lastActivity
        val window = if (turns == 0) FIRST_WINDOW_MS else ACTIVE_WINDOW_MS
        when {
            idle > window -> speakAndFinish(BYE)
            turns > 0 && !nudged && idle > NUDGE_AFTER_MS -> {
                nudged = true
                speak("मैं यहीं हूँ। कुछ और करना हो तो बोलिए।") { listenSoon() }
            }
            else -> listenSoon(600)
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
                    if (busyRetries++ < 3) {
                        recognizer?.destroy()
                        recognizer = null
                        listenSoon(700)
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
                    if (busyRetries++ < 6) {
                        recognizer?.destroy()
                        recognizer = null
                        listenSoon(900)
                    } else {
                        speakAndFinish("माफ़ कीजिए, अभी सुनने में दिक्कत आ रही है।")
                    }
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
        pending = null
        pendingNote = null
        askedMore = false
        setState(State.IDLE)
    }

    // ---------------------------------------------------------------- state

    private fun stopInternal() {
        gen++
        isActive = false
        pending = null
        pendingNote = null
        askedMore = false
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
