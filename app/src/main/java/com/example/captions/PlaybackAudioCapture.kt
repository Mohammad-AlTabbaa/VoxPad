package com.example.captions

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.core.content.ContextCompat
import com.example.asr.AudioPreprocessor
import com.example.asr.HardwareAudioEffects
import com.example.data.AudioCaptureSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Captures 16 kHz mono PCM16 frames from either Android 10+ AudioPlaybackCapture (internal app audio)
 * or the device microphone. Automatically notifies when internal capture yields prolonged silence
 * while external playback is active (indicating a DRM/capture-blocked app) so the caller can fall
 * back seamlessly to microphone capture.
 */
class PlaybackAudioCapture(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var captureJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var hwEffects: HardwareAudioEffects? = null
    private val preprocessor = AudioPreprocessor()

    @Volatile
    var preprocessingEnabled: Boolean = true

    @Volatile
    var activeSource: AudioCaptureSource = AudioCaptureSource.MIC
        private set

    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun startInternal(
        projection: MediaProjection,
        isExternalPlaybackActive: () -> Boolean,
        onAudioChunk: (samples: ShortArray, count: Int, amplitude: Float) -> Unit,
        onInternalBlockedFallback: () -> Unit,
        onProjectionRevoked: () -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        stop()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false
        }
        if (!hasRecordPermission()) {
            onError("Microphone permission is required for audio capture.")
            return false
        }

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                onProjectionRevoked()
            }
        }
        projection.registerCallback(callback, mainHandler)
        mediaProjection = projection
        projectionCallback = callback

        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(sampleRate / 2)

        val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .excludeUid(Process.myUid())
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()

        val recorder = try {
            AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(minBuf * 2)
                .setAudioPlaybackCaptureConfig(captureConfig)
                .build()
        } catch (e: Exception) {
            releaseProjectionOnly()
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            releaseProjectionOnly()
            return false
        }

        audioRecord = recorder
        preprocessor.reset()
        activeSource = AudioCaptureSource.INTERNAL
        recorder.startRecording()

        captureJob = scope.launch {
            val frame = ShortArray(1280) // 80ms @ 16kHz
            var smoothedRms = 0f
            var silentActiveFrames = 0
            var everHeardInternalAudio = false

            try {
                while (isActive && recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    val read = recorder.read(frame, 0, frame.size)
                    if (read > 0) {
                        val rawRms = AudioPreprocessor.computeRms(frame, read)
                        if (rawRms >= SILENCE_THRESHOLD) {
                            everHeardInternalAudio = true
                            silentActiveFrames = 0
                        } else if (!everHeardInternalAudio && isExternalPlaybackActive()) {
                            silentActiveFrames++
                            if (silentActiveFrames >= BLOCKED_SILENCE_FRAMES) {
                                onInternalBlockedFallback()
                                return@launch
                            }
                        }
                        val processedRms = preprocessor.processInPlace(frame, read, enabled = preprocessingEnabled)
                        val normalized = (processedRms * 5.0f).coerceIn(0f, 1f)
                        smoothedRms = smoothedRms * 0.55f + normalized * 0.45f
                        onAudioChunk(frame, read, smoothedRms)
                    }
                }
            } catch (e: Exception) {
                if (isActive) {
                    onError("Internal audio capture stopped: ${e.message}")
                }
            }
        }
        return true
    }

    @SuppressLint("MissingPermission")
    fun startMicrophone(
        onAudioChunk: (samples: ShortArray, count: Int, amplitude: Float) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        stop()
        if (!hasRecordPermission()) {
            onError("Microphone permission is not granted.")
            return false
        }

        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(sampleRate / 2)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (e: Exception) {
            onError("Unable to open microphone: ${e.message}")
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            onError("Microphone initialization failed.")
            return false
        }

        audioRecord = recorder
        preprocessor.reset()
        hwEffects = AudioPreprocessor.attachHardwareEffects(
            audioSessionId = recorder.audioSessionId,
            enabled = preprocessingEnabled
        )
        activeSource = AudioCaptureSource.MIC
        recorder.startRecording()

        captureJob = scope.launch {
            val frame = ShortArray(1280)
            var smoothedRms = 0f
            try {
                while (isActive && recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    val read = recorder.read(frame, 0, frame.size)
                    if (read > 0) {
                        val rms = preprocessor.processInPlace(frame, read, enabled = preprocessingEnabled)
                        val normalized = (rms * 5.0f).coerceIn(0f, 1f)
                        smoothedRms = smoothedRms * 0.55f + normalized * 0.45f
                        onAudioChunk(frame, read, smoothedRms)
                    }
                }
            } catch (e: Exception) {
                if (isActive) {
                    onError("Microphone capture stopped: ${e.message}")
                }
            }
        }
        return true
    }

    fun stop() {
        captureJob?.cancel()
        captureJob = null
        hwEffects?.release()
        hwEffects = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
        releaseProjectionOnly()
    }

    private fun releaseProjectionOnly() {
        val proj = mediaProjection
        val cb = projectionCallback
        mediaProjection = null
        projectionCallback = null
        if (proj != null) {
            if (cb != null) {
                runCatching { proj.unregisterCallback(cb) }
            }
            runCatching { proj.stop() }
        }
    }

    companion object {
        private const val SILENCE_THRESHOLD = 0.0005f
        private const val BLOCKED_SILENCE_FRAMES = 32 // ~2.56s of 80ms frames
    }
}
