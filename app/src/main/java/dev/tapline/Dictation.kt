package dev.tapline

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

internal fun dictationIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
}

internal interface SpeechInput {
    fun start(listener: RecognitionListener)
    fun stop()
    fun close()
}

internal class OnDeviceSpeech(private val context: Context) : SpeechInput {
    private var recognizer: SpeechRecognizer? = null

    override fun start(listener: RecognitionListener) {
        val input = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        recognizer = input
        input.setRecognitionListener(listener)
        input.startListening(dictationIntent())
    }

    override fun stop() {
        recognizer?.stopListening()
    }

    override fun close() {
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
    }
}

internal class Dictation(
    private val input: SpeechInput,
    private val status: (String) -> Unit,
    private val commit: (String) -> Unit,
    private val error: (String) -> Unit
) : RecognitionListener {
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { onError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT) }
    private var closed = false
    private var finishing = false

    fun start() {
        status("Starting microphone…")
        handler.postDelayed(timeout, 10_000)
        try {
            input.start(this)
        } catch (_: RuntimeException) {
            onError(SpeechRecognizer.ERROR_CLIENT)
        }
    }

    override fun onReadyForSpeech(params: Bundle?) {
        if (closed || finishing) return
        handler.removeCallbacks(timeout)
        status("Listening… Tap space to finish")
    }

    fun stop() {
        if (closed || finishing) return
        onEndOfSpeech()
        try {
            input.stop()
        } catch (_: RuntimeException) {
            onError(SpeechRecognizer.ERROR_CLIENT)
        }
    }

    override fun onEndOfSpeech() {
        if (closed || finishing) return
        finishing = true
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, 10_000)
        status("Finishing…")
    }

    fun cancel() {
        if (closed) return
        closed = true
        handler.removeCallbacks(timeout)
        input.close()
    }

    override fun onResults(results: Bundle?) {
        if (closed) return
        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
        if (text.isNullOrEmpty()) return onError(SpeechRecognizer.ERROR_NO_MATCH)
        cancel()
        commit(text)
    }

    override fun onError(code: Int) {
        if (closed) return
        cancel()
        error(when (code) {
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                "Offline English speech recognition isn’t installed"
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                "Didn’t catch that. Hold space to try again."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow microphone access in app permissions"
            SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Microphone unavailable. Try again."
            else -> "Offline dictation unavailable. Try again."
        })
    }

    override fun onBeginningOfSpeech() = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onPartialResults(partialResults: Bundle?) = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit
}
