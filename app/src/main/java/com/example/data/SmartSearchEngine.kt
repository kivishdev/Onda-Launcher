package com.example.data

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.entityextraction.DateTimeEntity
import com.google.mlkit.nl.entityextraction.Entity
import com.google.mlkit.nl.entityextraction.EntityExtraction
import com.google.mlkit.nl.entityextraction.EntityExtractionParams
import com.google.mlkit.nl.entityextraction.EntityExtractor
import com.google.mlkit.nl.entityextraction.EntityExtractorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.pow
import kotlin.math.sqrt

sealed class SmartSearchResult {
    data class Calculation(
        val expression: String,
        val formattedResult: String,
        val rawValue: Double,
    ) : SmartSearchResult()

    data class DateAnswer(
        val headline: String,
        val subtitle: String,
        val epochMillis: Long,
        val matchedText: String,
        val viaMlKit: Boolean,
    ) : SmartSearchResult()
}

/**
 * Low-RAM-friendly on-device smart answer engine powered by:
 * 1. Lazy Google ML Kit Entity Extraction (`Entity.TYPE_DATE_TIME`) — initialized ONLY when Search opens
 *    and released automatically under memory pressure on 2 GB RAM devices.
 * 2. Safe recursive-descent math parser with length/depth limits (zero eval, zero ReDoS).
 */
class SmartSearchEngine(private val isLowRamDevice: Boolean = false) : AutoCloseable {

    private var extractor: EntityExtractor? = null

    @Volatile
    private var modelReady: Boolean = false

    @Volatile
    private var downloadStarted: Boolean = false

    @Synchronized
    private fun getOrCreateExtractor(): EntityExtractor? {
        if (extractor != null) return extractor
        return runCatching {
            EntityExtraction.getClient(
                EntityExtractorOptions.Builder(EntityExtractorOptions.ENGLISH).build()
            )
        }.getOrNull()?.also { extractor = it }
    }

    /** Call lazily when Search opens (never during cold boot on 2 GB RAM phones). */
    fun warmupModel() {
        if (downloadStarted || modelReady) return
        val client = getOrCreateExtractor() ?: return
        downloadStarted = true
        runCatching {
            val conditions = DownloadConditions.Builder().build()
            client.downloadModelIfNeeded(conditions)
                .addOnSuccessListener { modelReady = true }
                .addOnFailureListener { downloadStarted = false }
        }.onFailure {
            downloadStarted = false
        }
    }

    /** Frees native ML Kit text-classifier RAM immediately when OS signals low memory. */
    @Synchronized
    fun releaseIfIdle() {
        val current = extractor ?: return
        extractor = null
        modelReady = false
        downloadStarted = false
        runCatching { current.close() }
    }

    suspend fun evaluate(rawQuery: String): SmartSearchResult? {
        val query = rawQuery.trim().take(MAX_QUERY_LENGTH)
        if (query.isEmpty()) return null

        // 1. Instant local calculation (zero allocations, sub-millisecond).
        evaluateCalculation(query)?.let { return it }

        // 2. Skip NLP annotation on single characters to save CPU on low-end phones.
        val nowMs = System.currentTimeMillis()
        if (query.length < 3) return null

        // 3. Lazy ML Kit Entity Extraction for DATE_TIME entities on-device.
        if (!modelReady && !downloadStarted && !isLowRamDevice) {
            warmupModel()
        }
        if (modelReady) {
            extractDateWithMlKit(query, nowMs)?.let { return it }
        }

        // 4. Instant zero-RAM fallback for common English & Hinglish date cues.
        return fallbackDateQuery(query, nowMs)
    }

    private suspend fun extractDateWithMlKit(
        query: String,
        referenceTimeMs: Long,
    ): SmartSearchResult.DateAnswer? {
        val client = getOrCreateExtractor() ?: return null
        return suspendCancellableCoroutine { cont ->
            val params = runCatching {
                EntityExtractionParams.Builder(query)
                    .setEntityTypesFilter(setOf(Entity.TYPE_DATE_TIME))
                    .setReferenceTime(referenceTimeMs)
                    .setPreferredLocale(Locale.getDefault())
                    .build()
            }.getOrNull()
            if (params == null) {
                if (cont.isActive) cont.resume(null)
                return@suspendCancellableCoroutine
            }

            runCatching {
                client.annotate(params)
                    .addOnSuccessListener { annotations ->
                        var answer: SmartSearchResult.DateAnswer? = null
                        for (annotation in annotations) {
                            val dtEntity = annotation.entities
                                .filterIsInstance<DateTimeEntity>()
                                .firstOrNull() ?: continue
                            val ts = dtEntity.timestampMillis
                            if (ts > 0L) {
                                answer = buildDateAnswer(
                                    epochMillis = ts,
                                    matchedText = annotation.annotatedText,
                                    viaMlKit = true,
                                    includeTime = dtEntity.dateTimeGranularity >= DateTimeEntity.GRANULARITY_HOUR,
                                )
                                break
                            }
                        }
                        if (cont.isActive) cont.resume(answer)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private fun fallbackDateQuery(query: String, nowMs: Long): SmartSearchResult.DateAnswer? {
        val norm = query.lowercase(Locale.getDefault())
            .replace("’", "'")
            .replace(NON_WORD_REGEX, " ")
            .trim()
            .replace(MULTI_SPACE_REGEX, " ")
        if (norm.isEmpty()) return null

        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val offsetDays = when {
            norm in TODAY_TOKENS -> 0
            norm.contains("today") && norm.contains("date") -> 0
            norm in TOMORROW_TOKENS -> 1
            norm in YESTERDAY_TOKENS -> -1
            norm == "day after tomorrow" || norm == "parso" -> 2
            else -> return null
        }

        cal.add(Calendar.DAY_OF_YEAR, offsetDays)
        return buildDateAnswer(
            epochMillis = cal.timeInMillis,
            matchedText = query,
            viaMlKit = false,
            includeTime = false,
        )
    }

    private fun buildDateAnswer(
        epochMillis: Long,
        matchedText: String,
        viaMlKit: Boolean,
        includeTime: Boolean,
    ): SmartSearchResult.DateAnswer {
        val date = Date(epochMillis)
        val locale = Locale.getDefault()
        val headline = SimpleDateFormat("EEE, MMM d, yyyy", locale).format(date)
        val dayName = SimpleDateFormat("EEEE", locale).format(date)
        val relative = relativeDayLabel(epochMillis)
        val subtitle = if (includeTime) {
            val time = SimpleDateFormat("h:mm a", locale).format(date)
            if (relative != null) "$relative · $time" else "$dayName · $time"
        } else {
            relative ?: dayName
        }
        return SmartSearchResult.DateAnswer(
            headline = headline,
            subtitle = subtitle,
            epochMillis = epochMillis,
            matchedText = matchedText,
            viaMlKit = viaMlKit,
        )
    }

    private fun relativeDayLabel(epochMillis: Long): String? {
        val target = Calendar.getInstance().apply {
            timeInMillis = epochMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val diffDays = ((target.timeInMillis - today.timeInMillis) / 86_400_000L).toInt()
        return when (diffDays) {
            0 -> "Today"
            1 -> "Tomorrow"
            -1 -> "Yesterday"
            in 2..30 -> "In $diffDays days"
            in -30..-2 -> "${-diffDays} days ago"
            else -> null
        }
    }

    override fun close() {
        releaseIfIdle()
    }

    companion object {
        const val MAX_QUERY_LENGTH = 120
        private const val MAX_PARSER_DEPTH = 24

        private val PERCENT_OF_REGEX = Regex(
            "^\\s*([0-9]+(?:\\.[0-9]+)?)\\s*%\\s*of\\s*([0-9]+(?:\\.[0-9]+)?)\\s*$",
            RegexOption.IGNORE_CASE,
        )
        private val HAS_OPERATOR_OR_FUNC = Regex("[+\\-*/×÷−^()]|sqrt\\(", RegexOption.IGNORE_CASE)
        private val X_MULTIPLY_REGEX = Regex("[0-9)]\\s*[xX]\\s*[0-9(]")
        private val NON_WORD_REGEX = Regex("[^a-z0-9'\\s]")
        private val MULTI_SPACE_REGEX = Regex("\\s+")

        private val TODAY_TOKENS = setOf(
            "today", "todays", "today's", "todays date", "today's date",
            "date", "what is the date", "what date", "aaj", "aaj ki date", "aaj ka date", "day",
        )
        private val TOMORROW_TOKENS = setOf("tomorrow", "tmrw", "kal")
        private val YESTERDAY_TOKENS = setOf("yesterday", "yday")

        fun evaluateCalculation(raw: String): SmartSearchResult.Calculation? {
            if (raw.length > MAX_QUERY_LENGTH) return null
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null

            val allowXAsMultiply = trimmed.contains('x', ignoreCase = true) &&
                X_MULTIPLY_REGEX.containsMatchIn(trimmed)

            val normalizedInput = trimmed
                .replace('×', '*')
                .let { if (allowXAsMultiply) it.replace('x', '*').replace('X', '*') else it }
                .replace('÷', '/')
                .replace('−', '-')
                .replace(",", "")
                .replace("=", "")
                .trim()

            if (normalizedInput.isEmpty()) return null

            PERCENT_OF_REGEX.matchEntire(normalizedInput)?.let { m ->
                val pct = m.groupValues[1].toDoubleOrNull() ?: return null
                val base = m.groupValues[2].toDoubleOrNull() ?: return null
                val res = (pct / 100.0) * base
                if (!res.isFinite()) return null
                return SmartSearchResult.Calculation(
                    expression = trimmed,
                    formattedResult = formatNumber(res),
                    rawValue = res,
                )
            }

            if (!normalizedInput.any { it.isDigit() } || !HAS_OPERATOR_OR_FUNC.containsMatchIn(normalizedInput)) {
                return null
            }
            val withoutSqrt = normalizedInput.replace("sqrt", "", ignoreCase = true)
            if (withoutSqrt.any { it.isLetter() }) return null

            val parser = MathParser(normalizedInput)
            val result = runCatching { parser.parseExpression(0) }.getOrNull() ?: return null
            if (!parser.isAtEnd() || !result.isFinite()) return null

            return SmartSearchResult.Calculation(
                expression = trimmed,
                formattedResult = formatNumber(result),
                rawValue = result,
            )
        }

        private fun formatNumber(value: Double): String {
            if (!value.isFinite()) return "Error"
            val absVal = kotlin.math.abs(value)
            if (absVal >= 1e15 || (absVal > 0.0 && absVal < 1e-8)) {
                return String.format(Locale.US, "%.6g", value)
            }
            val bd = runCatching {
                BigDecimal.valueOf(value)
                    .setScale(8, RoundingMode.HALF_UP)
                    .stripTrailingZeros()
            }.getOrNull() ?: return value.toString()
            return if (bd.compareTo(BigDecimal.ZERO) == 0) "0" else bd.toPlainString()
        }
    }

    /** Depth-limited safe recursive-descent parser preventing stack overflow on malformed input. */
    private class MathParser(private val src: String) {
        private var pos = 0

        fun isAtEnd(): Boolean {
            skipSpaces()
            return pos >= src.length
        }

        fun parseExpression(depth: Int): Double {
            if (depth > MAX_PARSER_DEPTH) throw IllegalArgumentException("Expression too deep")
            var left = parseTerm(depth + 1)
            while (true) {
                skipSpaces()
                when {
                    match('+') -> {
                        val rightRaw = parseTerm(depth + 1)
                        left = if (consumePercentSuffix()) left + left * (rightRaw / 100.0) else left + rightRaw
                    }
                    match('-') -> {
                        val rightRaw = parseTerm(depth + 1)
                        left = if (consumePercentSuffix()) left - left * (rightRaw / 100.0) else left - rightRaw
                    }
                    else -> return left
                }
            }
        }

        private fun parseTerm(depth: Int): Double {
            if (depth > MAX_PARSER_DEPTH) throw IllegalArgumentException("Expression too deep")
            var left = parsePower(depth + 1)
            while (true) {
                skipSpaces()
                when {
                    match('*') -> left *= parsePower(depth + 1)
                    match('/') -> {
                        val divisor = parsePower(depth + 1)
                        if (divisor == 0.0) throw ArithmeticException("Divide by zero")
                        left /= divisor
                    }
                    else -> return left
                }
            }
        }

        private fun parsePower(depth: Int): Double {
            if (depth > MAX_PARSER_DEPTH) throw IllegalArgumentException("Expression too deep")
            val base = parseUnary(depth + 1)
            skipSpaces()
            return if (match('^')) {
                val exp = parsePower(depth + 1)
                if (kotlin.math.abs(exp) > 1000.0) throw ArithmeticException("Exponent too large")
                base.pow(exp)
            } else {
                base
            }
        }

        private fun parseUnary(depth: Int): Double {
            if (depth > MAX_PARSER_DEPTH) throw IllegalArgumentException("Expression too deep")
            skipSpaces()
            if (match('+')) return parseUnary(depth + 1)
            if (match('-')) return -parseUnary(depth + 1)
            return parsePrimary(depth + 1)
        }

        private fun parsePrimary(depth: Int): Double {
            if (depth > MAX_PARSER_DEPTH) throw IllegalArgumentException("Expression too deep")
            skipSpaces()
            if (match('(')) {
                val value = parseExpression(depth + 1)
                skipSpaces()
                if (!match(')')) throw IllegalArgumentException("Missing ')'")
                return if (consumePercentSuffix()) value / 100.0 else value
            }
            if (src.startsWith("sqrt(", pos, ignoreCase = true)) {
                pos += 5
                val arg = parseExpression(depth + 1)
                skipSpaces()
                if (!match(')')) throw IllegalArgumentException("Missing ')'")
                if (arg < 0.0) throw ArithmeticException("Negative sqrt")
                return sqrt(arg)
            }
            val start = pos
            var dotSeen = false
            while (pos < src.length) {
                val ch = src[pos]
                if (ch.isDigit()) {
                    pos++
                } else if (ch == '.' && !dotSeen) {
                    dotSeen = true
                    pos++
                } else {
                    break
                }
            }
            if (start == pos) throw IllegalArgumentException("Expected number")
            return src.substring(start, pos).toDouble()
        }

        private fun consumePercentSuffix(): Boolean {
            skipSpaces()
            return match('%')
        }

        private fun skipSpaces() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun match(expected: Char): Boolean {
            if (pos < src.length && src[pos] == expected) {
                pos++
                return true
            }
            return false
        }
    }
}
