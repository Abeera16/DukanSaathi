package com.dukansaathi.app.voice

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/** Plays a recording or picked audio file ("Replay Audio File"). */
class AudioPlayer(private val context: Context) {
    private var player: MediaPlayer? = null
    val playing = MutableStateFlow(false)

    fun play(uri: Uri, onDone: () -> Unit = {}) {
        stop()
        player = MediaPlayer().apply {
            setDataSource(context, uri)
            setOnCompletionListener { playing.value = false; onDone() }
            setOnErrorListener { _, _, _ -> playing.value = false; onDone(); true }
            prepare()
            start()
        }
        playing.value = true
    }

    fun stop() {
        runCatching { player?.stop() }
        player?.release(); player = null
        playing.value = false
    }
}

data class TtsState(val ready: Boolean = false, val speaking: Boolean = false, val index: Int = -1, val progress: Float = 0f, val urduAvailable: Boolean = true)

/**
 * Reads the morning briefing aloud in Urdu (falls back to English if no Urdu voice is installed).
 * Each sentence is a separate utterance so the UI can highlight the current line.
 */
class BriefingSpeaker(context: Context) {
    private val _state = MutableStateFlow(TtsState())
    val state: StateFlow<TtsState> = _state
    private var lines: List<String> = emptyList()
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale("ur", "PK")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                val urdu = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
                if (!urdu) tts?.setLanguage(Locale.ENGLISH)
                tts?.setSpeechRate(0.95f)
                _state.value = _state.value.copy(ready = true, urduAvailable = urdu)
            }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val i = utteranceId?.toIntOrNull() ?: return
                _state.value = _state.value.copy(speaking = true, index = i, progress = i.toFloat() / lines.size.coerceAtLeast(1))
            }
            override fun onDone(utteranceId: String?) {
                val i = utteranceId?.toIntOrNull() ?: return
                if (i >= lines.lastIndex) _state.value = _state.value.copy(speaking = false, index = -1, progress = 1f)
                else _state.value = _state.value.copy(progress = (i + 1f) / lines.size)
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { _state.value = _state.value.copy(speaking = false) }
        })
    }

    fun speak(sentences: List<String>, from: Int = 0) {
        lines = sentences
        val t = tts ?: return
        t.stop()
        sentences.forEachIndexed { i, s ->
            if (i >= from) t.speak(s, if (i == from) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, i.toString())
        }
        _state.value = _state.value.copy(speaking = true)
    }

    fun pause() {
        tts?.stop()
        _state.value = _state.value.copy(speaking = false)
    }

    fun shutdown() {
        tts?.stop(); tts?.shutdown(); tts = null
    }
}
