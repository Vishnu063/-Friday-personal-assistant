package com.friday.assistant

import android.speech.SpeechRecognizer.*
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecognitionPolicyTest {
    @Test fun startupFailureRetriesOnce() {
        for (error in listOf(ERROR_CLIENT, ERROR_LANGUAGE_UNAVAILABLE, ERROR_SERVER_DISCONNECTED, ERROR_NO_MATCH, ERROR_SPEECH_TIMEOUT)) {
            assertTrue(RecognitionPolicy.retrySystem(true, false, false, false, error))
            assertFalse(RecognitionPolicy.retrySystem(false, false, false, false, error))
        }
    }

    @Test fun respectsOfflineReleaseAndPermissions() {
        assertFalse(RecognitionPolicy.retrySystem(true, true, false, false, ERROR_CLIENT))
        assertFalse(RecognitionPolicy.retrySystem(true, false, true, false, ERROR_CLIENT))
        assertFalse(RecognitionPolicy.retrySystem(true, false, false, false, ERROR_INSUFFICIENT_PERMISSIONS))
    }

    @Test fun silenceAfterReadyDoesNotRestartMic() {
        assertFalse(RecognitionPolicy.retrySystem(true, false, false, true, ERROR_NO_MATCH))
        assertFalse(RecognitionPolicy.retrySystem(true, false, false, true, ERROR_SPEECH_TIMEOUT))
    }
}
