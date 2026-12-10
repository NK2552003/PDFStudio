package com.pdftools.core.invoice.engine

import java.math.BigDecimal
import java.math.RoundingMode

data class CurrencySpec(
  val code: String,
  val symbol: String,
  val fractionDigits: Int,
  val majorUnitName: String,
  val minorUnitName: String,
  val useIndianGrouping: Boolean = false,
)

/**
 * Pure BigDecimal money utilities with explicit per-currency scale and HALF_UP rounding.
 * Zero Double arithmetic anywhere.
 */
object MoneyMath {

  private val currencies: Map<String, CurrencySpec> = mapOf(
    "EUR" to CurrencySpec("EUR", "€", 2, "Euros", "Cents"),
    "USD" to CurrencySpec("USD", "$", 2, "Dollars", "Cents"),
    "INR" to CurrencySpec("INR", "₹", 2, "Rupees", "Paise", useIndianGrouping = true),
    "GBP" to CurrencySpec("GBP", "£", 2, "Pounds", "Pence"),
    "CHF" to CurrencySpec("CHF", "CHF ", 2, "Francs", "Rappen"),
    "JPY" to CurrencySpec("JPY", "¥", 0, "Yen", "Sen"),
    "KRW" to CurrencySpec("KRW", "₩", 0, "Won", "Jeon"),
    "KWD" to CurrencySpec("KWD", "KD ", 3, "Dinars", "Fils"),
    "BHD" to CurrencySpec("BHD", "BD ", 3, "Dinars", "Fils"),
    "OMR" to CurrencySpec("OMR", "OMR ", 3, "Rials", "Baisa"),
    "AED" to CurrencySpec("AED", "AED ", 2, "Dirhams", "Fils"),
    "CAD" to CurrencySpec("CAD", "CA$", 2, "Dollars", "Cents"),
    "AUD" to CurrencySpec("AUD", "A$", 2, "Dollars", "Cents"),
    "SGD" to CurrencySpec("SGD", "S$", 2, "Dollars", "Cents"),
  )

  fun specFor(currencyCode: String): CurrencySpec {
    val upper = currencyCode.trim().uppercase()
    return currencies[upper] ?: CurrencySpec(upper.ifBlank { "EUR" }, "$upper ", 2, upper.ifBlank { "Units" }, "Cents")
  }

  fun round(value: BigDecimal, currencyCode: String): BigDecimal {
    val scale = specFor(currencyCode).fractionDigits
    return value.setScale(scale, RoundingMode.HALF_UP)
  }

  fun parseBigDecimalSafe(raw: String, fallback: BigDecimal = BigDecimal.ZERO): BigDecimal {
    val clean = raw.trim().replace(",", "")
    if (clean.isEmpty()) return fallback
    return runCatching { BigDecimal(clean) }.getOrDefault(fallback)
  }

  fun formatAmount(
    amount: BigDecimal,
    currencyCode: String,
    useAsciiCodeInsteadOfSymbol: Boolean = false,
  ): String {
    val spec = specFor(currencyCode)
    val rounded = round(amount, spec.code)
    val isNegative = rounded < BigDecimal.ZERO
    val absStr = rounded.abs().toPlainString()
    val parts = absStr.split('.')
    val intPart = parts[0]
    val fracPart = parts.getOrNull(1)

    val grouped =
      if (spec.useIndianGrouping) groupIndian(intPart)
      else groupInternational(intPart)

    val numStr = if (spec.fractionDigits > 0 && fracPart != null) "$grouped.$fracPart" else grouped
    val prefix = if (useAsciiCodeInsteadOfSymbol) "${spec.code} " else spec.symbol
    return if (isNegative) "-$prefix$numStr" else "$prefix$numStr"
  }

  private fun groupInternational(digits: String): String {
    if (digits.length <= 3) return digits
    val sb = StringBuilder()
    var count = 0
    for (i in digits.length - 1 downTo 0) {
      if (count > 0 && count % 3 == 0) sb.append(',')
      sb.append(digits[i])
      count++
    }
    return sb.reverse().toString()
  }

  private fun groupIndian(digits: String): String {
    if (digits.length <= 3) return digits
    val last3 = digits.takeLast(3)
    val rest = digits.dropLast(3)
    val sb = StringBuilder()
    var count = 0
    for (i in rest.length - 1 downTo 0) {
      if (count > 0 && count % 2 == 0) sb.append(',')
      sb.append(rest[i])
      count++
    }
    return "${sb.reverse()},$last3"
  }
}

/**
 * Converts [BigDecimal] monetary totals into English words using Indian Lakh/Crore grouping
 * for INR and International Thousand/Million/Billion grouping for all other currencies.
 */
object AmountInWords {

  private val ones = arrayOf(
    "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
    "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen",
    "Seventeen", "Eighteen", "Nineteen",
  )
  private val tens = arrayOf(
    "", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety",
  )

  fun format(amount: BigDecimal, currencyCode: String): String {
    val spec = MoneyMath.specFor(currencyCode)
    val rounded = MoneyMath.round(amount.abs(), spec.code)
    val whole = rounded.toBigInteger().toLong()
    val scaleFactor = BigDecimal.TEN.pow(spec.fractionDigits)
    val minor = rounded.subtract(BigDecimal.valueOf(whole)).multiply(scaleFactor).toBigInteger().toLong()

    val majorWords =
      if (whole == 0L) "Zero"
      else if (spec.useIndianGrouping) convertIndian(whole)
      else convertInternational(whole)

    val prefix = if (amount < BigDecimal.ZERO) "Minus " else ""
    return if (minor > 0L && spec.fractionDigits > 0) {
      val minorWords = if (spec.useIndianGrouping) convertIndian(minor) else convertInternational(minor)
      "$prefix${spec.majorUnitName} $majorWords and $minorWords ${spec.minorUnitName} Only"
    } else {
      "$prefix${spec.majorUnitName} $majorWords Only"
    }
  }

  private fun convertUnder1000(n: Long): String {
    val num = n.toInt()
    if (num == 0) return ""
    val sb = StringBuilder()
    if (num >= 100) {
      sb.append(ones[num / 100]).append(" Hundred")
      if (num % 100 != 0) sb.append(" ")
    }
    val rem = num % 100
    if (rem > 0) {
      if (rem < 20) {
        sb.append(ones[rem])
      } else {
        sb.append(tens[rem / 10])
        if (rem % 10 != 0) sb.append("-").append(ones[rem % 10])
      }
    }
    return sb.toString()
  }

  private fun convertIndian(number: Long): String {
    var n = number
    val parts = mutableListOf<String>()
    val crore = n / 10_000_000L
    if (crore > 0) {
      parts += "${convertIndian(crore)} Crore"
      n %= 10_000_000L
    }
    val lakh = n / 100_000L
    if (lakh > 0) {
      parts += "${convertUnder1000(lakh)} Lakh"
      n %= 100_000L
    }
    val thousand = n / 1_000L
    if (thousand > 0) {
      parts += "${convertUnder1000(thousand)} Thousand"
      n %= 1_000L
    }
    if (n > 0) {
      parts += convertUnder1000(n)
    }
    return parts.joinToString(" ")
  }

  private fun convertInternational(number: Long): String {
    var n = number
    val parts = mutableListOf<String>()
    val scales = listOf(1_000_000_000_000L to "Trillion", 1_000_000_000L to "Billion", 1_000_000L to "Million", 1_000L to "Thousand")
    for ((div, label) in scales) {
      val q = n / div
      if (q > 0) {
        parts += "${convertUnder1000(q)} $label"
        n %= div
      }
    }
    if (n > 0) parts += convertUnder1000(n)
    return parts.joinToString(" ")
  }
}
