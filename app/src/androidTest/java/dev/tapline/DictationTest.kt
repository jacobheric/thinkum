package dev.tapline

import android.os.Build
import android.os.Bundle
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.View
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class DictationTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    private class Input : SpeechInput {
        lateinit var listener: RecognitionListener
        var stops = 0
        var closes = 0
        override fun start(listener: RecognitionListener) {
            this.listener = listener
            listener.onReadyForSpeech(null)
        }

        override fun stop() { stops++ }
        override fun close() { closes++ }
        fun result(text: String) = listener.onResults(Bundle().apply {
            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
        })
    }

    @Test fun finishBySilenceOrSpace() = inst.runOnMainSync {
        for (manual in listOf(false, true)) {
            val input = Input()
            val commits = mutableListOf<String>()
            val messages = mutableListOf<String>()
            val voice = Dictation(input, { messages.add(it) }, { commits.add(it) }, { fail(it) })
            voice.start()
            assertTrue(messages.last().startsWith("Listening"))
            if (manual) voice.stop() else input.listener.onEndOfSpeech()
            voice.stop()
            assertEquals(if (manual) 1 else 0, input.stops)
            assertTrue(commits.isEmpty())
            input.result("  See you soon  ")
            input.result("late result")
            input.listener.onError(SpeechRecognizer.ERROR_CLIENT)
            assertEquals(listOf("See you soon"), commits)
            assertEquals(1, input.closes)
        }
    }

    @Test fun cancelInPlace() = inst.runOnMainSync {
        val input = Input()
        lateinit var voice: Dictation
        val keyboard = Keyboard(inst.targetContext, {}, {}, {}, { voice.cancel() })
        keyboard.reset(Mode(true, false, false))
        val width = keyboard.resources.displayMetrics.widthPixels
        fun height(): Int {
            keyboard.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            keyboard.layout(0, 0, width, keyboard.measuredHeight)
            return keyboard.height
        }
        val before = height()
        val messages = mutableListOf<String>()
        voice = Dictation(input, { messages.add(it); keyboard.message(it) }, { fail(it) }, { fail(it) })
        voice.start()
        assertEquals(before, height())
        val views = arrayListOf<View>()
        keyboard.findViewsWithText(views, "Cancel", View.FIND_VIEWS_WITH_TEXT)
        assertTrue(views.single { (it as TextView).text == "Cancel" }.performClick())
        input.result("wrong conversation")
        input.listener.onReadyForSpeech(null)
        input.listener.onEndOfSpeech()
        input.listener.onError(SpeechRecognizer.ERROR_NO_MATCH)
        assertEquals(1, input.closes)
        assertTrue(messages.last().startsWith("Listening"))
    }

    @Test fun offlineSupport() {
        val context = inst.targetContext
        if (Build.VERSION.SDK_INT < 33 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return
        val result = CompletableFuture<String>()
        lateinit var recognizer: SpeechRecognizer
        inst.runOnMainSync {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            recognizer.checkRecognitionSupport(dictationIntent(), context.mainExecutor, object : RecognitionSupportCallback {
                override fun onSupportResult(support: RecognitionSupport) {
                    val installed = support.installedOnDeviceLanguages.any { it.equals("en-US", true) }
                    result.complete("Offline US English installed: $installed")
                }

                override fun onError(code: Int) {
                    result.complete("Speech support check returned $code")
                }
            })
        }
        try {
            val status = result.get(10, TimeUnit.SECONDS)
            inst.sendStatus(2, Bundle().apply { putString("stream", "\n$status\n") })
        } finally {
            inst.runOnMainSync { recognizer.destroy() }
        }
    }

    @Test fun missingModelAndEmptyResults() = inst.runOnMainSync {
        val request = dictationIntent()
        assertTrue(request.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false))
        assertEquals("en-US", request.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
        for (missing in listOf(true, false)) {
            val input = Input()
            val errors = mutableListOf<String>()
            val voice = Dictation(input, {}, { fail(it) }, { errors.add(it) })
            voice.start()
            if (missing) input.listener.onError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) else input.result(" ")
            input.result("late transcript")
            assertEquals(1, input.closes)
            assertEquals(1, errors.size)
            assertEquals(missing, errors.single().contains("Offline English"))
        }
    }
}
