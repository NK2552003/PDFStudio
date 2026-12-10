package com.pdftools.core.pdf

/**
 * Result of parsing a user-supplied page range expression such as "1-3, 5, 8-".
 * Pages are 1-based inclusive.
 */
sealed interface PageRangeResult {
  data class Valid(
    val pages: List<Int>,
    val ranges: List<IntRange>,
  ) : PageRangeResult

  data class Invalid(
    val error: PageRangeError,
    val message: String,
  ) : PageRangeResult
}

enum class PageRangeError {
  EMPTY_INPUT,
  INVALID_PAGE_COUNT,
  INVALID_SYNTAX,
  OUT_OF_BOUNDS,
  EMPTY_RESULT,
}

/**
 * Pure Kotlin parser for page range expressions ("1-3,5,8-", "5-2", "-3", "all", "odd", "even").
 * Supports open-ended ranges, reversed ranges, duplicate handling, and strict bounds validation.
 */
object PageRangeParser {

  /**
   * Parses [expression] against a document with [pageCount] pages (1-based).
   *
   * @param expression User input string (e.g. "1-3, 5, 8-").
   * @param pageCount Total number of pages in the document (must be >= 1).
   * @param deduplicate If true, removes duplicate pages while preserving first-seen order.
   * @param allowReversed If true, a range like "5-2" expands to [5, 4, 3, 2]; if false, returns error.
   */
  fun parse(
    expression: String,
    pageCount: Int,
    deduplicate: Boolean = true,
    allowReversed: Boolean = true,
  ): PageRangeResult {
    if (pageCount <= 0) {
      return PageRangeResult.Invalid(
        error = PageRangeError.INVALID_PAGE_COUNT,
        message = "Document has no pages.",
      )
    }

    val trimmed = expression.trim()
    if (trimmed.isEmpty()) {
      return PageRangeResult.Invalid(
        error = PageRangeError.EMPTY_INPUT,
        message = "Enter at least one page or range (e.g. 1-3, 5, 8-).",
      )
    }

    // Convenience keywords
    when (trimmed.lowercase()) {
      "all", "*" -> {
        val all = (1..pageCount).toList()
        return PageRangeResult.Valid(pages = all, ranges = listOf(1..pageCount))
      }
      "odd" -> {
        val odd = (1..pageCount step 2).toList()
        return PageRangeResult.Valid(pages = odd, ranges = odd.map { it..it })
      }
      "even" -> {
        val even = (2..pageCount step 2).toList()
        return if (even.isEmpty()) {
          PageRangeResult.Invalid(
            error = PageRangeError.EMPTY_RESULT,
            message = "Document has no even pages.",
          )
        } else {
          PageRangeResult.Valid(pages = even, ranges = even.map { it..it })
        }
      }
    }

    val tokens = trimmed.split(",")
    val collected = mutableListOf<Int>()
    val ranges = mutableListOf<IntRange>()

    for (rawToken in tokens) {
      val token = rawToken.trim()
      if (token.isEmpty()) {
        return PageRangeResult.Invalid(
          error = PageRangeError.INVALID_SYNTAX,
          message = "Empty segment found near comma in \"$expression\".",
        )
      }

      if ('-' in token) {
        val parts = token.split("-")
        if (parts.size != 2) {
          return PageRangeResult.Invalid(
            error = PageRangeError.INVALID_SYNTAX,
            message = "Invalid range syntax: \"$token\".",
          )
        }
        val startStr = parts[0].trim()
        val endStr = parts[1].trim()

        if (startStr.isEmpty() && endStr.isEmpty()) {
          return PageRangeResult.Invalid(
            error = PageRangeError.INVALID_SYNTAX,
            message = "Range \"-\" must specify at least a start or end page.",
          )
        }

        val start =
          if (startStr.isEmpty()) {
            1
          } else {
            startStr.toIntOrNull()
              ?: return PageRangeResult.Invalid(
                error = PageRangeError.INVALID_SYNTAX,
                message = "Invalid start page \"$startStr\" in \"$token\".",
              )
          }

        val end =
          if (endStr.isEmpty()) {
            pageCount
          } else {
            endStr.toIntOrNull()
              ?: return PageRangeResult.Invalid(
                error = PageRangeError.INVALID_SYNTAX,
                message = "Invalid end page \"$endStr\" in \"$token\".",
              )
          }

        if (start < 1 || start > pageCount || end < 1 || end > pageCount) {
          return PageRangeResult.Invalid(
            error = PageRangeError.OUT_OF_BOUNDS,
            message = "Range \"$token\" is outside 1–$pageCount.",
          )
        }

        if (start <= end) {
          ranges.add(start..end)
          for (p in start..end) collected.add(p)
        } else {
          if (!allowReversed) {
            return PageRangeResult.Invalid(
              error = PageRangeError.INVALID_SYNTAX,
              message = "Reversed range \"$token\" is not allowed here.",
            )
          }
          ranges.add(end..start)
          for (p in start downTo end) collected.add(p)
        }
      } else {
        val single =
          token.toIntOrNull()
            ?: return PageRangeResult.Invalid(
              error = PageRangeError.INVALID_SYNTAX,
              message = "Invalid page number: \"$token\".",
            )
        if (single < 1 || single > pageCount) {
          return PageRangeResult.Invalid(
            error = PageRangeError.OUT_OF_BOUNDS,
            message = "Page $single is outside 1–$pageCount.",
          )
        }
        ranges.add(single..single)
        collected.add(single)
      }
    }

    val finalPages = if (deduplicate) collected.distinct() else collected
    if (finalPages.isEmpty()) {
      return PageRangeResult.Invalid(
        error = PageRangeError.EMPTY_RESULT,
        message = "No pages matched \"$expression\".",
      )
    }

    return PageRangeResult.Valid(pages = finalPages, ranges = ranges)
  }

  /**
   * Parses semicolon- or comma-separated split groups (e.g., "1-3; 4-6; 7-") into distinct page lists
   * for Split-by-ranges. If only commas are present, each comma-separated range/page becomes a group.
   */
  fun parseSplitGroups(expression: String, pageCount: Int): Result<List<List<Int>>> {
    if (pageCount <= 0) return Result.failure(IllegalArgumentException("Document has no pages."))
    val trimmed = expression.trim()
    if (trimmed.isEmpty()) {
      return Result.failure(IllegalArgumentException("Enter split ranges (e.g. 1-3, 4-6, 7-)."))
    }
    val separator = if (';' in trimmed) ';' else ','
    val segments = trimmed.split(separator).map { it.trim() }.filter { it.isNotEmpty() }
    if (segments.isEmpty()) {
      return Result.failure(IllegalArgumentException("Enter at least one range."))
    }
    val groups = mutableListOf<List<Int>>()
    for (segment in segments) {
      when (val parsed = parse(segment, pageCount, deduplicate = true, allowReversed = true)) {
        is PageRangeResult.Valid -> groups.add(parsed.pages)
        is PageRangeResult.Invalid -> return Result.failure(IllegalArgumentException(parsed.message))
      }
    }
    return Result.success(groups)
  }

  /** Formats a sorted set of 1-based page numbers into compact range notation (e.g., "1-3, 5, 8-10"). */
  fun formatCompact(pages: Collection<Int>): String {
    val sorted = pages.distinct().sorted()
    if (sorted.isEmpty()) return ""
    val parts = mutableListOf<String>()
    var runStart = sorted.first()
    var prev = runStart
    for (i in 1 until sorted.size) {
      val current = sorted[i]
      if (current == prev + 1) {
        prev = current
      } else {
        parts.add(if (runStart == prev) "$runStart" else "$runStart-$prev")
        runStart = current
        prev = current
      }
    }
    parts.add(if (runStart == prev) "$runStart" else "$runStart-$prev")
    return parts.joinToString(", ")
  }

  /**
   * Parses [expression] (or returns all pages if blank) as 0-based page indices, throwing
   * [IllegalArgumentException] on invalid syntax or out-of-bounds pages.
   */
  fun parseZeroBasedOrThrow(expression: String, pageCount: Int): List<Int> {
    if (expression.isBlank()) return (0 until pageCount).toList()
    return when (val res = parse(expression, pageCount)) {
      is PageRangeResult.Valid -> res.pages.map { it - 1 }
      is PageRangeResult.Invalid -> throw IllegalArgumentException(res.message)
    }
  }
}
