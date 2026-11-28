package com.dukansaathi.app.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.math.abs

/**
 * Records push-to-talk audio as 16 kHz mono PCM, saving both a .pcm (for on-device file
 * recognition) and a .wav (for playback / backend speech-to-text).
 */
class WavRecorder(private val dir: File) {
    companion object { const val SAMPLE_RATE = 16_000 }

    private var record: AudioRecord? = null
    private var job: Job? = null
    var lastPcm: File? = null; private set
    var lastWav: File? = null; private set

    /** Caller must hold RECORD_AUDIO permission. [onLevel] receives 0..1 amplitude for the waveform. */
    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope, onLevel: (Float) -> Unit) {
        stopInternal()
        dir.mkdirs()
        val stamp = System.currentTimeMillis()
        val pcm = File(dir, "rec_$stamp.pcm")
        lastPcm = pcm; lastWav = File(dir, "rec_$stamp.wav")
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2)
        record = r
        r.startRecording()
        job = scope.launch(Dispatchers.IO) {
            val buf = ShortArray(minBuf / 2)
            val bytes = ByteArray(buf.size * 2)
            FileOutputStream(pcm).use { out ->
                while (isActive && r.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    val n = r.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    var peak = 0
                    for (i in 0 until n) {
                        val s = buf[i].toInt()
                        if (abs(s) > peak) peak = abs(s)
                        bytes[i * 2] = (s and 0xff).toByte()
                        bytes[i * 2 + 1] = (s shr 8 and 0xff).toByte()
                    }
                    out.write(bytes, 0, n * 2)
                    onLevel((peak / 12000f).coerceIn(0f, 1f))
                }
            }
        }
    }

    /** Stops and writes the WAV copy. Returns the WAV file, or null if nothing was recorded. */
    suspend fun stop(): File? {
        val r = record ?: return null
        runCatching { r.stop() }
        job?.join()
        r.release(); record = null
        val pcm = lastPcm ?: return null
        val wav = lastWav ?: return null
        if (!pcm.exists() || pcm.length() == 0L) return null
        writeWav(pcm, wav)
        return wav
    }

    private fun stopInternal() {
        runCatching { record?.stop() }
        record?.release(); record = null
        job?.cancel()
    }

    private fun writeWav(pcm: File, wav: File) {
        val dataLen = pcm.length()
        FileOutputStream(wav).use { out ->
            out.write(header(dataLen))
            pcm.inputStream().use { it.copyTo(out) }
        }
    }

    private fun header(dataLen: Long): ByteArray {
        val byteRate = SAMPLE_RATE * 2
        fun le32(v: Long) = byteArrayOf((v and 0xff).toByte(), (v shr 8 and 0xff).toByte(), (v shr 16 and 0xff).toByte(), (v shr 24 and 0xff).toByte())
        fun le16(v: Int) = byteArrayOf((v and 0xff).toByte(), (v shr 8 and 0xff).toByte())
        return "RIFF".toByteArray() + le32(36 + dataLen) + "WAVE".toByteArray() + "fmt ".toByteArray() + le32(16) + le16(1) + le16(1) +
            le32(SAMPLE_RATE.toLong()) + le32(byteRate.toLong()) + le16(2) + le16(16) + "data".toByteArray() + le32(dataLen)
    }

    /** Extracts raw PCM from a 16 kHz mono WAV picked by the user, for file recognition. */
    fun wavToPcm(wav: File, out: File): Boolean {
        if (!wav.exists() || wav.length() <= 44) return false
        return runCatching {
        RandomAccessFile(wav, "r").use { raf ->
            raf.seek(44)
            FileOutputStream(out).use { o ->
                val buf = ByteArray(8192)
                while (true) { val n = raf.read(buf); if (n <= 0) break; o.write(buf, 0, n) }
            }
        }
        true
        }.getOrDefault(false)
    }
}
