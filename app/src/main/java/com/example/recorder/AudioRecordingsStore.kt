package com.example.recorder

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.asr.TinyAsrWord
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
import java.util.Locale
import java.util.UUID

enum class RecordingSource {
    MIC,
    INTERNAL,
    IMPORT
}

data class TimedTranscriptSegment(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val startMs: Long,
    val endMs: Long = startMs + 2_000L
)

data class AudioRecordingEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val fileName: String,
    val source: RecordingSource = RecordingSource.MIC,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val waveformPeaks: List<Float> = emptyList(),
    val langCode: String = "en",
    val langLabel: String = "English",
    val isRtl: Boolean = false,
    val segments: List<TimedTranscriptSegment> = emptyList(),
    val manualTextOverride: String? = null
) {
    val fullText: String
        get() {
            val override = manualTextOverride?.trim()
            if (!override.isNullOrEmpty()) return override
            return segments.map { it.text.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
        }

    val wordCount: Int
        get() {
            val trimmed = fullText.trim()
            if (trimmed.isEmpty()) return 0
            return trimmed.split(Regex("\\s+")).count { it.isNotEmpty() }
        }
}

object AudioRecordingsCodec {
    const val MAX_ENTRIES = 300
    const val PEAK_BUCKET_COUNT = 64

    fun serialize(entries: List<AudioRecordingEntry>): String {
        val arr = JSONArray()
        for (entry in entries.take(MAX_ENTRIES)) {
            val obj = JSONObject().apply {
                put("id", entry.id)
                put("title", entry.title)
                put("fileName", entry.fileName)
                put("source", entry.source.name)
                put("createdAtMillis", entry.createdAtMillis)
                put("durationMs", entry.durationMs)
                put("fileSizeBytes", entry.fileSizeBytes)
                put("langCode", entry.langCode)
                put("langLabel", entry.langLabel)
                put("isRtl", entry.isRtl)
                if (entry.manualTextOverride != null) {
                    put("manualTextOverride", entry.manualTextOverride)
                }
                val peaksArr = JSONArray()
                entry.waveformPeaks.forEach { peaksArr.put(it.toDouble()) }
                put("waveformPeaks", peaksArr)
                val segArr = JSONArray()
                entry.segments.forEach { seg ->
                    segArr.put(
                        JSONObject().apply {
                            put("id", seg.id)
                            put("text", seg.text)
                            put("startMs", seg.startMs)
                            put("endMs", seg.endMs)
                        }
                    )
                }
                put("segments", segArr)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    fun deserialize(json: String): List<AudioRecordingEntry> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val fileName = obj.optString("fileName", "")
                    if (fileName.isBlank()) continue
                    val source = runCatching {
                        RecordingSource.valueOf(obj.optString("source", RecordingSource.MIC.name))
                    }.getOrDefault(RecordingSource.MIC)
                    val peaksArr = obj.optJSONArray("waveformPeaks")
                    val peaks = if (peaksArr != null) {
                        buildList(peaksArr.length()) {
                            for (j in 0 until peaksArr.length()) {
                                add(peaksArr.optDouble(j, 0.0).toFloat().coerceIn(0f, 1f))
                            }
                        }
                    } else emptyList()
                    val segArr = obj.optJSONArray("segments")
                    val segments = if (segArr != null) {
                        buildList(segArr.length()) {
                            for (j in 0 until segArr.length()) {
                                val s = segArr.optJSONObject(j) ?: continue
                                val text = s.optString("text", "").trim()
                                if (text.isNotEmpty()) {
                                    val start = s.optLong("startMs", 0L).coerceAtLeast(0L)
                                    val end = s.optLong("endMs", start + 1_500L).coerceAtLeast(start)
                                    add(
                                        TimedTranscriptSegment(
                                            id = s.optString("id", UUID.randomUUID().toString()),
                                            text = text,
                                            startMs = start,
                                            endMs = end
                                        )
                                    )
                                }
                            }
                        }
                    } else emptyList()
                    add(
                        AudioRecordingEntry(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            title = obj.optString("title", "Recording"),
                            fileName = fileName,
                            source = source,
                            createdAtMillis = obj.optLong("createdAtMillis", 0L),
                            durationMs = obj.optLong("durationMs", 0L),
                            fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
                            waveformPeaks = peaks,
                            langCode = obj.optString("langCode", "en"),
                            langLabel = obj.optString("langLabel", "English"),
                            isRtl = obj.optBoolean("isRtl", false),
                            segments = segments,
                            manualTextOverride = if (obj.has("manualTextOverride") && !obj.isNull("manualTextOverride")) {
                                obj.optString("manualTextOverride")
                            } else null
                        )
                    )
                }
            }.sortedByDescending { it.createdAtMillis }.take(MAX_ENTRIES)
        }.getOrDefault(emptyList())
    }

    fun filterEntries(
        entries: List<AudioRecordingEntry>,
        query: String,
        sourceFilter: RecordingSource?,
        langFilterCode: String?
    ): List<AudioRecordingEntry> {
        val norm = query.trim().lowercase()
        return entries.filter { entry ->
            val matchSource = sourceFilter == null || entry.source == sourceFilter
            val matchLang = langFilterCode.isNullOrBlank() ||
                entry.langCode.equals(langFilterCode, ignoreCase = true)
            val matchQuery = norm.isEmpty() ||
                entry.title.lowercase().contains(norm) ||
                entry.fullText.lowercase().contains(norm) ||
                entry.langLabel.lowercase().contains(norm)
            matchSource && matchLang && matchQuery
        }
    }

    fun findActiveSegmentIndex(
        segments: List<TimedTranscriptSegment>,
        positionMs: Long
    ): Int {
        if (segments.isEmpty()) return -1
        for (i in segments.indices) {
            val seg = segments[i]
            val nextStart = segments.getOrNull(i + 1)?.startMs ?: Long.MAX_VALUE
            if (positionMs in seg.startMs until nextStart) {
                return i
            }
        }
        return if (positionMs < segments.first().startMs) 0 else segments.lastIndex
    }

    fun downsamplePeaks(rawPeaks: List<Float>, targetCount: Int = PEAK_BUCKET_COUNT): List<Float> {
        if (rawPeaks.isEmpty() || targetCount <= 0) return emptyList()
        if (rawPeaks.size <= targetCount) {
            return rawPeaks.map { it.coerceIn(0.06f, 1f) }
        }
        val bucketSize = rawPeaks.size.toFloat() / targetCount
        return List(targetCount) { idx ->
            val start = (idx * bucketSize).toInt().coerceIn(0, rawPeaks.lastIndex)
            val end = (((idx + 1) * bucketSize).toInt()).coerceIn(start + 1, rawPeaks.size)
            var maxVal = 0f
            for (i in start until end) {
                if (rawPeaks[i] > maxVal) maxVal = rawPeaks[i]
            }
            maxVal.coerceIn(0.06f, 1f)
        }
    }

    fun estimateWordTimeRangeMs(
        words: List<TinyAsrWord>,
        segmentBaseOffsetMs: Long,
        fallbackStartMs: Long,
        fallbackEndMs: Long
    ): Pair<Long, Long> {
        if (words.isEmpty()) return fallbackStartMs to fallbackEndMs.coerceAtLeast(fallbackStartMs + 500L)
        val firstSec = words.first().startSec
        val lastSec = words.last().startSec
        val start = if (firstSec > 0.0) {
            (segmentBaseOffsetMs + (firstSec * 1000.0).toLong()).coerceAtLeast(0L)
        } else {
            fallbackStartMs.coerceAtLeast(0L)
        }
        val end = if (lastSec >= firstSec && lastSec > 0.0) {
            (segmentBaseOffsetMs + (lastSec * 1000.0).toLong() + 900L).coerceAtLeast(start + 600L)
        } else {
            fallbackEndMs.coerceAtLeast(start + 800L)
        }
        return start to end
    }

    fun formatFileSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.0f KB", safe / 1024.0)
            else -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
        }
    }

    fun formatTimestampMs(millis: Long): String {
        val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val mins = (totalSeconds % 3600L) / 60L
        val secs = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun formatSrtTimestamp(millis: Long): String {
        val safe = millis.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val mins = (safe % 3_600_000L) / 60_000L
        val secs = (safe % 60_000L) / 1_000L
        val ms = safe % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, mins, secs, ms)
    }

    fun formatVttTimestamp(millis: Long): String {
        val safe = millis.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val mins = (safe % 3_600_000L) / 60_000L
        val secs = (safe % 60_000L) / 1_000L
        val ms = safe % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d.%03d", hours, mins, secs, ms)
    }

    private fun subtitleSegmentsFor(entry: AudioRecordingEntry): List<TimedTranscriptSegment> {
        if (entry.manualTextOverride.isNullOrBlank() && entry.segments.isNotEmpty()) {
            return entry.segments.filter { it.text.isNotBlank() }
        }
        val text = entry.fullText.trim()
        if (text.isEmpty()) return emptyList()
        return listOf(
            TimedTranscriptSegment(
                text = text,
                startMs = 0L,
                endMs = entry.durationMs.coerceAtLeast(2_000L)
            )
        )
    }

    fun formatSrt(entry: AudioRecordingEntry): String {
        val segs = subtitleSegmentsFor(entry)
        if (segs.isEmpty()) return ""
        return buildString {
            segs.forEachIndexed { idx, seg ->
                val endMs = seg.endMs.coerceAtLeast(seg.startMs + 500L)
                appendLine(idx + 1)
                appendLine("${formatSrtTimestamp(seg.startMs)} --> ${formatSrtTimestamp(endMs)}")
                appendLine(seg.text.trim())
                if (idx < segs.lastIndex) appendLine()
            }
        }
    }

    fun formatVtt(entry: AudioRecordingEntry): String {
        val segs = subtitleSegmentsFor(entry)
        if (segs.isEmpty()) return ""
        return buildString {
            appendLine("WEBVTT")
            appendLine()
            segs.forEachIndexed { idx, seg ->
                val endMs = seg.endMs.coerceAtLeast(seg.startMs + 500L)
                appendLine("${formatVttTimestamp(seg.startMs)} --> ${formatVttTimestamp(endMs)}")
                appendLine(seg.text.trim())
                if (idx < segs.lastIndex) appendLine()
            }
        }
    }
}

class AudioRecordingsStore(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fileMutex = Mutex()

    val recordingsDir: File = File(context.filesDir, "recordings").apply { mkdirs() }
    private val shareCacheDir: File = File(context.cacheDir, "shared_transcripts").apply { mkdirs() }
    private val indexFile = File(context.filesDir, "recordings_index.json")
    private val tempIndexFile = File(context.filesDir, "recordings_index.json.tmp")

    private val _entries = MutableStateFlow<List<AudioRecordingEntry>>(emptyList())
    val entries: StateFlow<List<AudioRecordingEntry>> = _entries.asStateFlow()

    init {
        scope.launch {
            fileMutex.withLock {
                if (indexFile.exists()) {
                    val raw = runCatching { indexFile.readText(Charsets.UTF_8) }.getOrDefault("")
                    val loaded = AudioRecordingsCodec.deserialize(raw)
                        .filter { File(recordingsDir, it.fileName).exists() }
                    _entries.value = loaded
                }
            }
        }
    }

    fun audioFileFor(entry: AudioRecordingEntry): File = File(recordingsDir, entry.fileName)

    fun newWavFile(id: String): File {
        recordingsDir.mkdirs()
        return File(recordingsDir, "rec_$id.wav")
    }

    fun upsertEntry(entry: AudioRecordingEntry) {
        scope.launch {
            fileMutex.withLock {
                val updated = (listOf(entry) + _entries.value.filterNot { it.id == entry.id })
                    .sortedByDescending { it.createdAtMillis }
                    .take(AudioRecordingsCodec.MAX_ENTRIES)
                _entries.value = updated
                writeAtomic(AudioRecordingsCodec.serialize(updated))
            }
        }
    }

    fun renameEntry(id: String, newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isEmpty()) return
        scope.launch {
            fileMutex.withLock {
                val updated = _entries.value.map {
                    if (it.id == id) it.copy(title = cleaned) else it
                }
                _entries.value = updated
                writeAtomic(AudioRecordingsCodec.serialize(updated))
            }
        }
    }

    fun updateTranscript(
        id: String,
        langCode: String,
        langLabel: String,
        isRtl: Boolean,
        segments: List<TimedTranscriptSegment>,
        manualOverride: String? = null
    ) {
        scope.launch {
            fileMutex.withLock {
                val updated = _entries.value.map {
                    if (it.id == id) {
                        it.copy(
                            langCode = langCode,
                            langLabel = langLabel,
                            isRtl = isRtl,
                            segments = segments,
                            manualTextOverride = manualOverride
                        )
                    } else it
                }
                _entries.value = updated
                writeAtomic(AudioRecordingsCodec.serialize(updated))
            }
        }
    }

    fun updateManualText(id: String, text: String) {
        scope.launch {
            fileMutex.withLock {
                val updated = _entries.value.map {
                    if (it.id == id) it.copy(manualTextOverride = text) else it
                }
                _entries.value = updated
                writeAtomic(AudioRecordingsCodec.serialize(updated))
            }
        }
    }

    fun deleteEntry(id: String) {
        scope.launch {
            fileMutex.withLock {
                val target = _entries.value.firstOrNull { it.id == id }
                val updated = _entries.value.filterNot { it.id == id }
                _entries.value = updated
                writeAtomic(AudioRecordingsCodec.serialize(updated))
                if (target != null) {
                    runCatching { audioFileFor(target).delete() }
                }
            }
        }
    }

    fun getAudioShareUri(entry: AudioRecordingEntry): Uri? {
        val file = audioFileFor(entry)
        if (!file.exists()) return null
        return runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
    }

    fun createTranscriptShareUri(entry: AudioRecordingEntry): Uri? {
        val body = buildString {
            appendLine(entry.title)
            appendLine("${entry.langLabel} • ${AudioRecordingsCodec.formatTimestampMs(entry.durationMs)}")
            appendLine()
            if (entry.manualTextOverride.isNullOrBlank() && entry.segments.isNotEmpty()) {
                entry.segments.forEach { seg ->
                    appendLine("[${AudioRecordingsCodec.formatTimestampMs(seg.startMs)}] ${seg.text}")
                }
            } else {
                appendLine(entry.fullText)
            }
        }.trim()
        val safeName = entry.title
            .replace(Regex("[^a-zA-Z0-9_-]+"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "transcript" }
        val txtFile = File(shareCacheDir, "${safeName}_${entry.id.take(6)}.txt")
        return runCatching {
            shareCacheDir.mkdirs()
            txtFile.writeText(body, Charsets.UTF_8)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", txtFile)
        }.getOrNull()
    }

    fun createSubtitleShareUri(entry: AudioRecordingEntry, isVtt: Boolean): Uri? {
        val body = if (isVtt) {
            AudioRecordingsCodec.formatVtt(entry)
        } else {
            AudioRecordingsCodec.formatSrt(entry)
        }
        if (body.isBlank()) return null
        val safeName = entry.title
            .replace(Regex("[^a-zA-Z0-9_-]+"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "subtitles" }
        val ext = if (isVtt) "vtt" else "srt"
        val subFile = File(shareCacheDir, "${safeName}_${entry.id.take(6)}.$ext")
        return runCatching {
            shareCacheDir.mkdirs()
            subFile.writeText(body, Charsets.UTF_8)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", subFile)
        }.getOrNull()
    }

    private fun writeAtomic(content: String) {
        runCatching {
            tempIndexFile.writeText(content, Charsets.UTF_8)
            if (indexFile.exists()) indexFile.delete()
            if (!tempIndexFile.renameTo(indexFile)) {
                tempIndexFile.copyTo(indexFile, overwrite = true)
                tempIndexFile.delete()
            }
        }
    }
}
