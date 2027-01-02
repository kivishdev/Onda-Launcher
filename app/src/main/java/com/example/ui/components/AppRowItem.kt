package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.AppNotificationPreview
import com.example.model.InstalledApp

/**
 * Provides lazy, two-tier icon loading (protected pinned map + bounded scrolled LruCache)
 * to any Composable without prop-drilling or holding strong bitmap refs in list state.
 */
interface AppIconLoader {
    val cacheEpoch: Int
    val trimEpoch: Int
    fun peek(app: InstalledApp): ImageBitmap?
    suspend fun load(app: InstalledApp, isPinned: Boolean): ImageBitmap?
}

private object NoOpAppIconLoader : AppIconLoader {
    override val cacheEpoch: Int = 0
    override val trimEpoch: Int = 0
    override fun peek(app: InstalledApp): ImageBitmap? = null
    override suspend fun load(app: InstalledApp, isPinned: Boolean): ImageBitmap? = null
}

val LocalAppIconLoader = staticCompositionLocalOf<AppIconLoader> { NoOpAppIconLoader }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppRowItem(
    app: InstalledApp,
    showIcon: Boolean,
    emphasize: Boolean = false,
    isPinnedIcon: Boolean = false,
    showFavoriteDot: Boolean = false,
    sectionBadge: String? = null,
    notification: AppNotificationPreview? = null,
    onLaunch: (anchorY: Float) -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var centerY by remember { mutableFloatStateOf(800f) }
    val interactionSource = remember { MutableInteractionSource() }
    val previewLine = remember(notification?.title, notification?.text) {
        if (notification == null) {
            null
        } else {
            val t = notification.title
            val b = notification.text
            when {
                t.isNotBlank() && b.isNotBlank() && !b.equals(t, ignoreCase = true) -> "$t · $b"
                b.isNotBlank() -> b
                else -> t
            }.takeIf { it.isNotBlank() }
        }
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var showReplyInput by remember(notification?.packageName, notification?.latestWhenMs) {
        androidx.compose.runtime.mutableStateOf(false)
    }
    var replyText by remember(notification?.packageName, notification?.latestWhenMs) {
        androidx.compose.runtime.mutableStateOf("")
    }
    var swipeOffsetX by remember(notification?.packageName) { mutableFloatStateOf(0f) }

    androidx.compose.foundation.layout.Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .graphicsLayer { translationX = swipeOffsetX }
                .then(
                    if (notification != null) {
                        Modifier.pointerInput(app.packageName) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (swipeOffsetX < -180f) {
                                        com.example.data.OndaMediaListenerService.clearPackageNotifications(app.packageName)
                                    }
                                    swipeOffsetX = 0f
                                },
                                onDragCancel = { swipeOffsetX = 0f },
                                onHorizontalDrag = { _, dragAmount ->
                                    if (dragAmount < 0f || swipeOffsetX < 0f) {
                                        swipeOffsetX = (swipeOffsetX + dragAmount).coerceIn(-240f, 0f)
                                    }
                                },
                            )
                        }
                    } else {
                        Modifier
                    }
                )
                .onGloballyPositioned { coords ->
                    centerY = coords.positionInRoot().y + coords.size.height * 0.5f
                }
                .clip(RoundedCornerShape(16.dp))
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(
                        bounded = true,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                    ),
                    onClick = { onLaunch(centerY) },
                    onLongClick = onLongPress,
                )
                .padding(
                    horizontal = 14.dp,
                    vertical = if (previewLine != null) 5.dp else 10.dp,
                )
                .testTag("app_row_${app.packageName}"),
        ) {
            if (sectionBadge != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(24.dp),
                ) {
                    Text(
                        text = sectionBadge,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
            }

            if (showIcon) {
                AppBadgeIcon(
                    app = app,
                    sizeDp = if (emphasize) 36 else 32,
                    isPinned = isPinnedIcon || app.isFavorite,
                )
                Spacer(modifier = Modifier.width(16.dp))
            } else {
                // Subtle dot anchor keeps minimalist text-only rhythm razor-sharp.
                Box(
                    modifier = Modifier
                        .size(if (emphasize) 7.dp else 5.dp)
                        .clip(CircleShape)
                        .background(
                            if (emphasize || app.isFavorite) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            }
                        )
                )
                Spacer(modifier = Modifier.width(14.dp))
            }

            Column(
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = app.label,
                    style = if (emphasize) {
                        MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Normal,
                            fontSize = 19.sp,
                            lineHeight = 22.sp,
                        )
                    } else {
                        MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Normal,
                            fontSize = 17.sp,
                            lineHeight = 20.sp,
                        )
                    },
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (previewLine != null) {
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = if ((notification?.count ?: 0) > 1) {
                            "$previewLine  +${(notification?.count ?: 1) - 1} more"
                        } else {
                            previewLine
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = if (emphasize) 12.5.sp else 11.5.sp,
                            lineHeight = if (emphasize) 15.sp else 14.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.88f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("app_notification_preview_${app.packageName}"),
                    )
                }
            }

            if (notification != null) {
                val countCd = stringResource(R.string.cd_notification_count, notification.count)
                Spacer(modifier = Modifier.width(8.dp))
                if (notification.canReply) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .clickable { showReplyInput = !showReplyInput }
                            .testTag("app_notification_reply_toggle_${app.packageName}"),
                    ) {
                        Text(
                            text = if (showReplyInput) "×" else ">",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                }
                if (notification.count > 1) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .widthIn(min = 20.dp)
                            .height(18.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
                            .padding(horizontal = 5.dp)
                            .semantics { contentDescription = countCd }
                            .testTag("app_notification_badge_${app.packageName}"),
                    ) {
                        Text(
                            text = if (notification.count > 99) "99+" else notification.count.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .semantics { contentDescription = countCd }
                            .testTag("app_notification_dot_${app.packageName}"),
                    )
                }
            } else if (showFavoriteDot && app.isFavorite) {
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f))
                )
            }
        }

        if (showReplyInput && notification?.canReply == true) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                androidx.compose.foundation.text.BasicTextField(
                    value = replyText,
                    onValueChange = { replyText = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    decorationBox = { innerTextField ->
                        if (replyText.isEmpty()) {
                            Text(
                                text = "Reply to ${notification.title.ifBlank { app.label }}…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    },
                )
                Text(
                    text = "Send",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            val toSend = replyText
                            if (toSend.isBlank()) return@clickable
                            scope.launch {
                                val ok = com.example.data.OndaMediaListenerService.sendReply(
                                    context = context,
                                    packageName = app.packageName,
                                    replyText = toSend,
                                )
                                if (ok) {
                                    replyText = ""
                                    showReplyInput = false
                                } else {
                                    android.widget.Toast.makeText(
                                        context,
                                        "Couldn't send",
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
fun AppBadgeIcon(
    app: InstalledApp,
    sizeDp: Int,
    isPinned: Boolean = app.isFavorite,
    modifier: Modifier = Modifier,
) {
    val loader = LocalAppIconLoader.current
    val trimEpoch = loader.trimEpoch
    val cacheEpoch = loader.cacheEpoch
    var resolvedIcon by remember(app.iconKey, trimEpoch) {
        mutableStateOf(app.icon ?: loader.peek(app))
    }

    LaunchedEffect(app.iconKey, isPinned, cacheEpoch, trimEpoch) {
        if (resolvedIcon == null) {
            val cached = loader.peek(app)
            if (cached != null) {
                resolvedIcon = cached
            } else {
                val loaded = loader.load(app, isPinned = isPinned)
                if (loaded != null) {
                    resolvedIcon = loaded
                }
            }
        }
    }

    val bitmap = app.icon ?: resolvedIcon
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = stringResource(R.string.cd_app_icon, app.label),
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(10.dp)),
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
        ) {
            Text(
                text = app.label.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}
