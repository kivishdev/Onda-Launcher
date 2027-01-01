package com.example.data

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class WebSuggestResult(
    val isOnline: Boolean,
    val suggestions: List<String>,
)

/**
 * Lightweight HTTPS Google autocomplete helper + direct browser search launcher.
 * Keeps all networking in Kotlin (`Dispatchers.IO`) so `libonda_engine.so` stays
 * zero-dependency, offline, and tiny. Includes a 20-entry `LruCache` and instant
 * offline detection for smooth 2 GB RAM performance.
 */
object WebSuggestHelper {

    private const val SUGGEST_ENDPOINT = "https://suggestqueries.google.com/complete/search?client=firefox&q="
    private const val SEARCH_ENDPOINT = "https://www.google.com/search?q="
    private const val CONNECT_TIMEOUT_MS = 2500
    private const val READ_TIMEOUT_MS = 2500
    private const val MAX_RESPONSE_BYTES = 16_384
    private const val MAX_SUGGESTIONS = 4
    private const val MAX_SUGGESTION_LEN = 80
    private const val MAX_CACHE_ENTRIES = 20

    private val cacheLock = Any()
    private val suggestionCache = LruCache<String, List<String>>(MAX_CACHE_ENTRIES)

    fun normalizeQuery(raw: String): String = sanitize(raw, collapseSpaces = true)

    fun getCachedSuggestions(rawQuery: String): List<String>? {
        val key = normalizeQuery(rawQuery).lowercase()
        if (key.length < 2) return null
        return synchronized(cacheLock) { suggestionCache.get(key) }
    }

    fun trimMemory() {
        synchronized(cacheLock) { suggestionCache.evictAll() }
    }

    fun isNetworkAvailable(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching false
        val network = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    suspend fun fetchSuggestions(context: Context, rawQuery: String): WebSuggestResult =
        withContext(Dispatchers.IO) {
            val normalized = normalizeQuery(rawQuery)
            if (normalized.length < 2) {
                return@withContext WebSuggestResult(isOnline = false, suggestions = emptyList())
            }
            if (!isNetworkAvailable(context)) {
                return@withContext WebSuggestResult(isOnline = false, suggestions = emptyList())
            }

            val cacheKey = normalized.lowercase()
            val cached = synchronized(cacheLock) { suggestionCache.get(cacheKey) }
            if (cached != null) {
                return@withContext WebSuggestResult(isOnline = true, suggestions = cached)
            }

            val encoded = runCatching { URLEncoder.encode(normalized, "UTF-8") }.getOrNull()
                ?: return@withContext WebSuggestResult(isOnline = false, suggestions = emptyList())

            var connection: HttpURLConnection? = null
            try {
                val url = URL("$SUGGEST_ENDPOINT$encoded")
                connection = (url.openConnection() as? HttpURLConnection)
                    ?: return@withContext WebSuggestResult(isOnline = false, suggestions = emptyList())
                connection.requestMethod = "GET"
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("User-Agent", "Mozilla/5.0")

                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    return@withContext WebSuggestResult(isOnline = true, suggestions = emptyList())
                }

                val body = connection.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(1024)
                    var total = 0
                    while (total < MAX_RESPONSE_BYTES) {
                        val read = input.read(buf, 0, minOf(buf.size, MAX_RESPONSE_BYTES - total))
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        total += read
                    }
                    out.toString("UTF-8")
                }

                val root = JSONArray(body)
                if (root.length() < 2) {
                    return@withContext WebSuggestResult(isOnline = true, suggestions = emptyList())
                }
                val list = root.optJSONArray(1)
                    ?: return@withContext WebSuggestResult(isOnline = true, suggestions = emptyList())

                val results = ArrayList<String>(MAX_SUGGESTIONS)
                val seen = HashSet<String>()
                seen.add(cacheKey)

                for (i in 0 until list.length()) {
                    if (results.size >= MAX_SUGGESTIONS) break
                    val clean = sanitize(list.optString(i, ""), collapseSpaces = true)
                    if (clean.isBlank()) continue
                    if (seen.add(clean.lowercase())) {
                        results.add(clean)
                    }
                }

                if (results.isNotEmpty()) {
                    synchronized(cacheLock) { suggestionCache.put(cacheKey, results) }
                }
                WebSuggestResult(isOnline = true, suggestions = results)
            } catch (_: Throwable) {
                WebSuggestResult(isOnline = false, suggestions = emptyList())
            } finally {
                connection?.disconnect()
            }
        }

    fun openGoogleSearch(context: Context, rawQuery: String): Boolean {
        val normalized = normalizeQuery(rawQuery)
        if (normalized.isEmpty()) return false
        val encoded = runCatching { URLEncoder.encode(normalized, "UTF-8") }.getOrNull() ?: return false
        val uri = Uri.parse("$SEARCH_ENDPOINT$encoded")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun sanitize(raw: String, collapseSpaces: Boolean): String {
        val sb = StringBuilder(minOf(raw.length, MAX_SUGGESTION_LEN))
        var prevSpace = false
        for (ch in raw) {
            if (sb.length >= MAX_SUGGESTION_LEN) break
            val isBidi = ch in '\u202A'..'\u202E' || ch in '\u2066'..'\u2069'
            if (ch == '\n' || ch == '\r' || ch == '\t' || (collapseSpaces && ch == ' ')) {
                if (sb.isNotEmpty() && !prevSpace) {
                    sb.append(' ')
                    prevSpace = true
                }
            } else if (!ch.isISOControl() && !isBidi) {
                sb.append(ch)
                prevSpace = false
            }
        }
        return sb.toString().trim()
    }
}
