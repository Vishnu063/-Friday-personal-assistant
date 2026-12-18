package com.friday.assistant

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.os.Looper
import android.speech.tts.TextToSpeech
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowTextToSpeech
import org.robolectric.shadows.ShadowSpeechRecognizer
import java.util.Locale

/** Android speech-service simulations, not recorded microphone or acoustic tests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
class VoiceTest {
    private lateinit var context: Context
    private lateinit var voice: Voice
    private val states = mutableListOf<String>()
    @Before fun setup() {
        context = RuntimeEnvironment.getApplication()
        voice = Voice(context, { states.add(it) }, {})
        ShadowTextToSpeech.addLanguageAvailability(Locale.forLanguageTag("en-IN"))
        ShadowTextToSpeech.addLanguageAvailability(Locale.forLanguageTag("hi-IN"))
    }
    @After fun cleanup() { voice.destroy() }
    private fun initialize(code: Int = TextToSpeech.SUCCESS): ShadowTextToSpeech {
        val engine = ShadowTextToSpeech.getLastTextToSpeechInstance()
        val shadow = shadowOf(engine)
        shadow.onInitListener.onInit(code)
        shadowOf(Looper.getMainLooper()).idle()
        return shadow
    }
    @Test fun stoppedInitializationStillAllowsTheNextReply() {
        voice.speak("Interrupted before initialization")
        val shadow = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())
        shadow.onInitListener.onInit(TextToSpeech.SUCCESS)
        voice.stop() // regression: must not remove the queued engine initialization callback
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(shadow.spokenTextList.isEmpty())
        voice.speak("Next reply works")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Next reply works", shadow.lastSpokenText)
    }
    @Test fun longHindiAndEnglishRepliesAreNotTruncated() {
        val text = "Hello, Kubernetes. नमस्ते फ्राइडे। 🌻 ".repeat(300)
        voice.language = "hi-IN"
        voice.speak(text)
        val shadow = initialize()
        assertEquals(text, shadow.spokenTextList.joinToString(""))
        assertTrue(shadow.spokenTextList.size > 1)
        assertTrue(shadow.spokenTextList.all { it.length <= TextToSpeech.getMaxSpeechInputLength() })
        assertEquals("hi", shadow.currentLanguage.language)
    }
    @Test fun stopCancelsQueuedPartsAndCompletionCannotRestartThem() {
        voice.speak("First ".repeat(2000))
        val shadow = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())
        shadow.onInitListener.onInit(TextToSpeech.SUCCESS)
        shadowOf(Looper.getMainLooper()).runOneTask() // initialize and enqueue only the first part
        val count = shadow.spokenTextList.size
        assertEquals(1, count)
        voice.stop()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(count, shadow.spokenTextList.size)
        assertTrue(shadow.isStopped)
    }
    @Test fun failedEngineInitializationCanBeRetried() {
        voice.speak("First attempt")
        val failed = ShadowTextToSpeech.getLastTextToSpeechInstance()
        val shadow = initialize(TextToSpeech.ERROR)
        assertTrue(shadow.isShutdown)
        assertTrue(states.any { it.contains("retry") })
        voice.speak("Retry works")
        assertNotSame(failed, ShadowTextToSpeech.getLastTextToSpeechInstance())
        assertEquals("Retry works", initialize().lastSpokenText)
    }
    @Test fun backgroundAndDestroyedVoiceNeverStartPlayback() {
        voice.speak("Queued before background")
        voice.foreground = false
        val shadow = initialize()
        assertTrue(shadow.spokenTextList.isEmpty())
        voice.speak("Do not play in background")
        assertTrue(shadow.spokenTextList.isEmpty())
        voice.destroy(); voice.foreground = true; voice.speak("Do not restart a destroyed voice")
        assertTrue(shadow.spokenTextList.isEmpty())
    }
    @Test fun unsupportedLanguageGivesAnActionableError() {
        voice.language = "fr-FR"; voice.speak("Unavailable voice")
        val shadow = initialize()
        assertTrue(shadow.spokenTextList.isEmpty())
        assertTrue(states.any { it.contains("Install the fr-FR voice") })
    }
    @Test fun strictOfflineRejectsMissingRecognizerInsteadOfListeningOnline() {
        voice.offlineOnly = true
        voice.listen()
        assertFalse(voice.listening)
        assertTrue(states.last().contains("On-device recognition is unavailable"))
    }
    @Test fun splitterPreservesEveryCharacterAndSurrogatePair() {
        val text = "a🌻b नमस्ते ".repeat(10)
        val chunks = SpeechText.chunks(text, 4)
        assertEquals(text, chunks.joinToString(""))
        assertTrue(chunks.all { it.length <= 4 && !Character.isHighSurrogate(it.last()) && !Character.isLowSurrogate(it.first()) })
        assertTrue(SpeechText.chunks("  ", 4).isEmpty())
    }
    @Test fun speaksCompletedSentencesBeforeTheModelFinishes() {
        val turn = voice.beginReply()
        val shadow = initialize()
        voice.updateReply(turn, "Version 1.2", false)
        assertTrue(shadow.spokenTextList.isEmpty())

        voice.updateReply(turn, "Version 1.2 is ready. अब", false)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("Version 1.2 is ready."), shadow.spokenTextList)

        voice.updateReply(turn, "Version 1.2 is ready. अब आगे बढ़ें।", true)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Version 1.2 is ready. अब आगे बढ़ें।", shadow.spokenTextList.joinToString(""))
    }

    @Test fun interruptedReplyCannotQueueLateAudio() {
        val turn = voice.beginReply()
        val shadow = initialize()
        voice.stop()

        voice.updateReply(turn, "Late audio. Ignore this.", true)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(shadow.spokenTextList.isEmpty())

        val next = voice.beginReply()
        voice.updateReply(next, "New reply.", true)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("New reply."), shadow.spokenTextList)
    }

    private fun recognitionProvider() {
        val service = ResolveInfo().apply { serviceInfo = ServiceInfo().apply { packageName = "test.speech"; name = "Recognizer" } }
        shadowOf(context.packageManager).addResolveInfoForIntent(Intent(RecognitionService.SERVICE_INTERFACE), service)
    }
    @Test fun recognitionDeliversHindiAndClearsListeningResources() {
        recognitionProvider()
        val results = mutableListOf<String>(); val partials = mutableListOf<String>()
        voice.destroy(); voice = Voice(context, { states.add(it) }, { results.add(it) }, { partials.add(it) })
        voice.language = "hi-IN"; voice.listen()
        shadowOf(Looper.getMainLooper()).idle()
        val recognizer = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
        val text = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf("नमस्ते फ्राइडे")) }
        recognizer.triggerOnPartialResults(text)
        assertEquals("नमस्ते फ्राइडे", partials.last())
        recognizer.triggerOnResults(text)
        assertEquals(listOf("नमस्ते फ्राइडे"), results)
        assertFalse(voice.listening); assertTrue(recognizer.isDestroyed)
        recognizer.triggerOnResults(text)
        assertEquals(1, results.size) // late/duplicate engine callback must not execute twice
    }
    @Test fun recognitionAfterStopIsIgnoredAndPermissionFailureIsVisible() {
        recognitionProvider()
        val results = mutableListOf<String>()
        voice.destroy(); voice = Voice(context, { states.add(it) }, { results.add(it) })
        voice.listen(); shadowOf(Looper.getMainLooper()).idle()
        val first = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
        voice.stop()
        first.triggerOnResults(Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf("must not submit")) })
        assertTrue(results.isEmpty())
        voice.listen(); shadowOf(Looper.getMainLooper()).idle()
        val second = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
        second.triggerOnError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
        assertFalse(voice.listening); assertTrue(second.isDestroyed)
        assertTrue(states.last().contains("Microphone permission"))
    }


    @Test fun repeatedRepliesAreSpokenTwice() {
        voice.speak("Hello")
        val engine = initialize()
        voice.speak("Hello")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("Hello", "Hello"), engine.spokenTextList)
    }

    @Test fun autoVoiceSelectsHindiForDevanagari() {
        voice.autoLanguage = true
        voice.speak("नमस्ते फ्राइडे")
        assertEquals("hi", initialize().currentLanguage.language)
    }

    @Test fun silentProviderCannotLeaveMicrophoneStartingForever() {
        recognitionProvider()
        voice.listen()
        shadowOf(Looper.getMainLooper()).idleFor(9, java.util.concurrent.TimeUnit.SECONDS)
        assertFalse(voice.listening)
        assertTrue(states.last().contains("Voice unavailable"))
    }

    @Test fun stalledSpeechEngineCanBeRetried() {
        voice.speak("Stalled")
        val first = ShadowTextToSpeech.getLastTextToSpeechInstance()
        shadowOf(Looper.getMainLooper()).idleFor(11, java.util.concurrent.TimeUnit.SECONDS)
        assertTrue(shadowOf(first).isShutdown)
        voice.speak("Retry")
        assertEquals("Retry", initialize().lastSpokenText)
    }
}
