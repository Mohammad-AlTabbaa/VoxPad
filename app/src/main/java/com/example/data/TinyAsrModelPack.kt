package com.example.data

data class LanguageVariant(
    val code: String,
    val label: String,
    val isRtl: Boolean = false
)

data class TinyAsrModelPack(
    val id: String,
    val displayName: String,
    val description: String,
    val fileName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val variants: List<LanguageVariant>,
    val featured: Boolean = false,
    val isCustom: Boolean = false
) {
    val defaultVariant: LanguageVariant
        get() = variants.first()
}

sealed interface ModelInstallState {
    data object NotDownloaded : ModelInstallState
    data class Downloading(val bytesDownloaded: Long, val totalBytes: Long) : ModelInstallState {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Downloaded(val localPath: String, val sizeBytes: Long) : ModelInstallState
    data class Error(val message: String) : ModelInstallState
}

object TinyAsrCatalog {
    private const val HF_BASE = "https://huggingface.co/LifeAi-dev/tinyasr/resolve/main"

    val builtInPacks: List<TinyAsrModelPack> = listOf(
        TinyAsrModelPack(
            id = "en-ru-uk",
            displayName = "English, Russian & Ukrainian",
            description = "Multilingual Zipformer2 transducer with punctuation & English code-switching.",
            fileName = "en-ru-uk.tzf",
            downloadUrl = "$HF_BASE/en-ru-uk.tzf",
            sizeBytes = 38_257_705L,
            variants = listOf(
                LanguageVariant("en", "English"),
                LanguageVariant("ru", "Russian"),
                LanguageVariant("uk", "Ukrainian")
            ),
            featured = true
        ),
        TinyAsrModelPack(
            id = "ar",
            displayName = "Arabic (Standard + 11 Dialects)",
            description = "RTL Arabic & regional dialects with ultra-soft VAD and inline English/French.",
            fileName = "ar.tzf",
            downloadUrl = "$HF_BASE/ar.tzf",
            sizeBytes = 47_732_701L,
            variants = listOf(
                LanguageVariant("ar", "Arabic (MSA)", isRtl = true),
                LanguageVariant("ar-EG", "Arabic (Egyptian)", isRtl = true),
                LanguageVariant("ar-Levantine", "Arabic (Levantine)", isRtl = true),
                LanguageVariant("ar-Gulf", "Arabic (Gulf)", isRtl = true),
                LanguageVariant("ar-MA", "Arabic (Moroccan)", isRtl = true)
            ),
            featured = true
        ),
        TinyAsrModelPack(
            id = "fr-de",
            displayName = "French & German",
            description = "High-accuracy French and German transcription with inline English terms.",
            fileName = "fr-de.tzf",
            downloadUrl = "$HF_BASE/fr-de.tzf",
            sizeBytes = 37_013_290L,
            variants = listOf(
                LanguageVariant("fr", "French"),
                LanguageVariant("de", "German")
            ),
            featured = true
        ),
        TinyAsrModelPack(
            id = "zh",
            displayName = "Chinese (Simplified & Traditional)",
            description = "Character-timed Simplified and Traditional Chinese with full punctuation.",
            fileName = "zh.tzf",
            downloadUrl = "$HF_BASE/zh.tzf",
            sizeBytes = 49_852_403L,
            variants = listOf(
                LanguageVariant("zh-Hans", "Chinese (Simplified)"),
                LanguageVariant("zh-Hant", "Chinese (Traditional)")
            ),
            featured = true
        ),
        TinyAsrModelPack(
            id = "en-es-it-pt",
            displayName = "English, Spanish, Italian & Portuguese",
            description = "Romance & English multilingual pack for fast cross-language dictation.",
            fileName = "en-es-it-pt.tzf",
            downloadUrl = "$HF_BASE/en-es-it-pt.tzf",
            sizeBytes = 36_923_569L,
            variants = listOf(
                LanguageVariant("es", "Spanish"),
                LanguageVariant("it", "Italian"),
                LanguageVariant("pt", "Portuguese"),
                LanguageVariant("en", "English")
            ),
            featured = false
        ),
        TinyAsrModelPack(
            id = "ja",
            displayName = "Japanese",
            description = "Standard, Hiragana, and Katakana writing modes with English terms.",
            fileName = "ja.tzf",
            downloadUrl = "$HF_BASE/ja.tzf",
            sizeBytes = 43_302_166L,
            variants = listOf(
                LanguageVariant("ja", "Japanese"),
                LanguageVariant("ja-Hira", "Japanese (Hiragana)"),
                LanguageVariant("ja-Kana", "Japanese (Katakana)")
            ),
            featured = false
        ),
        TinyAsrModelPack(
            id = "ko",
            displayName = "Korean",
            description = "Hangul dictation with inline tech brands and punctuation.",
            fileName = "ko.tzf",
            downloadUrl = "$HF_BASE/ko.tzf",
            sizeBytes = 42_241_406L,
            variants = listOf(LanguageVariant("ko", "Korean")),
            featured = false
        ),
        TinyAsrModelPack(
            id = "tr-az",
            displayName = "Turkish & Azerbaijani",
            description = "Per-language orthography with inline English support.",
            fileName = "tr-az.tzf",
            downloadUrl = "$HF_BASE/tr-az.tzf",
            sizeBytes = 37_020_527L,
            variants = listOf(
                LanguageVariant("tr", "Turkish"),
                LanguageVariant("az", "Azerbaijani")
            ),
            featured = false
        ),
        TinyAsrModelPack(
            id = "hi-mr-ur",
            displayName = "Hindi, Marathi & Urdu",
            description = "Supports Devanagari, Latin-script Hindi/Marathi, and RTL Urdu Nastaliq.",
            fileName = "hi-mr-ur.tzf",
            downloadUrl = "$HF_BASE/hi-mr-ur.tzf",
            sizeBytes = 42_916_681L,
            variants = listOf(
                LanguageVariant("hi", "Hindi"),
                LanguageVariant("hi-Deva", "Hindi (Devanagari)"),
                LanguageVariant("mr", "Marathi"),
                LanguageVariant("ur", "Urdu", isRtl = true)
            ),
            featured = false
        ),
        TinyAsrModelPack(
            id = "fa",
            displayName = "Persian (Farsi)",
            description = "ZWNJ-preserving RTL Persian with English code-switching.",
            fileName = "fa.tzf",
            downloadUrl = "$HF_BASE/fa.tzf",
            sizeBytes = 40_114_515L,
            variants = listOf(LanguageVariant("fa", "Persian", isRtl = true)),
            featured = false
        )
    )
}
