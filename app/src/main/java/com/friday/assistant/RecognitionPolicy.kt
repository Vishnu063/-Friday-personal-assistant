package com.friday.assistant

import android.speech.SpeechRecognizer

internal object RecognitionPolicy {
    fun retrySystem(local: Boolean, offline: Boolean, finished: Boolean, ready: Boolean, error: Int): Boolean {
        if (!local || offline || finished) return false
        return when (error) {
            SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED, SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> true
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> !ready
            else -> false
        }
    }
}
