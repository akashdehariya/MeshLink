package com.akashdehariya.meshlink.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File

class VoiceNoteRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outFile: File? = null
    private var startedAtMs: Long = 0L

    fun start(): Boolean {
        return try {
            val file = File(FileUtils.mediaDir(context), "voice_${System.currentTimeMillis()}.m4a")
            outFile = file
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(48_000)
                setAudioSamplingRate(24_000)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = rec
            startedAtMs = System.currentTimeMillis()
            true
        } catch (_: Exception) {
            cancel()
            false
        }
    }

    /** Stops and returns Pair(file, durationSeconds) or null on failure. */
    fun stop(): Pair<File, Int>? {
        val file = outFile ?: return null
        val duration = (((System.currentTimeMillis() - startedAtMs) / 1000L).toInt()).coerceAtLeast(1)
        return try {
            recorder?.stop()
            recorder?.release()
            recorder = null
            outFile = null
            if (file.exists() && file.length() > 0) file to duration else null
        } catch (_: Exception) {
            cancel()
            null
        }
    }

    fun cancel() {
        try {
            recorder?.stop()
        } catch (_: Exception) {
        }
        try {
            recorder?.release()
        } catch (_: Exception) {
        }
        recorder = null
        outFile?.delete()
        outFile = null
    }

    companion object {
        private var activePlayer: MediaPlayer? = null
        var playingPath: String? = null
            private set

        fun togglePlay(path: String, onFinished: () -> Unit) {
            if (playingPath == path && activePlayer?.isPlaying == true) {
                stopPlayback()
                onFinished()
                return
            }
            stopPlayback()
            try {
                activePlayer = MediaPlayer().apply {
                    setDataSource(path)
                    setOnCompletionListener {
                        stopPlayback()
                        onFinished()
                    }
                    prepare()
                    start()
                }
                playingPath = path
            } catch (_: Exception) {
                stopPlayback()
                onFinished()
            }
        }

        fun stopPlayback() {
            try { activePlayer?.stop() } catch (_: Exception) {}
            try { activePlayer?.release() } catch (_: Exception) {}
            activePlayer = null
            playingPath = null
        }
    }
}
