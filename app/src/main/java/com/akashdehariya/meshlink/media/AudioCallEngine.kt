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
import android.os.Build
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Full-duplex offline voice calling engine (16 kHz mono 16-bit PCM).
 * Streams raw voice chunks over Nearby Connections (BT/WiFi Direct) or WiFi LAN TCP sockets.
 */
class AudioCallEngine(
    private val context: Context,
    private val onAudioChunk: (ByteArray) -> Unit
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val running = AtomicBoolean(false)
    private var muted = AtomicBoolean(false)
    private var recordThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var ringtone: Ringtone? = null

    fun setMuted(value: Boolean) {
        muted.set(value)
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
    fun start(speakerOn: Boolean = false) {
        if (running.getAndSet(true)) return
        stopRingtone()
        setSpeaker(speakerOn)

        val minRec = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_BYTES * 2)

        val minPlay = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_BYTES * 2)

        try {
            audioTrack = AudioTrack.Builder()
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
                .build()
                .apply { play() }

            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minRec
            ).apply { startRecording() }

            recordThread = Thread({
                val buf = ByteArray(FRAME_BYTES)
                while (running.get()) {
                    val read = try {
                        audioRecord?.read(buf, 0, buf.size) ?: -1
                    } catch (_: Exception) {
                        -1
                    }
                    if (read > 0 && !muted.get()) {
                        onAudioChunk(buf.copyOf(read))
                    }
                }
            }, "MeshAudioCapture").apply { start() }
        } catch (_: Exception) {
            stop()
        }
    }

    fun feedRemoteAudio(pcm: ByteArray) {
        if (!running.get()) return
        try {
            audioTrack?.write(pcm, 0, pcm.size)
        } catch (_: Exception) {
        }
    }

    fun stop() {
        running.set(false)
        stopRingtone()
        try { recordThread?.interrupt() } catch (_: Exception) {}
        recordThread = null
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null
        try { audioTrack?.stop() } catch (_: Exception) {}
        try { audioTrack?.release() } catch (_: Exception) {}
        audioTrack = null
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

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_BYTES = 1_600 // ~50ms chunks at 16kHz 16-bit mono
    }
}
