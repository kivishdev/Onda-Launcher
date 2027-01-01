package com.example.data

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class OtaUpdateInfo(
    val latestVersion: String,
    val downloadUrl: String,
    val releasePageUrl: String,
    val isUpdateAvailable: Boolean,
)

/**
 * Zero-dependency GitHub Releases OTA update checker.
 * Runs strictly on user request (zero background polling, zero extra libraries).
 */
object OtaUpdateHelper {
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/kivishdev/Onda-Launcher/releases/latest"

    suspend fun checkForUpdate(): Result<OtaUpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 6_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Onda-Launcher/${BuildConfig.VERSION_NAME}")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    error("GitHub returned HTTP $code")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tagName = json.optString("tag_name", "").trim()
                val htmlUrl = json.optString(
                    "html_url",
                    "https://github.com/kivishdev/Onda-Launcher/releases/latest",
                )
                var apkUrl = htmlUrl
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val url = asset.optString("browser_download_url", "")
                        if (url.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = url
                            break
                        }
                    }
                }
                val current = BuildConfig.VERSION_NAME
                val newer = isNewerVersion(remote = tagName, local = current)
                OtaUpdateInfo(
                    latestVersion = tagName.ifBlank { current },
                    downloadUrl = apkUrl,
                    releasePageUrl = htmlUrl,
                    isUpdateAvailable = newer,
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun isNewerVersion(remote: String, local: String): Boolean {
        val rParts = parseParts(remote)
        val lParts = parseParts(local)
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val l = lParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }

    private fun parseParts(version: String): List<Int> =
        version
            .trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .split('.')
            .map { it.toIntOrNull() ?: 0 }
}
