package com.example.ui.screens

import android.app.Activity
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Scale
import com.example.R
import com.example.model.LauncherSurface
import com.example.ui.components.AlphabetWaveRail
import com.example.ui.components.AppActionSheet
import com.example.ui.components.AppLaunchTransitionOverlay
import com.example.ui.components.LocalAppIconLoader
import com.example.ui.components.DynamicIslandPill
import com.example.ui.components.SearchOverlay
import com.example.ui.components.SettingsSheet
import com.example.ui.theme.OndaThemeMode
import com.example.viewmodel.LauncherViewModel

@Composable
fun LauncherRootScreen(viewModel: LauncherViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pulse by viewModel.needsFramePulse.collectAsStateWithLifecycle()
    val frame = viewModel.frameSnapshot
    val tick = viewModel.frameTick
    val view = LocalView.current
    val density = LocalDensity.current

    // Default HOME launcher: pressing Back on Home must be a no-op (never finish/relaunch MainActivity).
    BackHandler(enabled = state.surface == LauncherSurface.HOME) {
        when {
            state.isHomeLayoutEditing -> viewModel.exitHomeLayoutEdit()
            state.selectedAppForMenu != null -> viewModel.closeAppMenu()
            state.isSettingsOpen -> viewModel.closeSettings()
            state.isSearchOpen -> viewModel.closeSearch()
            state.isIslandExpanded -> viewModel.toggleIslandExpanded()
            else -> Unit
        }
    }

    // Sync system bar icon contrast with Obsidian / OLED / Paper / adaptive System wallpaper.
    val useLightBars = when (state.prefs.themeMode) {
        OndaThemeMode.PAPER -> true
        OndaThemeMode.SYSTEM -> state.systemWallpaperPalette.isLightWallpaper
        OndaThemeMode.OBSIDIAN, OndaThemeMode.OLED -> false
    }
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = useLightBars
            isAppearanceLightNavigationBars = useLightBars
        }
    }

    // Dynamic accessible row height scales gently with system fontScale so large text never clips.
    val accessibleRowHeightDp = (56f * density.fontScale.coerceIn(1f, 1.35f)).dp

    // Track real viewport dimensions for the Rust engine layout & scroll bounds math.
    var rootWidthPx by remember { mutableFloatStateOf(1080f) }
    var rootHeightPx by remember { mutableFloatStateOf(2400f) }
    var rowHeightPx by remember { mutableFloatStateOf(with(density) { accessibleRowHeightDp.toPx() }) }
    var headerHeightPx by remember { mutableFloatStateOf(0f) }
    var railTopPx by remember { mutableFloatStateOf(with(density) { 120.dp.toPx() }) }
    var railBottomPx by remember { mutableFloatStateOf(with(density) { 700.dp.toPx() }) }
    var homeAppsTopInRootPx by remember { mutableFloatStateOf(0f) }

    val statusTopPx = WindowInsets.statusBars.asPaddingValues().calculateTopPadding().value * density.density
    val navBottomPx = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().value * density.density
    val safeAreaHeightPx = (rootHeightPx - statusTopPx - navBottomPx).coerceAtLeast(with(density) { 240.dp.toPx() })
    val minStartLocalPx = with(density) { 56.dp.toPx() }
    val minListViewportPx = (safeAreaHeightPx * 0.36f).coerceAtLeast(with(density) { 220.dp.toPx() })
    val maxStartLocalPx = (safeAreaHeightPx - minListViewportPx).coerceAtLeast(minStartLocalPx)
    val sharedStartLocalPx = if (homeAppsTopInRootPx > 0f) {
        (homeAppsTopInRootPx - statusTopPx).coerceIn(minStartLocalPx, maxStartLocalPx)
    } else {
        (safeAreaHeightPx * 0.38f).coerceIn(minStartLocalPx, maxStartLocalPx)
    }
    val sharedStartRootPx = statusTopPx + sharedStartLocalPx
    val listViewportHeightPx = (safeAreaHeightPx - sharedStartLocalPx).coerceAtLeast(rowHeightPx)
    val effectiveHeaderHeightPx = sharedStartLocalPx

    LaunchedEffect(rootWidthPx, rootHeightPx, rowHeightPx, effectiveHeaderHeightPx, statusTopPx, navBottomPx, railTopPx, railBottomPx) {
        viewModel.engine.configureViewport(
            widthPx = rootWidthPx.coerceAtLeast(240f),
            heightPx = rootHeightPx.coerceAtLeast(360f),
            density = density.density,
            rowHeightPx = rowHeightPx.coerceAtLeast(60f),
            topInsetPx = statusTopPx + effectiveHeaderHeightPx,
            bottomInsetPx = navBottomPx,
            railTopPx = railTopPx,
            railBottomPx = railBottomPx,
        )
    }

    val lifecycleOwner = LocalLifecycleOwner.current

    // Zero-idle-CPU Rust spring frame loop: stops when springs settle AND halts completely off-screen.
    LaunchedEffect(lifecycleOwner, pulse, state.activeRailTouch) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var lastNanos = 0L
            var localTick = viewModel.frameTick
            var keepRunning = true
            while (keepRunning) {
                val active = withFrameNanos { frameNanos ->
                    val dt = if (lastNanos == 0L) 1f / 60f else ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNanos = frameNanos
                    val (animating, snapshot) = viewModel.engine.stepFrame(dt)
                    localTick++
                    viewModel.onFrameStepped(snapshot, localTick)
                    animating || state.activeRailTouch
                }
                keepRunning = active
            }
        }
    }

    val homeRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.refreshDefaultLauncherStatus()
    }

    val searchBlurRadius by animateDpAsState(
        targetValue = if (state.isSearchOpen) {
            if (state.telemetry.isLowRamDevice) 10.dp else 14.dp
        } else {
            0.dp
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "search_backdrop_blur",
    )

    val isSystemWallpaperActive = state.prefs.themeMode == OndaThemeMode.SYSTEM
    CompositionLocalProvider(LocalAppIconLoader provides viewModel.iconLoader) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                if (isSystemWallpaperActive) Color.Transparent else MaterialTheme.colorScheme.background,
            )
            .onGloballyPositioned { coords ->
                rootWidthPx = coords.size.width.toFloat().coerceAtLeast(1f)
                rootHeightPx = coords.size.height.toFloat().coerceAtLeast(1f)
            },
    ) {
        val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && searchBlurRadius > 0.dp) {
            Modifier.blur(
                radius = searchBlurRadius,
                edgeTreatment = BlurredEdgeTreatment.Rectangle,
            )
        } else {
            Modifier
        }

        Box(modifier = Modifier.fillMaxSize().then(blurModifier)) {
            // Low-RAM-aware backdrop: transparent live system wallpaper or curated RGB_565 backdrop
            WallpaperBackdrop(
                themeMode = state.prefs.themeMode,
                wallpaperKey = state.prefs.wallpaperKey,
                systemPalette = state.systemWallpaperPalette,
                widthPx = rootWidthPx.toInt().coerceAtLeast(360),
                heightPx = rootHeightPx.toInt().coerceAtLeast(640),
                isLowRamDevice = state.telemetry.isLowRamDevice,
            )

        if (state.isLoading) {
            androidx.compose.foundation.layout.Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                LinearProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .width(160.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
            }
        } else {
            AnimatedContent(
                targetState = state.surface,
                transitionSpec = {
                    if (targetState == LauncherSurface.ALL_APPS) {
                        (fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                            slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it / 18 }) togetherWith
                            fadeOut(spring(stiffness = Spring.StiffnessMedium))
                    } else {
                        fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) togetherWith
                            (fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                                slideOutVertically(spring(stiffness = Spring.StiffnessMedium)) { it / 18 })
                    }
                },
                label = "surface_transition",
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) { surface ->
                when (surface) {
                    LauncherSurface.HOME -> LauncherHomeContent(
                        engine = viewModel.engine,
                        favorites = state.favoriteApps,
                        allApps = state.visibleApps,
                        totalVisibleApps = state.visibleApps.size,
                        showIcons = state.prefs.showAppIcons,
                        use24HourClock = state.prefs.use24HourClock,
                        railOnLeft = state.prefs.railOnLeft,
                        clockYFraction = state.prefs.homeClockYFraction,
                        appsYFraction = state.prefs.homeAppsYFraction,
                        isLayoutEditing = state.isHomeLayoutEditing,
                        appNotifications = state.appNotifications,
                        frame = frame,
                        animationTick = tick,
                        onLaunchApp = { app, anchorY -> viewModel.launchWithSpringTransition(app, anchorY) },
                        onLongPressApp = viewModel::openAppMenu,
                        onOpenSearch = viewModel::openSearch,
                        onOpenSettings = viewModel::openSettings,
                        onOpenClock = viewModel::openClock,
                        onSaveLayoutPositions = viewModel::saveHomeLayoutPositions,
                        onResetLayoutPositions = viewModel::resetHomeLayoutPositions,
                        onExitLayoutEdit = viewModel::exitHomeLayoutEdit,
                        onAppsTopMeasured = { topPx -> homeAppsTopInRootPx = topPx },
                        onRequestFrame = viewModel::requestFrame,
                    )

                    LauncherSurface.ALL_APPS -> AllAppsWaveContent(
                        engine = viewModel.engine,
                        apps = state.visibleApps,
                        showIcons = state.prefs.showAppIcons,
                        railOnLeft = state.prefs.railOnLeft,
                        appNotifications = state.appNotifications,
                        frame = frame,
                        animationTick = tick,
                        rowHeightDp = accessibleRowHeightDp,
                        topPaddingPx = sharedStartLocalPx,
                        onLaunchApp = { app, anchorY -> viewModel.launchWithSpringTransition(app, anchorY) },
                        onLongPressApp = viewModel::openAppMenu,
                        onBackHome = { viewModel.openSurface(LauncherSurface.HOME) },
                        onRequestFrame = viewModel::requestFrame,
                        onRowHeightMeasured = { rh, hh ->
                            rowHeightPx = rh
                            headerHeightPx = hh
                        },
                        onVisiblePackagesChanged = viewModel::onVisiblePackagesChanged,
                        onPrefetchIcons = viewModel::prefetchVisibleIcons,
                    )
                }
            }

            if (!state.isSearchOpen && !state.isHomeLayoutEditing) {
                val maxListScrollPx = ((state.visibleApps.size * rowHeightPx) - listViewportHeightPx + rowHeightPx * 0.5f)
                    .coerceAtLeast(0f)
                val syncedListBucket = remember(state.visibleApps, frame.scrollY, rowHeightPx, listViewportHeightPx, maxListScrollPx) {
                    if (state.visibleApps.isEmpty() || rowHeightPx <= 1f) {
                        0
                    } else {
                        val progress = if (maxListScrollPx > 1f) (frame.scrollY / maxListScrollPx).coerceIn(0f, 1f) else 0f
                        val focusOffsetInViewport = progress * (listViewportHeightPx - rowHeightPx).coerceAtLeast(0f)
                        val focusRowIdx = ((frame.scrollY + focusOffsetInViewport) / rowHeightPx)
                            .toInt()
                            .coerceIn(0, state.visibleApps.lastIndex)
                        state.visibleApps[focusRowIdx].bucketIndex
                    }
                }
                AlphabetWaveRail(
                    engine = viewModel.engine,
                    apps = state.visibleApps,
                    bucketCounts = state.bucketCounts,
                    animationTick = tick,
                    activeBucket = if (state.activeRailTouch) frame.activeBucket else syncedListBucket,
                    waveProgress = frame.waveProgress,
                    waveFocusY = frame.waveFocusY,
                    showWavePreview = state.prefs.showWavePreview,
                    enableHaptics = state.prefs.enableHaptics,
                    railOnLeft = state.prefs.railOnLeft,
                    isOnHome = state.surface == LauncherSurface.HOME,
                    preferredTopRootPx = if (homeAppsTopInRootPx > 0f) homeAppsTopInRootPx else sharedStartRootPx,
                    rowHeightPx = rowHeightPx,
                    viewportTopRootPx = sharedStartRootPx,
                    viewportHeightPx = listViewportHeightPx,
                    onRailBoundsChanged = { top, bottom ->
                        railTopPx = top
                        railBottomPx = bottom
                    },
                    onGoHome = {
                        if (state.surface != LauncherSurface.HOME) {
                            viewModel.openSurface(LauncherSurface.HOME)
                        }
                        viewModel.onRailTouchStateChanged(true)
                    },
                    onScrubStart = {
                        if (state.surface != LauncherSurface.ALL_APPS) {
                            viewModel.openSurface(LauncherSurface.ALL_APPS)
                        }
                        viewModel.onRailTouchStateChanged(true)
                    },
                    onScrubEnd = {
                        viewModel.onRailTouchStateChanged(false)
                    },
                    onRequestFrame = viewModel::requestFrame,
                    modifier = Modifier
                        .align(if (state.prefs.railOnLeft) Alignment.CenterStart else Alignment.CenterEnd)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(
                            top = 12.dp,
                            bottom = 12.dp,
                            start = if (state.prefs.railOnLeft) 2.dp else 0.dp,
                            end = if (state.prefs.railOnLeft) 0.dp else 2.dp,
                        ),
                )
            }
        }

        }

        DynamicIslandPill(
            call = state.activeCall ?: state.previewCall,
            track = state.mediaTrack ?: state.previewTrack,
            visible = !state.isSearchOpen && state.prefs.enableDynamicIsland && state.launchingApp == null,
            expanded = state.isIslandExpanded,
            enableHaptics = state.prefs.enableHaptics,
            onToggleExpand = viewModel::toggleIslandExpanded,
            onCollapse = viewModel::collapseIsland,
            onTogglePlayPause = viewModel::mediaTogglePlayPause,
            onSkipNext = viewModel::mediaSkipNext,
            onSkipPrevious = viewModel::mediaSkipPrevious,
            onOpenMediaApp = viewModel::openMediaApp,
            onOpenCall = viewModel::openActiveCall,
            onEndCall = viewModel::endActiveCall,
        )

        if (state.isSearchOpen) {
            SearchOverlay(
                visible = true,
                query = state.searchQuery,
                searchResults = state.searchResults,
                webSuggestions = state.webSuggestions,
                showWebSuggestions = state.showWebSuggestions,
                showAppIcons = state.prefs.showAppIcons,
                smartResult = state.smartResult,
                isSmartSearching = state.isSmartSearching,
                calculatorApp = state.calculatorApp,
                calendarApp = state.calendarApp,
                onQueryChanged = viewModel::onQueryChanged,
                onLaunchApp = { app -> viewModel.launchWithSpringTransition(app, rootHeightPx * 0.5f) },
                onLongPressApp = viewModel::openAppMenu,
                onOpenWebSearch = viewModel::openWebSearch,
                onOpenCalculator = viewModel::openCalculator,
                onOpenCalendarAtDate = viewModel::openCalendarAtDate,
                onDismiss = viewModel::closeSearch,
            )
        }

        if (state.launchingApp != null) {
            AppLaunchTransitionOverlay(
                launchingApp = state.launchingApp,
                progress = frame.appOpenProgress,
            )
        }

        state.selectedAppForMenu?.let { app ->
            AppActionSheet(
                app = app,
                onLaunch = { viewModel.launchWithSpringTransition(it, rootHeightPx * 0.5f) },
                onToggleFavorite = viewModel::toggleFavorite,
                onToggleHidden = viewModel::toggleHidden,
                onOpenInfo = viewModel::openAppInfo,
                onUninstall = viewModel::uninstallApp,
                onDismiss = viewModel::closeAppMenu,
            )
        }

        if (state.isSettingsOpen) {
            SettingsSheet(
                prefs = state.prefs,
                hiddenApps = state.hiddenApps,
                isDefaultLauncher = state.isDefaultLauncher,
                hasNotificationAccess = state.hasNotificationAccess,
                systemFonts = state.availableSystemFonts,
                systemWallpaperPalette = state.systemWallpaperPalette,
                isPreviewMusicActive = state.previewTrack != null,
                isPreviewCallActive = state.previewCall != null,
                onSelectTheme = viewModel::setThemeMode,
                onSelectWallpaper = viewModel::setWallpaperKey,
                onApplyWallpaper = viewModel::applyCurrentWallpaperToSystem,
                onSelectFontFamily = viewModel::setFontFamilyKey,
                onSelectFontStyle = viewModel::setFontStyle,
                onSelectPreset = viewModel::setPhysicsPreset,
                onToggleShowIcons = viewModel::setShowIcons,
                onToggleWavePreview = viewModel::setShowWavePreview,
                onToggle24hClock = viewModel::set24HourClock,
                onToggleHaptics = viewModel::setEnableHaptics,
                onToggleDynamicIsland = viewModel::setDynamicIslandEnabled,
                onToggleWebSuggestions = viewModel::setWebSuggestionsEnabled,
                onSelectRailOnLeft = viewModel::setRailOnLeft,
                onEditHomeLayout = viewModel::enterHomeLayoutEdit,
                onOpenMediaAccess = viewModel::openNotificationListenerSettings,
                onPreviewMusic = viewModel::previewMusicIsland,
                onPreviewCall = viewModel::previewCallIsland,
                onCheckUpdates = viewModel::checkForUpdates,
                onStopPreview = viewModel::stopIslandPreview,
                onUnhideApp = viewModel::toggleHidden,
                onSetDefaultLauncher = {
                    val intent = viewModel.createHomeRoleIntent()
                    if (intent != null) {
                        homeRoleLauncher.launch(intent)
                    } else {
                        viewModel.openHomeSettings()
                    }
                },
                onRefreshApps = viewModel::reloadInstalledApps,
                onDismiss = viewModel::closeSettings,
            )
        }
    }
    }
}

@Composable
private fun WallpaperBackdrop(
    themeMode: OndaThemeMode,
    wallpaperKey: String,
    systemPalette: com.example.data.SystemWallpaperPalette,
    widthPx: Int,
    heightPx: Int,
    isLowRamDevice: Boolean,
) {
    val context = LocalContext.current
    val option = remember(themeMode, wallpaperKey) {
        com.example.ui.theme.WallpaperCatalog.resolve(wallpaperKey, themeMode)
    }
    val decodeScale = if (isLowRamDevice) 0.65f else 0.85f
    val targetW = (widthPx * decodeScale).toInt().coerceIn(360, 1080)
    val targetH = (heightPx * decodeScale).toInt().coerceIn(640, 2200)

    when {
        option.isSystemWallpaper -> {
            // Live system wallpaper shines right through the transparent window.
            // Add only a whisper-subtle adaptive scrim for crisp text & icon readability.
            val scrimBrush = remember(systemPalette.isLightWallpaper) {
                if (systemPalette.isLightWallpaper) {
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.24f),
                            Color.White.copy(alpha = 0.14f),
                            Color.White.copy(alpha = 0.30f),
                        ),
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.34f),
                            Color.Black.copy(alpha = 0.18f),
                            Color.Black.copy(alpha = 0.44f),
                        ),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimBrush),
            )
        }

        option.isSolidBlack -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
            )
        }

        option.drawableRes != null -> {
            val previewPainter = if (LocalInspectionMode.current) {
                painterResource(option.drawableRes)
            } else {
                null
            }
            val request = remember(context, option.drawableRes, targetW, targetH) {
                ImageRequest.Builder(context)
                    .data(option.drawableRes)
                    .size(targetW, targetH)
                    .scale(Scale.FILL)
                    .allowRgb565(true) // Halves wallpaper bitmap RAM on 2 GB devices
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .crossfade(false)
                    .build()
            }
            Box(modifier = Modifier.fillMaxSize()) {
                AsyncImage(
                    model = request,
                    contentDescription = stringResource(R.string.cd_wallpaper_bg),
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (option.scrimTop != null && option.scrimMid != null && option.scrimBottom != null) {
                    if (!isLowRamDevice) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color(option.scrimTop),
                                            Color(option.scrimMid),
                                            Color(option.scrimBottom),
                                        ),
                                    ),
                                ),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(option.scrimMid)),
                        )
                    }
                } else if (option.solidTint != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(option.solidTint)),
                    )
                }
            }
        }

        option.gradientColors.size >= 2 -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = option.gradientColors.map { Color(it) },
                        ),
                    ),
            )
        }

        else -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            )
        }
    }
}
