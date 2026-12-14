package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.TinyAsrCatalog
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
}
