package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import com.example.R
import com.example.data.AppRepository
import com.example.data.LauncherPreferences
import com.example.data.MediaSessionObserver
import com.example.data.OndaMediaListenerService
import com.example.data.SmartSearchEngine
import com.example.data.SmartSearchResult
import com.example.data.SystemWallpaperColorsHelper
import com.example.data.SystemWallpaperHelper
import com.example.data.SystemWallpaperPalette
import com.example.data.WebSuggestHelper
import com.example.engine.OndaEngineSession
import com.example.engine.OndaNativeBridge
import com.example.model.AppNotificationPreview
import com.example.model.CallIslandState
import com.example.model.EngineTelemetry
import com.example.model.FrameSnapshot
import com.example.model.InstalledApp
import com.example.model.LauncherPrefs
import com.example.model.LauncherSurface
import com.example.model.MediaTrackState
import com.example.model.PhysicsPreset
import com.example.ui.components.AppIconLoader
import com.example.ui.theme.OndaThemeMode
import com.example.ui.theme.SystemFontCatalog
import com.example.ui.theme.SystemFontOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LauncherUiState(
    val isLoading: Boolean = true,
    val allApps: List<InstalledApp> = emptyList(),
    val visibleApps: List<InstalledApp> = emptyList(),
    val favoriteApps: List<InstalledApp> = emptyList(),
    val hiddenApps: List<InstalledApp> = emptyList(),
    val searchResults: List<InstalledApp> = emptyList(),
    val webSuggestions: List<String> = emptyList(),
    val showWebSuggestions: Boolean = false,
    val smartResult: SmartSearchResult? = null,
    val isSmartSearching: Boolean = false,
    val calculatorApp: InstalledApp? = null,
    val calendarApp: InstalledApp? = null,
    val bucketCounts: IntArray = IntArray(27),
    val searchQuery: String = "",
    val isSearchOpen: Boolean = false,
    val isSettingsOpen: Boolean = false,
    val selectedAppForMenu: InstalledApp? = null,
    val launchingApp: InstalledApp? = null,
    val surface: LauncherSurface = LauncherSurface.HOME,
    val prefs: LauncherPrefs = LauncherPrefs(),
    val telemetry: EngineTelemetry = EngineTelemetry(),
    val isDefaultLauncher: Boolean = false,
    val activeRailTouch: Boolean = false,
    val mediaTrack: MediaTrackState? = null,
    val activeCall: CallIslandState? = null,
    val previewTrack: MediaTrackState? = null,
    val previewCall: CallIslandState? = null,
    val hasNotificationAccess: Boolean = false,
    val isIslandExpanded: Boolean = false,
    val isHomeLayoutEditing: Boolean = false,
    val availableSystemFonts: List<SystemFontOption> = SystemFontCatalog.baselineFonts(),
    val systemWallpaperPalette: SystemWallpaperPalette = SystemWallpaperPalette(),
    val appNotifications: Map<String, AppNotificationPreview> = emptyMap(),
)

class LauncherViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = AppRepository(appContext)
    private val preferences = LauncherPreferences(appContext)
    private val smartEngine = SmartSearchEngine(isLowRamDevice = repository.isLowRamDevice)
    private val mediaObserver = MediaSessionObserver(appContext, viewModelScope)
    val engine = OndaEngineSession()

    private val _uiState = MutableStateFlow(LauncherUiState())
    val uiState: StateFlow<LauncherUiState> = _uiState.asStateFlow()

    /**
     * Dedicated Compose Snapshot states for 60-120Hz frame updates.
     * Kept OUTSIDE `LauncherUiState` so spring ticks never reallocate the UI state
     * or trigger full-screen recompositions on 2 GB RAM devices.
     */
    var frameSnapshot by mutableStateOf(FrameSnapshot())
        private set
    var frameTick by mutableLongStateOf(0L)
        private set

    private var iconCacheEpoch by mutableIntStateOf(0)
    private var iconTrimEpoch by mutableIntStateOf(0)

    /** Lazy two-tier icon loader shared via LocalAppIconLoader without holding strong refs in lists. */
    val iconLoader: AppIconLoader = object : AppIconLoader {
        override val cacheEpoch: Int get() = iconCacheEpoch
        override val trimEpoch: Int get() = iconTrimEpoch
        override fun peek(app: InstalledApp): ImageBitmap? = repository.peekIcon(app)
        override suspend fun load(app: InstalledApp, isPinned: Boolean): ImageBitmap? =
            repository.loadIcon(app, isPinned = isPinned)
    }

    private var appById: Map<Int, InstalledApp> = emptyMap()
    private var loadedBaseApps: List<InstalledApp> = emptyList()
    private var hasIndexedOnce = false
    private var needsIconHydration = false
    private var pinnedPreloadJob: Job? = null
    private var iconPrefetchJob: Job? = null
    private var fuzzySearchJob: Job? = null
    private var smartSearchJob: Job? = null
    private var webSuggestJob: Job? = null
    private var reloadDebounceJob: Job? = null
    private var launcherCallbackSubscription: AutoCloseable? = null
    private var wallpaperColorsSubscription: AutoCloseable? = null

    private val _needsFramePulse = MutableStateFlow(0L)
    val needsFramePulse: StateFlow<Long> = _needsFramePulse.asStateFlow()

    init {
        val cachedPinned = loadCachedPinnedApps()
        if (cachedPinned.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    favoriteApps = cachedPinned,
                )
            }
        }
        // On 2 GB RAM devices, defer ML Kit initialization until the user actually opens Search.
        if (!repository.isLowRamDevice) {
            smartEngine.warmupModel()
        }
        viewModelScope.launch {
            val palette = withContext(Dispatchers.IO) {
                SystemWallpaperColorsHelper.readPalette(appContext)
            }
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(systemWallpaperPalette = palette) }
            }
        }
        wallpaperColorsSubscription = SystemWallpaperColorsHelper.registerListener(appContext) { palette ->
            _uiState.update { it.copy(systemWallpaperPalette = palette) }
        }
        launcherCallbackSubscription = repository.registerLauncherCallback {
            reloadInstalledAppsDebounced()
        }
        viewModelScope.launch {
            val fonts = withContext(Dispatchers.IO) {
                SystemFontCatalog.discoverAllSystemFonts()
            }
            _uiState.update { it.copy(availableSystemFonts = fonts) }
        }
        viewModelScope.launch {
            mediaObserver.trackState.collect { track ->
                _uiState.update { state ->
                    val hasAny = track != null || state.activeCall != null
                    state.copy(
                        mediaTrack = track,
                        isIslandExpanded = if (!hasAny) false else state.isIslandExpanded,
                    )
                }
            }
        }
        viewModelScope.launch {
            OndaMediaListenerService.callState.collect { call ->
                _uiState.update { state ->
                    val allowCall = state.prefs.enableDynamicIsland && state.hasNotificationAccess
                    val visibleCall = if (allowCall) call else null
                    val hasAny = visibleCall != null || state.mediaTrack != null
                    state.copy(
                        activeCall = visibleCall,
                        isIslandExpanded = if (!hasAny) false else state.isIslandExpanded,
                    )
                }
            }
        }
        viewModelScope.launch {
            OndaMediaListenerService.appNotifications.collect { previews ->
                _uiState.update { state ->
                    state.copy(
                        appNotifications = if (state.hasNotificationAccess) previews else emptyMap(),
                    )
                }
            }
        }
        viewModelScope.launch {
            preferences.prefsFlow.collectLatest { prefs ->
                engine.setPhysicsPreset(prefs.physicsPreset)
                syncMediaObserver(prefs.enableDynamicIsland)
                if (!hasIndexedOnce) {
                    reloadApps(prefs)
                } else {
                    applyPrefsToIndexedApps(prefs)
                }
            }
        }
    }

    private fun syncMediaObserver(enabled: Boolean) {
        viewModelScope.launch {
            val granted = withContext(Dispatchers.IO) {
                mediaObserver.hasNotificationAccess()
            }
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        hasNotificationAccess = granted,
                        activeCall = if (enabled && granted) OndaMediaListenerService.callState.value else null,
                        appNotifications = if (granted) OndaMediaListenerService.appNotifications.value else emptyMap(),
                        isIslandExpanded = if (!enabled || !granted) false else it.isIslandExpanded,
                    )
                }
                if (enabled && granted) {
                    mediaObserver.start()
                } else {
                    mediaObserver.stop()
                }
            }
        }
    }

    fun refreshMediaAccess() {
        syncMediaObserver(_uiState.value.prefs.enableDynamicIsland)
    }

    fun requestFrame() {
        _needsFramePulse.value = _needsFramePulse.value + 1L
    }

    /** Debounced reload so batch Play Store updates don't thrash CPU/RAM. */
    fun reloadInstalledAppsDebounced() {
        reloadDebounceJob?.cancel()
        reloadDebounceJob = viewModelScope.launch {
            delay(350L)
            reloadApps(_uiState.value.prefs)
        }
    }

    fun reloadInstalledApps() {
        reloadDebounceJob?.cancel()
        reloadDebounceJob = viewModelScope.launch {
            reloadApps(_uiState.value.prefs)
        }
    }

    /** Responds to Android OS memory pressure signals so LMK doesn't kill the launcher. */
    fun onTrimMemory(aggressive: Boolean) {
        iconPrefetchJob?.cancel()
        repository.trimMemory(aggressive = aggressive)
        engine.trimBuffers()
        // Always release Dynamic Island album art when backgrounded (TRIM_MEMORY_UI_HIDDEN) or under pressure.
        mediaObserver.releaseArtworkMemory()
        if (aggressive) {
            pinnedPreloadJob?.cancel()
            WebSuggestHelper.trimMemory()
            runCatching { appContext.imageLoader.memoryCache?.clear() }
            needsIconHydration = true
            iconTrimEpoch++
            _uiState.update { it.copy(searchResults = emptyList(), activeRailTouch = false) }
        } else if (!_uiState.value.isSearchOpen) {
            _uiState.update { it.copy(searchResults = emptyList(), activeRailTouch = false) }
        }
        if (aggressive || !_uiState.value.isSearchOpen) {
            smartEngine.releaseIfIdle()
        }
    }

    /** Clears transient launch/touch state and re-hydrates ONLY pinned icons if evicted under low RAM. */
    fun resetTransientState() {
        val hadActiveTouch = _uiState.value.activeRailTouch
        if (_uiState.value.isIslandExpanded || hadActiveTouch) {
            _uiState.update { it.copy(isIslandExpanded = false, activeRailTouch = false) }
        }
        if (_uiState.value.launchingApp != null) {
            engine.triggerAppClose()
            _uiState.update { it.copy(launchingApp = null) }
            requestFrame()
        }
        if (needsIconHydration && hasIndexedOnce) {
            needsIconHydration = false
            schedulePinnedIconPreload(_uiState.value.favoriteApps)
        }
        if (_uiState.value.prefs.enableDynamicIsland && _uiState.value.hasNotificationAccess) {
            mediaObserver.refreshArtworkIfPlaying()
        }
    }

    private fun schedulePinnedIconPreload(pinnedApps: List<InstalledApp>) {
        if (pinnedApps.isEmpty()) return
        pinnedPreloadJob?.cancel()
        pinnedPreloadJob = viewModelScope.launch {
            val loadedAny = repository.preloadPinnedIcons(pinnedApps)
            if (loadedAny) {
                iconCacheEpoch++
            }
        }
    }

    /** Lazily warms a visible + buffer slice of All Apps rows; cancels stale work during fast flings. */
    fun prefetchVisibleIcons(apps: List<InstalledApp>) {
        if (apps.isEmpty() || !_uiState.value.prefs.showAppIcons) return
        iconPrefetchJob?.cancel()
        iconPrefetchJob = viewModelScope.launch {
            val loadedAny = repository.prefetchIcons(apps)
            if (loadedAny) {
                iconCacheEpoch++
            }
        }
    }

    private data class PreparedIndexSnapshot(
        val baseApps: List<InstalledApp>,
        val enrichedApps: List<InstalledApp>,
        val appMap: Map<Int, InstalledApp>,
        val visibleApps: List<InstalledApp>,
        val favoriteApps: List<InstalledApp>,
        val hiddenApps: List<InstalledApp>,
        val searchResults: List<InstalledApp>,
        val bucketCounts: IntArray,
        val calculatorApp: InstalledApp?,
        val calendarApp: InstalledApp?,
        val clockApp: InstalledApp?,
        val isDefaultLauncher: Boolean,
        val effectivePrefs: LauncherPrefs,
        val telemetry: EngineTelemetry,
    )

    private var cachedClockApp: InstalledApp? = null

    private suspend fun reloadApps(prefs: LauncherPrefs) {
        needsIconHydration = false
        val currentQuery = _uiState.value.searchQuery

        // 1. Dispatchers.IO: PackageManager queries, icon downscaling, and DataStore writes.
        val (loaded, effectivePrefs) = withContext(Dispatchers.IO) {
            val apps = repository.loadInstalledApps(
                launchCounts = prefs.launchCounts,
                lastLaunchTimes = prefs.lastLaunchTimes,
            )
            val seededPrefs = if (!prefs.onboardingSeeded && apps.isNotEmpty()) {
                val seeded = repository.pickInitialFavorites(apps)
                preferences.saveSeededFavorites(seeded)
                prefs.copy(favorites = seeded, onboardingSeeded = true)
            } else {
                prefs
            }
            apps to seededPrefs
        }

        // 2. Dispatchers.Default: TSV packing, Rust sorting/indexing, and bucket extraction.
        val indexed = withContext(Dispatchers.Default) {
            val enriched = loaded.map { app ->
                app.copy(
                    isFavorite = effectivePrefs.favorites.contains(app.packageName),
                    isHidden = effectivePrefs.hidden.contains(app.packageName),
                    launchCount = effectivePrefs.launchCounts[app.packageName] ?: app.launchCount,
                    lastLaunchedMs = effectivePrefs.lastLaunchTimes[app.packageName] ?: app.lastLaunchedMs,
                )
            }
            val map = enriched.associateBy { it.id }
            engine.indexApps(enriched, effectivePrefs.favorites, effectivePrefs.hidden)
            buildIndexedSlice(
                baseApps = loaded,
                enrichedApps = enriched,
                appMap = map,
                prefs = effectivePrefs,
                query = currentQuery,
            )
        }

        // 3. Dispatchers.IO: System app intent resolution (Binder IPC).
        val (calcApp, calApp, clockApp, isDefault) = withContext(Dispatchers.IO) {
            SystemAppsResolution(
                calculatorApp = repository.findCalculatorApp(indexed.enrichedApps),
                calendarApp = repository.findCalendarApp(indexed.enrichedApps),
                clockApp = repository.findClockApp(indexed.enrichedApps),
                isDefaultLauncher = repository.isDefaultLauncher(),
            )
        }

        // 4. Dispatchers.Main: Publish final state snapshot once.
        applyPreparedSnapshot(
            PreparedIndexSnapshot(
                baseApps = indexed.baseApps,
                enrichedApps = indexed.enrichedApps,
                appMap = indexed.appMap,
                visibleApps = indexed.visibleApps,
                favoriteApps = indexed.favoriteApps,
                hiddenApps = indexed.hiddenApps,
                searchResults = indexed.searchResults,
                bucketCounts = indexed.bucketCounts,
                calculatorApp = calcApp,
                calendarApp = calApp,
                clockApp = clockApp,
                isDefaultLauncher = isDefault,
                effectivePrefs = effectivePrefs,
                telemetry = indexed.telemetry,
            )
        )
    }

    private suspend fun applyPrefsToIndexedApps(prefs: LauncherPrefs) {
        val baseSnapshot = loadedBaseApps
        val currentQuery = _uiState.value.searchQuery
        val currentState = _uiState.value
        val existingClock = cachedClockApp

        val indexed = withContext(Dispatchers.Default) {
            val enriched = baseSnapshot.map { app ->
                app.copy(
                    isFavorite = prefs.favorites.contains(app.packageName),
                    isHidden = prefs.hidden.contains(app.packageName),
                    launchCount = prefs.launchCounts[app.packageName] ?: app.launchCount,
                    lastLaunchedMs = prefs.lastLaunchTimes[app.packageName] ?: app.lastLaunchedMs,
                )
            }
            val map = enriched.associateBy { it.id }
            engine.updateFlags(prefs.favorites, prefs.hidden)
            buildIndexedSlice(
                baseApps = baseSnapshot,
                enrichedApps = enriched,
                appMap = map,
                prefs = prefs,
                query = currentQuery,
            )
        }

        val calcApp = currentState.calculatorApp ?: withContext(Dispatchers.IO) {
            repository.findCalculatorApp(indexed.enrichedApps)
        }
        val calApp = currentState.calendarApp ?: withContext(Dispatchers.IO) {
            repository.findCalendarApp(indexed.enrichedApps)
        }
        val clockApp = existingClock ?: withContext(Dispatchers.IO) {
            repository.findClockApp(indexed.enrichedApps)
        }

        applyPreparedSnapshot(
            PreparedIndexSnapshot(
                baseApps = indexed.baseApps,
                enrichedApps = indexed.enrichedApps,
                appMap = indexed.appMap,
                visibleApps = indexed.visibleApps,
                favoriteApps = indexed.favoriteApps,
                hiddenApps = indexed.hiddenApps,
                searchResults = indexed.searchResults,
                bucketCounts = indexed.bucketCounts,
                calculatorApp = calcApp,
                calendarApp = calApp,
                clockApp = clockApp,
                isDefaultLauncher = currentState.isDefaultLauncher,
                effectivePrefs = prefs,
                telemetry = indexed.telemetry,
            )
        )
    }

    private data class SystemAppsResolution(
        val calculatorApp: InstalledApp?,
        val calendarApp: InstalledApp?,
        val clockApp: InstalledApp?,
        val isDefaultLauncher: Boolean,
    )

    private data class IndexedSlice(
        val baseApps: List<InstalledApp>,
        val enrichedApps: List<InstalledApp>,
        val appMap: Map<Int, InstalledApp>,
        val visibleApps: List<InstalledApp>,
        val favoriteApps: List<InstalledApp>,
        val hiddenApps: List<InstalledApp>,
        val searchResults: List<InstalledApp>,
        val bucketCounts: IntArray,
        val telemetry: EngineTelemetry,
    )

    private fun buildIndexedSlice(
        baseApps: List<InstalledApp>,
        enrichedApps: List<InstalledApp>,
        appMap: Map<Int, InstalledApp>,
        prefs: LauncherPrefs,
        query: String,
    ): IndexedSlice {
        val visibleIds = engine.getFilteredIds(OndaNativeBridge.MODE_ALL_APPS)
        val favIds = engine.getFilteredIds(OndaNativeBridge.MODE_FAVORITES)
        val hiddenIds = engine.getFilteredIds(OndaNativeBridge.MODE_HIDDEN)
        val meta = engine.getBucketMeta()
        val counts = IntArray(OndaNativeBridge.RAIL_BUCKET_COUNT) { i ->
            val idx = i * 2 + 1
            if (idx < meta.size) meta[idx] else 0
        }

        val visibleApps = if (visibleIds.isNotEmpty() || enrichedApps.all { it.isHidden }) {
            resolveApps(visibleIds, appMap)
        } else {
            enrichedApps.filter { !it.isHidden }
        }
        val favApps = if (favIds.isNotEmpty() || prefs.favorites.isEmpty()) {
            resolveApps(favIds, appMap)
        } else {
            prefs.favorites.mapNotNull { pkg -> enrichedApps.firstOrNull { it.packageName == pkg && !it.isHidden } }
        }
        val hiddenApps = if (hiddenIds.isNotEmpty() || prefs.hidden.isEmpty()) {
            resolveApps(hiddenIds, appMap)
        } else {
            enrichedApps.filter { it.isHidden }
        }

        val searchResults = runSearch(query, visibleApps, appMap)
        return IndexedSlice(
            baseApps = baseApps,
            enrichedApps = enrichedApps,
            appMap = appMap,
            visibleApps = visibleApps,
            favoriteApps = favApps,
            hiddenApps = hiddenApps,
            searchResults = searchResults,
            bucketCounts = counts,
            telemetry = buildTelemetry(),
        )
    }

    private fun applyPreparedSnapshot(prepared: PreparedIndexSnapshot) {
        loadedBaseApps = prepared.baseApps
        appById = prepared.appMap
        cachedClockApp = prepared.clockApp
        hasIndexedOnce = true
        if (_uiState.value.surface == LauncherSurface.HOME) {
            OndaMediaListenerService.updateViewportWatch(
                isOnHome = true,
                packages = prepared.favoriteApps.mapTo(HashSet()) { it.packageName },
            )
        }
        _uiState.update {
            it.copy(
                isLoading = false,
                allApps = prepared.enrichedApps,
                visibleApps = prepared.visibleApps,
                favoriteApps = prepared.favoriteApps,
                hiddenApps = prepared.hiddenApps,
                searchResults = prepared.searchResults,
                calculatorApp = prepared.calculatorApp,
                calendarApp = prepared.calendarApp,
                bucketCounts = prepared.bucketCounts,
                prefs = prepared.effectivePrefs,
                telemetry = prepared.telemetry,
                isDefaultLauncher = prepared.isDefaultLauncher,
            )
        }
        saveCachedPinnedApps(prepared.favoriteApps)
        if (prepared.effectivePrefs.showAppIcons) {
            // Warm ONLY the 6-12 pinned Home apps; the rest stay untouched until scrolled into view.
            schedulePinnedIconPreload(prepared.favoriteApps)
        }
        requestFrame()
    }

    private fun loadCachedPinnedApps(): List<InstalledApp> {
        val raw = appContext.getSharedPreferences("onda_pinned_cache", android.content.Context.MODE_PRIVATE)
            .getString("pinned_tsv", null)
            .orEmpty()
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<InstalledApp>()
        for (line in raw.lineSequence()) {
            val parts = line.split('\t')
            if (parts.size < 4) continue
            val id = parts[0].toIntOrNull() ?: continue
            val label = parts[1].trim()
            val pkg = parts[2].trim()
            val act = parts[3].trim()
            if (label.isEmpty() || pkg.isEmpty()) continue
            out.add(
                InstalledApp(
                    id = id,
                    label = label,
                    packageName = pkg,
                    activityName = act,
                    isFavorite = true,
                    bucketIndex = 0,
                )
            )
        }
        return out
    }

    private fun saveCachedPinnedApps(favorites: List<InstalledApp>) {
        val tsv = buildString {
            for (app in favorites) {
                append(app.id).append('\t')
                    .append(app.label.replace('\t', ' ').replace('\n', ' ')).append('\t')
                    .append(app.packageName.replace('\t', ' ').replace('\n', ' ')).append('\t')
                    .append(app.activityName.replace('\t', ' ').replace('\n', ' ')).append('\n')
            }
        }
        appContext.getSharedPreferences("onda_pinned_cache", android.content.Context.MODE_PRIVATE)
            .edit()
            .putString("pinned_tsv", tsv)
            .apply()
    }

    private fun buildTelemetry(): EngineTelemetry = engine.readTelemetry().copy(
        isLowRamDevice = repository.isLowRamDevice,
        iconCacheKb = repository.cacheSizeKb(),
    )

    private fun runSearch(
        query: String,
        fallbackVisible: List<InstalledApp>,
        map: Map<Int, InstalledApp> = appById,
    ): List<InstalledApp> {
        if (!engine.isActive) {
            if (query.isBlank()) return fallbackVisible
            val q = query.trim().lowercase()
            val qCompact = q.filter { it.isLetterOrDigit() }
            return fallbackVisible.filter { app ->
                val labelLower = app.label.lowercase()
                labelLower.contains(q) ||
                    (qCompact.isNotEmpty() && labelLower.filter { it.isLetterOrDigit() }.contains(qCompact)) ||
                    app.packageName.lowercase().contains(q)
            }
        }
        val rankedIds = engine.searchAppIds(query)
        val ranked = resolveApps(rankedIds, map)
        if (ranked.isNotEmpty()) return ranked
        if (query.isBlank()) return fallbackVisible
        val q = query.trim().lowercase()
        val qCompact = q.filter { it.isLetterOrDigit() }
        return fallbackVisible.filter { app ->
            val labelLower = app.label.lowercase()
            labelLower.contains(q) ||
                (qCompact.isNotEmpty() && labelLower.filter { it.isLetterOrDigit() }.contains(qCompact)) ||
                app.packageName.lowercase().contains(q)
        }
    }

    private fun resolveApps(
        ids: IntArray,
        map: Map<Int, InstalledApp> = appById,
    ): List<InstalledApp> = buildList(ids.size) {
        for (id in ids) {
            map[id]?.let(::add)
        }
    }

    fun onQueryChanged(rawQuery: String) {
        val query = rawQuery.take(SmartSearchEngine.MAX_QUERY_LENGTH)
        val normalized = WebSuggestHelper.normalizeQuery(query)
        val instantMath = SmartSearchEngine.evaluateCalculation(query)
        val shouldRunSmart = query.length >= 3 && instantMath == null
        val shouldFetchWeb = _uiState.value.prefs.enableWebSuggestions && normalized.length >= 2
        val online = shouldFetchWeb && WebSuggestHelper.isNetworkAvailable(appContext)
        val cachedWeb = if (online) WebSuggestHelper.getCachedSuggestions(normalized) else null
        _uiState.update {
            it.copy(
                searchQuery = query,
                webSuggestions = when {
                    !online -> emptyList()
                    cachedWeb != null -> cachedWeb
                    else -> it.webSuggestions
                },
                showWebSuggestions = online,
                smartResult = if (query.isBlank()) null else instantMath,
                isSmartSearching = shouldRunSmart,
            )
        }
        scheduleFuzzySearch(query, debounceMs = if (query.isBlank()) 0L else 180L)
        smartSearchJob?.cancel()
        if (shouldRunSmart) {
            smartSearchJob = viewModelScope.launch {
                // Debounce ML Kit NLP calls so rapid typing stays silky on budget CPUs.
                delay(260L)
                val evaluated = smartEngine.evaluate(query)
                if (_uiState.value.searchQuery == query) {
                    _uiState.update {
                        it.copy(
                            smartResult = evaluated,
                            isSmartSearching = false,
                        )
                    }
                }
            }
        }
        webSuggestJob?.cancel()
        if (online && cachedWeb == null) {
            webSuggestJob = viewModelScope.launch {
                delay(220L)
                val result = withContext(Dispatchers.IO) {
                    WebSuggestHelper.fetchSuggestions(appContext, normalized)
                }
                withContext(Dispatchers.Main) {
                    if (_uiState.value.searchQuery == query) {
                        _uiState.update {
                            it.copy(
                                showWebSuggestions = result.isOnline,
                                webSuggestions = if (result.isOnline) result.suggestions else emptyList(),
                            )
                        }
                    }
                }
            }
        }
    }

    fun openWebSearch(rawQuery: String) {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return
        closeSearch()
        if (!WebSuggestHelper.openGoogleSearch(appContext, trimmed)) {
            Toast.makeText(appContext, appContext.getString(R.string.search_open_browser_error), Toast.LENGTH_SHORT).show()
        }
    }

    fun openCalculator() {
        val calc = _uiState.value.calculatorApp
        closeSearch()
        if (!repository.openCalculator(calc)) {
            Toast.makeText(appContext, "No calculator app found", Toast.LENGTH_SHORT).show()
        }
    }

    fun openCalendarAtDate(epochMillis: Long) {
        val cal = _uiState.value.calendarApp
        closeSearch()
        if (!repository.openCalendarAtDate(epochMillis, cal)) {
            Toast.makeText(appContext, "No calendar app found", Toast.LENGTH_SHORT).show()
        }
    }

    fun openClock() {
        viewModelScope.launch {
            val clock = cachedClockApp ?: withContext(Dispatchers.IO) {
                repository.findClockApp(_uiState.value.allApps)
            }.also { cachedClockApp = it }
            if (!repository.openClock(clock)) {
                Toast.makeText(appContext, "No clock app found", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun openSurface(surface: LauncherSurface) {
        val state = _uiState.value
        if (surface == LauncherSurface.HOME) {
            OndaMediaListenerService.updateViewportWatch(
                isOnHome = true,
                packages = state.favoriteApps.mapTo(HashSet()) { it.packageName },
            )
        } else {
            OndaMediaListenerService.updateViewportWatch(
                isOnHome = false,
                packages = emptySet(),
            )
        }
        _uiState.update {
            it.copy(
                surface = surface,
                appNotifications = if (it.hasNotificationAccess) OndaMediaListenerService.getSnapshot() else emptyMap(),
            )
        }
        if (surface == LauncherSurface.ALL_APPS) {
            engine.snapScroll(0f)
        }
        requestFrame()
    }

    fun onVisiblePackagesChanged(packages: Set<String>) {
        if (_uiState.value.surface == LauncherSurface.ALL_APPS) {
            OndaMediaListenerService.updateViewportWatch(
                isOnHome = false,
                packages = packages,
            )
        }
    }

    private fun scheduleFuzzySearch(query: String, debounceMs: Long) {
        fuzzySearchJob?.cancel()
        val visibleSnapshot = _uiState.value.visibleApps
        val mapSnapshot = appById
        fuzzySearchJob = viewModelScope.launch(Dispatchers.Default) {
            if (debounceMs > 0L) delay(debounceMs)
            val ranked = runSearch(query, visibleSnapshot, mapSnapshot)
            withContext(Dispatchers.Main) {
                if (_uiState.value.searchQuery == query) {
                    _uiState.update { it.copy(searchResults = ranked) }
                }
            }
        }
    }

    fun openSearch() {
        smartEngine.warmupModel()
        engine.setSearchOpen(true)
        _uiState.update {
            it.copy(
                isSearchOpen = true,
                isIslandExpanded = false,
            )
        }
        scheduleFuzzySearch(_uiState.value.searchQuery, debounceMs = 0L)
        requestFrame()
    }

    fun closeSearch() {
        fuzzySearchJob?.cancel()
        smartSearchJob?.cancel()
        webSuggestJob?.cancel()
        engine.setSearchOpen(false)
        _uiState.update {
            it.copy(
                isSearchOpen = false,
                searchQuery = "",
                webSuggestions = emptyList(),
                showWebSuggestions = false,
                smartResult = null,
                isSmartSearching = false,
            )
        }
        requestFrame()
    }

    fun openSettings() {
        _uiState.update {
            it.copy(
                isSettingsOpen = true,
                isIslandExpanded = false,
                hasNotificationAccess = mediaObserver.hasNotificationAccess(),
            )
        }
        refreshDefaultLauncherStatus()
    }

    fun closeSettings() {
        _uiState.update { it.copy(isSettingsOpen = false) }
    }

    fun openAppMenu(app: InstalledApp) {
        _uiState.update { it.copy(selectedAppForMenu = app) }
    }

    fun closeAppMenu() {
        _uiState.update { it.copy(selectedAppForMenu = null) }
    }

    fun toggleFavorite(app: InstalledApp) {
        viewModelScope.launch {
            preferences.toggleFavorite(app.packageName)
            closeAppMenu()
        }
    }

    fun toggleHidden(app: InstalledApp) {
        viewModelScope.launch {
            preferences.toggleHidden(app.packageName)
            closeAppMenu()
        }
    }

    fun openAppInfo(app: InstalledApp) {
        repository.openAppInfo(app)
        closeAppMenu()
    }

    fun uninstallApp(app: InstalledApp) {
        repository.uninstallApp(app)
        closeAppMenu()
    }

    private var applyWallpaperJob: Job? = null

    fun setThemeMode(mode: OndaThemeMode) {
        viewModelScope.launch { preferences.setThemeMode(mode) }
    }

    fun setWallpaperKey(key: String) {
        viewModelScope.launch { preferences.setWallpaperKey(key) }
    }

    fun refreshSystemWallpaperPalette() {
        viewModelScope.launch {
            val palette = withContext(Dispatchers.IO) {
                SystemWallpaperColorsHelper.readPalette(appContext)
            }
            _uiState.update { it.copy(systemWallpaperPalette = palette) }
        }
    }

    fun applyCurrentWallpaperToSystem() {
        if (applyWallpaperJob?.isActive == true) return
        val prefs = _uiState.value.prefs
        val option = com.example.ui.theme.WallpaperCatalog.resolve(prefs.wallpaperKey, prefs.themeMode)
        if (option.isSystemWallpaper) return
        applyWallpaperJob = viewModelScope.launch {
            val applied = withContext(Dispatchers.IO) {
                SystemWallpaperHelper.applyWallpaper(appContext, option)
            }
            if (applied) {
                refreshSystemWallpaperPalette()
            }
            val msgRes = if (applied) {
                R.string.wallpaper_applied_toast
            } else {
                R.string.wallpaper_apply_failed_toast
            }
            Toast.makeText(appContext, appContext.getString(msgRes), Toast.LENGTH_SHORT).show()
        }
    }

    fun setFontStyle(style: com.example.ui.theme.OndaFontStyle) {
        viewModelScope.launch { preferences.setFontStyle(style) }
    }

    fun setFontFamilyKey(key: String) {
        viewModelScope.launch { preferences.setFontFamilyKey(key) }
    }

    fun setPhysicsPreset(preset: PhysicsPreset) {
        engine.setPhysicsPreset(preset)
        viewModelScope.launch { preferences.setPhysicsPreset(preset) }
        _uiState.update { it.copy(telemetry = buildTelemetry()) }
        requestFrame()
    }

    fun setShowIcons(show: Boolean) {
        viewModelScope.launch { preferences.setShowIcons(show) }
    }

    fun setShowWavePreview(show: Boolean) {
        viewModelScope.launch { preferences.setShowWavePreview(show) }
    }

    fun set24HourClock(use24h: Boolean) {
        viewModelScope.launch { preferences.set24HourClock(use24h) }
    }

    fun setEnableHaptics(enable: Boolean) {
        viewModelScope.launch { preferences.setEnableHaptics(enable) }
    }

    fun setDynamicIslandEnabled(enable: Boolean) {
        if (!enable) {
            _uiState.update { it.copy(previewTrack = null, previewCall = null, isIslandExpanded = false) }
        }
        viewModelScope.launch { preferences.setDynamicIslandEnabled(enable) }
    }

    fun setWebSuggestionsEnabled(enable: Boolean) {
        if (!enable) {
            webSuggestJob?.cancel()
            _uiState.update { it.copy(webSuggestions = emptyList(), showWebSuggestions = false) }
        }
        viewModelScope.launch { preferences.setWebSuggestionsEnabled(enable) }
    }

    fun setRailOnLeft(onLeft: Boolean) {
        viewModelScope.launch { preferences.setRailOnLeft(onLeft) }
    }

    fun enterHomeLayoutEdit() {
        _uiState.update {
            it.copy(
                surface = LauncherSurface.HOME,
                isSettingsOpen = false,
                isSearchOpen = false,
                selectedAppForMenu = null,
                isIslandExpanded = false,
                isHomeLayoutEditing = true,
            )
        }
    }

    fun exitHomeLayoutEdit() {
        _uiState.update { it.copy(isHomeLayoutEditing = false) }
    }

    fun saveHomeLayoutPositions(clockY: Float, appsY: Float) {
        viewModelScope.launch {
            preferences.setHomeLayoutPositions(clockY, appsY)
        }
    }

    fun resetHomeLayoutPositions() {
        viewModelScope.launch {
            preferences.resetHomeLayoutPositions()
        }
    }

    fun toggleIslandExpanded() {
        _uiState.update { it.copy(isIslandExpanded = !it.isIslandExpanded) }
    }

    fun collapseIsland() {
        if (_uiState.value.isIslandExpanded) {
            _uiState.update { it.copy(isIslandExpanded = false) }
        }
    }

    private var previewTrackIndex = 0

    private val previewTracks = listOf(
        "Midnight Drive" to "Preview · Synthwave",
        "Quiet Horizons" to "Preview · Ambient",
        "City Rain" to "Preview · Lo-fi",
    )

    fun previewMusicIsland() {
        previewTrackIndex = 0
        val (title, artist) = previewTracks[previewTrackIndex]
        _uiState.update {
            it.copy(
                previewCall = null,
                previewTrack = MediaTrackState(
                    packageName = "preview.music",
                    title = title,
                    artist = artist,
                    artwork = null,
                    isPlaying = true,
                    canSkipNext = true,
                    canSkipPrevious = true,
                ),
                isSettingsOpen = false,
                isIslandExpanded = false,
            )
        }
    }

    fun previewCallIsland() {
        val nowMs = System.currentTimeMillis()
        val elapsedMs = SystemClock.elapsedRealtime()
        _uiState.update {
            it.copy(
                previewTrack = null,
                previewCall = CallIslandState(
                    key = "preview_call",
                    packageName = "preview.call",
                    title = "Alex (Preview)",
                    subtitle = "Ongoing call",
                    isIncoming = false,
                    startTimeMs = nowMs,
                    startElapsedMs = elapsedMs,
                    canEndCall = true,
                ),
                isSettingsOpen = false,
                isIslandExpanded = false,
            )
        }
    }

    fun stopIslandPreview() {
        _uiState.update {
            it.copy(
                previewTrack = null,
                previewCall = null,
                isIslandExpanded = false,
            )
        }
    }

    fun mediaTogglePlayPause() {
        if (_uiState.value.mediaTrack != null) {
            mediaObserver.togglePlayPause()
        } else {
            _uiState.update { state ->
                val p = state.previewTrack ?: return@update state
                state.copy(previewTrack = p.copy(isPlaying = !p.isPlaying))
            }
        }
    }

    fun mediaSkipNext() {
        if (_uiState.value.mediaTrack != null) {
            mediaObserver.skipNext()
        } else if (_uiState.value.previewTrack != null) {
            previewTrackIndex = (previewTrackIndex + 1) % previewTracks.size
            val (title, artist) = previewTracks[previewTrackIndex]
            _uiState.update { state ->
                val p = state.previewTrack ?: return@update state
                state.copy(previewTrack = p.copy(title = title, artist = artist, isPlaying = true))
            }
        }
    }

    fun mediaSkipPrevious() {
        if (_uiState.value.mediaTrack != null) {
            mediaObserver.skipPrevious()
        } else if (_uiState.value.previewTrack != null) {
            previewTrackIndex = (previewTrackIndex - 1 + previewTracks.size) % previewTracks.size
            val (title, artist) = previewTracks[previewTrackIndex]
            _uiState.update { state ->
                val p = state.previewTrack ?: return@update state
                state.copy(previewTrack = p.copy(title = title, artist = artist, isPlaying = true))
            }
        }
    }

    fun openMediaApp() {
        collapseIsland()
        if (_uiState.value.mediaTrack != null) {
            if (!mediaObserver.openActiveApp()) {
                Toast.makeText(appContext, "Could not open music app", Toast.LENGTH_SHORT).show()
            }
        } else if (_uiState.value.previewTrack != null) {
            Toast.makeText(appContext, "Preview mode: opens your music app on a real track", Toast.LENGTH_SHORT).show()
        }
    }

    fun openActiveCall() {
        collapseIsland()
        if (_uiState.value.activeCall != null) {
            if (!OndaMediaListenerService.openActiveCall(appContext)) {
                Toast.makeText(appContext, "Could not open call screen", Toast.LENGTH_SHORT).show()
            }
        } else if (_uiState.value.previewCall != null) {
            Toast.makeText(appContext, "Preview mode: opens your dialer during a real call", Toast.LENGTH_SHORT).show()
        }
    }

    fun endActiveCall() {
        if (_uiState.value.activeCall != null) {
            OndaMediaListenerService.endActiveCall()
        } else {
            _uiState.update { it.copy(previewCall = null) }
        }
        collapseIsland()
    }

    fun openNotificationListenerSettings() {
        val intent = mediaObserver.createNotificationAccessIntent()
        if (!runCatching { appContext.startActivity(intent); true }.getOrDefault(false)) {
            Toast.makeText(appContext, "Could not open Notification Access settings", Toast.LENGTH_SHORT).show()
        }
    }

    fun createHomeRoleIntent(): Intent? = repository.createHomeRoleRequestIntent()

    fun openHomeSettings() {
        repository.openHomeSettings()
    }

    fun refreshDefaultLauncherStatus() {
        viewModelScope.launch {
            val wasDefault = _uiState.value.isDefaultLauncher
            val isDefault = withContext(Dispatchers.IO) {
                repository.isDefaultLauncher()
            }
            val telemetry = withContext(Dispatchers.Default) {
                buildTelemetry()
            }
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        isDefaultLauncher = isDefault,
                        telemetry = telemetry,
                    )
                }
                if (!wasDefault && isDefault) {
                    reloadInstalledAppsDebounced()
                }
            }
        }
    }

    fun onRailTouchStateChanged(active: Boolean) {
        _uiState.update { it.copy(activeRailTouch = active) }
        requestFrame()
    }

    /** Ultra-cheap per-frame update touching ONLY Snapshot state (never full UiState). */
    fun onFrameStepped(snapshot: FrameSnapshot, tick: Long) {
        val prevSearch = frameSnapshot.searchProgress
        frameSnapshot = snapshot
        frameTick = tick
        val isOpeningFromGesture = snapshot.searchProgress > prevSearch + 0.005f
        if (isOpeningFromGesture && snapshot.searchProgress > 0.08f &&
            !_uiState.value.isSearchOpen && _uiState.value.launchingApp == null
        ) {
            openSearch()
        }
    }

    fun launchWithSpringTransition(app: InstalledApp, anchorY: Float) {
        val now = System.currentTimeMillis()
        fuzzySearchJob?.cancel()
        smartSearchJob?.cancel()
        webSuggestJob?.cancel()
        engine.recordLaunch(app.packageName, now)
        _uiState.update {
            it.copy(
                launchingApp = null,
                isSearchOpen = false,
                selectedAppForMenu = null,
                searchQuery = "",
                webSuggestions = emptyList(),
                showWebSuggestions = false,
                smartResult = null,
            )
        }
        val ok = repository.launchApp(app)
        if (!ok) {
            Toast.makeText(appContext, "Could not open ${app.label}", Toast.LENGTH_SHORT).show()
        }
        viewModelScope.launch {
            preferences.recordLaunch(app.packageName, now)
        }
    }

    fun refreshTelemetry() {
        viewModelScope.launch {
            val telemetry = withContext(Dispatchers.Default) { buildTelemetry() }
            _uiState.update { it.copy(telemetry = telemetry) }
        }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            Toast.makeText(appContext, "Checking for updates...", Toast.LENGTH_SHORT).show()
            val result = com.example.data.OtaUpdateHelper.checkForUpdate()
            result.onSuccess { info ->
                if (info.isUpdateAvailable) {
                    Toast.makeText(
                        appContext,
                        "Update available: ${info.latestVersion}",
                        Toast.LENGTH_LONG,
                    ).show()
                    val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(info.downloadUrl)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { appContext.startActivity(intent) }
                } else {
                    Toast.makeText(
                        appContext,
                        "You're on the latest version (${info.latestVersion})",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }.onFailure {
                Toast.makeText(
                    appContext,
                    "Could not check for updates",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    override fun onCleared() {
        launcherCallbackSubscription?.close()
        launcherCallbackSubscription = null
        wallpaperColorsSubscription?.close()
        wallpaperColorsSubscription = null
        pinnedPreloadJob?.cancel()
        iconPrefetchJob?.cancel()
        fuzzySearchJob?.cancel()
        smartSearchJob?.cancel()
        webSuggestJob?.cancel()
        reloadDebounceJob?.cancel()
        mediaObserver.stop()
        smartEngine.close()
        engine.close()
        super.onCleared()
    }
}
