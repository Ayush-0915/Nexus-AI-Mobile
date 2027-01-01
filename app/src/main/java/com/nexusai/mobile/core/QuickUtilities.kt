package com.nexusai.mobile.core

import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Instant offline utilities (no AI call, no network, < 5 ms):
 * - Exact arithmetic ("what is 128 * 45 + 90")
 * - Unit conversions ("15 km in miles", "convert 72 f to c", "2.5 gb to mb")
 * - World clock ("time in tokyo", "time in london")
 */
object QuickUtilities {

    private val unitFactors = mapOf(
        // Distance -> meters
        "m" to ("len" to 1.0), "meter" to ("len" to 1.0), "meters" to ("len" to 1.0),
        "km" to ("len" to 1000.0), "kilometer" to ("len" to 1000.0), "kilometers" to ("len" to 1000.0),
        "cm" to ("len" to 0.01), "mm" to ("len" to 0.001),
        "mi" to ("len" to 1609.344), "mile" to ("len" to 1609.344), "miles" to ("len" to 1609.344),
        "ft" to ("len" to 0.3048), "foot" to ("len" to 0.3048), "feet" to ("len" to 0.3048),
        "in" to ("len" to 0.0254), "inch" to ("len" to 0.0254), "inches" to ("len" to 0.0254),
        // Weight -> grams
        "g" to ("mass" to 1.0), "gram" to ("mass" to 1.0), "grams" to ("mass" to 1.0),
        "kg" to ("mass" to 1000.0), "kilogram" to ("mass" to 1000.0), "kilograms" to ("mass" to 1000.0),
        "lb" to ("mass" to 453.59237), "lbs" to ("mass" to 453.59237), "pound" to ("mass" to 453.59237), "pounds" to ("mass" to 453.59237),
        "oz" to ("mass" to 28.349523125),
        // Data -> bytes (binary-friendly decimal/1024? matches common OS 1024 for GB/MB)
        "b" to ("data" to 1.0), "kb" to ("data" to 1024.0),
        "mb" to ("data" to 1024.0 * 1024.0), "gb" to ("data" to 1024.0 * 1024.0 * 1024.0),
        "tb" to ("data" to 1024.0 * 1024.0 * 1024.0 * 1024.0)
    )

    private val cities = mapOf(
        "tokyo" to ("Tokyo" to "Asia/Tokyo"),
        "london" to ("London" to "Europe/London"),
        "new york" to ("New York" to "America/New_York"),
        "nyc" to ("New York" to "America/New_York"),
        "san francisco" to ("San Francisco" to "America/Los_Angeles"),
        "sf" to ("San Francisco" to "America/Los_Angeles"),
        "dubai" to ("Dubai" to "Asia/Dubai"),
        "singapore" to ("Singapore" to "Asia/Singapore"),
        "paris" to ("Paris" to "Europe/Paris"),
        "berlin" to ("Berlin" to "Europe/Berlin"),
        "india" to ("India (IST)" to "Asia/Kolkata"),
        "delhi" to ("New Delhi" to "Asia/Kolkata"),
        "mumbai" to ("Mumbai" to "Asia/Kolkata"),
        "sydney" to ("Sydney" to "Australia/Sydney"),
        "utc" to ("UTC" to "UTC")
    )

    fun tryAnswer(raw: String): String? {
        val text = raw.trim().lowercase(Locale.US).removeSuffix("?").removeSuffix("।").trim()
        if (text.isEmpty()) return null

        tryIndianTimeOrDate(raw, text)?.let { return it }
        tryWorldClock(text)?.let { return it }
        tryUnitConversion(text)?.let { return it }
        tryMath(text)?.let { return it }
        return null
    }

    private fun tryIndianTimeOrDate(original: String, text: String): String? {
        val hasDevanagari = original.any { it.code in 0x0900..0x097F }
        val istZone = ZoneId.of("Asia/Kolkata")
        val now = ZonedDateTime.now(istZone)

        val timeRegex = Regex(
            "\\b(what(?:'s| is)?\\s*(?:the\\s*)?(?:current\\s*)?time|time\\s*(?:now|please|right now|kya|batao|bataye|hua|hai)|kya\\s*time|abhi\\s*time|kitne\\s*baje|samay\\s*(?:batao|kya|hua)|current\\s*time|indian\\s*time|ist\\s*time)\\b"
        )
        val hindiTime = original.contains("समय") || original.contains("टाइम") || original.contains("कितने बजे") || original.contains("बजे हैं")
        val onlyTime = text == "time" || text == "samay" || timeRegex.containsMatchIn(text) || hindiTime
        // Avoid hijacking "time in tokyo"
        if (onlyTime && !text.contains("time in ")) {
            val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
            val t = now.format(timeFmt)
            return if (hasDevanagari) {
                "अभी $t IST हो रहे हैं।"
            } else {
                "It is $t IST right now."
            }
        }

        val dateRegex = Regex(
            "\\b(what(?:'s| is)?\\s*(?:today(?:'s)?|the)\\s*date|date\\s*today|today(?:'s)?\\s*date|what\\s*day\\s*is\\s*it|aaj\\s*ki\\s*(?:date|tarikh)|aaj\\s*kaun\\s*sa\\s*din)\\b"
        )
        val hindiDate = original.contains("तारीख") || original.contains("कौन सा दिन") || original.contains("आज की डेट")
        if (dateRegex.containsMatchIn(text) || hindiDate) {
            val dateFmt = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.US)
            val d = now.format(dateFmt)
            return if (hasDevanagari) "आज $d (IST) है।" else "Today is $d (IST)."
        }
        return null
    }

    private fun tryWorldClock(text: String): String? {
        val m = Regex("^(?:what(?:'s| is) the )?(?:current )?time in ([a-z ]+)$").find(text)
            ?: return null
        val key = m.groupValues[1].trim()
        val (label, zone) = cities[key] ?: return null
        val now = ZonedDateTime.now(ZoneId.of(zone))
        val fmt = DateTimeFormatter.ofPattern("h:mm a, EEEE", Locale.US)
        return "It is ${now.format(fmt)} in $label."
    }

    private fun tryUnitConversion(text: String): String? {
        val m = Regex("^(?:convert )?(-?\\d+(?:\\.\\d+)?)\\s*([a-z°]+)\\s+(?:to|in|into)\\s+([a-z°]+)$")
            .find(text) ?: return null
        val value = m.groupValues[1].toDoubleOrNull() ?: return null
        val from = m.groupValues[2].trim('°')
        val to = m.groupValues[3].trim('°')

        // Temperature
        val tempResult: Double? = when (from to to) {
            "c" to "f", "celsius" to "fahrenheit", "c" to "fahrenheit", "celsius" to "f" -> value * 9.0 / 5.0 + 32.0
            "f" to "c", "fahrenheit" to "celsius", "f" to "celsius", "fahrenheit" to "c" -> (value - 32.0) * 5.0 / 9.0
            "c" to "k", "celsius" to "kelvin" -> value + 273.15
            "k" to "c", "kelvin" to "celsius" -> value - 273.15
            else -> null
        }
        if (tempResult != null) {
            return "${fmt(value)} ${from.uppercase(Locale.US)} = ${fmt(tempResult)} ${to.uppercase(Locale.US)}."
        }

        val (fromKind, fromFactor) = unitFactors[from] ?: return null
        val (toKind, toFactor) = unitFactors[to] ?: return null
        if (fromKind != toKind) return null
        val result = value * fromFactor / toFactor
        return "${fmt(value)} $from = ${fmt(result)} $to."
    }

    private fun tryMath(text: String): String? {
        val cleaned = text
            .removePrefix("calculate ")
            .removePrefix("what is ")
            .removePrefix("what's ")
            .replace("x", "*")
            .replace("×", "*")
            .replace("÷", "/")
            .trim()
        if (!cleaned.matches(Regex("[0-9+\\-*/().\\s]+"))) return null
        if (!cleaned.any { it in "+-*/" }) return null
        return runCatching {
            val v = ExprParser(cleaned).parse()
            if (v.isFinite()) "${fmt(v)}" else null
        }.getOrNull()
    }

    private fun fmt(v: Double): String {
        val rounded = if (abs(v - v.toLong().toDouble()) < 1e-9) {
            v.toLong().toString()
        } else {
            String.format(Locale.US, "%.4f", v).trimEnd('0').trimEnd('.')
        }
        return rounded
    }

    private class ExprParser(private val s: String) {
        private var pos = 0

        fun parse(): Double {
            val v = parseAddSub()
            skipWs()
            if (pos != s.length) error("Unexpected character")
            return v
        }

        private fun parseAddSub(): Double {
            var left = parseMulDiv()
            while (true) {
                skipWs()
                left = when {
                    match('+') -> left + parseMulDiv()
                    match('-') -> left - parseMulDiv()
                    else -> return left
                }
            }
        }

        private fun parseMulDiv(): Double {
            var left = parseUnary()
            while (true) {
                skipWs()
                left = when {
                    match('*') -> left * parseUnary()
                    match('/') -> left / parseUnary()
                    else -> return left
                }
            }
        }

        private fun parseUnary(): Double {
            skipWs()
            return when {
                match('+') -> parseUnary()
                match('-') -> -parseUnary()
                match('(') -> {
                    val inner = parseAddSub()
                    skipWs()
                    require(match(')')) { "Missing ')'" }
                    inner
                }
                else -> parseNumber()
            }
        }

        private fun parseNumber(): Double {
            skipWs()
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            require(pos > start) { "Expected number" }
            return s.substring(start, pos).toDouble()
        }

        private fun match(c: Char): Boolean {
            if (pos < s.length && s[pos] == c) {
                pos++
                return true
            }
            return false
        }

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }
    }
}
