package com.pdftools.core.pdf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PageRangeParserTest {

  @Test
  fun `parses mixed single pages closed and open-ended ranges`() {
    val result = PageRangeParser.parse("1-3, 5, 8-", pageCount = 10)
    assertTrue(result is PageRangeResult.Valid)
    val valid = result as PageRangeResult.Valid
    assertEquals(listOf(1, 2, 3, 5, 8, 9, 10), valid.pages)
  }

  @Test
  fun `parses leading open-ended range`() {
    val result = PageRangeParser.parse("-3", pageCount = 10)
    assertTrue(result is PageRangeResult.Valid)
    assertEquals(listOf(1, 2, 3), (result as PageRangeResult.Valid).pages)
  }

  @Test
  fun `parses reversed range when allowed and rejects when disallowed`() {
    val allowed = PageRangeParser.parse("5-2", pageCount = 10, allowReversed = true)
    assertTrue(allowed is PageRangeResult.Valid)
    assertEquals(listOf(5, 4, 3, 2), (allowed as PageRangeResult.Valid).pages)

    val rejected = PageRangeParser.parse("5-2", pageCount = 10, allowReversed = false)
    assertTrue(rejected is PageRangeResult.Invalid)
    assertEquals(PageRangeError.INVALID_SYNTAX, (rejected as PageRangeResult.Invalid).error)
  }

  @Test
  fun `handles duplicates with deduplicate true and false`() {
    val deduped = PageRangeParser.parse("1-3, 2, 3-4", pageCount = 6, deduplicate = true)
    assertEquals(listOf(1, 2, 3, 4), (deduped as PageRangeResult.Valid).pages)

    val preserved = PageRangeParser.parse("2, 2, 1-2", pageCount = 6, deduplicate = false)
    assertEquals(listOf(2, 2, 1, 2), (preserved as PageRangeResult.Valid).pages)
  }

  @Test
  fun `rejects out of bounds and malformed syntax`() {
    val oobHigh = PageRangeParser.parse("1-15", pageCount = 10)
    assertEquals(PageRangeError.OUT_OF_BOUNDS, (oobHigh as PageRangeResult.Invalid).error)

    val oobZero = PageRangeParser.parse("0-3", pageCount = 10)
    assertEquals(PageRangeError.OUT_OF_BOUNDS, (oobZero as PageRangeResult.Invalid).error)

    val badSyntax = PageRangeParser.parse("1--3", pageCount = 10)
    assertEquals(PageRangeError.INVALID_SYNTAX, (badSyntax as PageRangeResult.Invalid).error)

    val empty = PageRangeParser.parse("   ", pageCount = 10)
    assertEquals(PageRangeError.EMPTY_INPUT, (empty as PageRangeResult.Invalid).error)

    val dashOnly = PageRangeParser.parse("-", pageCount = 10)
    assertEquals(PageRangeError.INVALID_SYNTAX, (dashOnly as PageRangeResult.Invalid).error)
  }

  @Test
  fun `parses keywords split groups and compact formatting`() {
    assertEquals(listOf(1, 3, 5), (PageRangeParser.parse("odd", 6) as PageRangeResult.Valid).pages)
    assertEquals(listOf(2, 4, 6), (PageRangeParser.parse("even", 6) as PageRangeResult.Valid).pages)

    val groups = PageRangeParser.parseSplitGroups("1-2; 3-4; 5-", 6).getOrThrow()
    assertEquals(listOf(listOf(1, 2), listOf(3, 4), listOf(5, 6)), groups)

    assertEquals("1-3, 5, 8-10", PageRangeParser.formatCompact(listOf(10, 2, 1, 3, 5, 8, 9)))
  }
}
