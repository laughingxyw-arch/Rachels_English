package com.rachelsenglish.practice

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

enum class EchoPhase { IDLE, RECORDING, PLAYING_ORIGINAL, PLAYING_USER }

/** Single-sentence temporary voice recorder + instant Original→You A/B comparison. */
class VoiceEcho(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onPhaseChanged: (EchoPhase) -> Unit,
    private val onError: (String) -> Unit
) {
    private val file = File(context.cacheDir, "voice-echo.m4a")
    private var recorder: MediaRecorder? = null
    private var echoPlayer: ExoPlayer? = null
    private var phase = EchoPhase.IDLE
    private var timerJob: Job? = null
    private var pendingOriginal: Uri? = null
    private var pendingSpeed: Float = 1f
    private var startedAt = 0L

    private fun setPhase(next: EchoPhase) {
        if (phase != next) {
            phase = next
            onPhaseChanged(next)
        }
    }

    private fun ensurePlayer(): ExoPlayer = echoPlayer ?: ExoPlayer.Builder(context).build().apply {
        setAudioAttributes(AudioAttributes.DEFAULT, true)
        setHandleAudioBecomingNoisy(true)
        addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state != Player.STATE_ENDED) return
                when (phase) {
                    EchoPhase.PLAYING_ORIGINAL -> {
                        timerJob?.cancel()
                        timerJob = scope.launch {
                            delay(350)
                            if (phase == EchoPhase.PLAYING_ORIGINAL) playUserRecording()
                        }
                    }
                    EchoPhase.PLAYING_USER -> stop()
                    else -> Unit
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                stop()
                onError("对比回放失败，请重试。")
            }
        })
        echoPlayer = this
    }

    fun startRecording(originalUri: Uri, speed: Float = 1f): Boolean {
        stop()
        pendingOriginal = originalUri
        pendingSpeed = speed.coerceIn(0.65f, 1f)
        if (file.exists()) file.delete()
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return try {
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioSamplingRate(44100)
            mr.setAudioEncodingBitRate(96000)
            mr.setOutputFile(file.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            startedAt = android.os.SystemClock.elapsedRealtime()
            setPhase(EchoPhase.RECORDING)
            timerJob = scope.launch {
                delay(12_000)
                if (phase == EchoPhase.RECORDING) finishRecordingAndCompare()
            }
            true
        } catch (_: Exception) {
            runCatching { mr.release() }
            recorder = null
            setPhase(EchoPhase.IDLE)
            onError("无法启动录音，请检查麦克风权限。")
            false
        }
    }

    fun finishRecordingAndCompare() {
        if (phase != EchoPhase.RECORDING) return
        timerJob?.cancel()
        val elapsed = android.os.SystemClock.elapsedRealtime() - startedAt
        val mr = recorder
        recorder = null
        val stoppedOk = runCatching {
            mr?.stop()
            true
        }.getOrDefault(false)
        runCatching { mr?.release() }

        if (!stoppedOk || elapsed < 250L || !file.isFile || file.length() <= 0L) {
            if (file.exists()) file.delete()
            setPhase(EchoPhase.IDLE)
            onError("录音时间太短，请再试一次。")
            return
        }
        val orig = pendingOriginal
        if (orig == null) {
            stop()
            return
        }
        setPhase(EchoPhase.PLAYING_ORIGINAL)
        val p = ensurePlayer()
        p.setPlaybackParameters(PlaybackParameters(pendingSpeed))
        p.setMediaItem(MediaItem.fromUri(orig))
        p.prepare()
        p.play()
    }

    private fun playUserRecording() {
        if (!file.isFile) {
            stop()
            return
        }
        setPhase(EchoPhase.PLAYING_USER)
        val p = ensurePlayer()
        p.setPlaybackParameters(PlaybackParameters(1f))
        p.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        p.prepare()
        p.play()
    }

    fun stop() {
        timerJob?.cancel()
        timerJob = null
        recorder?.let { mr ->
            runCatching { mr.stop() }
            runCatching { mr.release() }
        }
        recorder = null
        echoPlayer?.stop()
        pendingOriginal = null
        setPhase(EchoPhase.IDLE)
    }

    fun close() {
        stop()
        echoPlayer?.release()
        echoPlayer = null
        if (file.exists()) file.delete()
    }
}
