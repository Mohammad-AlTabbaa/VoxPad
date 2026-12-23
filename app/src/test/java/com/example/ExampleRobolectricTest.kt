package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.asr.TinyAsrWord
import com.example.asr.TranscriptDeduplicator
import com.example.captions.DialectAutoDetector
import com.example.captions.ForegroundAppDetector
import com.example.captions.ResolvedDialect
import com.example.captions.SpeechGroup
import com.example.captions.SpeechGroupBuilder
import com.example.data.AudioCaptureSource
import com.example.data.CaptionTranscriptEntry
import com.example.data.ModelInstallState
import com.example.data.SpeechSegmentEntry
import com.example.data.TinyAsrCatalog
import com.example.data.TranscriptHistoryCodec
import com.example.data.UserPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read app name string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("VoxPad", appName)
  }

  @Test
  fun `featured catalog includes requested languages`() {
    val featuredCodes = TinyAsrCatalog.builtInPacks
      .filter { it.featured }
      .flatMap { it.variants }
      .map { it.code }
      .toSet()
    assertTrue(featuredCodes.contains("en"))
    assertTrue(featuredCodes.contains("ru"))
    assertTrue(featuredCodes.contains("ar"))
    assertTrue(featuredCodes.contains("fr"))
    assertTrue(featuredCodes.contains("zh-Hans"))
  }

  @Test
  fun `deduplicator filters repeated trailing sentence commit`() {
    val committed = "Hello world. How are you?"
    assertEquals("", TranscriptDeduplicator.filterDuplicateCommit(committed, " How are you?"))
    assertEquals(
      " I am great.",
      TranscriptDeduplicator.filterDuplicateCommit(committed, " I am great.")
    )
  }

  @Test
  fun `formatWords respects punctuation, capitalization, and leading space`() {
    val words = listOf(
      TinyAsrWord("Hello", join = false, startSec = 0.0),
      TinyAsrWord(",", join = true, startSec = 0.4),
      TinyAsrWord("world", join = false, startSec = 0.5),
      TinyAsrWord(".", join = true, startSec = 0.8)
    )
    assertEquals(
      " Hello, world.",
      TranscriptDeduplicator.formatWords(
        words = words,
        needsLeadingSpace = true,
        autoPunctuation = true,
        autoCapitalize = true
      )
    )
    assertEquals(
      "hello world",
      TranscriptDeduplicator.formatWords(
        words = words,
        needsLeadingSpace = false,
        autoPunctuation = false,
        autoCapitalize = false
      )
    )
  }

  @Test
  fun `user preferences default values include dialect switch slots and keyboard scale`() {
    val prefs = UserPreferences()
    assertEquals(1.0f, prefs.keyboardHeightScale, 0.001f)
    assertEquals("en", prefs.switchSlotALangCode)
    assertEquals("ar", prefs.switchSlotBLangCode)
    assertFalse(prefs.audioWatcherEnabled)
    assertTrue(prefs.autoPromptOnPlayback)
    assertTrue(prefs.preferInternalAudio)
    assertTrue(prefs.autoSaveHistory)
  }

  @Test
  fun `dialect auto detector picks matching script between slot A and B`() {
    val enPack = TinyAsrCatalog.builtInPacks.first { it.id == "en-ru-uk" }
    val arPack = TinyAsrCatalog.builtInPacks.first { it.id == "ar" }
    val slotA = ResolvedDialect(enPack, enPack.variants.first { it.code == "en" })
    val slotB = ResolvedDialect(arPack, arPack.variants.first { it.code == "ar" })

    val arabicWinner = DialectAutoDetector.selectWinner(
      slotA = slotA,
      transcriptA = "aa aa aa aa",
      slotB = slotB,
      transcriptB = "مرحبا كيف حالك اليوم"
    )
    assertEquals("ar", arabicWinner.variant.code)

    val englishWinner = DialectAutoDetector.selectWinner(
      slotA = slotA,
      transcriptA = "Welcome back to our offline demo",
      slotB = slotB,
      transcriptB = "وا"
    )
    assertEquals("en", englishWinner.variant.code)
  }

  @Test
  fun `dialect auto detector resolves configured switch pair only`() {
    val enPack = TinyAsrCatalog.builtInPacks.first { it.id == "en-ru-uk" }
    val frPack = TinyAsrCatalog.builtInPacks.first { it.id == "fr-de" }
    val arPack = TinyAsrCatalog.builtInPacks.first { it.id == "ar" }
    val states = mapOf(
      enPack.id to ModelInstallState.Downloaded("/tmp/en.tzf", 10_000L),
      frPack.id to ModelInstallState.Downloaded("/tmp/fr.tzf", 10_000L),
      arPack.id to ModelInstallState.Downloaded("/tmp/ar.tzf", 10_000L)
    )
    val prefs = UserPreferences(
      switchSlotAModelId = "en-ru-uk",
      switchSlotALangCode = "ru",
      switchSlotBModelId = "fr-de",
      switchSlotBLangCode = "fr"
    )
    val (a, b) = DialectAutoDetector.resolveLanguagePair(TinyAsrCatalog.builtInPacks, states, prefs)
    assertEquals("ru", a?.variant?.code)
    assertEquals("fr", b?.variant?.code)
  }

  @Test
  fun `transcript history codec roundtrips filters and caps at 200 entries`() {
    val e1 = CaptionTranscriptEntry(
      id = "1",
      text = "Hello from a video clip",
      detectedLangCode = "en",
      detectedLangLabel = "English",
      isRtl = false,
      source = AudioCaptureSource.INTERNAL,
      startedAtMillis = 2_000L,
      durationSeconds = 12
    )
    val e2 = CaptionTranscriptEntry(
      id = "2",
      text = "رسالة صوتية جديدة",
      detectedLangCode = "ar",
      detectedLangLabel = "Arabic (MSA)",
      isRtl = true,
      source = AudioCaptureSource.MIC,
      startedAtMillis = 1_000L,
      durationSeconds = 8
    )

    val serialized = TranscriptHistoryCodec.serialize(listOf(e1, e2))
    val restored = TranscriptHistoryCodec.deserialize(serialized)
    assertEquals(2, restored.size)
    assertEquals("1", restored[0].id)
    assertEquals(AudioCaptureSource.MIC, restored[1].source)
    assertTrue(restored[1].isRtl)

    val onlyArabic = TranscriptHistoryCodec.filterEntries(restored, query = "", langFilterCode = "ar")
    assertEquals(1, onlyArabic.size)
    assertEquals("2", onlyArabic[0].id)

    val searchHit = TranscriptHistoryCodec.filterEntries(restored, query = "video", langFilterCode = null)
    assertEquals(1, searchHit.size)
    assertEquals("1", searchHit[0].id)

    var capped = emptyList<CaptionTranscriptEntry>()
    for (i in 1..210) {
      capped = TranscriptHistoryCodec.prependCapped(
        capped,
        CaptionTranscriptEntry(
          id = "id_$i",
          text = "Sample $i",
          detectedLangCode = "en",
          detectedLangLabel = "English"
        )
      )
    }
    assertEquals(TranscriptHistoryCodec.MAX_ENTRIES, capped.size)
    assertEquals("id_210", capped.first().id)
  }

  @Test
  fun `speech group builder splits by time gap, app change, and language change`() {
    assertTrue(
      SpeechGroupBuilder.shouldStartNewGroup(
        current = null,
        nowMillis = 10_000L,
        appPackage = "com.google.android.youtube",
        langCode = "en"
      )
    )

    val emptyCurrent = SpeechGroup(
      appPackage = "com.google.android.youtube",
      appLabel = "YouTube",
      langCode = "en",
      startedAtMillis = 1_000L,
      lastUpdatedMillis = 1_000L
    )
    assertFalse(
      SpeechGroupBuilder.shouldStartNewGroup(
        current = emptyCurrent,
        nowMillis = 20_000L,
        appPackage = "org.telegram.messenger",
        langCode = "ar"
      )
    )

    val active = emptyCurrent.copy(committedText = "Hello everyone")
    // Under gap threshold, same app and language -> stay in group
    assertFalse(
      SpeechGroupBuilder.shouldStartNewGroup(
        current = active,
        nowMillis = 4_999L,
        appPackage = "com.google.android.youtube",
        langCode = "en"
      )
    )
    // At/over 4s gap threshold -> new group
    assertTrue(
      SpeechGroupBuilder.shouldStartNewGroup(
        current = active,
        nowMillis = 5_000L,
        appPackage = "com.google.android.youtube",
        langCode = "en"
      )
    )
    // App changed -> new group
    assertTrue(
      SpeechGroupBuilder.shouldStartNewGroup(
        current = active,
        nowMillis = 2_000L,
        appPackage = "org.telegram.messenger",
        langCode = "en"
      )
    )
    // Language changed -> new group
    assertTrue(
      SpeechGroupBuilder.shouldStartNewGroup(
        current = active,
        nowMillis = 2_000L,
        appPackage = "com.google.android.youtube",
        langCode = "ar"
      )
    )
  }

  @Test
  fun `speech group builder detects app switch clear and flattens groups`() {
    assertTrue(
      SpeechGroupBuilder.shouldClearForAppSwitch(
        previousAppPackage = "com.google.android.youtube",
        nextAppPackage = "org.telegram.messenger"
      )
    )
    assertFalse(
      SpeechGroupBuilder.shouldClearForAppSwitch(
        previousAppPackage = "com.google.android.youtube",
        nextAppPackage = "com.google.android.youtube"
      )
    )
    assertFalse(
      SpeechGroupBuilder.shouldClearForAppSwitch(
        previousAppPackage = "",
        nextAppPackage = "org.telegram.messenger"
      )
    )
    assertFalse(
      SpeechGroupBuilder.shouldClearForAppSwitch(
        previousAppPackage = "com.google.android.youtube",
        nextAppPackage = ""
      )
    )

    val flattened = SpeechGroupBuilder.flattenGroupsText(
      listOf(
        SpeechGroup(committedText = " First sentence. "),
        SpeechGroup(committedText = "   "),
        SpeechGroup(committedText = "Second sentence.", composingText = " Going on")
      )
    )
    assertEquals("First sentence.\n\nSecond sentence. Going on", flattened)
  }

  @Test
  fun `foreground app detector formats fallback package labels`() {
    assertEquals("Media Audio", ForegroundAppDetector.formatPackageFallback(""))
    assertEquals("Spotify", ForegroundAppDetector.formatPackageFallback("com.example.spotify.app"))
    assertEquals("Podcasts", ForegroundAppDetector.formatPackageFallback("org.acme.podcasts"))
  }

  @Test
  fun `transcript history codec preserves app metadata and speech segments`() {
    val entry = CaptionTranscriptEntry(
      id = "grp_1",
      text = "Part one\n\nPart two",
      detectedLangCode = "en",
      detectedLangLabel = "English",
      isRtl = false,
      source = AudioCaptureSource.INTERNAL,
      sourceAppPackage = "com.google.android.youtube",
      sourceAppLabel = "YouTube",
      segments = listOf(
        SpeechSegmentEntry(text = "Part one", startedAtMillis = 1_000L, langCode = "en", isRtl = false),
        SpeechSegmentEntry(text = "Part two", startedAtMillis = 8_000L, langCode = "ar", isRtl = true)
      ),
      startedAtMillis = 1_000L,
      durationSeconds = 12
    )

    val restored = TranscriptHistoryCodec.deserialize(TranscriptHistoryCodec.serialize(listOf(entry)))
    assertEquals(1, restored.size)
    assertEquals("com.google.android.youtube", restored[0].sourceAppPackage)
    assertEquals("YouTube", restored[0].sourceAppLabel)
    assertEquals(2, restored[0].segments.size)
    assertEquals("Part two", restored[0].segments[1].text)
    assertEquals("ar", restored[0].segments[1].langCode)
    assertTrue(restored[0].segments[1].isRtl)

    val appSearch = TranscriptHistoryCodec.filterEntries(restored, query = "youtube", langFilterCode = null)
    assertEquals(1, appSearch.size)
  }
}
