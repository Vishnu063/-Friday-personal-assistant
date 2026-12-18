package com.friday.assistant

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Speech engines are created only when used and released on background/idle. */
class Voice(private val context: Context, private val status: (String) -> Unit, private val result: (String) -> Unit, private val partial: (String) -> Unit = {}) {
    private val handler = Handler(Looper.getMainLooper())
    // Timers can be cancelled without dropping a queued TTS initialization callback.
    private val timers = Handler(Looper.getMainLooper())
    private val chunks = ArrayDeque<String>()
    private var playback = 0
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var turn = 0
    private var streaming = false
    private var spokenOffset = 0
    private val engineTimeout = Handler(Looper.getMainLooper())
    private var ready = false
    private var closed = false
    private var session = 0
    private var speechGeneration = 0
    private var utterance = ""
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focus: AudioFocusRequest? = null
    private var tone: ToneGenerator? = null
    private var finishRequested = false
    private var listeningReady = false
    private val inputTimeout = Handler(Looper.getMainLooper())
    private fun releaseRecognizer() {
        inputTimeout.removeCallbacksAndMessages(null)
        val old = recognizer
        recognizer = null
        runCatching { old?.cancel() }
        runCatching { old?.destroy() }
        endInput()
    }
    private fun awaitTranscript(token: Int) {
        inputTimeout.removeCallbacksAndMessages(null)
        inputTimeout.postDelayed({
            if (session == token && listening) {
                session++
                releaseRecognizer()
                status("No transcript received. Tap the mic to try again.")
            }
        }, 12000)
    }
    var listening = false; private set
    var sounds = false
    var quiet = false
    var vocabulary: List<String> = emptyList()
    private fun beep(end: Boolean = false) {
        if (!sounds) return
        if (tone == null) tone = runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 35) }.getOrNull()
        tone?.startTone(if (end) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_BEEP, 80)
    }
    private fun endInput() {
        listening = false; listeningReady = false; finishRequested = false; partial("")
        focus?.let { audio.abandonAudioFocusRequest(it) }; focus = null
    }
    fun finishListening() {
        if (!listening || finishRequested) return
        finishRequested = true
        if (listeningReady) {
            awaitTranscript(session)
            runCatching { recognizer?.stopListening() }
        } else status("Starting microphone… please wait.")
    }
    var foreground = true
    var conversation = false
    var language = "en-IN"
    var autoLanguage = false
    var offlineOnly = false
    var rate = 1f
    val onDevice get() = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    private fun createTts() {
        val generation = ++speechGeneration
        engineTimeout.removeCallbacksAndMessages(null)
        engineTimeout.postDelayed({
            if (generation == speechGeneration && !ready && !closed && tts != null) {
                releaseSpeech()
                status("Speech engine did not start. Check Android text-to-speech settings.")
            }
        }, 10000)
        tts = TextToSpeech(context) { code -> handler.post {
            if (!closed && generation == speechGeneration) {
                engineTimeout.removeCallbacksAndMessages(null)
                ready = code == TextToSpeech.SUCCESS
                if (!ready) {
                    clearPlayback(); tts?.shutdown(); tts = null
                    status("Install or select an Android text-to-speech engine, then retry.")
                } else if (foreground && chunks.isNotEmpty()) startPlayback()
                else if (!foreground) clearPlayback()
            }
        } }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { handler.post { if (id == utterance && foreground) status("Speaking • tap mic to interrupt") } }
            override fun onDone(id: String?) { handler.post {
                if (id == utterance && foreground && !closed) {
                    utterance = ""
                    if (chunks.isNotEmpty()) startPlayback()
                    else finishPlayback()
                }
            } }
            @Deprecated("Android callback") override fun onError(id: String?) { handler.post {
                if (id == utterance && !closed) { clearPlayback(); conversation = false; status("Speech playback failed. Check your voice engine and retry.") }
            } }
        })
    }
    fun listen() = startInput(systemRetry = false)
    private fun startInput(systemRetry: Boolean) {
        if (!foreground || closed) return
        if (offlineOnly && !onDevice) { status("On-device recognition is unavailable. Disable strict offline recognition or type instead."); return }
        if (systemRetry && offlineOnly) return
        val local = onDevice && !systemRetry
        val currentSession = ++session
        releaseRecognizer()
        listening = true
        status("Starting microphone…")
        clearPlayback()
        if (!local && !SpeechRecognizer.isRecognitionAvailable(context)) { endInput(); status("No speech recognizer installed. You can type instead."); return }
        if (quiet) {
            focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setOnAudioFocusChangeListener { change -> if (change < 0 && session == currentSession && listening) stop() }.build()
            val granted = runCatching { audio.requestAudioFocus(focus!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED }.getOrDefault(false)
            if (!granted) { endInput(); status("Audio focus unavailable. Pause other media or turn off Ask other media to pause, then retry."); return }
        }
        fun failed(error: Int) {
            if (currentSession != session || !foreground || closed) return
            val retry = RecognitionPolicy.retrySystem(local, offlineOnly, finishRequested, listeningReady, error)
            val token = ++session
            releaseRecognizer()
            if (retry && SpeechRecognizer.isRecognitionAvailable(context)) {
                status("On-device speech unavailable. Trying system recognizer…")
                handler.post {
                    if (session == token && foreground && !closed && !offlineOnly) startInput(systemRetry = true)
                }
                return
            }
            status(when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't catch that. Tap mic to retry."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is needed. Allow access for Friday in Android settings."
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Install the $language recognition pack or change Friday's language."
                SpeechRecognizer.ERROR_AUDIO -> "Microphone unavailable. Close other recording apps and retry."
                else -> "Voice unavailable (code $error). Check Android speech services and retry."
            })
        }
        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { if (currentSession == session) {
                inputTimeout.removeCallbacksAndMessages(null)
                inputTimeout.postDelayed({
                    if (session == currentSession && listening && !finishRequested) finishListening()
                }, 60000)
                listeningReady = true; beep()
                status(if (local) "Listening • on-device" else "Listening • system provider may use internet")
                if (finishRequested) {
                    awaitTranscript(currentSession)
                    runCatching { recognizer?.stopListening() }
                }
            } }
            override fun onBeginningOfSpeech() { if (currentSession == session) status("Hearing you…") }
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() { if (currentSession == session) { awaitTranscript(currentSession); status("Transcribing…") } }
            override fun onError(error: Int) = failed(error)
            override fun onResults(results: Bundle?) {
                if (!foreground || closed || currentSession != session) return
                session++
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                releaseRecognizer()
                if (text.isNullOrBlank()) status("Didn't catch that. Tap mic to retry.")
                else { beep(true); status("Ready"); result(text) }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                if (currentSession == session && listening && foreground && !closed) partial(partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().take(6000))
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }
        try {
            val provider = if (local && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                else SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = provider
            provider.setRecognitionListener(listener)
            inputTimeout.postDelayed({ failed(SpeechRecognizer.ERROR_CLIENT) }, 8000)
            provider.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, offlineOnly)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                if (Build.VERSION.SDK_INT >= 34 && autoLanguage) {
                    putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
                    putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, arrayListOf("hi-IN", "en-IN"))
                }
                if (Build.VERSION.SDK_INT >= 33 && vocabulary.isNotEmpty())
                    putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(vocabulary))
            })
        } catch (_: SecurityException) {
            failed(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
        } catch (_: RuntimeException) {
            failed(SpeechRecognizer.ERROR_CLIENT)
        }
    }
    fun speak(text: String) {
        if (!foreground || closed || text.isBlank()) return
        session++
        if (listening) releaseRecognizer()
        clearPlayback()
        enqueue(text)
    }

    fun beginReply(): Int {
        session++
        if (listening) releaseRecognizer()
        clearPlayback()
        if (!foreground || closed) return turn
        streaming = true
        ensureSpeechEngine()
        return turn
    }

    fun updateReply(reply: Int, text: String?, finished: Boolean) {
        if (reply != turn || !streaming || !foreground || closed) return
        if (text == null) {
            clearPlayback()
            return
        }
        if (text.length < spokenOffset) { clearPlayback(); return }
        val end = if (finished) text.length else SpeechText.completePrefix(text, spokenOffset)
        val part = text.substring(spokenOffset, end)
        spokenOffset = end
        streaming = !finished
        if (part.isNotBlank()) enqueue(part)
        else if (finished && utterance.isEmpty() && chunks.isEmpty()) finishPlayback()
    }

    private fun clearPlayback() {
        turn++
        streaming = false
        spokenOffset = 0
        utterance = ""
        chunks.clear()
        timers.removeCallbacksAndMessages(null)
        tts?.stop()
    }

    private fun finishPlayback() {
        if (streaming) return
        status("Ready")
        val completedTurn = turn
        if (conversation) {
            timers.postDelayed({
                if (conversation && foreground && turn == completedTurn) listen()
            }, 250)
        } else {
            timers.postDelayed({ if (!conversation && turn == completedTurn) releaseSpeech() }, 30000)
        }
    }

    private fun enqueue(text: String) {
        chunks.addAll(SpeechText.chunks(text, TextToSpeech.getMaxSpeechInputLength()))
        ensureSpeechEngine()
        if (ready && utterance.isEmpty()) startPlayback()
    }

    private fun ensureSpeechEngine() {
        if (tts == null) {
            status("Preparing speech…")
            runCatching { createTts() }.onFailure {
                clearPlayback(); tts = null; ready = false
                status("Could not start the speech engine. Check Android voice settings.")
            }
        }
    }

    private fun startPlayback() {
        val engine = tts ?: return
        val spokenLanguage = FridayTools.voiceLanguage(chunks.first(), language, autoLanguage)
        if (engine.setLanguage(Locale.forLanguageTag(spokenLanguage)) < 0) { clearPlayback(); status("Install the $spokenLanguage voice in Android TTS settings."); return }
        if (offlineOnly) {
            val local = engine.voices?.firstOrNull { !it.isNetworkConnectionRequired && it.locale.language == Locale.forLanguageTag(spokenLanguage).language }
            if (local == null) { clearPlayback(); status("No offline TTS voice for $spokenLanguage. Install one in Android voice settings."); return }
            if (engine.setVoice(local) == TextToSpeech.ERROR) { clearPlayback(); status("Could not activate the offline voice for $spokenLanguage."); return }
        }
        engine.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        engine.setSpeechRate(rate.coerceIn(.6f, 1.4f))
        playChunk(TextToSpeech.QUEUE_FLUSH)
    }
    private fun playChunk(mode: Int) {
        val engine = tts ?: return
        if (!foreground || closed || chunks.isEmpty()) return
        utterance = "friday-${++playback}"
        if (engine.speak(chunks.removeFirst(), mode, null, utterance) == TextToSpeech.ERROR) {
            clearPlayback(); conversation = false
            status("Speech engine could not play this reply. Check Android voice settings.")
        }
    }
    fun stop() {
        session++
        releaseRecognizer()
        clearPlayback(); conversation = false; status("Ready")
    }
    fun releaseSpeech() { engineTimeout.removeCallbacksAndMessages(null); stop(); speechGeneration++; tts?.shutdown(); tts = null; ready = false }
    fun health() = "Recognition: ${if (onDevice) "on-device available" else if (SpeechRecognizer.isRecognitionAvailable(context)) "system provider available" else "missing"}\nTTS: ${if (ready) "loaded" else "loads when needed"}"
    fun destroy() { closed = true; releaseSpeech(); handler.removeCallbacksAndMessages(null); tone?.release(); tone = null }
}
