package com.example.captions

import com.example.data.AudioCaptureSource
import com.example.data.CaptionTranscriptEntry
import com.example.data.LanguageVariant
import com.example.data.TinyAsrModelPack
import java.util.UUID

enum class OverlayMode {
    Hidden,
    PromptPill,
    CapturingExpanded,
    CapturingMinimized
}

data class ResolvedDialect(
    val pack: TinyAsrModelPack,
    val variant: LanguageVariant
) {
    val shortCode: String
        get() = variant.code.substringBefore('-').uppercase()
}

data class SpeechGroup(
    val id: String = UUID.randomUUID().toString(),
    val appPackage: String = "",
    val appLabel: String = DetectedAppInfo.UNKNOWN.displayName,
    val langCode: String = "en",
    val isRtl: Boolean = false,
    val startedAtMillis: Long = System.currentTimeMillis(),
    val lastUpdatedMillis: Long = System.currentTimeMillis(),
    val committedText: String = "",
    val composingText: String = ""
) {
    val fullText: String
        get() = if (composingText.isEmpty()) committedText else committedText + composingText

    val isEmpty: Boolean
        get() = fullText.isBlank()
}

/**
 * Pure helper for splitting live speech into clean app/time-based groups and detecting
 * when the floating popup should start a new group or clear between apps/sessions.
 */
object SpeechGroupBuilder {
    const val TIME_GAP_THRESHOLD_MS = 4_000L

    fun shouldStartNewGroup(
        current: SpeechGroup?,
        nowMillis: Long,
        appPackage: String,
        langCode: String,
        gapThresholdMs: Long = TIME_GAP_THRESHOLD_MS
    ): Boolean {
        if (current == null) return true
        if (current.isEmpty) return false
        if (current.appPackage != appPackage) return true
        if (!current.langCode.equals(langCode, ignoreCase = true)) return true
        return (nowMillis - current.lastUpdatedMillis) >= gapThresholdMs
    }

    fun shouldClearForAppSwitch(
        previousAppPackage: String,
        nextAppPackage: String
    ): Boolean {
        if (nextAppPackage.isBlank()) return false
        if (previousAppPackage.isBlank()) return false
        return previousAppPackage != nextAppPackage
    }

    fun flattenGroupsText(groups: List<SpeechGroup>): String {
        return groups
            .map { it.fullText.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(separator = "\n\n")
    }
}

data class CaptionOverlayState(
    val mode: OverlayMode = OverlayMode.Hidden,
    val audioSource: AudioCaptureSource = AudioCaptureSource.INTERNAL,
    val isDetectingLanguage: Boolean = false,
    val isLoadingModel: Boolean = false,
    val activeApp: DetectedAppInfo = DetectedAppInfo.UNKNOWN,
    val detectedDialect: ResolvedDialect? = null,
    val alternateDialect: ResolvedDialect? = null,
    val speechGroups: List<SpeechGroup> = emptyList(),
    val amplitude: Float = 0f,
    val elapsedSeconds: Int = 0,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val copiedFlash: Boolean = false,
    val isWatcherRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isAutoThrottled: Boolean = false
) {
    val fullText: String
        get() = SpeechGroupBuilder.flattenGroupsText(speechGroups)

    val wordCount: Int
        get() = CaptionTranscriptEntry.countWords(fullText)

    val isRtl: Boolean
        get() = detectedDialect?.variant?.isRtl == true

    val canSwitchDialect: Boolean
        get() = alternateDialect != null && alternateDialect != detectedDialect
}
