package com.example

import android.app.Application
import com.example.asr.AudioCaptureController
import com.example.asr.DictationCoordinator
import com.example.asr.TinyAsrWasmEngine
import com.example.captions.CaptionSessionController
import com.example.data.ModelCatalogRepository
import com.example.data.SettingsPreferences
import com.example.data.TranscriptHistoryStore
import com.example.recorder.AudioRecordingsStore
import com.example.recorder.RecordingSessionController

class VoxPadApp : Application() {

    lateinit var preferences: SettingsPreferences
        private set

    lateinit var repository: ModelCatalogRepository
        private set

    lateinit var historyStore: TranscriptHistoryStore
        private set

    lateinit var wasmEngine: TinyAsrWasmEngine
        private set

    lateinit var audioCapture: AudioCaptureController
        private set

    lateinit var dictationCoordinator: DictationCoordinator
        private set

    lateinit var captionController: CaptionSessionController
        private set

    lateinit var recordingsStore: AudioRecordingsStore
        private set

    lateinit var recordingController: RecordingSessionController
        private set

    override fun onCreate() {
        super.onCreate()
        preferences = SettingsPreferences(this)
        repository = ModelCatalogRepository(this, preferences)
        historyStore = TranscriptHistoryStore(this)
        wasmEngine = TinyAsrWasmEngine(this, repository.modelsDir)
        audioCapture = AudioCaptureController(this)
        dictationCoordinator = DictationCoordinator(
            engine = wasmEngine,
            audioCapture = audioCapture,
            repository = repository,
            preferences = preferences
        )
        captionController = CaptionSessionController(
            context = this,
            engine = wasmEngine,
            dictationCoordinator = dictationCoordinator,
            repository = repository,
            preferences = preferences,
            historyStore = historyStore
        )
        recordingsStore = AudioRecordingsStore(this)
        recordingController = RecordingSessionController(
            context = this,
            engine = wasmEngine,
            dictationCoordinator = dictationCoordinator,
            captionController = captionController,
            repository = repository,
            preferences = preferences,
            recordingsStore = recordingsStore
        )
    }
}
