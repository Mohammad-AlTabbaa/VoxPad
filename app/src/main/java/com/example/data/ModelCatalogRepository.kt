package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class ModelCatalogRepository(
    private val context: Context,
    val preferences: SettingsPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val okHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    val modelsDir: File = File(context.filesDir, "tinyasr_models").apply {
        if (!exists()) mkdirs()
    }

    private val _customPacks = MutableStateFlow<List<TinyAsrModelPack>>(emptyList())
    private val _installStates = MutableStateFlow<Map<String, ModelInstallState>>(emptyMap())
    val installStates: StateFlow<Map<String, ModelInstallState>> = _installStates.asStateFlow()

    val allPacks: StateFlow<List<TinyAsrModelPack>> = _customPacks
        .combine(preferences.preferencesFlow) { custom, _ ->
            TinyAsrCatalog.builtInPacks + custom
        }
        .stateIn(scope, SharingStarted.Eagerly, TinyAsrCatalog.builtInPacks)

    private val activeDownloads = mutableMapOf<String, Job>()

    init {
        scope.launch {
            val prefs = preferences.preferencesFlow.first()
            val loadedCustom = parseCustomModels(prefs.customModelsJson)
            _customPacks.value = loadedCustom
            refreshDiskStates(TinyAsrCatalog.builtInPacks + loadedCustom)
        }
    }

    fun refreshDiskStates(packs: List<TinyAsrModelPack> = allPacks.value) {
        val current = _installStates.value.toMutableMap()
        for (pack in packs) {
            if (current[pack.id] is ModelInstallState.Downloading) continue
            val file = File(modelsDir, pack.fileName)
            current[pack.id] = if (file.exists() && file.length() > 1024L) {
                ModelInstallState.Downloaded(file.absolutePath, file.length())
            } else {
                ModelInstallState.NotDownloaded
            }
        }
        _installStates.value = current
    }

    fun getDownloadedPacks(): List<TinyAsrModelPack> {
        val states = _installStates.value
        return allPacks.value.filter { states[it.id] is ModelInstallState.Downloaded }
    }

    fun getModelFile(fileName: String): File = File(modelsDir, fileName)

    fun downloadModel(pack: TinyAsrModelPack) {
        if (activeDownloads[pack.id]?.isActive == true) return
        val job = scope.launch {
            val targetFile = File(modelsDir, pack.fileName)
            val tempFile = File(modelsDir, "${pack.fileName}.tmp")
            _installStates.update {
                it + (pack.id to ModelInstallState.Downloading(0L, pack.sizeBytes))
            }
            try {
                val request = Request.Builder().url(pack.downloadUrl).build()
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}: ${response.message}")
                    }
                    val body = response.body ?: throw IllegalStateException("Empty download response")
                    val contentLength = body.contentLength().takeIf { it > 0L } ?: pack.sizeBytes
                    body.byteStream().use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var totalRead = 0L
                            var lastUiUpdate = 0L
                            while (isActive) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                totalRead += read
                                val now = System.currentTimeMillis()
                                if (now - lastUiUpdate >= 120L) {
                                    lastUiUpdate = now
                                    _installStates.update {
                                        it + (pack.id to ModelInstallState.Downloading(totalRead, contentLength))
                                    }
                                }
                            }
                            if (!isActive) throw CancellationException("Download cancelled")
                            output.flush()
                        }
                    }
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                _installStates.update {
                    it + (pack.id to ModelInstallState.Downloaded(targetFile.absolutePath, targetFile.length()))
                }
                val prefs = preferences.preferencesFlow.first()
                val activeDownloaded = _installStates.value[prefs.activeModelId] is ModelInstallState.Downloaded
                if (!activeDownloaded) {
                    preferences.setActiveLanguage(pack.id, pack.defaultVariant.code)
                }
                val slotADownloaded = _installStates.value[prefs.switchSlotAModelId] is ModelInstallState.Downloaded
                val slotBDownloaded = _installStates.value[prefs.switchSlotBModelId] is ModelInstallState.Downloaded
                if (!slotADownloaded) {
                    preferences.setSwitchSlotA(pack.id, pack.defaultVariant.code)
                } else if (!slotBDownloaded && (prefs.switchSlotAModelId != pack.id || pack.variants.size > 1)) {
                    val secondCode = if (prefs.switchSlotAModelId == pack.id && pack.variants.size > 1) {
                        pack.variants[1].code
                    } else {
                        pack.defaultVariant.code
                    }
                    preferences.setSwitchSlotB(pack.id, secondCode)
                }
            } catch (e: CancellationException) {
                tempFile.delete()
                _installStates.update { it + (pack.id to ModelInstallState.NotDownloaded) }
            } catch (e: Exception) {
                tempFile.delete()
                _installStates.update {
                    it + (pack.id to ModelInstallState.Error(e.message ?: "Download failed"))
                }
            } finally {
                activeDownloads.remove(pack.id)
            }
        }
        activeDownloads[pack.id] = job
    }

    fun cancelDownload(modelId: String) {
        activeDownloads[modelId]?.cancel()
        activeDownloads.remove(modelId)
    }

    suspend fun deleteModel(modelId: String) = withContext(Dispatchers.IO) {
        cancelDownload(modelId)
        val pack = allPacks.value.firstOrNull { it.id == modelId } ?: return@withContext
        val file = File(modelsDir, pack.fileName)
        if (file.exists()) file.delete()
        _installStates.update { it + (modelId to ModelInstallState.NotDownloaded) }

        if (pack.isCustom) {
            val updated = _customPacks.value.filterNot { it.id == modelId }
            _customPacks.value = updated
            preferences.setCustomModelsJson(serializeCustomModels(updated))
        }

        val prefs = preferences.preferencesFlow.first()
        if (prefs.activeModelId == modelId) {
            val fallback = getDownloadedPacks().firstOrNull()
            if (fallback != null) {
                preferences.setActiveLanguage(fallback.id, fallback.defaultVariant.code)
            }
        }
    }

    suspend fun addCustomUrlModel(
        displayName: String,
        langCode: String,
        url: String,
        isRtl: Boolean
    ): TinyAsrModelPack = withContext(Dispatchers.IO) {
        val cleanCode = langCode.trim().ifEmpty { "en" }
        val sanitizedId = "custom_${System.currentTimeMillis()}"
        val fileName = "$sanitizedId.tzf"
        val pack = TinyAsrModelPack(
            id = sanitizedId,
            displayName = displayName.trim().ifEmpty { "Custom ($cleanCode)" },
            description = "Custom TinyASR model pack imported from URL.",
            fileName = fileName,
            downloadUrl = url.trim(),
            sizeBytes = 38_000_000L,
            variants = listOf(LanguageVariant(cleanCode, displayName.trim().ifEmpty { cleanCode }, isRtl)),
            featured = false,
            isCustom = true
        )
        val updated = _customPacks.value + pack
        _customPacks.value = updated
        preferences.setCustomModelsJson(serializeCustomModels(updated))
        downloadModel(pack)
        pack
    }

    suspend fun importLocalModel(uri: Uri, langCode: String, isRtl: Boolean): Result<TinyAsrModelPack> =
        withContext(Dispatchers.IO) {
            runCatching {
                val originalName = queryDisplayName(uri) ?: "imported_model.tzf"
                val cleanCode = langCode.trim().ifEmpty { "en" }
                val id = "local_${System.currentTimeMillis()}"
                val safeFileName = "${id}.tzf"
                val dest = File(modelsDir, safeFileName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output ->
                        input.copyTo(output)
                    }
                } ?: throw IllegalStateException("Unable to read selected file")
                if (dest.length() < 1024L) {
                    dest.delete()
                    throw IllegalStateException("Selected file is too small to be a valid .tzf model")
                }
                val label = originalName.removeSuffix(".tzf").replace('-', ' ').replace('_', ' ')
                    .replaceFirstChar { it.uppercase() }
                val pack = TinyAsrModelPack(
                    id = id,
                    displayName = label,
                    description = "Imported local TinyASR .tzf model ($cleanCode).",
                    fileName = safeFileName,
                    downloadUrl = "",
                    sizeBytes = dest.length(),
                    variants = listOf(LanguageVariant(cleanCode, label, isRtl)),
                    featured = false,
                    isCustom = true
                )
                val updated = _customPacks.value + pack
                _customPacks.value = updated
                preferences.setCustomModelsJson(serializeCustomModels(updated))
                _installStates.update {
                    it + (pack.id to ModelInstallState.Downloaded(dest.absolutePath, dest.length()))
                }
                preferences.setActiveLanguage(pack.id, pack.defaultVariant.code)
                pack
            }
        }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }

    private fun serializeCustomModels(list: List<TinyAsrModelPack>): String {
        val arr = JSONArray()
        for (p in list) {
            val obj = JSONObject()
            obj.put("id", p.id)
            obj.put("displayName", p.displayName)
            obj.put("description", p.description)
            obj.put("fileName", p.fileName)
            obj.put("downloadUrl", p.downloadUrl)
            obj.put("sizeBytes", p.sizeBytes)
            obj.put("langCode", p.defaultVariant.code)
            obj.put("langLabel", p.defaultVariant.label)
            obj.put("isRtl", p.defaultVariant.isRtl)
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun parseCustomModels(json: String): List<TinyAsrModelPack> {
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val code = obj.optString("langCode", "en")
                    val label = obj.optString("langLabel", code)
                    val isRtl = obj.optBoolean("isRtl", false)
                    add(
                        TinyAsrModelPack(
                            id = obj.getString("id"),
                            displayName = obj.getString("displayName"),
                            description = obj.optString("description", "Custom TinyASR pack"),
                            fileName = obj.getString("fileName"),
                            downloadUrl = obj.optString("downloadUrl", ""),
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            variants = listOf(LanguageVariant(code, label, isRtl)),
                            featured = false,
                            isCustom = true
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
