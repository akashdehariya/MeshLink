package com.akashdehariya.meshlink.media

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Process
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Low-latency full-duplex offline voice engine (16 kHz mono 16-bit PCM, 20ms chunks).
 * Features:
 *  - 640-byte (20ms) frames with LOW_LATENCY AudioTrack mode
 *  - Hardware AcousticEchoCanceler, NoiseSuppressor, and AutomaticGainControl
 *  - THREAD_PRIORITY_URGENT_AUDIO on both capture and playback threads
 *  - Bounded 8-chunk jitter queue (drops oldest chunk on overflow to prevent lag buildup)
 *  - Live RMS audio level callback (0f..1f) for animated UI waveform meters
 */
class AudioCallEngine(
    private val context: Context,
    private val onAudioChunk: (ByteArray) -> Unit,
    private val onAudioLevel: (Float) -> Unit = {}
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val running = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private val jitterQueue = ArrayBlockingQueue<ByteArray>(JITTER_CAPACITY)

    private var recordThread: Thread? = null
    private var playThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null
    private var ringtone: Ringtone? = null

    fun setMuted(value: Boolean) {
        muted.set(value)
        if (value) onAudioLevel(0f)
    }

    fun setSpeaker(enabled: Boolean) {
        try {
            audioManager?.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (enabled) {
                    val speaker = audioManager?.availableCommunicationDevices
                        ?.firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    if (speaker != null) audioManager?.setCommunicationDevice(speaker)
                } else {
                    audioManager?.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager?.isSpeakerphoneOn = enabled
            }
        } catch (_: Exception) {
        }
    }

    fun startRingtone() {
        stopRingtone()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(context, uri)?.apply { play() }
        } catch (_: Exception) {
        }
    }

    fun stopRingtone() {
        try { ringtone?.stop() } catch (_: Exception) {}
        ringtone = null
    }

    @SuppressLint("MissingPermission")
    fun start(
        speakerOn: Boolean = false,
        enableEchoCancel: Boolean = true,
        enableNoiseSuppress: Boolean = true
    ) {
        if (running.getAndSet(true)) return
        stopRingtone()
        jitterQueue.clear()
        setSpeaker(speakerOn)

        val minRec = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_BYTES * 4)

        val minPlay = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_BYTES * 4)

        try {
            val trackBuilder = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minPlay)
                .setTransferMode(AudioTrack.MODE_STREAM)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            }
            audioTrack = trackBuilder.build().apply { play() }

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minRec
            )
            audioRecord = recorder
            attachAudioFx(recorder.audioSessionId, enableEchoCancel, enableNoiseSuppress)
            recorder.startRecording()

            // Dedicated low-latency playback thread (decouples network receive from AudioTrack blocking!)
            playThread = Thread({
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                } catch (_: Exception) {
                }
                while (running.get()) {
                    val chunk = try {
                        jitterQueue.poll(40, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        break
                    } ?: continue
                    try {
                        audioTrack?.write(chunk, 0, chunk.size)
                    } catch (_: Exception) {
                    }
                }
            }, "MeshAudioPlayback").apply { start() }

            // Dedicated urgent-priority capture thread
            recordThread = Thread({
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                } catch (_: Exception) {
                }
                val buf = ByteArray(FRAME_BYTES)
                while (running.get()) {
                    val read = try {
                        audioRecord?.read(buf, 0, buf.size) ?: -1
                    } catch (_: Exception) {
                        -1
                    }
                    if (read > 0) {
                        if (muted.get()) {
                            onAudioLevel(0f)
                        } else {
                            val chunk = buf.copyOf(read)
                            onAudioLevel(computeRmsLevel(chunk))
                            onAudioChunk(chunk)
                        }
                    }
                }
            }, "MeshAudioCapture").apply { start() }
        } catch (_: Exception) {
            stop()
        }
    }

    private fun attachAudioFx(sessionId: Int, enableAec: Boolean, enableNs: Boolean) {
        try {
            if (enableAec && AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }
        } catch (_: Exception) {
        }
        try {
            if (enableNs && NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }
        } catch (_: Exception) {
        }
        try {
            if (AutomaticGainControl.isAvailable()) {
                agc = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Non-blocking enqueue into the bounded jitter buffer.
     * Drops the oldest frame if full so audio latency never drifts upward.
     */
    fun feedRemoteAudio(pcm: ByteArray) {
        if (!running.get() || pcm.isEmpty()) return
        if (!jitterQueue.offer(pcm)) {
            jitterQueue.poll()
            jitterQueue.offer(pcm)
        }
    }

    fun getQueuedFrames(): Int = jitterQueue.size

    fun stop() {
        running.set(false)
        jitterQueue.clear()
        stopRingtone()
        try { recordThread?.interrupt() } catch (_: Exception) {}
        recordThread = null
        try { playThread?.interrupt() } catch (_: Exception) {}
        playThread = null
        try { aec?.release() } catch (_: Exception) {}
        aec = null
        try { ns?.release() } catch (_: Exception) {}
        ns = null
        try { agc?.release() } catch (_: Exception) {}
        agc = null
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null
        try { audioTrack?.stop() } catch (_: Exception) {}
        try { audioTrack?.release() } catch (_: Exception) {}
        audioTrack = null
        onAudioLevel(0f)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager?.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager?.isSpeakerphoneOn = false
            }
            audioManager?.mode = AudioManager.MODE_NORMAL
        } catch (_: Exception) {
        }
    }

    private fun computeRmsLevel(pcm: ByteArray): Float {
        if (pcm.size < 2) return 0f
        var sumSq = 0.0
        val samples = pcm.size / 2
        var i = 0
        while (i + 1 < pcm.size) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort().toDouble() / 32768.0
            sumSq += sample * sample
            i += 2
        }
        val rms = sqrt(sumSq / samples).toFloat()
        return (rms * 3.2f).coerceIn(0f, 1f)
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_BYTES = 640 // 20ms chunks at 16 kHz mono 16-bit PCM
        const val JITTER_CAPACITY = 8
    }
}
