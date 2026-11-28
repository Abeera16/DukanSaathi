package com.dukansaathi.app.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.channels.BufferedOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.io.File

sealed class SpeechEvent {
    data class Partial(val text: String) : SpeechEvent()
    data class Level(val value: Float) : SpeechEvent()
    data class Final(val text: String) : SpeechEvent()
    data class Error(val code: Int, val noMatch: Boolean) : SpeechEvent()
    data object Ready : SpeechEvent()
}

/**
 * On-device speech recognition (Android SpeechRecognizer) for push-to-talk.
 * Urdu first ("ur-PK"); the recognizer also returns Roman/English words spoken in a mix.
 * Must be used from the main thread.
 */
class SpeechCapture(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null
    private val _events = MutableSharedFlow<SpeechEvent>(extraBufferCapacity = 64, onBufferOverflow = BufferedOverflow.DROP_OLDEST)
    val events: SharedFlow<SpeechEvent> = _events

    val isAvailable: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { _events.tryEmit(SpeechEvent.Ready) }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) { _events.tryEmit(SpeechEvent.Level(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))) }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onError(error: Int) {
            _events.tryEmit(SpeechEvent.Error(error, error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
        }
        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (text.isBlank()) _events.tryEmit(SpeechEvent.Error(SpeechRecognizer.ERROR_NO_MATCH, true))
            else _events.tryEmit(SpeechEvent.Final(text))
        }
        override fun onPartialResults(partialResults: Bundle?) {
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let {
                if (it.isNotBlank()) _events.tryEmit(SpeechEvent.Partial(it))
            }
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun baseIntent(languageTag: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        // Push-to-talk: keep listening while the button is held.
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
    }

    private fun ensure(): SpeechRecognizer =
        recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { it.setRecognitionListener(listener); recognizer = it }

    fun start(languageTag: String = "ur-PK") {
        ensure().startListening(baseIntent(languageTag))
    }

    /** Ends listening; the final result arrives as [SpeechEvent.Final]. */
    fun stop() { recognizer?.stopListening() }

    fun cancel() { recognizer?.cancel() }

    /**
     * Android 13+: recognise a recorded 16 kHz mono PCM file (used by "Replay Audio File" and
     * by the recording voice engine when no backend speech service is configured).
     */
    fun recognizeFile(pcm: File, languageTag: String = "ur-PK"): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !pcm.exists()) return false
        val pfd = ParcelFileDescriptor.open(pcm, ParcelFileDescriptor.MODE_READ_ONLY)
        val intent = baseIntent(languageTag).apply {
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pfd)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, WavRecorder.SAMPLE_RATE)
        }
        ensure().startListening(intent)
        return true
    }

    fun release() {
        recognizer?.destroy()
        recognizer = null
    }
}
