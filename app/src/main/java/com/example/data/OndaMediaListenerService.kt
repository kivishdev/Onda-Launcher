package com.example.data

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.model.CallIslandState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight NotificationListenerService bridge supporting both:
 * 1. Android [android.media.session.MediaSessionManager] for Music Dynamic Island.
 * 2. Active/incoming call detection (cellular + VoIP apps like WhatsApp, Telegram, Meet)
 *    strictly by inspecting `CATEGORY_CALL` / `CallStyle` notifications in memory.
 *
 * Privacy guarantee: non-call notifications are immediately ignored and never read or stored.
 * Zero extra dangerous phone/call-log permissions required.
 */
class OndaMediaListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        scanActiveNotifications()
    }

    override fun onListenerDisconnected() {
        clearCallState()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        clearCallState()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val parsed = extractCallState(sbn)
        if (parsed != null) {
            setCallState(parsed.first, parsed.second, parsed.third)
        } else if (sbn.key == activeCallKey) {
            scanActiveNotifications()
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.key == activeCallKey) {
            scanActiveNotifications()
        }
    }

    private fun scanActiveNotifications() {
        val current = runCatching { activeNotifications }.getOrNull()
        if (current.isNullOrEmpty()) {
            clearCallState()
            return
        }
        val match = current.firstNotNullOfOrNull { extractCallState(it) }
        if (match != null) {
            setCallState(match.first, match.second, match.third)
        } else {
            clearCallState()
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

        val isIncoming = answerAction != null ||
            rawText.lowercase().contains("incoming") ||
            (notification.fullScreenIntent != null && !rawText.lowercase().contains("ongoing"))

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

        val now = System.currentTimeMillis()
        val whenMs = notification.`when`
        val startMs = if (whenMs in (now - 86_400_000L)..now) {
            whenMs
        } else if (activeCallKey == sbn.key) {
            _callState.value?.startTimeMs ?: now
        } else {
            now
        }

        val elapsedOffset = (now - startMs).coerceAtLeast(0L)
        val startElapsedMs = if (activeCallKey == sbn.key) {
            _callState.value?.startElapsedMs ?: (SystemClock.elapsedRealtime() - elapsedOffset)
        } else {
            SystemClock.elapsedRealtime() - elapsedOffset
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

    /** Strip control characters, line breaks, and bidi overrides from untrusted notification text. */
    private fun sanitizeNotificationText(raw: CharSequence?, maxLen: Int): String {
        if (raw.isNullOrEmpty() || maxLen <= 0) return ""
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

    private fun isCallNotification(notification: Notification): Boolean {
        // Real incoming/active calls are ongoing; missed call notifications are dismissible.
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
        private val _callState = MutableStateFlow<CallIslandState?>(null)
        val callState: StateFlow<CallIslandState?> = _callState.asStateFlow()

        @Volatile
        private var activeCallKey: String? = null

        @Volatile
        private var activeContentIntent: PendingIntent? = null

        @Volatile
        private var activeEndCallIntent: PendingIntent? = null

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
