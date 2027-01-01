package com.example.data

import android.app.ActivityManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.model.InstalledApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Memory-safe, low-RAM-aware repository for installed Android apps.
 * - Uses a bounded LruCache for decoded icons so 2 GB RAM devices never churn or OOM.
 * - Downscales icons tightly on low-RAM hardware (`ActivityManager.isLowRamDevice`).
 * - Handles disabled, suspended, missing, or work-profile edge cases safely.
 */
class AppRepository(private val context: Context) {

    private val packageManager: PackageManager = context.packageManager
    private val launcherApps: LauncherApps? = context.getSystemService(LauncherApps::class.java)
    private val userManager: UserManager? = context.getSystemService(UserManager::class.java)
    private val selfPackage: String = context.packageName
    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

    val isLowRamDevice: Boolean = activityManager?.isLowRamDevice == true ||
        (activityManager?.memoryClass ?: 128) <= 96

    /**
     * Subscribes to Android's official [LauncherApps.Callback] so newly sideloaded APKs
     * and `<activity-alias>` icon switches (e.g. Echo Music, Pixelboard) refresh immediately
     * without relying solely on implicit package broadcasts.
     */
    fun registerLauncherCallback(onPackagesChanged: () -> Unit): AutoCloseable? {
        val la = launcherApps ?: return null
        val callback = object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String?, user: UserHandle?) = onPackagesChanged()
            override fun onPackageAdded(packageName: String?, user: UserHandle?) = onPackagesChanged()
            override fun onPackageChanged(packageName: String?, user: UserHandle?) = onPackagesChanged()
            override fun onPackagesAvailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = onPackagesChanged()
            override fun onPackagesUnavailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = onPackagesChanged()
        }
        return runCatching {
            la.registerCallback(callback, Handler(Looper.getMainLooper()))
            AutoCloseable { runCatching { la.unregisterCallback(callback) } }
        }.getOrNull()
    }

    // Target icon decode size in pixels: drastically smaller on 2 GB RAM phones to cut bitmap RAM ~55%.
    private val iconSizePx: Int = run {
        val dp = if (isLowRamDevice) 34f else 42f
        val px = (dp * context.resources.displayMetrics.density).toInt()
        if (isLowRamDevice) px.coerceIn(56, 96) else px.coerceIn(72, 136)
    }

    // Bounded bitmap cache sized strictly to device memory class (max 3 MB on 2 GB phones, 8 MB otherwise).
    private val maxCacheBytes: Int = if (isLowRamDevice) 3 * 1024 * 1024 else 8 * 1024 * 1024
    private val iconCache = object : LruCache<String, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }

    fun cacheSizeKb(): Int = synchronized(iconCache) { iconCache.size() / 1024 }

    fun trimMemory(aggressive: Boolean) {
        synchronized(iconCache) {
            if (aggressive) {
                iconCache.evictAll()
            } else {
                iconCache.trimToSize(maxCacheBytes / 2)
            }
        }
    }

    suspend fun loadInstalledApps(
        launchCounts: Map<String, Int>,
        lastLaunchTimes: Map<String, Long>,
    ): List<InstalledApp> = withContext(Dispatchers.IO) {
        val activeKeys = HashSet<String>(96)
        val result = ArrayList<InstalledApp>(96)
        var nextId = 1

        // 1. Official Android LauncherApps discovery across all profiles (personal, work, clone, Private Space).
        // Properly catches sideloaded APKs and <activity-alias> icon-switcher apps (e.g. Echo Music, Pixelboard).
        val la = launcherApps
        val um = userManager
        val profiles: List<UserHandle> = runCatching {
            val merged = LinkedHashSet<UserHandle>()
            la?.profiles?.let { merged.addAll(it) }
            um?.userProfiles?.let { merged.addAll(it) }
            if (merged.isEmpty()) merged.add(Process.myUserHandle())
            merged.toList()
        }.getOrDefault(listOf(Process.myUserHandle()))

        if (la != null) {
            for (user in profiles) {
                val userSerial = runCatching { um?.getSerialNumberForUser(user) ?: 0L }.getOrDefault(0L)
                val activities = runCatching { la.getActivityList(null, user) }.getOrDefault(emptyList())
                for (info in activities) {
                    val comp = info.componentName ?: continue
                    val pkg = comp.packageName ?: continue
                    val actName = comp.className ?: continue
                    if (pkg == selfPackage) continue

                    val key = "$userSerial:$pkg/$actName"
                    if (!activeKeys.add(key)) continue

                    val label = runCatching {
                        info.label?.toString()?.trim().orEmpty()
                    }.getOrDefault("").ifEmpty {
                        pkg.substringAfterLast('.')
                    }
                    if (label.isEmpty()) continue

                    val icon = runCatching {
                        loadCachedIcon(key) { info.getBadgedIcon(0) }
                    }.getOrNull()

                    result.add(
                        InstalledApp(
                            id = nextId++,
                            label = label,
                            packageName = pkg,
                            activityName = actName,
                            icon = icon,
                            bucketIndex = computeBucket(label),
                            launchCount = launchCounts[pkg] ?: 0,
                            lastLaunchedMs = lastLaunchTimes[pkg] ?: 0L,
                            userSerial = userSerial,
                        )
                    )
                }
            }
        }

        // 2. Fallback / union pass via PackageManager (MATCH_ALL + direct-boot aware) for any OEM quirk
        // where an active LAUNCHER activity or <activity-alias> isn't returned by LauncherApps.
        val mySerial = runCatching { um?.getSerialNumberForUser(Process.myUserHandle()) ?: 0L }.getOrDefault(0L)
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val queryFlags = (
            PackageManager.MATCH_ALL or
                PackageManager.MATCH_DIRECT_BOOT_AWARE or
                PackageManager.MATCH_DIRECT_BOOT_UNAWARE
            ).toLong()
        val resolveInfos = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(queryFlags),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(intent, queryFlags.toInt())
            }
        }.getOrDefault(emptyList())

        for (info in resolveInfos) {
            val activityInfo = info.activityInfo ?: continue
            val pkg = activityInfo.packageName ?: continue
            val actName = activityInfo.name ?: continue
            if (pkg == selfPackage) continue
            val key = "$mySerial:$pkg/$actName"
            if (!activeKeys.add(key)) continue

            val label = runCatching {
                info.loadLabel(packageManager)?.toString()?.trim().orEmpty()
            }.getOrDefault("").ifEmpty {
                pkg.substringAfterLast('.')
            }
            if (label.isEmpty()) continue

            val icon = runCatching {
                loadCachedIcon(key) { info.loadIcon(packageManager) }
            }.getOrNull()

            result.add(
                InstalledApp(
                    id = nextId++,
                    label = label,
                    packageName = pkg,
                    activityName = actName,
                    icon = icon,
                    bucketIndex = computeBucket(label),
                    launchCount = launchCounts[pkg] ?: 0,
                    lastLaunchedMs = lastLaunchTimes[pkg] ?: 0L,
                    userSerial = mySerial,
                )
            )
        }

        // Evict stale icons for uninstalled apps to avoid slow leaks over weeks of launcher uptime.
        synchronized(iconCache) {
            val snapshot = iconCache.snapshot()
            for (cachedKey in snapshot.keys) {
                if (cachedKey !in activeKeys) {
                    iconCache.remove(cachedKey)
                }
            }
        }

        result.sortedWith(
            compareBy<InstalledApp>({ it.bucketIndex }, { it.label.lowercase() }, { it.packageName })
        )
    }

    private fun loadCachedIcon(cacheKey: String, loader: () -> Drawable?): ImageBitmap? {
        val existing = synchronized(iconCache) { iconCache.get(cacheKey) }
        if (existing != null && !existing.isRecycled) {
            return existing.asImageBitmap()
        }
        val drawable = loader() ?: return null
        val bitmap = drawableToScaledBitmap(drawable, iconSizePx) ?: return null
        synchronized(iconCache) {
            iconCache.put(cacheKey, bitmap)
        }
        return bitmap.asImageBitmap()
    }

    /** Picks up to 5 real installed essential apps on first launch for an inviting calm home. */
    fun pickInitialFavorites(apps: List<InstalledApp>): List<String> {
        val preferredKeywords = listOf(
            "phone", "dialer", "messages", "sms", "camera",
            "chrome", "browser", "photos", "gallery", "maps",
            "settings", "clock", "calendar", "gmail", "mail", "play store",
        )
        val picked = mutableListOf<String>()
        val used = mutableSetOf<String>()
        for (kw in preferredKeywords) {
            val match = apps.firstOrNull { app ->
                app.packageName !in used &&
                    (app.label.lowercase().contains(kw) || app.packageName.lowercase().contains(kw))
            }
            if (match != null) {
                picked.add(match.packageName)
                used.add(match.packageName)
            }
            if (picked.size >= 5) break
        }
        return if (picked.isEmpty()) apps.take(5).map { it.packageName } else picked
    }

    fun launchApp(app: InstalledApp): Boolean {
        val component = ComponentName(app.packageName, app.activityName)
        val la = launcherApps
        val um = userManager
        if (la != null && um != null) {
            val userHandle = runCatching { um.getUserForSerialNumber(app.userSerial) }.getOrNull()
                ?: Process.myUserHandle()
            val startedViaLauncherApps = runCatching {
                la.startMainActivity(component, userHandle, null, null)
                true
            }.getOrDefault(false)
            if (startedViaLauncherApps) return true
        }

        val explicit = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            this.component = component
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        val launched = runCatching {
            context.startActivity(explicit)
            true
        }.getOrDefault(false)
        if (launched) return true

        val fallback = runCatching {
            packageManager.getLaunchIntentForPackage(app.packageName)
        }.getOrNull() ?: return false
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(fallback)
            true
        }.getOrDefault(false)
    }

    fun openAppInfo(app: InstalledApp): Boolean {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", app.packageName, null)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun uninstallApp(app: InstalledApp): Boolean {
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = Uri.fromParts("package", app.packageName, null)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openHomeSettings(): Boolean {
        val intent = Intent(Settings.ACTION_HOME_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun isDefaultLauncher(): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolveInfo = runCatching {
            packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrNull()
        return resolveInfo?.activityInfo?.packageName == selfPackage
    }

    fun findCalculatorApp(apps: List<InstalledApp>): InstalledApp? {
        val byCategory = runCatching {
            packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR),
                PackageManager.MATCH_DEFAULT_ONLY,
            )?.activityInfo?.packageName
        }.getOrNull()
        if (byCategory != null) {
            apps.firstOrNull { it.packageName == byCategory }?.let { return it }
        }
        return apps.firstOrNull {
            it.label.lowercase().contains("calculator") ||
                it.packageName.lowercase().contains("calculator") ||
                it.packageName.lowercase().contains("calc")
        }
    }

    fun findCalendarApp(apps: List<InstalledApp>): InstalledApp? {
        val byCategory = runCatching {
            packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR),
                PackageManager.MATCH_DEFAULT_ONLY,
            )?.activityInfo?.packageName
        }.getOrNull()
        if (byCategory != null) {
            apps.firstOrNull { it.packageName == byCategory }?.let { return it }
        }
        return apps.firstOrNull {
            it.label.lowercase().contains("calendar") ||
                it.packageName.lowercase().contains("calendar")
        }
    }

    fun openCalculator(calculatorApp: InstalledApp?): Boolean {
        if (calculatorApp != null && launchApp(calculatorApp)) return true
        val fallback = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_CALCULATOR)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return runCatching {
            context.startActivity(fallback)
            true
        }.getOrDefault(false)
    }

    fun openCalendarAtDate(epochMillis: Long, calendarApp: InstalledApp?): Boolean {
        val builder = CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
        ContentUris.appendId(builder, epochMillis)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            data = builder.build()
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        if (runCatching { context.startActivity(viewIntent); true }.getOrDefault(false)) {
            return true
        }
        if (calendarApp != null && launchApp(calendarApp)) return true
        val fallback = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_CALENDAR)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return runCatching {
            context.startActivity(fallback)
            true
        }.getOrDefault(false)
    }

    fun findClockApp(apps: List<InstalledApp>): InstalledApp? {
        val byIntent = runCatching {
            packageManager.resolveActivity(
                Intent(AlarmClock.ACTION_SHOW_ALARMS),
                PackageManager.MATCH_DEFAULT_ONLY,
            )?.activityInfo?.packageName
        }.getOrNull()
        if (byIntent != null) {
            apps.firstOrNull { it.packageName == byIntent }?.let { return it }
        }
        val knownClockPackages = setOf(
            "com.google.android.deskclock",
            "com.android.deskclock",
            "com.sec.android.app.clockpackage",
            "com.oneplus.deskclock",
            "com.coloros.alarmclock",
            "com.oplus.deskclock",
            "com.miui.clock",
            "com.android.alarmclock",
            "com.vivo.alarmclock",
            "com.huawei.deskclock",
            "com.motorola.timeweatherwidget",
        )
        apps.firstOrNull { it.packageName in knownClockPackages }?.let { return it }
        return apps.firstOrNull {
            val label = it.label.lowercase()
            val pkg = it.packageName.lowercase()
            label == "clock" || label.contains("alarm clock") || pkg.contains("deskclock") || pkg.contains("clockpackage")
        }
    }

    fun openClock(clockApp: InstalledApp?): Boolean {
        if (clockApp != null && launchApp(clockApp)) return true
        val showAlarms = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return runCatching {
            context.startActivity(showAlarms)
            true
        }.getOrDefault(false)
    }

    fun createHomeRoleRequestIntent(): Intent? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_HOME) &&
                !roleManager.isRoleHeld(RoleManager.ROLE_HOME)
            ) {
                return runCatching { roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME) }.getOrNull()
            }
        }
        return null
    }

    private fun drawableToScaledBitmap(drawable: Drawable, sizePx: Int): Bitmap? {
        return runCatching {
            if (drawable is BitmapDrawable) {
                val src = drawable.bitmap
                if (src != null && !src.isRecycled) {
                    return@runCatching if (src.width <= sizePx && src.height <= sizePx) {
                        src
                    } else {
                        Bitmap.createScaledBitmap(src, sizePx, sizePx, true)
                    }
                }
            }
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bitmap
        }.getOrNull()
    }

    private fun computeBucket(label: String): Int {
        val c = label.firstOrNull() ?: return 26
        val lower = c.lowercaseChar()
        return if (lower in 'a'..'z') lower - 'a' else 26
    }
}
