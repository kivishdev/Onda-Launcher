package com.example.ui.components

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.SmartSearchResult
import com.example.model.InstalledApp

/**
 * Minimal frosted Material 3 Search overlay:
 * - Translucent half-blur scrim revealing the softly blurred launcher behind it
 * - Borderless tonal pill SearchBar
 * - Clean Calculator & Calendar instant rows
 * - Rust-ranked matching apps list right beneath the search bar
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchOverlay(
    visible: Boolean,
    query: String,
    searchResults: List<InstalledApp>,
    webSuggestions: List<String> = emptyList(),
    showWebSuggestions: Boolean = false,
    showAppIcons: Boolean,
    smartResult: SmartSearchResult?,
    isSmartSearching: Boolean,
    calculatorApp: InstalledApp?,
    calendarApp: InstalledApp?,
    onQueryChanged: (String) -> Unit,
    onLaunchApp: (InstalledApp) -> Unit,
    onLongPressApp: (InstalledApp) -> Unit,
    onOpenWebSearch: (String) -> Unit = {},
    onOpenCalculator: () -> Unit,
    onOpenCalendarAtDate: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val supportsNativeBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(spring(stiffness = Spring.StiffnessMedium)) +
            slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it / 18 },
        exit = fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
            slideOutVertically(spring(stiffness = Spring.StiffnessMedium)) { it / 20 },
    ) {
        BackHandler(onBack = onDismiss)

        LaunchedEffect(visible) {
            if (visible) {
                runCatching { focusRequester.requestFocus() }
            }
        }

        val bg = MaterialTheme.colorScheme.background
        val scrimBrush = remember(bg, supportsNativeBlur) {
            if (supportsNativeBlur) {
                Brush.verticalGradient(
                    colors = listOf(
                        bg.copy(alpha = 0.50f),
                        bg.copy(alpha = 0.36f),
                        bg.copy(alpha = 0.28f),
                    ),
                )
            } else {
                Brush.verticalGradient(
                    colors = listOf(
                        bg.copy(alpha = 0.78f),
                        bg.copy(alpha = 0.64f),
                        bg.copy(alpha = 0.52f),
                    ),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimBrush)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding()
                .imePadding()
                .testTag("search_overlay_backdrop"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                // Pure Material 3 tonal pill SearchBar — zero colored borders.
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(
                        alpha = if (supportsNativeBlur) 0.90f else 0.96f,
                    ),
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 6.dp),
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("search_close_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                        }

                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp),
                        ) {
                            if (query.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.search_placeholder),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = onQueryChanged,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(
                                    onGo = {
                                        when (smartResult) {
                                            is SmartSearchResult.Calculation -> onOpenCalculator()
                                            is SmartSearchResult.DateAnswer -> onOpenCalendarAtDate(smartResult.epochMillis)
                                            null -> {
                                                val firstApp = searchResults.firstOrNull()
                                                if (firstApp != null) {
                                                    onLaunchApp(firstApp)
                                                } else if (query.isNotBlank()) {
                                                    onOpenWebSearch(query)
                                                }
                                            }
                                        }
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                                    .testTag("search_input"),
                            )
                        }

                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = { onQueryChanged("") },
                                modifier = Modifier.testTag("search_clear_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.action_clear_search),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        } else {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }

                // Native Jetpack Compose indeterminate progress bar while ML Kit checks date entities.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSmartSearching) {
                        LinearProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .testTag("search_ml_loading"),
                        )
                    }
                }

                val trimmedQuery = query.trim()
                val displayWebSection = showWebSuggestions && trimmedQuery.isNotEmpty()
                if (displayWebSection || smartResult != null || (trimmedQuery.isNotEmpty() && searchResults.isNotEmpty())) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                    ) {
                        // Dedicated Web Search suggestions section ABOVE Calculator/Calendar & Apps.
                        // Smoothly hidden when offline or when network access is unavailable.
                        if (displayWebSection) {
                            item(key = "web_search_section") {
                                WebSuggestionsCard(
                                    query = trimmedQuery,
                                    suggestions = webSuggestions,
                                    supportsNativeBlur = supportsNativeBlur,
                                    onOpenWebSearch = onOpenWebSearch,
                                )
                                if (smartResult != null || searchResults.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                }
                            }
                        }

                        // Instant Calculator / Calendar answer directly below Web Search.
                        if (smartResult != null) {
                            item(key = "smart_suggestion_section") {
                                AnimatedContent(
                                    targetState = smartResult,
                                    transitionSpec = {
                                        fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) togetherWith
                                            fadeOut(spring(stiffness = Spring.StiffnessMedium))
                                    },
                                    label = "smart_suggestion",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
                                ) { activeResult ->
                                    when (activeResult) {
                                        is SmartSearchResult.Calculation -> {
                                            SubtleCalculatorRow(
                                                result = activeResult,
                                                calculatorApp = calculatorApp,
                                                onClick = onOpenCalculator,
                                            )
                                        }
                                        is SmartSearchResult.DateAnswer -> {
                                            SubtleCalendarRow(
                                                result = activeResult,
                                                calendarApp = calendarApp,
                                                onClick = { onOpenCalendarAtDate(activeResult.epochMillis) },
                                            )
                                        }
                                    }
                                }
                                if (trimmedQuery.isNotEmpty() && searchResults.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                }
                            }
                        }

                        // Matching installed apps section below Instant Answer (100% lazy for large matches).
                        if (trimmedQuery.isNotEmpty() && searchResults.isNotEmpty()) {
                            itemsIndexed(
                                items = searchResults,
                                key = { _, app -> app.id },
                            ) { idx, app ->
                                val isFirst = idx == 0
                                val isLast = idx == searchResults.lastIndex
                                val rowShape = RoundedCornerShape(
                                    topStart = if (isFirst) 20.dp else 0.dp,
                                    topEnd = if (isFirst) 20.dp else 0.dp,
                                    bottomStart = if (isLast) 20.dp else 0.dp,
                                    bottomEnd = if (isLast) 20.dp else 0.dp,
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(rowShape)
                                        .background(
                                            MaterialTheme.colorScheme.surfaceVariant.copy(
                                                alpha = if (supportsNativeBlur) 0.82f else 0.92f,
                                            ),
                                        )
                                        .let { if (isFirst) it.testTag("search_app_results") else it },
                                ) {
                                    if (!isFirst) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                                            thickness = 1.dp,
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .combinedClickable(
                                                onClick = { onLaunchApp(app) },
                                                onLongClick = { onLongPressApp(app) },
                                            )
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                    ) {
                                        if (showAppIcons) {
                                            AppBadgeIcon(app = app, sizeDp = 32)
                                            Spacer(modifier = Modifier.width(14.dp))
                                        }
                                        Text(
                                            text = app.label,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WebSuggestionsCard(
    query: String,
    suggestions: List<String>,
    supportsNativeBlur: Boolean,
    onOpenWebSearch: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(
                    alpha = if (supportsNativeBlur) 0.86f else 0.94f,
                ),
            )
            .testTag("search_web_suggestions_card"),
    ) {
        Text(
            text = stringResource(R.string.search_section_web).uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        )
        WebSuggestionRow(
            text = query,
            hint = stringResource(R.string.search_web_google_hint),
            isPrimary = true,
            tag = "search_web_primary_row",
            onClick = { onOpenWebSearch(query) },
        )
        suggestions.forEachIndexed { idx, suggestion ->
            HorizontalDivider(
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                thickness = 1.dp,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            WebSuggestionRow(
                text = suggestion,
                hint = null,
                isPrimary = false,
                tag = "search_web_suggestion_$idx",
                onClick = { onOpenWebSearch(suggestion) },
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun WebSuggestionRow(
    text: String,
    hint: String?,
    isPrimary: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(tag),
    ) {
        Icon(
            imageVector = if (isPrimary) Icons.Outlined.Public else Icons.Outlined.Search,
            contentDescription = null,
            tint = if (isPrimary) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
            },
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (isPrimary) FontWeight.Medium else FontWeight.Normal,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (hint != null) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.ArrowOutward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * Intentionally subtle Calculator row: shows ONLY the Calculator app and the computed result.
 * No colored border, no badges, no extra buttons or clutter.
 */
@Composable
private fun SubtleCalculatorRow(
    result: SmartSearchResult.Calculation,
    calculatorApp: InstalledApp?,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.86f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onClick = onClick,
            )
            .testTag("smart_calculator_card"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            if (calculatorApp != null) {
                AppBadgeIcon(app = calculatorApp, sizeDp = 32)
            } else {
                Icon(
                    imageVector = Icons.Outlined.Calculate,
                    contentDescription = stringResource(R.string.smart_calculator_source),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(26.dp),
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = result.formattedResult,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = calculatorApp?.label ?: stringResource(R.string.smart_calculator_source),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Clean borderless tonal Calendar suggestion row resolved via Google ML Kit Entity Extraction.
 */
@Composable
private fun SubtleCalendarRow(
    result: SmartSearchResult.DateAnswer,
    calendarApp: InstalledApp?,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.86f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onClick = onClick,
            )
            .testTag("smart_calendar_card"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            if (calendarApp != null) {
                AppBadgeIcon(app = calendarApp, sizeDp = 32)
            } else {
                Icon(
                    imageVector = Icons.Outlined.CalendarToday,
                    contentDescription = stringResource(R.string.smart_calendar_source),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(26.dp),
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = result.headline,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${result.subtitle} · ${calendarApp?.label ?: stringResource(R.string.smart_calendar_source)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
