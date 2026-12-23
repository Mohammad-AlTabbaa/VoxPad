package com.example.captions

import com.example.data.AudioCaptureSource
import com.example.data.CaptionTranscriptEntry
import com.example.data.LanguageVariant
import com.example.data.TinyAsrModelPack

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

data class CaptionOverlayState(
    val mode: OverlayMode = OverlayMode.Hidden,
    val audioSource: AudioCaptureSource = AudioCaptureSource.INTERNAL,
    val isDetectingLanguage: Boolean = false,
    val isLoadingModel: Boolean = false,
    val detectedDialect: ResolvedDialect? = null,
    val alternateDialect: ResolvedDialect? = null,
    val committedText: String = "",
    val composingText: String = "",
    val amplitude: Float = 0f,
    val elapsedSeconds: Int = 0,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val copiedFlash: Boolean = false,
    val isWatcherRunning: Boolean = false
) {
    val fullText: String
        get() = if (composingText.isEmpty()) committedText else committedText + composingText

    val wordCount: Int
        get() = CaptionTranscriptEntry.countWords(fullText)

    val isRtl: Boolean
        get() = detectedDialect?.variant?.isRtl == true

    val canSwitchDialect: Boolean
        get() = alternateDialect != null && alternateDialect != detectedDialect
}
