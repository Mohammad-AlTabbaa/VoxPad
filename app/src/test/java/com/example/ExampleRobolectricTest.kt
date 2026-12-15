package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.asr.TinyAsrWord
import com.example.asr.TranscriptDeduplicator
import com.example.data.TinyAsrCatalog
import com.example.data.UserPreferences
import org.junit.Assert.assertEquals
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
  }
}
