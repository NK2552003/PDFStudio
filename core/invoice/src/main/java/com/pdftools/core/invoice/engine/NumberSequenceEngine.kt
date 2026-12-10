package com.pdftools.core.invoice.engine

import kotlinx.serialization.Serializable

@Serializable
enum class SequenceResetPolicy {
  YEARLY,
  NEVER,
}

@Serializable
data class SequenceCounterState(
  val seriesKey: String,
  val pattern: String = "INV-{YYYY}-{NNNN}",
  val resetPolicy: SequenceResetPolicy = SequenceResetPolicy.YEARLY,
  val lastResetYear: Int = 2026,
  val currentNumber: Int = 0,
)

/**
 * Deterministic invoice numbering engine supporting tokens:
 * `{YYYY}`, `{YY}`, `{MM}`, `{NNNN}`, `{NNN}`, `{N}`, and yearly or never reset policies.
 */
object NumberSequenceEngine {

  fun nextNumber(
    state: SequenceCounterState,
    currentYear: Int,
    currentMonth: Int = 1,
  ): Pair<String, SequenceCounterState> {
    val shouldReset = state.resetPolicy == SequenceResetPolicy.YEARLY && currentYear != state.lastResetYear
    val nextCounter = if (shouldReset) 1 else state.currentNumber + 1
    val updatedState = state.copy(
      lastResetYear = if (shouldReset) currentYear else state.lastResetYear,
      currentNumber = nextCounter,
    )
    val formatted = formatPattern(state.pattern, nextCounter, currentYear, currentMonth)
    return formatted to updatedState
  }

  fun formatPattern(pattern: String, counter: Int, year: Int, month: Int): String {
    val yy = "%02d".format(year % 100)
    val yyyy = "%04d".format(year)
    val mm = "%02d".format(month.coerceIn(1, 12))
    val base = pattern
      .replace("{YYYY}", yyyy)
      .replace("{YY}", yy)
      .replace("{MM}", mm)

    return Regex("""\{(N+)\}""").replace(base) { match ->
      val width = match.groupValues[1].length
      counter.toString().padStart(width, '0')
    }
  }
}
