package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.registry.ToolRegistry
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
  fun `read app name from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("PDF Tools", appName)
  }

  @Test
  fun `tool registry contains every category and ranks favorites first`() {
    val registry = ToolRegistry()
    assertTrue(registry.getAllTools().size >= 110)
    ToolCategory.entries.forEach { category ->
      assertTrue(
        "Category ${category.id} must have tools",
        registry.getToolsForCategory(category).isNotEmpty(),
      )
    }

    val frequentlyUsed =
      registry.buildFrequentlyUsedTools(
        favorites = setOf(ToolIds.GENERATE_QR_CODE),
        usageCounts = mapOf(ToolIds.ROTATE_PAGES to 5),
      )
    assertEquals(ToolIds.GENERATE_QR_CODE, frequentlyUsed.first().id)
    assertTrue(frequentlyUsed.any { it.id == ToolIds.ROTATE_PAGES })
  }
}
