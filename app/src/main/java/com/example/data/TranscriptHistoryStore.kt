package com.example.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class AudioCaptureSource {
    INTERNAL,
    MIC
}

data class SpeechSegmentEntry(
    val text: String,
    val startedAtMillis: Long,
    val langCode: String = "en",
    val isRtl: Boolean = false
)

data class CaptionTranscriptEntry(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val detectedLangCode: String,
    val detectedLangLabel: String,
    val isRtl: Boolean = false,
    val source: AudioCaptureSource = AudioCaptureSource.INTERNAL,
    val sourceAppPackage: String = "",
    val sourceAppLabel: String = "Media Audio",
    val segments: List<SpeechSegmentEntry> = emptyList(),
    val startedAtMillis: Long = System.currentTimeMillis(),
    val durationSeconds: Int = 0,
    val wordCount: Int = countWords(text)
) {
    companion object {
        fun countWords(text: String): Int {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return 0
            return trimmed.split(Regex("\\s+")).count { it.isNotEmpty() }
        }
    }
}

internal object TranscriptHistoryCodec {
    const val MAX_ENTRIES = 200

    fun serialize(entries: List<CaptionTranscriptEntry>): String {
        val arr = JSONArray()
        for (entry in entries.take(MAX_ENTRIES)) {
            val obj = JSONObject()
            obj.put("id", entry.id)
            obj.put("text", entry.text)
            obj.put("detectedLangCode", entry.detectedLangCode)
            obj.put("detectedLangLabel", entry.detectedLangLabel)
            obj.put("isRtl", entry.isRtl)
            obj.put("source", entry.source.name)
            obj.put("sourceAppPackage", entry.sourceAppPackage)
            obj.put("sourceAppLabel", entry.sourceAppLabel)
            obj.put("startedAtMillis", entry.startedAtMillis)
            obj.put("durationSeconds", entry.durationSeconds)
            obj.put("wordCount", entry.wordCount)
            if (entry.segments.isNotEmpty()) {
                val segArr = JSONArray()
                for (seg in entry.segments) {
                    val segObj = JSONObject()
                    segObj.put("text", seg.text)
                    segObj.put("startedAtMillis", seg.startedAtMillis)
                    segObj.put("langCode", seg.langCode)
                    segObj.put("isRtl", seg.isRtl)
                    segArr.put(segObj)
                }
                obj.put("segments", segArr)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    fun deserialize(json: String): List<CaptionTranscriptEntry> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val text = obj.optString("text", "")
                    if (text.isBlank()) continue
                    val sourceName = obj.optString("source", AudioCaptureSource.INTERNAL.name)
                    val source = runCatching { AudioCaptureSource.valueOf(sourceName) }
                        .getOrDefault(AudioCaptureSource.INTERNAL)
                    val segArr = obj.optJSONArray("segments")
                    val segments = if (segArr != null) {
                        buildList(segArr.length()) {
                            for (j in 0 until segArr.length()) {
                                val s = segArr.optJSONObject(j) ?: continue
                                val sText = s.optString("text", "")
                                if (sText.isNotBlank()) {
                                    add(
                                        SpeechSegmentEntry(
                                            text = sText,
                                            startedAtMillis = s.optLong("startedAtMillis", 0L),
                                            langCode = s.optString("langCode", obj.optString("detectedLangCode", "en")),
                                            isRtl = s.optBoolean("isRtl", obj.optBoolean("isRtl", false))
                                        )
                                    )
                                }
                            }
                        }
                    } else {
                        emptyList()
                    }
                    add(
                        CaptionTranscriptEntry(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            text = text,
                            detectedLangCode = obj.optString("detectedLangCode", "en"),
                            detectedLangLabel = obj.optString("detectedLangLabel", "English"),
                            isRtl = obj.optBoolean("isRtl", false),
                            source = source,
                            sourceAppPackage = obj.optString("sourceAppPackage", ""),
                            sourceAppLabel = obj.optString("sourceAppLabel", "Media Audio"),
                            segments = segments,
                            startedAtMillis = obj.optLong("startedAtMillis", 0L),
                            durationSeconds = obj.optInt("durationSeconds", 0),
                            wordCount = obj.optInt(
                                "wordCount",
                                CaptionTranscriptEntry.countWords(text)
                            )
                        )
                    )
                }
            }.sortedByDescending { it.startedAtMillis }.take(MAX_ENTRIES)
        }.getOrDefault(emptyList())
    }

    fun filterEntries(
        entries: List<CaptionTranscriptEntry>,
        query: String,
        langFilterCode: String?
    ): List<CaptionTranscriptEntry> {
        val normQuery = query.trim().lowercase()
        return entries.filter { entry ->
            val matchesLang = langFilterCode.isNullOrBlank() ||
                entry.detectedLangCode.equals(langFilterCode, ignoreCase = true)
            val matchesQuery = normQuery.isEmpty() ||
                entry.text.lowercase().contains(normQuery) ||
                entry.detectedLangLabel.lowercase().contains(normQuery) ||
                entry.sourceAppLabel.lowercase().contains(normQuery)
            matchesLang && matchesQuery
        }
    }

    fun prependCapped(
        existing: List<CaptionTranscriptEntry>,
        newEntry: CaptionTranscriptEntry
    ): List<CaptionTranscriptEntry> {
        return (listOf(newEntry) + existing.filterNot { it.id == newEntry.id })
            .take(MAX_ENTRIES)
    }
}

class TranscriptHistoryStore(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fileMutex = Mutex()
    private val historyFile = File(context.filesDir, "transcript_history.json")
    private val tempFile = File(context.filesDir, "transcript_history.json.tmp")

    private val _entries = MutableStateFlow<List<CaptionTranscriptEntry>>(emptyList())
    val entries: StateFlow<List<CaptionTranscriptEntry>> = _entries.asStateFlow()

    init {
        scope.launch {
            fileMutex.withLock {
                if (historyFile.exists()) {
                    val raw = runCatching { historyFile.readText(Charsets.UTF_8) }.getOrDefault("")
                    _entries.value = TranscriptHistoryCodec.deserialize(raw)
                }
            }
        }
    }

    fun saveEntry(entry: CaptionTranscriptEntry) {
        val cleaned = entry.text.trim()
        if (cleaned.isEmpty()) return
        val normalized = entry.copy(
            text = cleaned,
            wordCount = CaptionTranscriptEntry.countWords(cleaned)
        )
        scope.launch {
            fileMutex.withLock {
                val updated = TranscriptHistoryCodec.prependCapped(_entries.value, normalized)
                _entries.value = updated
                writeAtomic(TranscriptHistoryCodec.serialize(updated))
            }
        }
    }

    fun deleteEntry(id: String) {
        scope.launch {
            fileMutex.withLock {
                val updated = _entries.value.filterNot { it.id == id }
                _entries.value = updated
                writeAtomic(TranscriptHistoryCodec.serialize(updated))
            }
        }
    }

    fun clearAll() {
        scope.launch {
            fileMutex.withLock {
                _entries.value = emptyList()
                writeAtomic("[]")
            }
        }
    }

    private fun writeAtomic(content: String) {
        runCatching {
            tempFile.writeText(content, Charsets.UTF_8)
            if (historyFile.exists()) historyFile.delete()
            if (!tempFile.renameTo(historyFile)) {
                tempFile.copyTo(historyFile, overwrite = true)
                tempFile.delete()
            }
        }
    }
}
