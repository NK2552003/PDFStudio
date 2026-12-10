package com.example

import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.registry.ToolRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolRegistryUnitTest {

  private val registry = ToolRegistry()

  @Test
  fun allCategoriesHaveToolsAndUniqueIds() {
    val allTools = registry.getAllTools()
    assertTrue(allTools.size >= 100, "Expected full PDF24 catalog (100+ tools)")
    assertEquals(allTools.size, allTools.map { it.id }.distinct().size)

    ToolCategory.entries.forEach { category ->
      val tools = registry.getToolsForCategory(category)
      assertTrue(tools.isNotEmpty(), "Category ${category.id} must not be empty")
    }
  }

  @Test
  fun frequentlyUsedPlacesFavoritesFirstThenMostUsed() {
    val result =
      registry.buildFrequentlyUsedTools(
        favorites = setOf(ToolIds.GENERATE_QR_CODE, ToolIds.PROTECT_PDF),
        usageCounts = mapOf(
          ToolIds.PROTECT_PDF to 4,
          ToolIds.GENERATE_QR_CODE to 1,
          ToolIds.ROTATE_PAGES to 7,
        ),
      )

    assertEquals(ToolIds.PROTECT_PDF, result[0].id)
    assertEquals(ToolIds.GENERATE_QR_CODE, result[1].id)
    assertEquals(ToolIds.ROTATE_PAGES, result[2].id)
    assertTrue(result.size >= 9)
  }

  @Test
  fun serverBadgeShownStrictlyForServerEngineTools() {
    val expectedServerIds = setOf(
      ToolIds.PS_TO_PDF,
      ToolIds.PUB_TO_PDF,
      ToolIds.PUBLISHER_TO_PDF,
      ToolIds.OFD_TO_PDF,
    )

    val actualServerIds =
      registry.getAllTools()
        .filter { it.usesServerBadge }
        .map { it.id }
        .toSet()

    assertEquals(expectedServerIds, actualServerIds)
    assertFalse(registry.getToolById(ToolIds.DOCX_TO_PDF)!!.usesServerBadge)
    assertFalse(registry.getToolById(ToolIds.UDF_TO_PDF)!!.usesServerBadge)
    assertEquals(ConverterEngine.ON_DEVICE, registry.getToolById(ToolIds.UDF_TO_PDF)!!.engine)
    assertEquals(ConverterEngine.ON_DEVICE, registry.getToolById(ToolIds.PDF_TO_EXCEL)!!.engine)
  }
}
