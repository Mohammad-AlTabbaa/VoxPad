package com.example

import android.app.Application
import com.example.asr.AudioCaptureController
import com.example.asr.DictationCoordinator
import com.example.asr.TinyAsrWasmEngine
import com.example.data.ModelCatalogRepository
import com.example.data.SettingsPreferences

class VoxPadApp : Application() {

    lateinit var preferences: SettingsPreferences
        private set

    lateinit var repository: ModelCatalogRepository
        private set

    lateinit var wasmEngine: TinyAsrWasmEngine
        private set

    lateinit var audioCapture: AudioCaptureController
        private set

    lateinit var dictationCoordinator: DictationCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        preferences = SettingsPreferences(this)
        repository = ModelCatalogRepository(this, preferences)
        wasmEngine = TinyAsrWasmEngine(this, repository.modelsDir)
        audioCapture = AudioCaptureController(this)
        dictationCoordinator = DictationCoordinator(
            engine = wasmEngine,
            audioCapture = audioCapture,
            repository = repository,
            preferences = preferences
        )
    }
}
