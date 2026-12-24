package com.anchorlocal.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 16 kHz mono PCM `AudioRecord` helper for Push-to-Talk voice capture.
 * Converts 16-bit PCM directly into normalized float samples (`-1f..1f`) for `sherpa-onnx`.
 */
class VoiceAudioRecorder {
    private val recording = AtomicBoolean(false)
    private var recorder: AudioRecord? = null
    private var recordThread: Thread? = null
    private val chunks = ArrayList<ShortArray>()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    val isRecording: Boolean get() = recording.get()

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (recording.get()) return true

        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_16K,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) return false

        val audioRecord = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE_16K,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer * 2, READ_CHUNK_SIZE * 4),
            )
        }.getOrNull() ?: return false

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            return false
        }

        synchronized(chunks) { chunks.clear() }
        recorder = audioRecord
        recording.set(true)
        audioRecord.startRecording()

        recordThread = Thread({
            val buf = ShortArray(READ_CHUNK_SIZE)
            while (recording.get()) {
                val read = audioRecord.read(buf, 0, buf.size)
                if (read > 0) {
                    val copy = buf.copyOf(read)
                    synchronized(chunks) { chunks += copy }
                    _amplitude.value = computeRms(copy)
                }
            }
        }, "AnchorLocal-AudioRecord").also { it.start() }

        return true
    }

    fun stopAndDrainFloatSamples(): FloatArray {
        recording.set(false)
        runCatching { recorder?.stop() }
        runCatching { recordThread?.join(500L) }
        runCatching { recorder?.release() }
        recorder = null
        recordThread = null
        _amplitude.value = 0f

        val snapshot: List<ShortArray>
        synchronized(chunks) {
            snapshot = chunks.toList()
            chunks.clear()
        }

        val totalSamples = snapshot.sumOf { it.size }
        if (totalSamples == 0) return FloatArray(0)

        val out = FloatArray(totalSamples)
        var pos = 0
        for (chunk in snapshot) {
            for (s in chunk) {
                out[pos++] = (s / 32768.0f).coerceIn(-1f, 1f)
            }
        }
        return out
    }

    private fun computeRms(samples: ShortArray): Float {
        var sum = 0.0
        for (s in samples) {
            val v = s / 32768.0
            sum += v * v
        }
        return sqrt(sum / samples.size.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        const val SAMPLE_RATE_16K = 16000
        private const val READ_CHUNK_SIZE = 1024
    }
}
