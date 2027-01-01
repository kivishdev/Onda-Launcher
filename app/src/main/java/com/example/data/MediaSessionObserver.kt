package com.example.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.model.MediaTrackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Event-driven, low-RAM-safe observer around Android [MediaSessionManager].
 * - Zero polling timers: driven purely by OnActiveSessionsChangedListener and MediaController.Callback.
 * - Downscales album art off the main thread to a tight 96x96 thumbnail (~36 KB).
 * - Never recycles source bitmaps owned by remote media apps.
 * - Handles revoked Notification Access (SecurityException) and dead sessions gracefully.
 */
class MediaSessionObserver(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val listenerComponent = ComponentName(context, OndaMediaListenerService::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionManager: MediaSessionManager? = runCatching {
        context.getSystemService(MediaSessionManager::class.java)
    }.getOrNull()

    private val _trackState = MutableStateFlow<MediaTrackState?>(null)
    val trackState: StateFlow<MediaTrackState?> = _trackState.asStateFlow()

    private val artThumbPx: Int = (56f * context.resources.displayMetrics.density).toInt().coerceIn(64, 144)

    private var isStarted = false
    private var trackedControllers: List<MediaController> = emptyList()
    private var activeController: MediaController? = null
    private var artDecodeJob: Job? = null
    private var cachedArtKey: String? = null
    private var cachedArtBitmap: ImageBitmap? = null

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            updateControllers(controllers.orEmpty())
        }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            selectAndPublishBestController()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            selectAndPublishBestController()
        }

        override fun onSessionDestroyed() {
            refreshSessions()
        }
    }

    fun hasNotificationAccess(): Boolean {
        val enabled = runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        }.getOrNull() ?: return false
        if (enabled.isBlank()) return false
        val target = listenerComponent.flattenToString()
        val shortTarget = listenerComponent.flattenToShortString()
        return enabled.split(':').any { entry ->
            entry.equals(target, ignoreCase = true) || entry.equals(shortTarget, ignoreCase = true)
        }
    }

    fun createNotificationAccessIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }

    fun start() {
        if (!hasNotificationAccess()) {
            stop()
            return
        }
        val manager = sessionManager ?: return
        if (!isStarted) {
            val registered = runCatching {
                manager.addOnActiveSessionsChangedListener(
                    sessionsChangedListener,
                    listenerComponent,
                    mainHandler,
                )
                true
            }.getOrDefault(false)
            isStarted = registered
        }
        refreshSessions()
    }

    fun stop() {
        artDecodeJob?.cancel()
        artDecodeJob = null
        detachAllCallbacks()
        if (isStarted) {
            runCatching { sessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener) }
            isStarted = false
        }
        activeController = null
        cachedArtKey = null
        cachedArtBitmap = null
        _trackState.value = null
    }

    fun releaseArtworkMemory() {
        artDecodeJob?.cancel()
        artDecodeJob = null
        cachedArtKey = null
        cachedArtBitmap = null
        _trackState.value = _trackState.value?.copy(artwork = null)
    }

    /** Re-fetches the small thumbnail only when the user returns to Onda and audio is actively playing. */
    fun refreshArtworkIfPlaying() {
        val current = _trackState.value ?: return
        if (current.isPlaying && current.artwork == null && activeController != null) {
            selectAndPublishBestController()
        }
    }

    fun refreshSessions() {
        if (!hasNotificationAccess()) {
            stop()
            return
        }
        val manager = sessionManager ?: return
        val controllers = runCatching {
            manager.getActiveSessions(listenerComponent)
        }.getOrElse {
            stop()
            return
        }
        updateControllers(controllers)
    }

    fun togglePlayPause() {
        val controller = activeController ?: return
        val state = runCatching { controller.playbackState?.state }.getOrNull() ?: return
        runCatching {
            val controls = controller.transportControls
            if (isPlayingState(state)) {
                controls.pause()
            } else {
                controls.play()
            }
        }
    }

    fun skipNext() {
        val controller = activeController ?: return
        runCatching { controller.transportControls.skipToNext() }
    }

    fun skipPrevious() {
        val controller = activeController ?: return
        runCatching { controller.transportControls.skipToPrevious() }
    }

    fun openActiveApp(): Boolean {
        val controller = activeController ?: return false
        val pkg = runCatching { controller.packageName }.getOrNull().orEmpty()
        val sessionIntent = runCatching { controller.sessionActivity }.getOrNull()
        if (sessionIntent != null) {
            val creator = runCatching { sessionIntent.creatorPackage }.getOrNull()
            if (creator != null && (creator == pkg || creator == "android")) {
                val sent = runCatching {
                    sessionIntent.send()
                    true
                }.getOrDefault(false)
                if (sent) return true
            }
        }
        if (pkg.isBlank()) return false
        val launch = runCatching {
            context.packageManager.getLaunchIntentForPackage(pkg)
        }.getOrNull() ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }

    private fun updateControllers(controllers: List<MediaController>) {
        detachAllCallbacks()
        trackedControllers = controllers
        for (controller in controllers) {
            runCatching { controller.registerCallback(controllerCallback, mainHandler) }
        }
        selectAndPublishBestController()
    }

    private fun detachAllCallbacks() {
        for (controller in trackedControllers) {
            runCatching { controller.unregisterCallback(controllerCallback) }
        }
        trackedControllers = emptyList()
    }

    private fun selectAndPublishBestController() {
        if (trackedControllers.isEmpty()) {
            activeController = null
            cachedArtKey = null
            cachedArtBitmap = null
            _trackState.value = null
            return
        }

        // Priority 1: any session actively playing or buffering.
        val playing = trackedControllers.firstOrNull { c ->
            val st = runCatching { c.playbackState?.state }.getOrNull()
            st != null && isPlayingState(st)
        }

        // Priority 2: paused session with valid title metadata so user can resume right away.
        val paused = if (playing == null) {
            trackedControllers.firstOrNull { c ->
                val st = runCatching { c.playbackState?.state }.getOrNull()
                val title = runCatching { extractTitle(c.metadata) }.getOrNull()
                st == PlaybackState.STATE_PAUSED && !title.isNullOrBlank()
            }
        } else {
            null
        }

        val chosen = playing ?: paused
        activeController = chosen
        if (chosen == null) {
            artDecodeJob?.cancel()
            artDecodeJob = null
            cachedArtKey = null
            cachedArtBitmap = null
            _trackState.value = null
            return
        }

        val pkg = runCatching { chosen.packageName }.getOrDefault("")
        val playback = runCatching { chosen.playbackState }.getOrNull()
        val metadata = runCatching { chosen.metadata }.getOrNull()
        val title = extractTitle(metadata)?.ifBlank { null } ?: "Playing audio"
        val artist = extractArtist(metadata).orEmpty()
        val isPlaying = playback != null && isPlayingState(playback.state)
        val actions = playback?.actions ?: 0L
        val canSkipNext = (actions and PlaybackState.ACTION_SKIP_TO_NEXT) != 0L
        val canSkipPrevious = (actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0L

        // Hold album art RAM only while actively playing; immediately clear when paused/stopped.
        if (!isPlaying) {
            artDecodeJob?.cancel()
            artDecodeJob = null
            cachedArtKey = null
            cachedArtBitmap = null
            _trackState.value = MediaTrackState(
                packageName = pkg,
                title = title,
                artist = artist,
                artwork = null,
                isPlaying = false,
                canSkipNext = canSkipNext,
                canSkipPrevious = canSkipPrevious,
            )
            return
        }

        val artKey = "$pkg|$title|$artist|${metadata?.hashCode() ?: 0}"

        val immediateArt = if (artKey == cachedArtKey) cachedArtBitmap else null
        _trackState.value = MediaTrackState(
            packageName = pkg,
            title = title,
            artist = artist,
            artwork = immediateArt,
            isPlaying = true,
            canSkipNext = canSkipNext,
            canSkipPrevious = canSkipPrevious,
        )

        if (artKey != cachedArtKey) {
            artDecodeJob?.cancel()
            cachedArtKey = artKey
            cachedArtBitmap = null
            if (metadata != null) {
                artDecodeJob = scope.launch {
                    val thumb = withContext(Dispatchers.IO) {
                        val artSource = runCatching {
                            metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                                ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
                                ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                        }.getOrNull()
                        // Only the small downscaled copy escapes this IO block; source becomes GC-eligible immediately.
                        if (artSource != null && !artSource.isRecycled && artSource.width > 0 && artSource.height > 0) {
                            downscaleArtwork(artSource, artThumbPx)
                        } else {
                            null
                        }
                    }
                    withContext(Dispatchers.Main) {
                        if (cachedArtKey == artKey) {
                            cachedArtBitmap = thumb
                            _trackState.value = _trackState.value?.takeIf {
                                it.isPlaying && it.packageName == pkg && it.title == title && it.artist == artist
                            }?.copy(artwork = thumb)
                        }
                    }
                }
            }
        }
    }

    private fun downscaleArtwork(source: Bitmap, maxPx: Int): ImageBitmap? {
        return runCatching {
            if (source.isRecycled || source.width <= 0 || source.height <= 0) return null
            val scale = maxPx.toFloat() / maxOf(source.width, source.height).toFloat()
            val targetW = (source.width * scale).toInt().coerceIn(24, maxPx)
            val targetH = (source.height * scale).toInt().coerceIn(24, maxPx)
            val scaled = Bitmap.createScaledBitmap(source, targetW, targetH, true)
            // Copy if createScaledBitmap returned the original binder bitmap so we own an independent small copy.
            val safeCopy = if (scaled === source) {
                source.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                scaled
            }
            safeCopy.asImageBitmap()
        }.getOrNull()
    }

    private fun extractTitle(metadata: MediaMetadata?): String? = runCatching {
        metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
    }.getOrNull()?.let { sanitizeMetadataText(it, maxLen = 80) }

    private fun extractArtist(metadata: MediaMetadata?): String? = runCatching {
        metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
    }.getOrNull()?.let { sanitizeMetadataText(it, maxLen = 80) }

    private fun sanitizeMetadataText(raw: String, maxLen: Int): String {
        val sb = StringBuilder(minOf(raw.length, maxLen))
        for (i in 0 until raw.length) {
            if (sb.length >= maxLen) break
            val ch = raw[i]
            val isBidi = ch in '\u202A'..'\u202E' || ch in '\u2066'..'\u2069'
            if (ch == '\n' || ch == '\r' || ch == '\t') {
                if (sb.isNotEmpty() && sb[sb.length - 1] != ' ') sb.append(' ')
            } else if (!ch.isISOControl() && !isBidi) {
                sb.append(ch)
            }
        }
        return sb.toString().trim()
    }

    private fun isPlayingState(state: Int): Boolean =
        state == PlaybackState.STATE_PLAYING ||
            state == PlaybackState.STATE_BUFFERING ||
            state == PlaybackState.STATE_FAST_FORWARDING ||
            state == PlaybackState.STATE_REWINDING ||
            state == PlaybackState.STATE_SKIPPING_TO_NEXT ||
            state == PlaybackState.STATE_SKIPPING_TO_PREVIOUS ||
            state == PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM

}
