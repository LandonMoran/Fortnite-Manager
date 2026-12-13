/**
 * Small helpers that behave like the Python built-ins the table modules use.
 *
 * Python's `str()` of a float, `round()`, `format(value, 'g')` and `format(value, '.4f')` all
 * round and print differently from Kotlin's defaults, and the tables the app shows depend on
 * those exact strings. The tests compare them with the Python module's own output.
 */
package com.fortnitecloud.settings

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** The Python modules raise `ValueError` for a value they cannot accept; the app shows the text. */
class SettingsValueError(message: String) : Exception(message)

/** Python `str(value)`. */
internal fun pyStr(value: Any?): String = when (value) {
    null -> "None"
    is String -> value
    is FStr -> value.text
    is Boolean -> if (value) "True" else "False"
    is Long -> value.toString()
    is Int -> value.toString()
    is ULong -> value.toString()
    is Double -> pyRepr(value)
    is Float -> pyRepr(value.toDouble())
    else -> value.toString()
}

/** Python truthiness: an empty string, 0 and None are false. */
internal fun pyTruthy(value: Any?): Boolean = when (value) {
    null -> false
    is Boolean -> value
    is String -> value.isNotEmpty()
    is FStr -> value.text.isNotEmpty()
    is Long -> value != 0L
    is Int -> value != 0
    is ULong -> value != 0UL
    is Double -> value != 0.0
    is Float -> value != 0.0f
    else -> true
}

/**
 * A number read from a settings value, or null when the value is not a number.
 *
 * Python's table modules check `isinstance(value, (int, float))` before they use a value as a
 * number. A value of another type is not a number: the row readers show its raw text instead of
 * throwing, so one odd entry cannot take a whole tab away.
 */
internal fun pyNumber(value: Any?): Number? = when (value) {
    is Number -> value
    is String -> pyFloat(value.trim())
    else -> null
}

/** Python `float(text)`, or null when Python would raise ValueError. */
internal fun pyFloat(text: String): Double? = when (text.lowercase()) {
    "inf", "+inf", "infinity", "+infinity" -> Double.POSITIVE_INFINITY
    "-inf", "-infinity" -> Double.NEGATIVE_INFINITY
    "nan", "+nan", "-nan" -> Double.NaN
    else -> text.toDoubleOrNull()
}

/** Python `round(value, digits)`. */
internal fun pyRound(value: Double, digits: Int): Double =
    if (!value.isFinite()) value else BigDecimal(value).setScale(digits, RoundingMode.HALF_EVEN).toDouble()

/** Python `int(round(value))`. */
internal fun pyRoundInt(value: Double): Long =
    if (!value.isFinite()) value.toLong() else BigDecimal(value).setScale(0, RoundingMode.HALF_EVEN).toLong()

/** Python `format(value, '.<digits>f')`, with the exact binary value rounded half to even. */
internal fun pyFixed(value: Double, digits: Int): String =
    if (!value.isFinite()) pyRepr(value)
    else BigDecimal(value).setScale(digits, RoundingMode.HALF_EVEN).toPlainString()

/**
 * Python `format(value, 'g')` with the default 6 significant digits: strip trailing zeros, and
 * use exponent form only when the exponent is below -4 or 6 or more.
 */
internal fun pyG(value: Double): String {
    if (value.isNaN()) return "nan"
    if (value.isInfinite()) return if (value > 0) "inf" else "-inf"
    if (value == 0.0) return if (1.0 / value < 0) "-0" else "0"
    val rounded = BigDecimal(value).round(MathContext(6, RoundingMode.HALF_EVEN)).stripTrailingZeros()
    val sign = if (rounded.signum() < 0) "-" else ""
    val digits = rounded.unscaledValue().abs().toString()
    val exponent = digits.length - rounded.scale() - 1
    return sign + if (exponent < -4 || exponent >= 6) {
        val head = digits.take(1) + (if (digits.length > 1) "." + digits.drop(1) else "")
        head + "e" + (if (exponent < 0) "-" else "+") + java.lang.String.format(java.util.Locale.ROOT, "%02d", Math.abs(exponent))
    } else {
        val point = exponent + 1
        when {
            point <= 0 -> "0." + "0".repeat(-point) + digits
            point >= digits.length -> digits + "0".repeat(point - digits.length)
            else -> digits.take(point) + "." + digits.drop(point)
        }
    }
}

/** Python `repr(value)` for a float: shortest round-trip text, in Python's notation. */
internal fun pyRepr(value: Double): String {
    if (value.isNaN()) return "nan"
    if (value.isInfinite()) return if (value > 0) "inf" else "-inf"
    if (value == 0.0) return if (1.0 / value < 0) "-0.0" else "0.0"
    val text = value.toString()
    val negative = text.startsWith("-")
    val body = if (negative) text.substring(1) else text
    val eIndex = body.indexOfFirst { it == 'E' || it == 'e' }
    val mantissa = if (eIndex >= 0) body.substring(0, eIndex) else body
    val exponentPart = if (eIndex >= 0) body.substring(eIndex + 1).toInt() else 0
    val dot = mantissa.indexOf('.')
    var digits = if (dot >= 0) mantissa.replace(".", "") else mantissa
    var exponent = exponentPart + (if (dot >= 0) dot - 1 else mantissa.length - 1)
    val withoutZeros = digits.trimStart('0')
    if (withoutZeros.isEmpty()) return if (negative) "-0.0" else "0.0"
    exponent -= digits.length - withoutZeros.length
    digits = withoutZeros.trimEnd('0').ifEmpty { "0" }
    val sign = if (negative) "-" else ""
    return sign + if (exponent < -4 || exponent >= 16) {
        val head = digits.take(1) + (if (digits.length > 1) "." + digits.drop(1) else "")
        val exp = Math.abs(exponent)
        val expText = if (exp < 10) "0$exp" else exp.toString()
        head + "e" + (if (exponent < 0) "-" else "+") + expText
    } else {
        val point = exponent + 1
        when {
            point <= 0 -> "0." + "0".repeat(-point) + digits
            point >= digits.length -> digits + "0".repeat(point - digits.length) + ".0"
            else -> digits.take(point) + "." + digits.drop(point)
        }
    }
}
