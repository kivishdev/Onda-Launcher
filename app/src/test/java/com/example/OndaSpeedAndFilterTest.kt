package com.example

import com.example.data.OndaMediaListenerService
import com.example.data.WebSuggestHelper
import com.example.model.AppNotificationPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import kotlin.system.measureNanoTime

/**
 * Pure JVM correctness + micro-benchmark suite for Onda's hot-path Kotlin logic:
 * notification sanitization, OTP/banking masking, ConcurrentHashMap latest-map coalescing,
 * and WebSuggestHelper query normalization.
 */
class OndaSpeedAndFilterTest {

    @Test
    fun sensitiveAlertsAreMaskedAndNormalMessagesPassThrough() {
        assertTrue(OndaMediaListenerService.isSensitiveContent("Bank Alert", "Your OTP is 482910"))
        assertTrue(OndaMediaListenerService.isSensitiveContent("HDFC", "Rs 500 debited from A/C 1234"))
        assertTrue(OndaMediaListenerService.isSensitiveContent("Auth", "Your 2FA login code"))
        assertTrue(OndaMediaListenerService.isSensitiveContent("Pay", "UPI payment received"))

        assertFalse(OndaMediaListenerService.isSensitiveContent("Alex", "Hey are we meeting at 5?"))
        assertFalse(OndaMediaListenerService.isSensitiveContent("Photos", "Check out this laptop spot"))
    }

    @Test
    fun sanitizationStripsControlAndBidiChars() {
        val raw = "Hello\u202E\n\tWorld\u0007   Test"
        assertEquals("Hello World Test", OndaMediaListenerService.sanitizeNotificationText(raw, 80))
        assertEquals("weather today", WebSuggestHelper.normalizeQuery("  weather\t\n  today  "))
    }

    @Test
    fun kotlinHotPathBenchmarks() {
        val sanitizeSamples = listOf(
            "Alice" to "Hey, reaching home in 10 minutes!",
            "Bank" to "Your OTP for login is 913022",
            "Team" to "PR merged\nbuild green\u202E on main",
            "News" to "Breaking update from tech summit today",
        )
        val queries = listOf(
            "  best   android launcher  ",
            "weather tomorrow mumbai",
            "how to fix\tgradle\nbuild",
            "125 * 8",
        )
        val map = ConcurrentHashMap<String, AppNotificationPreview>(64)

        // JVM warmup
        repeat(2_000) { i ->
            val (t, b) = sanitizeSamples[i % sanitizeSamples.size]
            val ct = OndaMediaListenerService.sanitizeNotificationText(t, 48)
            val cb = OndaMediaListenerService.sanitizeNotificationText(b, 80)
            OndaMediaListenerService.isSensitiveContent(ct, cb)
            WebSuggestHelper.normalizeQuery(queries[i % queries.size])
        }

        val iterations = 10_000
        val notifPipelineNs = measureNanoTime {
            repeat(iterations) { i ->
                val (t, b) = sanitizeSamples[i % sanitizeSamples.size]
                val ct = OndaMediaListenerService.sanitizeNotificationText(t, 48)
                val cb = OndaMediaListenerService.sanitizeNotificationText(b, 80)
                val sensitive = OndaMediaListenerService.isSensitiveContent(ct, cb)
                val pkg = "com.example.app${i % 40}"
                map[pkg] = AppNotificationPreview(
                    packageName = pkg,
                    title = if (sensitive) "Sensitive alert" else ct,
                    text = if (sensitive) "Content hidden for privacy" else cb,
                    count = (i % 5) + 1,
                    latestWhenMs = i.toLong(),
                )
            }
        }

        val queryNormNs = measureNanoTime {
            repeat(iterations) { i ->
                WebSuggestHelper.normalizeQuery(queries[i % queries.size])
            }
        }

        // Simulate 250-app visibility watch lookup (20 visible rows)
        val visibleSet = HashSet<String>(24).apply {
            repeat(20) { add("com.example.app$it") }
        }
        var hits = 0
        val watchLookupNs = measureNanoTime {
            repeat(iterations) { i ->
                if ("com.example.app${i % 250}" in visibleSet) hits++
            }
        }

        val notifAvgUs = notifPipelineNs / iterations.toDouble() / 1_000.0
        val queryAvgUs = queryNormNs / iterations.toDouble() / 1_000.0
        val watchAvgNs = watchLookupNs / iterations.toDouble()

        println("ONDA_BENCH notif_pipeline_avg_us=%.3f".format(notifAvgUs))
        println("ONDA_BENCH query_normalize_avg_us=%.3f".format(queryAvgUs))
        println("ONDA_BENCH watch_lookup_avg_ns=%.1f hits=%d".format(watchAvgNs, hits))

        assertTrue(notifAvgUs < 50.0)
        assertTrue(queryAvgUs < 20.0)
        assertTrue(hits > 0)
    }
}
