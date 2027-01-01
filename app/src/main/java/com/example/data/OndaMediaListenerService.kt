package com.example.data

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.model.AppNotificationPreview
import com.example.model.CallIslandState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight NotificationListenerService bridge supporting:
 * 1. Android [android.media.session.MediaSessionManager] for Music Dynamic Island.
 * 2. Active/incoming call detection (cellular + VoIP apps like WhatsApp, Telegram, Meet)
 *    strictly by inspecting `CATEGORY_CALL` / `CallStyle` notifications in memory.
 * 3. Per-package `ConcurrentHashMap` latest-notification store with 150ms coalescing
 *    and selective UI publishing (pinned/visible apps or Home top-2 only).
 *
 * Privacy guarantee: all notification data stays strictly in RAM, is never persisted,
 * logged, or transmitted, skips `VISIBILITY_SECRET` and ongoing noise, masks
 * `VISIBILITY_PRIVATE` and OTP/banking alerts, and wipes cleanly on disconnect/destroy.
 */
class OndaMediaListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val flushInFlight = AtomicBoolean(false)
    private var scanJob: Job? = null

    override fun onListenerConnected() {
        super.onListenerConnected()
        serviceInstance = this
        scanActiveNotifications()
    }

    override fun onListenerDisconnected() {
        serviceInstance = null
        scanJob?.cancel()
        flushInFlight.set(false)
        clearCallState()
        clearAppNotifications()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        serviceInstance = null
        scanJob?.cancel()
        flushInFlight.set(false)
        serviceScope.cancel()
        clearCallState()
        clearAppNotifications()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName == packageName) return
        val notification = sbn.notification ?: return
        if (isCallNotification(notification)) {
            serviceScope.launch(Dispatchers.Default) {
                val callParsed = extractCallState(sbn) ?: return@launch
                withContext(Dispatchers.Main) {
                    setCallState(callParsed.first, callParsed.second, callParsed.third)
                }
            }
            return
        }
        // On Home screen (idle), immediately ignore notifications from non-pinned apps.
        val pkg = sbn.packageName ?: return
        if (watchingHome && watchedPackages.isNotEmpty() && pkg !in watchedPackages) return
        // Lightweight Binder-thread trigger: coalesce burst spam into a single 150ms refresh.
        scheduleDebouncedScan()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName == packageName) return
        if (sbn.key == activeCallKey) {
            scanActiveNotifications()
            return
        }
        // Re-rank remaining active notifications on Dispatchers.Default so deleted messages never stay stuck.
        scheduleDebouncedScan()
    }

    private fun scheduleDebouncedScan() {
        scanJob?.cancel()
        scanJob = serviceScope.launch(Dispatchers.Default) {
            delay(FLUSH_COALESCE_MS)
            performScanAndPublish()
        }
    }

    private fun scanActiveNotifications() {
        scanJob?.cancel()
        scanJob = serviceScope.launch(Dispatchers.Default) {
            performScanAndPublish()
        }
    }

    private suspend fun performScanAndPublish() {
        val current = runCatching { activeNotifications }.getOrNull()
        if (current.isNullOrEmpty()) {
            withContext(Dispatchers.Main) {
                clearCallState()
                clearAppNotifications()
            }
            return
        }

        val callMatch = current.firstNotNullOfOrNull { extractCallState(it) }
        val selfPkg = packageName

        // On Home screen (idle), only process notifications for pinned/watched apps (zero wasted CPU/RAM).
        val filterToWatched = watchingHome && watchedPackages.isNotEmpty()
        val watchedSnapshot = if (filterToWatched) watchedPackages else emptySet()

        // Group non-summary, non-ongoing notifications by packageName.
        val grouped = HashMap<String, MutableList<Pair<AppNotificationPreview, Notification.Action?>>>()
        val freshKeys = HashMap<String, MutableSet<String>>()
        for (sbn in current) {
            val pkg = sbn.packageName ?: continue
            if (pkg == selfPkg) continue
            if (filterToWatched && pkg !in watchedSnapshot) continue
            val notification = sbn.notification ?: continue
            if (shouldIgnoreForPreview(sbn, notification)) continue
            val preview = parseSinglePreview(sbn, notification) ?: continue
            val replyAction = findReplyAction(notification)
            val withReply = preview.copy(canReply = replyAction != null)
            grouped.getOrPut(pkg) { ArrayList() }.add(withReply to replyAction)
            freshKeys.getOrPut(pkg) { ConcurrentHashMap.newKeySet() }.add(sbn.key)
        }

        // For each app: sort by postTime descending (latest first), keep ONLY top 1 + total count.
        val freshLatest = HashMap<String, AppNotificationPreview>(grouped.size)
        val freshReplies = HashMap<String, Notification.Action>()
        for ((pkg, list) in grouped) {
            list.sortByDescending { it.first.latestWhenMs }
            val (top, topReply) = list.first()
            freshLatest[pkg] = top.copy(count = list.size)
            if (topReply != null) {
                freshReplies[pkg] = topReply
            }
        }

        val kept = if (freshLatest.size <= MAX_TRACKED_PACKAGES) {
            freshLatest
        } else {
            freshLatest.values
                .sortedByDescending { it.latestWhenMs }
                .take(MAX_TRACKED_PACKAGES)
                .associateBy { it.packageName }
        }
        activeKeysByPackage.clear()
        latestMap.clear()
        replyActionsByPackage.clear()
        for ((pkg, preview) in kept) {
            latestMap[pkg] = preview
            freshKeys[pkg]?.let { activeKeysByPackage[pkg] = it }
            freshReplies[pkg]?.let { replyActionsByPackage[pkg] = it }
        }
        topHomeCutoffMs = computeTopTwoCutoff(kept)

        withContext(Dispatchers.Main) {
            if (callMatch != null) {
                setCallState(callMatch.first, callMatch.second, callMatch.third)
            } else {
                clearCallState()
            }
            _appNotifications.value = kept
        }
    }

    private fun shouldIgnoreForPreview(
        sbn: StatusBarNotification,
        notification: Notification,
    ): Boolean {
        if (sbn.isOngoing) return true
        val flags = notification.flags
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return true
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return true
        if (notification.visibility == Notification.VISIBILITY_SECRET) return true
        return when (notification.category) {
            Notification.CATEGORY_CALL,
            Notification.CATEGORY_TRANSPORT,
            Notification.CATEGORY_SERVICE,
            Notification.CATEGORY_SYSTEM,
            -> true
            else -> false
        }
    }

    private fun findReplyAction(notification: Notification): Notification.Action? {
        val actions = notification.actions ?: return null
        return actions.firstOrNull { action ->
            val inputs = action.remoteInputs
            !inputs.isNullOrEmpty() && action.actionIntent != null
        }
    }

    private fun parseSinglePreview(
        sbn: StatusBarNotification,
        notification: Notification,
    ): AppNotificationPreview? {
        val pkg = sbn.packageName ?: return null
        var title: String
        var text: String

        if (notification.visibility == Notification.VISIBILITY_PRIVATE) {
            val publicExtras = notification.publicVersion?.extras
            title = sanitizeNotificationText(
                publicExtras?.getCharSequence(Notification.EXTRA_TITLE),
                maxLen = 48,
            )
            text = sanitizeNotificationText(
                publicExtras?.getCharSequence(Notification.EXTRA_TEXT),
                maxLen = 80,
            )
            if (title.isBlank() && text.isBlank()) {
                title = ""
                text = PRIVATE_PLACEHOLDER_TEXT
            }
        } else {
            val extras = notification.extras ?: return null
            title = sanitizeNotificationText(
                extras.getCharSequence(Notification.EXTRA_TITLE),
                maxLen = 48,
            )
            text = sanitizeNotificationText(
                extras.getCharSequence(Notification.EXTRA_TEXT),
                maxLen = 80,
            )
            if (text.isBlank()) {
                text = sanitizeNotificationText(
                    extras.getCharSequence(Notification.EXTRA_BIG_TEXT),
                    maxLen = 80,
                )
            }
            if (text.isBlank()) {
                val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                if (!lines.isNullOrEmpty()) {
                    text = sanitizeNotificationText(lines.lastOrNull(), maxLen = 80)
                }
            }
            if (text.isBlank()) {
                text = sanitizeNotificationText(
                    extras.getCharSequence(Notification.EXTRA_SUB_TEXT),
                    maxLen = 80,
                )
            }
            if (title.isBlank() && text.isBlank()) return null
        }

        if (isSensitiveContent(title, text)) {
            title = SENSITIVE_PLACEHOLDER_TITLE
            text = SENSITIVE_PLACEHOLDER_TEXT
        }

        val timestamp = sbn.postTime.takeIf { it > 0L } ?: notification.`when`
        return AppNotificationPreview(
            packageName = pkg,
            title = title,
            text = text,
            count = 1,
            latestWhenMs = timestamp,
        )
    }

    private fun pruneOldestPackages() {
        val toRemove = latestMap.values
            .sortedBy { it.latestWhenMs }
            .take((latestMap.size - MAX_TRACKED_PACKAGES).coerceAtLeast(0))
        for (entry in toRemove) {
            latestMap.remove(entry.packageName)
            activeKeysByPackage.remove(entry.packageName)
        }
    }

    private fun extractCallState(
        sbn: StatusBarNotification,
    ): Triple<CallIslandState, PendingIntent?, PendingIntent?>? {
        val notification = sbn.notification ?: return null
        if (!isCallNotification(notification)) return null

        val extras = notification.extras
        val rawTitle = sanitizeNotificationText(extras?.getCharSequence(Notification.EXTRA_TITLE), maxLen = 64)
        val rawText = sanitizeNotificationText(extras?.getCharSequence(Notification.EXTRA_TEXT), maxLen = 80)

        val answerAction = notification.actions?.firstOrNull { action ->
            val t = sanitizeNotificationText(action.title, maxLen = 32).lowercase()
            t.contains("answer") || t.contains("accept")
        }
        val endAction = notification.actions?.firstOrNull { action ->
            val t = sanitizeNotificationText(action.title, maxLen = 32).lowercase()
            t.contains("hang up") || t.contains("hangup") || t.contains("end call") ||
                t == "end" || t.contains("decline") || t.contains("reject")
        }

        val usesChronometer = extras?.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) == true
        val callType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            extras?.getInt(Notification.EXTRA_CALL_TYPE, 0) ?: 0
        } else {
            0
        }
        val textLower = rawText.lowercase()
        val isRingingOrConnecting = callType == 1 ||
            callType == 3 ||
            answerAction != null ||
            textLower.contains("incoming") ||
            textLower.contains("ringing") ||
            textLower.contains("dialing") ||
            textLower.contains("calling") ||
            (notification.fullScreenIntent != null && !usesChronometer && callType != 2 && !textLower.contains("ongoing"))
        val isActiveCall = !isRingingOrConnecting &&
            (usesChronometer || callType == 2 || textLower.contains("ongoing"))
        val isIncoming = !isActiveCall

        val fallbackLabel = runCatching {
            val ai = packageManager.getApplicationInfo(sbn.packageName, 0)
            sanitizeNotificationText(packageManager.getApplicationLabel(ai), maxLen = 48)
        }.getOrDefault("").ifBlank { "Phone call" }

        val title = rawTitle.ifBlank { fallbackLabel }
        val subtitle = when {
            rawText.isNotBlank() -> rawText
            isIncoming -> "Incoming call"
            else -> "Ongoing call"
        }

        // Only start the elapsed-call timer once the call is actually active (OFFHOOK / chronometer on).
        val prevState = _callState.value?.takeIf { activeCallKey == sbn.key }
        val now = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val startMs: Long
        val startElapsedMs: Long
        if (isIncoming) {
            startMs = 0L
            startElapsedMs = 0L
        } else if (prevState != null && !prevState.isIncoming && prevState.startElapsedMs > 0L) {
            startMs = prevState.startTimeMs
            startElapsedMs = prevState.startElapsedMs
        } else if (prevState != null && prevState.isIncoming) {
            // Exact transition from RINGING -> ACTIVE: start cleanly at 00:00 (ignore ringing post time).
            startMs = now
            startElapsedMs = nowElapsed
        } else {
            // Mid-call attach when Onda connects after call was already answered.
            val whenMs = notification.`when`
            val validWhen = usesChronometer && whenMs in (now - 21_600_000L)..now
            startMs = if (validWhen) whenMs else now
            val elapsedOffset = (now - startMs).coerceAtLeast(0L)
            startElapsedMs = nowElapsed - elapsedOffset
        }

        val safeContentIntent = notification.contentIntent?.takeIf { isTrustedPendingIntent(it, sbn.packageName) }
        val safeEndIntent = endAction?.actionIntent?.takeIf { isTrustedPendingIntent(it, sbn.packageName) }

        val state = CallIslandState(
            key = sbn.key,
            packageName = sbn.packageName,
            title = title,
            subtitle = subtitle,
            isIncoming = isIncoming,
            startTimeMs = startMs,
            startElapsedMs = startElapsedMs,
            canEndCall = safeEndIntent != null,
        )
        return Triple(state, safeContentIntent, safeEndIntent)
    }

    /** Ensure PendingIntents come from the posting app itself or Android telecom/system. */
    private fun isTrustedPendingIntent(pi: PendingIntent, sourcePackage: String): Boolean {
        val creator = runCatching { pi.creatorPackage }.getOrNull() ?: return false
        return creator == sourcePackage ||
            creator == "android" ||
            creator == "com.android.server.telecom" ||
            creator == "com.android.telecom"
    }

    private fun isCallNotification(notification: Notification): Boolean {
        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        if (!isOngoing) return false

        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.lowercase().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.lowercase().orEmpty()
        if (title.contains("missed call") || text.contains("missed call") ||
            title.contains("declined") || text.contains("declined")
        ) {
            return false
        }

        if (notification.category == Notification.CATEGORY_CALL) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val template = extras?.getString(Notification.EXTRA_TEMPLATE)
            if (template != null && template.contains("CallStyle")) return true
        }
        return false
    }

    companion object {
        private const val MAX_TRACKED_PACKAGES = 60
        const val FLUSH_COALESCE_MS = 150L
        private const val PRIVATE_PLACEHOLDER_TEXT = "New notification"
        private const val SENSITIVE_PLACEHOLDER_TITLE = "Sensitive alert"
        private const val SENSITIVE_PLACEHOLDER_TEXT = "Content hidden for privacy"
        internal val SENSITIVE_CONTENT_REGEX = Regex(
            pattern = """\b(otp|one[- ]time password|verification code|security code|login code|auth code|passcode|2fa|cvv|debited|credited|upi|bank alert|transaction alert|a/c)\b""",
            option = RegexOption.IGNORE_CASE,
        )

        /** Thread-safe per-package latest store; never persisted or logged. */
        private val latestMap = ConcurrentHashMap<String, AppNotificationPreview>()
        private val activeKeysByPackage = ConcurrentHashMap<String, MutableSet<String>>()
        private val replyActionsByPackage = ConcurrentHashMap<String, Notification.Action>()

        @Volatile
        private var flushPending = false

        @Volatile
        private var watchingHome = true

        @Volatile
        private var watchedPackages: Set<String> = emptySet()

        @Volatile
        private var topHomeCutoffMs: Long = 0L

        private val _callState = MutableStateFlow<CallIslandState?>(null)
        val callState: StateFlow<CallIslandState?> = _callState.asStateFlow()

        private val _appNotifications = MutableStateFlow<Map<String, AppNotificationPreview>>(emptyMap())
        val appNotifications: StateFlow<Map<String, AppNotificationPreview>> = _appNotifications.asStateFlow()

        @Volatile
        private var serviceInstance: OndaMediaListenerService? = null

        @Volatile
        private var activeCallKey: String? = null

        @Volatile
        private var activeContentIntent: PendingIntent? = null

        @Volatile
        private var activeEndCallIntent: PendingIntent? = null

        fun updateViewportWatch(isOnHome: Boolean, packages: Set<String>) {
            watchingHome = isOnHome
            watchedPackages = packages
        }

        fun clearPackageNotifications(packageName: String) {
            val keys = activeKeysByPackage.remove(packageName)?.toList().orEmpty()
            replyActionsByPackage.remove(packageName)
            latestMap.remove(packageName)
            _appNotifications.value = HashMap(latestMap)
            val svc = serviceInstance ?: return
            if (keys.isNotEmpty()) {
                svc.serviceScope.launch(Dispatchers.IO) {
                    for (key in keys) {
                        runCatching { svc.cancelNotification(key) }
                    }
                }
            }
        }

        suspend fun sendReply(context: Context, packageName: String, replyText: String): Boolean =
            withContext(Dispatchers.IO) {
                val trimmed = replyText.trim()
                if (trimmed.isEmpty()) return@withContext false
                val action = replyActionsByPackage[packageName] ?: return@withContext false
                val remoteInputs = action.remoteInputs ?: return@withContext false
                val pi = action.actionIntent ?: return@withContext false
                val bundle = android.os.Bundle()
                for (ri in remoteInputs) {
                    bundle.putCharSequence(ri.resultKey, trimmed)
                }
                val fillIn = Intent()
                android.app.RemoteInput.addResultsToIntent(remoteInputs, fillIn, bundle)
                runCatching {
                    pi.send(context, 0, fillIn)
                    true
                }.getOrDefault(false)
            }

        fun getPreview(packageName: String): AppNotificationPreview? = latestMap[packageName]

        fun getSnapshot(): Map<String, AppNotificationPreview> = HashMap(latestMap)

        private fun shouldTriggerUiFlush(pkg: String, timestampMs: Long): Boolean {
            if (pkg in watchedPackages) return true
            if (watchingHome && (latestMap.size <= 2 || timestampMs >= topHomeCutoffMs)) return true
            return false
        }

        private fun computeTopTwoCutoff(map: Map<String, AppNotificationPreview>): Long {
            if (map.size < 2) return 0L
            var top1 = 0L
            var top2 = 0L
            for (item in map.values) {
                val ts = item.latestWhenMs
                if (ts >= top1) {
                    top2 = top1
                    top1 = ts
                } else if (ts > top2) {
                    top2 = ts
                }
            }
            return top2
        }

        /** Strip control characters, line breaks, and bidi overrides from untrusted notification text. */
        internal fun sanitizeNotificationText(raw: CharSequence?, maxLen: Int): String {
            if (raw.isNullOrEmpty() || maxLen <= 0) return ""
            val sb = StringBuilder(minOf(raw.length, maxLen))
            for (i in 0 until raw.length) {
                if (sb.length >= maxLen) break
                val ch = raw[i]
                val isBidi = ch in '\u202A'..'\u202E' || ch in '\u2066'..'\u2069'
                if (ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t') {
                    if (sb.isNotEmpty() && sb[sb.length - 1] != ' ') sb.append(' ')
                } else if (!ch.isISOControl() && !isBidi) {
                    sb.append(ch)
                }
            }
            return sb.toString().trim()
        }

        internal fun isSensitiveContent(title: String, text: String): Boolean {
            if (title.isNotEmpty() && SENSITIVE_CONTENT_REGEX.containsMatchIn(title)) return true
            if (text.isNotEmpty() && SENSITIVE_CONTENT_REGEX.containsMatchIn(text)) return true
            return false
        }

        private fun setCallState(
            state: CallIslandState,
            contentIntent: PendingIntent?,
            endCallIntent: PendingIntent?,
        ) {
            activeCallKey = state.key
            activeContentIntent = contentIntent
            activeEndCallIntent = endCallIntent
            _callState.value = state
        }

        fun clearCallState() {
            activeCallKey = null
            activeContentIntent = null
            activeEndCallIntent = null
            _callState.value = null
        }

        fun clearAppNotifications() {
            flushPending = false
            latestMap.clear()
            activeKeysByPackage.clear()
            topHomeCutoffMs = 0L
            _appNotifications.value = emptyMap()
        }

        fun openActiveCall(context: Context): Boolean {
            val pi = activeContentIntent
            if (pi != null) {
                val sent = runCatching {
                    pi.send()
                    true
                }.getOrDefault(false)
                if (sent) return true
            }
            val pkg = _callState.value?.packageName ?: return false
            val launch = runCatching {
                context.packageManager.getLaunchIntentForPackage(pkg)
            }.getOrNull() ?: return false
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(launch)
                true
            }.getOrDefault(false)
        }

        fun endActiveCall(): Boolean {
            val pi = activeEndCallIntent ?: return false
            return runCatching {
                pi.send()
                true
            }.getOrDefault(false)
        }
    }
}
