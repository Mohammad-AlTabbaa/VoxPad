package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.asr.AudioPreprocessor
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
import com.example.data.PerAppLanguageCodec
import com.example.data.SpeechSegmentEntry
import com.example.data.TinyAsrCatalog
import com.example.data.TranscriptHistoryCodec
import com.example.data.UserPreferences
import com.example.recorder.AudioRecordingEntry
import com.example.recorder.AudioRecordingsCodec
import com.example.recorder.RecordingSource
import com.example.recorder.TimedTranscriptSegment
import com.example.recorder.WavStreamWriter
import kotlinx.coroutines.test.runTest
import java.io.File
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
    assertEquals(2, prefs.decodingBeamWidth)
    assertTrue(prefs.audioPreprocessingEnabled)
    assertEquals("", prefs.customCorrectionsText)
    assertEquals(4.0f, prefs.captionGroupGapSeconds, 0.001f)
    assertEquals("{}", prefs.perAppLanguageMapJson)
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

  @Test
  fun `audio recordings codec roundtrips, filters, and locates active synced segment`() {
    val segs = listOf(
      TimedTranscriptSegment(id = "s1", text = "Welcome everyone", startMs = 0L, endMs = 2_500L),
      TimedTranscriptSegment(id = "s2", text = "Let us begin", startMs = 3_000L, endMs = 5_500L),
      TimedTranscriptSegment(id = "s3", text = "Thank you", startMs = 6_000L, endMs = 8_000L)
    )
    val entry = AudioRecordingEntry(
      id = "rec1",
      title = "Team Standup",
      fileName = "rec_rec1.wav",
      source = RecordingSource.INTERNAL,
      createdAtMillis = 5_000L,
      durationMs = 8_200L,
      fileSizeBytes = 262_444L,
      waveformPeaks = listOf(0.1f, 0.5f, 0.8f),
      langCode = "en",
      langLabel = "English",
      segments = segs
    )
    val imported = entry.copy(
      id = "rec2",
      title = "Arabic Podcast",
      source = RecordingSource.IMPORT,
      langCode = "ar",
      langLabel = "Arabic",
      isRtl = true,
      segments = emptyList()
    )

    val restored = AudioRecordingsCodec.deserialize(AudioRecordingsCodec.serialize(listOf(entry, imported)))
    assertEquals(2, restored.size)
    assertEquals(RecordingSource.INTERNAL, restored[0].source)
    assertEquals(3, restored[0].segments.size)
    assertEquals("Welcome everyone Let us begin Thank you", restored[0].fullText)
    assertEquals(0, AudioRecordingsCodec.findActiveSegmentIndex(segs, 500L))
    assertEquals(1, AudioRecordingsCodec.findActiveSegmentIndex(segs, 3_000L))
    assertEquals(2, AudioRecordingsCodec.findActiveSegmentIndex(segs, 7_500L))

    val onlyImport = AudioRecordingsCodec.filterEntries(restored, "", RecordingSource.IMPORT, null)
    assertEquals(1, onlyImport.size)
    assertEquals("rec2", onlyImport[0].id)

    val byQuery = AudioRecordingsCodec.filterEntries(restored, "standup", null, null)
    assertEquals(1, byQuery.size)
    assertEquals("rec1", byQuery[0].id)

    assertEquals(4, AudioRecordingsCodec.downsamplePeaks(List(20) { 0.4f }, targetCount = 4).size)
    assertEquals("01:05", AudioRecordingsCodec.formatTimestampMs(65_000L))
    assertEquals("1:01:05", AudioRecordingsCodec.formatTimestampMs(3_665_000L))
    assertEquals("256 KB", AudioRecordingsCodec.formatFileSize(262_144L))
  }

  @Test
  fun `wav stream writer creates valid 16khz mono file and reads chunks back`() = runTest {
    val tmpFile = File.createTempFile("voxpad_test_", ".wav")
    try {
      val writer = WavStreamWriter(tmpFile)
      writer.open()
      val samples = ShortArray(16_000) { i -> ((i % 100) * 100).toShort() }
      writer.writePcm16(samples, samples.size)
      val (durationMs, sizeBytes) = writer.finalizeHeader()

      assertEquals(1_000L, durationMs)
      assertEquals(44L + 32_000L, sizeBytes)

      var totalRead = 0
      WavStreamWriter.readPcm16Chunks(tmpFile, chunkSamples = 4000) { _, count, _ ->
        totalRead += count
        true
      }
      assertEquals(16_000, totalRead)
    } finally {
      tmpFile.delete()
    }
  }

  @Test
  fun `audio preprocessor removes dc offset, boosts quiet speech, limits peaks, and honors bypass`() {
    val bypass = ShortArray(400) { 1000 }
    val bypassCopy = bypass.copyOf()
    val processor = AudioPreprocessor()
    processor.processInPlace(bypass, bypass.size, enabled = false)
    assertTrue(bypass.contentEquals(bypassCopy))

    // DC offset should be removed by the high-pass filter across consecutive frames
    val dc = ShortArray(1600) { 4000 }
    processor.reset()
    processor.processInPlace(dc, dc.size, enabled = true)
    assertTrue(kotlin.math.abs(dc.last().toInt()) < kotlin.math.abs(dc.first().toInt()))

    // Quiet sine speech should be boosted toward target RMS without clipping
    processor.reset()
    val quiet = ShortArray(1600) { i ->
      (kotlin.math.sin(2.0 * Math.PI * 300.0 * i / 16_000.0) * 600.0).toInt().toShort()
    }
    val rawRms = AudioPreprocessor.computeRms(quiet, quiet.size)
    val postRms = processor.processInPlace(quiet, quiet.size, enabled = true)
    assertTrue("Expected AGC to boost quiet RMS ($rawRms -> $postRms)", postRms > rawRms)

    // Very loud impulse should be soft-limited below full saturation
    val loud = ShortArray(1600) { i -> if (i % 2 == 0) 32_000 else -32_000 }
    processor.reset()
    processor.processInPlace(loud, loud.size, enabled = true)
    val maxSample = loud.maxOf { kotlin.math.abs(it.toInt()) }
    assertTrue("Expected soft limiter to stay below 32767, got $maxSample", maxSample <= 32_650)
  }

  @Test
  fun `anti-alias low pass attenuates high-frequency alternation before downsampling`() {
    val alternating = FloatArray(128) { i -> if (i % 2 == 0) 0.8f else -0.8f }
    val filtered = AudioPreprocessor.applyAntiAliasLowPass(alternating, sourceRate = 48_000, targetRate = 16_000)
    val origPeak = alternating.maxOf { kotlin.math.abs(it) }
    val filteredInnerPeak = filtered.slice(4 until filtered.size - 4).maxOf { kotlin.math.abs(it) }
    assertTrue("Expected high-freq peak $filteredInnerPeak < $origPeak", filteredInnerPeak < origPeak * 0.5f)

    // No-op when sourceRate is already near targetRate
    val passthrough = AudioPreprocessor.applyAntiAliasLowPass(alternating, sourceRate = 16_000, targetRate = 16_000)
    assertTrue(passthrough === alternating)
  }

  @Test
  fun `custom corrections dictionary handles equals, arrow, unicode, case-insensitivity, and punctuation`() {
    val rules = """
      # Comment line should be ignored
      vox pad = VoxPad
      open ai -> OpenAI
      invalid line without separator
      مرحبا بك = أهلاً بك
    """.trimIndent()

    val corrected = TranscriptDeduplicator.applyCustomCorrections(
      text = "Welcome to vox pad, built with OPEN AI! مرحبا بك.",
      rulesText = rules
    )
    assertEquals("Welcome to VoxPad, built with OpenAI! أهلاً بك.", corrected)

    // Should not corrupt substrings inside larger words
    val safeBoundary = TranscriptDeduplicator.applyCustomCorrections(
      text = "cat category scatter",
      rulesText = "cat = dog"
    )
    assertEquals("dog category scatter", safeBoundary)

    // Updating rulesText must invalidate the compiled regex cache
    val updated = TranscriptDeduplicator.applyCustomCorrections(
      text = "cat category scatter",
      rulesText = "cat = bird"
    )
    assertEquals("bird category scatter", updated)
  }

  @Test
  fun `segment rollover event preserves exact processed sample offset`() {
    val rollover = com.example.asr.TinyAsrEngineEvent.SegmentRollover(totalSamples = 160_000L)
    assertEquals(160_000L, rollover.totalSamples)
    assertEquals(0L, com.example.asr.TinyAsrEngineEvent.SegmentRollover().totalSamples)
  }

  @Test
  fun `deduplicator handles smart leading space and safe cursor replace checks`() {
    assertFalse(TranscriptDeduplicator.needsLeadingSpaceAfter(null))
    assertFalse(TranscriptDeduplicator.needsLeadingSpaceAfter(""))
    assertFalse(TranscriptDeduplicator.needsLeadingSpaceAfter("Hello "))
    assertFalse(TranscriptDeduplicator.needsLeadingSpaceAfter("("))
    assertTrue(TranscriptDeduplicator.needsLeadingSpaceAfter("Hello"))
    assertTrue(TranscriptDeduplicator.needsLeadingSpaceAfter("مرحبا"))

    assertTrue(TranscriptDeduplicator.canSafelyReplace("hello world", "hello world"))
    assertFalse(TranscriptDeduplicator.canSafelyReplace("other text", "hello world"))
    assertFalse(TranscriptDeduplicator.canSafelyReplace(null, "hello world"))
    assertTrue(TranscriptDeduplicator.canSafelyReplace("anything", ""))
  }

  @Test
  fun `per app language codec serializes deserializes and updates entries`() {
    val updatedJson = PerAppLanguageCodec.putEntry(
      json = "{}",
      packageName = "com.google.android.youtube",
      modelId = "en-ru-uk",
      langCode = "ru"
    )
    val updatedJson2 = PerAppLanguageCodec.putEntry(
      json = updatedJson,
      packageName = "org.telegram.messenger",
      modelId = "ar",
      langCode = "ar"
    )
    val map = PerAppLanguageCodec.deserialize(updatedJson2)
    assertEquals(2, map.size)
    assertEquals("en-ru-uk" to "ru", map["com.google.android.youtube"])
    assertEquals("ar" to "ar", map["org.telegram.messenger"])
    assertEquals(map, PerAppLanguageCodec.deserialize(PerAppLanguageCodec.serialize(map)))
  }

  @Test
  fun `audio recordings codec formats srt and vtt subtitles with accurate timestamps`() {
    assertEquals("00:01:02,345", AudioRecordingsCodec.formatSrtTimestamp(62_345L))
    assertEquals("00:01:02.345", AudioRecordingsCodec.formatVttTimestamp(62_345L))

    val entry = AudioRecordingEntry(
      id = "sub1",
      title = "Demo",
      fileName = "rec_sub1.wav",
      durationMs = 8_000L,
      segments = listOf(
        TimedTranscriptSegment(id = "a", text = "First line", startMs = 0L, endMs = 2_500L),
        TimedTranscriptSegment(id = "b", text = "Second line", startMs = 3_000L, endMs = 6_250L)
      )
    )

    val srt = AudioRecordingsCodec.formatSrt(entry)
    assertTrue(srt.contains("1\n00:00:00,000 --> 00:00:02,500\nFirst line"))
    assertTrue(srt.contains("2\n00:00:03,000 --> 00:00:06,250\nSecond line"))

    val vtt = AudioRecordingsCodec.formatVtt(entry)
    assertTrue(vtt.startsWith("WEBVTT"))
    assertTrue(vtt.contains("00:00:00.000 --> 00:00:02.500\nFirst line"))
    assertTrue(vtt.contains("00:00:03.000 --> 00:00:06.250\nSecond line"))
  }

  @Test
  fun `speech group builder honors custom gap threshold`() {
    val active = SpeechGroup(
      appPackage = "com.google.android.youtube",
      appLabel = "YouTube",
      langCode = "en",
      startedAtMillis = 1_000L,
      lastUpdatedMillis = 1_000L,
      committedText = "Hello"
    )
    assertFalse(
      SpeechGroupBuilder.shouldStartNewGroup(
        current = active,
        nowMillis = 6_000L,
        appPackage = "com.google.android.youtube",
        langCode = "en",
        gapThresholdMs = 8_000L
      )
    )
    assertTrue(
      SpeechGroupBuilder.shouldStartNewGroup(
        current = active,
        nowMillis = 9_000L,
        appPackage = "com.google.android.youtube",
        langCode = "en",
        gapThresholdMs = 8_000L
      )
    )
  }
}
