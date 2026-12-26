package com.example.asr

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

class AudioCaptureController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var recordJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var hwEffects: HardwareAudioEffects? = null
    private val preprocessor = AudioPreprocessor()

    @Volatile
    var preprocessingEnabled: Boolean = true

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _isCapturing = MutableStateFlow(false)
    val isCapturing: StateFlow<Boolean> = _isCapturing.asStateFlow()

    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun start(onAudioChunk: (ShortArray, Int) -> Unit, onError: (String) -> Unit) {
        if (!hasRecordPermission()) {
            onError("Microphone permission is not granted.")
            return
        }
        if (recordJob?.isActive == true) return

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
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            onError("Microphone hardware initialization failed.")
            return
        }

        audioRecord = recorder
        preprocessor.reset()
        hwEffects = AudioPreprocessor.attachHardwareEffects(
            audioSessionId = recorder.audioSessionId,
            enabled = preprocessingEnabled
        )
        recorder.startRecording()
        _isCapturing.value = true

        recordJob = scope.launch {
            // 80ms frame = 1280 samples @ 16kHz
            val frame = ShortArray(1280)
            var smoothedRms = 0f
            try {
                while (isActive && recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    val read = recorder.read(frame, 0, frame.size)
                    if (read > 0) {
                        val rms = preprocessor.processInPlace(frame, read, enabled = preprocessingEnabled)
                        val normalized = (rms * 5.0f).coerceIn(0f, 1f)
                        smoothedRms = smoothedRms * 0.55f + normalized * 0.45f
                        _amplitude.value = smoothedRms
                        onAudioChunk(frame, read)
                    }
                }
            } catch (e: Exception) {
                onError("Audio capture interrupted: ${e.message}")
            } finally {
                _amplitude.value = 0f
                _isCapturing.value = false
            }
        }
    }

    fun stop() {
        recordJob?.cancel()
        recordJob = null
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
        _amplitude.value = 0f
        _isCapturing.value = false
    }
}
