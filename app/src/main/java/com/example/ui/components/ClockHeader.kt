package com.example.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun ClockHeader(
    use24HourClock: Boolean,
    appCount: Int,
    pullHintProgress: Float,
    onTimeClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var zoneId by remember { mutableStateOf(TimeZone.getDefault().id) }
    var localeTag by remember { mutableStateOf(Locale.getDefault().toLanguageTag()) }

    fun syncNow() {
        nowMs = System.currentTimeMillis()
        zoneId = TimeZone.getDefault().id
        localeTag = Locale.getDefault().toLanguageTag()
    }

    // Register OS time/date/timezone/locale broadcasts ONLY while visible (ON_START..ON_STOP) — zero background wakeups.
    DisposableEffect(context, lifecycleOwner) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                syncNow()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_LOCALE_CHANGED)
        }
        var isRegistered = false
        fun registerSafe() {
            if (!isRegistered) {
                isRegistered = runCatching {
                    ContextCompat.registerReceiver(
                        context,
                        receiver,
                        filter,
                        ContextCompat.RECEIVER_NOT_EXPORTED,
                    )
                    true
                }.getOrDefault(false)
            }
        }
        fun unregisterSafe() {
            if (isRegistered) {
                runCatching { context.unregisterReceiver(receiver) }
                isRegistered = false
            }
        }

        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            registerSafe()
            syncNow()
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    registerSafe()
                    syncNow()
                }
                Lifecycle.Event.ON_RESUME -> syncNow()
                Lifecycle.Event.ON_STOP -> unregisterSafe()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregisterSafe()
        }
    }

    // Backup exact minute-boundary refresh while visible, so time/date never lags even if OEM delays broadcasts.
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val current = System.currentTimeMillis()
                nowMs = current
                zoneId = TimeZone.getDefault().id
                localeTag = Locale.getDefault().toLanguageTag()
                val delayToNextMinute = (60_000L - (current % 60_000L)) + 50L
                delay(delayToNextMinute.coerceIn(250L, 60_050L))
            }
        }
    }

    val minuteBucket = nowMs / 60_000L
    val timePattern = if (use24HourClock) "HH:mm" else "h:mm"
    val timeText = remember(minuteBucket, zoneId, localeTag, use24HourClock) {
        SimpleDateFormat(timePattern, Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone(zoneId)
        }.format(Date(nowMs))
    }
    val dateText = remember(minuteBucket, zoneId, localeTag) {
        SimpleDateFormat("EEE, MMM d", Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone(zoneId)
        }.format(Date(nowMs))
    }
    val amPmText = remember(minuteBucket, zoneId, localeTag, use24HourClock) {
        if (use24HourClock) {
            ""
        } else {
            SimpleDateFormat("a", Locale.getDefault()).apply {
                timeZone = TimeZone.getTimeZone(zoneId)
            }.format(Date(nowMs))
        }
    }

    Column(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(role = Role.Button, onClick = onTimeClick)
                .padding(end = 6.dp)
                .testTag("home_clock_time"),
        ) {
            Text(
                text = timeText,
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (amPmText.isNotEmpty()) {
                Text(
                    text = amPmText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.alpha(0.75f),
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = dateText.uppercase(Locale.getDefault()),
                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.6.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(
                modifier = Modifier
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
            Text(
                text = "$appCount",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            )
        }
        if (pullHintProgress > 0.04f) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = if (pullHintProgress > 0.62f) "Release to search" else "Swipe up to search",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary.copy(alpha = pullHintProgress.coerceIn(0f, 1f)),
            )
        }
    }
}
