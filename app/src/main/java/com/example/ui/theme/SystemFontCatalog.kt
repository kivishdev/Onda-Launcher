package com.example.ui.theme

import android.graphics.Typeface
import android.graphics.fonts.FontStyle
import android.graphics.fonts.SystemFonts
import android.os.Build
import androidx.compose.ui.text.font.FontFamily
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class SystemFontOption(
    val key: String,
    val displayName: String,
    val family: FontFamily,
    val isBuiltInAlias: Boolean = true,
)

/**
 * Discovers all usable, Latin-compatible system-provided fonts installed on the device
 * (including OEM fonts on Samsung, Xiaomi, OnePlus, Pixel, etc.) and caches resolved
 * [FontFamily] instances safely.
 *
 * Call [discoverAllSystemFonts] off the main thread (`Dispatchers.IO`).
 */
object SystemFontCatalog {

    private const val MAX_DISCOVERED_FONTS = 36

    private val ALLOWED_FONT_DIRS = listOf(
        "/system/fonts/",
        "/product/fonts/",
        "/system_ext/fonts/",
        "/vendor/fonts/",
        "/apex/",
    )

    private val EXCLUDED_NAME_TOKENS = listOf(
        "emoji", "symbol", "math", "color", "clock", "lock", "braille", "music",
        "naskh", "nastaliq", "cjk", "han", "hangul", "korean", "japanese", "thai",
        "arabic", "hebrew", "devanagari", "bengali", "tamil", "telugu", "kannada",
        "malayalam", "gujarati", "gurmukhi", "oriya", "myanmar", "khmer", "lao",
        "tibetan", "georgian", "armenian", "ethiopic", "cherokee", "syriac", "yi",
        "fallback", "digit", "italic", "oblique", "slanted", "bold", "thin",
        "hairline", "extralight", "ultralight", "semibold", "heavy", "black",
        "vf", "variable", "ui-", "sec", "number", "num",
    )

    private val SUFFIX_REGEX = Regex(
        "([\\-_ ]?(regular|normal|book|roman|medium|light|condensed|upright|400|500|sc|pro))+$",
        RegexOption.IGNORE_CASE,
    )

    private val familyCache = ConcurrentHashMap<String, FontFamily>()

    @Volatile
    private var cachedCatalog: List<SystemFontOption>? = null

    fun baselineFonts(): List<SystemFontOption> = listOf(
        buildAliasOption("outfit", "Outfit", OutfitFontFamily),
        buildAliasOption("system", "System", FontFamily.Default),
        buildTypefaceAlias("sans-serif", "Sans Serif"),
        buildTypefaceAlias("sans-serif-medium", "Medium"),
        buildTypefaceAlias("sans-serif-light", "Light"),
        buildTypefaceAlias("sans-serif-condensed", "Condensed"),
        buildAliasOption("serif", "Serif", FontFamily.Serif),
        buildAliasOption("monospace", "Monospace", FontFamily.Monospace),
        buildTypefaceAlias("casual", "Casual"),
        buildTypefaceAlias("cursive", "Cursive"),
        buildTypefaceAlias("serif-monospace", "Serif Mono"),
    )

    fun discoverAllSystemFonts(): List<SystemFontOption> {
        cachedCatalog?.let { return it }

        val result = ArrayList<SystemFontOption>()
        val seenNormalized = HashSet<String>()

        fun addIfUnique(option: SystemFontOption) {
            val norm = normalizeName(option.displayName)
            if (norm.isNotEmpty() && seenNormalized.add(norm)) {
                result.add(option)
                familyCache[option.key] = option.family
            }
        }

        // Core Android families guaranteed on every device.
        baselineFonts().forEach(::addIfUnique)

        val candidateFiles = collectCandidateFontFiles()
        val discovered = ArrayList<SystemFontOption>()
        val seenDiscovered = HashSet<String>()

        for (file in candidateFiles) {
            if (discovered.size >= MAX_DISCOVERED_FONTS) break
            val displayName = formatDisplayName(file.nameWithoutExtension) ?: continue
            val norm = normalizeName(displayName)
            if (norm.isEmpty() || norm in seenNormalized || !seenDiscovered.add(norm)) continue

            val canonicalPath = runCatching { file.canonicalPath }.getOrNull() ?: continue
            if (!isAllowedFontPath(canonicalPath)) continue

            val family = runCatching {
                val typeface = Typeface.createFromFile(File(canonicalPath))
                FontFamily(typeface)
            }.getOrNull() ?: continue

            val key = "file:$canonicalPath"
            familyCache[key] = family
            discovered.add(
                SystemFontOption(
                    key = key,
                    displayName = displayName,
                    family = family,
                    isBuiltInAlias = false,
                )
            )
        }

        discovered.sortBy { it.displayName.lowercase(Locale.ROOT) }
        result.addAll(discovered)
        cachedCatalog = result
        return result
    }

    fun resolveFontFamily(fontKey: String): FontFamily {
        val clean = fontKey.trim()
        if (clean.isEmpty() || clean == "outfit") return OutfitFontFamily
        if (clean == "system") return FontFamily.Default
        familyCache[clean]?.let { return it }

        val resolved = when {
            clean == "serif" -> FontFamily.Serif
            clean == "monospace" || clean == "mono" -> FontFamily.Monospace
            clean.startsWith("file:") -> {
                val path = clean.removePrefix("file:")
                val canonical = runCatching { File(path).canonicalPath }.getOrNull()
                if (canonical != null && isAllowedFontPath(canonical)) {
                    runCatching { FontFamily(Typeface.createFromFile(File(canonical))) }
                        .getOrDefault(FontFamily.Default)
                } else {
                    FontFamily.Default
                }
            }
            else -> runCatching {
                FontFamily(Typeface.create(clean, Typeface.NORMAL))
            }.getOrDefault(FontFamily.Default)
        }
        familyCache[clean] = resolved
        return resolved
    }

    private fun buildAliasOption(key: String, label: String, family: FontFamily): SystemFontOption {
        familyCache[key] = family
        return SystemFontOption(key = key, displayName = label, family = family, isBuiltInAlias = true)
    }

    private fun buildTypefaceAlias(key: String, label: String): SystemFontOption {
        val family = runCatching {
            FontFamily(Typeface.create(key, Typeface.NORMAL))
        }.getOrDefault(FontFamily.Default)
        familyCache[key] = family
        return SystemFontOption(key = key, displayName = label, family = family, isBuiltInAlias = true)
    }

    private fun collectCandidateFontFiles(): List<File> {
        val filesByPath = LinkedHashMap<String, File>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                SystemFonts.getAvailableFonts().forEach { font ->
                    val file = font.file ?: return@forEach
                    val style = font.style
                    val isUpright = style.slant == FontStyle.FONT_SLANT_UPRIGHT
                    val isRegularWeight = style.weight in 300..500
                    if (isUpright && isRegularWeight && isUsableFontFile(file)) {
                        filesByPath.putIfAbsent(file.absolutePath, file)
                    }
                }
            }
        }

        // Also inspect standard font directories for devices/ROMs exposing extra OEM font files.
        listOf("/system/fonts", "/product/fonts", "/system_ext/fonts").forEach { dirPath ->
            runCatching {
                File(dirPath).listFiles()?.forEach { file ->
                    if (isUsableFontFile(file)) {
                        filesByPath.putIfAbsent(file.absolutePath, file)
                    }
                }
            }
        }

        return filesByPath.values.toList()
    }

    private fun isUsableFontFile(file: File): Boolean {
        if (!file.isFile || !file.canRead()) return false
        val name = file.name.lowercase(Locale.ROOT)
        if (!name.endsWith(".ttf") && !name.endsWith(".otf")) return false
        if (name.startsWith(".")) return false

        // Keep Noto Serif / Noto Sans Latin only; skip regional script packs.
        if (name.startsWith("noto")) {
            val isMainLatin = name.startsWith("notoserif-") || name.startsWith("notosans-regular")
            if (!isMainLatin) return false
        }

        return EXCLUDED_NAME_TOKENS.none { token -> name.contains(token) }
    }

    private fun isAllowedFontPath(canonicalPath: String): Boolean =
        ALLOWED_FONT_DIRS.any { prefix -> canonicalPath.startsWith(prefix) }

    private fun formatDisplayName(rawName: String): String? {
        if (rawName.length < 3 || rawName.any { it.code > 127 }) return null
        val stripped = rawName
            .replace(SUFFIX_REGEX, "")
            .replace(Regex("([a-z])([A-Z])"), "$1 $2")
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        if (stripped.length < 3) return null
        val lower = stripped.lowercase(Locale.ROOT)
        if (lower in setOf("sans", "droid", "font", "regular", "normal", "default")) return null
        return stripped.split(' ').joinToString(" ") { word ->
            if (word.length <= 2) word.uppercase(Locale.ROOT)
            else word.replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
    }

    private fun normalizeName(name: String): String =
        name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
}
