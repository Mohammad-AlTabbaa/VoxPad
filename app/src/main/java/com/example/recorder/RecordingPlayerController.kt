package com.example.recorder

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class PlaybackUiState(
    val activeRecordingId: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val errorMessage: String? = null
)

class RecordingPlayerController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaPlayer: MediaPlayer? = null
    private var tickerJob: Job? = null

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    fun togglePlay(entry: AudioRecordingEntry, file: File) {
        val cur = _state.value
        if (cur.activeRecordingId == entry.id && mediaPlayer != null) {
            if (cur.isPlaying) {
                pause()
            } else {
                resume()
            }
            return
        }
        startNew(entry, file)
    }

    private fun startNew(entry: AudioRecordingEntry, file: File) {
        stop()
        if (!file.exists()) {
            _state.update { it.copy(errorMessage = "Audio file is missing on device.") }
            return
        }
        val speed = _state.value.speed
        val player = MediaPlayer()
        runCatching {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            player.setDataSource(file.absolutePath)
            player.prepare()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                player.playbackParams = PlaybackParams().setSpeed(speed).setPitch(1.0f)
            }
            val duration = player.duration.toLong().coerceAtLeast(entry.durationMs)
            player.setOnCompletionListener {
                tickerJob?.cancel()
                _state.update {
                    it.copy(
                        isPlaying = false,
                        positionMs = it.durationMs
                    )
                }
            }
            player.setOnErrorListener { _, _, _ ->
                stop()
                _state.update { it.copy(errorMessage = "Unable to play this recording.") }
                true
            }
            mediaPlayer = player
            player.start()
            _state.value = PlaybackUiState(
                activeRecordingId = entry.id,
                isPlaying = true,
                positionMs = 0L,
                durationMs = duration,
                speed = speed
            )
            startTicker()
        }.onFailure { err ->
            runCatching { player.release() }
            _state.update { it.copy(errorMessage = err.message ?: "Playback failed.") }
        }
    }

    fun pause() {
        val player = mediaPlayer ?: return
        runCatching {
            if (player.isPlaying) player.pause()
        }
        tickerJob?.cancel()
        _state.update {
            it.copy(
                isPlaying = false,
                positionMs = runCatching { player.currentPosition.toLong() }.getOrDefault(it.positionMs)
            )
        }
    }

    fun resume() {
        val player = mediaPlayer ?: return
        val cur = _state.value
        runCatching {
            if (cur.positionMs >= cur.durationMs && cur.durationMs > 0L) {
                player.seekTo(0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                player.playbackParams = PlaybackParams().setSpeed(cur.speed).setPitch(1.0f)
            }
            player.start()
            _state.update { it.copy(isPlaying = true, errorMessage = null) }
            startTicker()
        }.onFailure { err ->
            _state.update { it.copy(errorMessage = err.message ?: "Unable to resume playback.") }
        }
    }

    fun seekTo(targetMs: Long) {
        val player = mediaPlayer ?: return
        val clamped = targetMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(0L))
        runCatching { player.seekTo(clamped.toInt()) }
        _state.update { it.copy(positionMs = clamped) }
    }

    fun skipBy(deltaMs: Long) {
        if (mediaPlayer == null) return
        seekTo(_state.value.positionMs + deltaMs)
    }

    fun setSpeed(speed: Float) {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        _state.update { it.copy(speed = safeSpeed) }
        val player = mediaPlayer ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val wasPlaying = player.isPlaying
                player.playbackParams = PlaybackParams().setSpeed(safeSpeed).setPitch(1.0f)
                if (!wasPlaying) {
                    player.pause()
                }
            }
        }
    }

    fun cycleSpeed() {
        val cur = _state.value.speed
        val idx = SPEED_OPTIONS.indexOfFirst { kotlin.math.abs(it - cur) < 0.01f }
        val next = SPEED_OPTIONS[(idx + 1) % SPEED_OPTIONS.size]
        setSpeed(next)
    }

    fun stopIfMatching(recordingId: String) {
        if (_state.value.activeRecordingId == recordingId) {
            stop()
        }
    }

    fun stop() {
        tickerJob?.cancel()
        tickerJob = null
        val player = mediaPlayer
        mediaPlayer = null
        if (player != null) {
            runCatching { player.stop() }
            runCatching { player.release() }
        }
        val keepSpeed = _state.value.speed
        _state.value = PlaybackUiState(speed = keepSpeed)
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val player = mediaPlayer ?: break
                val playing = runCatching { player.isPlaying }.getOrDefault(false)
                val pos = runCatching { player.currentPosition.toLong() }.getOrDefault(0L)
                _state.update { it.copy(positionMs = pos.coerceAtLeast(0L), isPlaying = playing) }
                if (!playing) break
                delay(65L)
            }
        }
    }

    companion object {
        val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    }
}
