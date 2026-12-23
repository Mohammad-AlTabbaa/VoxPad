package com.example.captions

import com.example.data.LanguageVariant
import com.example.data.ModelInstallState
import com.example.data.TinyAsrModelPack
import com.example.data.UserPreferences

/**
 * Pure helper for resolving the user's configured Switch Pair (Dialect A & B) and
 * scoring candidate transcripts during cross-pack offline auto language detection.
 */
object DialectAutoDetector {

    fun resolveLanguagePair(
        allPacks: List<TinyAsrModelPack>,
        installStates: Map<String, ModelInstallState>,
        prefs: UserPreferences
    ): Pair<ResolvedDialect?, ResolvedDialect?> {
        val downloadedPacks = allPacks.filter { installStates[it.id] is ModelInstallState.Downloaded }
        if (downloadedPacks.isEmpty()) return null to null

        val allVariants = downloadedPacks.flatMap { pack ->
            pack.variants.map { variant -> ResolvedDialect(pack, variant) }
        }

        val slotA = allVariants.firstOrNull {
            it.pack.id == prefs.switchSlotAModelId && it.variant.code == prefs.switchSlotALangCode
        } ?: allVariants.firstOrNull {
            it.pack.id == prefs.activeModelId && it.variant.code == prefs.activeLangCode
        } ?: allVariants.first()

        val slotB = allVariants.firstOrNull {
            it.pack.id == prefs.switchSlotBModelId && it.variant.code == prefs.switchSlotBLangCode
        }?.takeIf { it != slotA }
            ?: allVariants.firstOrNull { it != slotA }

        return slotA to slotB
    }

    fun isSamePack(a: ResolvedDialect?, b: ResolvedDialect?): Boolean {
        return a != null && b != null && a.pack.id == b.pack.id
    }

    fun scoreCandidate(text: String, variant: LanguageVariant): Double {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return -1.0

        val letters = cleaned.filter { it.isLetterOrDigit() }
        if (letters.isEmpty()) return -0.5

        val scriptMatches = letters.count { matchesExpectedScript(it, variant.code) }
        val scriptRatio = scriptMatches.toDouble() / letters.length.toDouble()

        val tokens = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val uniqueRatio = if (tokens.isEmpty()) 0.0 else {
            tokens.map { it.lowercase() }.toSet().size.toDouble() / tokens.size.toDouble()
        }

        // Penalize degenerate single-word loops (e.g., "the the the")
        val repetitionPenalty = if (tokens.size >= 4 && uniqueRatio < 0.4) 0.45 else 0.0

        // Combine script affinity, reasonable content density, and lexical variety
        val densityBonus = (letters.length.coerceAtMost(24) / 24.0) * 0.35
        return (scriptRatio * 1.4) + (uniqueRatio * 0.45) + densityBonus - repetitionPenalty
    }

    fun selectWinner(
        slotA: ResolvedDialect,
        transcriptA: String,
        slotB: ResolvedDialect,
        transcriptB: String
    ): ResolvedDialect {
        val scoreA = scoreCandidate(transcriptA, slotA.variant)
        val scoreB = scoreCandidate(transcriptB, slotB.variant)
        return if (scoreB > scoreA) slotB else slotA
    }

    private fun matchesExpectedScript(ch: Char, langCode: String): Boolean {
        val base = langCode.lowercase().substringBefore('-')
        val code = ch.code
        val isArabic = code in 0x0600..0x06FF || code in 0x0750..0x077F || code in 0xFB50..0xFDFF || code in 0xFE70..0xFEFF
        val isCyrillic = code in 0x0400..0x04FF
        val isCjk = code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF
        val isJapaneseKana = code in 0x3040..0x30FF
        val isHangul = code in 0xAC00..0xD7AF || code in 0x1100..0x11FF
        val isDevanagari = code in 0x0900..0x097F
        val isLatin = ch in 'a'..'z' || ch in 'A'..'Z' || code in 0x00C0..0x024F

        return when (base) {
            "ar", "fa", "ur" -> isArabic
            "ru", "uk" -> isCyrillic
            "zh" -> isCjk
            "ja" -> isJapaneseKana || isCjk
            "ko" -> isHangul
            "hi", "mr" -> if (langCode.contains("Deva", ignoreCase = true)) isDevanagari else isDevanagari || isLatin
            else -> isLatin
        }
    }
}
