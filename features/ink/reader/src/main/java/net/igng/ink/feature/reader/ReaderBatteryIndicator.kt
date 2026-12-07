package net.igng.ink.feature.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.igng.core.designsystem.IgngTheme
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

internal const val BATTERY_CRITICAL_THRESHOLD = 10
internal const val BATTERY_LOW_THRESHOLD = 20

internal enum class ReaderBatteryVisualMode {
    NORMAL,
    LOW,
    CRITICAL,
    CHARGING,
    FULL,
    POWER_SAVE,
}

@Immutable
internal data class ReaderBatteryState(
    val levelPercent: Int,
    val isCharging: Boolean,
    val isFull: Boolean,
    val isPlugged: Boolean,
    val isPowerSaveMode: Boolean,
) {
    val visualMode: ReaderBatteryVisualMode
        get() = when {
            isCharging -> ReaderBatteryVisualMode.CHARGING
            isFull && isPlugged -> ReaderBatteryVisualMode.FULL
            levelPercent <= BATTERY_CRITICAL_THRESHOLD -> ReaderBatteryVisualMode.CRITICAL
            levelPercent <= BATTERY_LOW_THRESHOLD -> ReaderBatteryVisualMode.LOW
            isPowerSaveMode -> ReaderBatteryVisualMode.POWER_SAVE
            else -> ReaderBatteryVisualMode.NORMAL
        }

    fun accessibilityDescription(): String = when (visualMode) {
        ReaderBatteryVisualMode.CHARGING -> "电量 $levelPercent%，充电中"
        ReaderBatteryVisualMode.FULL -> "电量已满，已接通电源"
        ReaderBatteryVisualMode.CRITICAL -> "极低电量，剩余 $levelPercent%"
        ReaderBatteryVisualMode.LOW -> "低电量，剩余 $levelPercent%"
        ReaderBatteryVisualMode.POWER_SAVE -> "电量 $levelPercent%，省电模式"
        ReaderBatteryVisualMode.NORMAL -> "电量 $levelPercent%"
    }
}

@Immutable
internal data class ReaderBatteryPalette(
    val frameColor: Color,
    val fillColor: Color,
    val boltColor: Color,
)

internal fun parseReaderBatteryState(
    level: Int,
    scale: Int,
    status: Int,
    plugged: Int,
    isPowerSaveMode: Boolean,
): ReaderBatteryState? {
    if (level < 0 || scale <= 0) return null
    val percent = ((level * 100f) / scale.toFloat()).roundToInt().coerceIn(0, 100)
    val isPlugged = plugged > 0
    val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING
    val isFull = status == BatteryManager.BATTERY_STATUS_FULL || (isPlugged && !isCharging && percent >= 100)
    return ReaderBatteryState(
        levelPercent = percent,
        isCharging = isCharging,
        isFull = isFull,
        isPlugged = isPlugged,
        isPowerSaveMode = isPowerSaveMode,
    )
}

internal fun parseBatteryIntent(intent: Intent?, isPowerSaveMode: Boolean): ReaderBatteryState? {
    if (intent == null) return null
    return parseReaderBatteryState(
        level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
        scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1),
        status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN),
        plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0),
        isPowerSaveMode = isPowerSaveMode,
    )
}

internal fun resolveReaderBatteryPalette(
    mode: ReaderBatteryVisualMode,
    mutedColor: Color,
    isDark: Boolean,
): ReaderBatteryPalette = when (mode) {
    ReaderBatteryVisualMode.NORMAL -> ReaderBatteryPalette(
        frameColor = mutedColor.copy(alpha = 0.72f),
        fillColor = mutedColor.copy(alpha = 0.78f),
        boltColor = Color.Transparent,
    )
    ReaderBatteryVisualMode.LOW -> {
        val red = if (isDark) Color(0xFFE66E60) else Color(0xFFC84635)
        ReaderBatteryPalette(
            frameColor = mutedColor.copy(alpha = 0.75f),
            fillColor = red,
            boltColor = Color.Transparent,
        )
    }
    ReaderBatteryVisualMode.CRITICAL -> {
        val red = if (isDark) Color(0xFFF06657) else Color(0xFFC43424)
        ReaderBatteryPalette(
            frameColor = red.copy(alpha = 0.92f),
            fillColor = red,
            boltColor = Color.Transparent,
        )
    }
    ReaderBatteryVisualMode.CHARGING, ReaderBatteryVisualMode.FULL -> {
        // Deep forest emerald on light paper (remains high-contrast even on eye-care green #C7EDCC)
        val green = if (isDark) Color(0xFF59C482) else Color(0xFF1E7A45)
        val bolt = if (isDark) Color(0xFFF2F7F4) else Color(0xFF14532E)
        ReaderBatteryPalette(
            frameColor = green.copy(alpha = 0.85f),
            fillColor = green,
            boltColor = bolt,
        )
    }
    ReaderBatteryVisualMode.POWER_SAVE -> {
        val amber = if (isDark) Color(0xFFE2A648) else Color(0xFFB37418)
        ReaderBatteryPalette(
            frameColor = amber.copy(alpha = 0.82f),
            fillColor = amber,
            boltColor = Color.Transparent,
        )
    }
}

@Stable
internal class ReaderStatusClockState(
    initialClockText: String,
) {
    var clockText by mutableStateOf(initialClockText)
    var battery by mutableStateOf<ReaderBatteryState?>(null)
}

/**
 * Hoisted clock and battery status state. Registers broadcasts off the main thread and updates
 * isolated Compose states so periodic ticks only recompose the small footer status row, never the
 * prose or comic stages.
 */
@Composable
internal fun rememberReaderStatusClockState(): ReaderStatusClockState {
    val appContext = LocalContext.current.applicationContext
    val formatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val state = remember { ReaderStatusClockState(LocalTime.now().format(formatter)) }

    LaunchedEffect(state) {
        while (true) {
            val now = LocalTime.now()
            state.clockText = now.format(formatter)
            val msIntoMinute = now.second * 1_000L + now.nano / 1_000_000L
            delay((60_000L - msIntoMinute).coerceIn(1_000L, 60_000L))
        }
    }

    LaunchedEffect(appContext, state) {
        val powerManager = appContext.getSystemService(PowerManager::class.java)
        fun currentPowerSave(): Boolean = runCatching { powerManager?.isPowerSaveMode == true }.getOrDefault(false)

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val powerSave = currentPowerSave()
                if (intent?.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) {
                    state.battery = state.battery?.copy(isPowerSaveMode = powerSave)
                } else {
                    parseBatteryIntent(intent, powerSave)?.let { state.battery = it }
                }
            }
        }
        val registered = AtomicBoolean(false)
        try {
            val initialSnapshot = withContext(Dispatchers.IO) {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_BATTERY_CHANGED)
                    addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                }
                val regResult = ContextCompat.registerReceiver(
                    appContext,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                ).also { registered.set(true) }
                // Query the sticky ACTION_BATTERY_CHANGED intent explicitly so multi-action
                // IntentFilter OEM quirks never miss the initial battery reading.
                val sticky = runCatching {
                    ContextCompat.registerReceiver(
                        appContext,
                        null,
                        IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                        ContextCompat.RECEIVER_NOT_EXPORTED,
                    )
                }.getOrNull() ?: regResult
                parseBatteryIntent(sticky, currentPowerSave())
            }
            initialSnapshot?.let { state.battery = it }
            awaitCancellation()
        } finally {
            if (registered.getAndSet(false)) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { appContext.unregisterReceiver(receiver) }
                }
            }
        }
    }

    return state
}

/**
 * Compact horizontal battery glyph for reader running footers.
 *
 * Avoids displaying numeric `%` text so battery level is never misread as reading progress, while
 * encoding exact fill level, charging bolt, full-charge, low/critical battery, and power-saver
 * states cleanly across all reader themes.
 */
@Composable
internal fun ReaderBatteryIcon(
    battery: ReaderBatteryState,
    mutedColor: Color,
    bgColor: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val mode = battery.visualMode
    val palette = resolveReaderBatteryPalette(mode, mutedColor, isDark)
    val boltPath = remember { Path() }
    val description = battery.accessibilityDescription()

    Canvas(
        modifier = modifier
            .size(width = 23.dp, height = 11.dp)
            .semantics { contentDescription = description },
    ) {
        val strokePx = 1.15.dp.toPx()
        val halfStroke = strokePx / 2f
        val capGapPx = 1.0.dp.toPx()
        val capWidthPx = 1.8.dp.toPx()
        val capHeightPx = 4.6.dp.toPx()
        val bodyWidth = (size.width - capWidthPx - capGapPx).coerceAtLeast(strokePx * 4f)
        val bodyHeight = size.height
        val outerRadius = CornerRadius(2.4.dp.toPx(), 2.4.dp.toPx())

        // Battery body outline
        drawRoundRect(
            color = palette.frameColor,
            topLeft = Offset(halfStroke, halfStroke),
            size = Size(bodyWidth - strokePx, bodyHeight - strokePx),
            cornerRadius = outerRadius,
            style = Stroke(width = strokePx),
        )

        // Positive terminal cap
        drawRoundRect(
            color = palette.frameColor,
            topLeft = Offset(bodyWidth + capGapPx, (bodyHeight - capHeightPx) / 2f),
            size = Size(capWidthPx, capHeightPx),
            cornerRadius = CornerRadius(0.9.dp.toPx(), 0.9.dp.toPx()),
        )

        // Continuous level fill
        val innerInset = strokePx + 1.15.dp.toPx()
        val maxFillW = (bodyWidth - innerInset * 2f).coerceAtLeast(0f)
        val fillH = (bodyHeight - innerInset * 2f).coerceAtLeast(0f)
        if (battery.levelPercent > 0 && maxFillW > 0f && fillH > 0f) {
            val minVisibleW = minOf(maxFillW, 1.8.dp.toPx())
            val fillW = (maxFillW * (battery.levelPercent / 100f)).coerceIn(minVisibleW, maxFillW)
            drawRoundRect(
                color = palette.fillColor,
                topLeft = Offset(innerInset, innerInset),
                size = Size(fillW, fillH),
                cornerRadius = CornerRadius(1.0.dp.toPx(), 1.0.dp.toPx()),
            )
        }

        // Centered charging lightning bolt with subtle paper-color halo for contrast at any fill %
        if (mode == ReaderBatteryVisualMode.CHARGING || mode == ReaderBatteryVisualMode.FULL) {
            val cx = bodyWidth / 2f
            val cy = bodyHeight / 2f
            val halfW = 2.8.dp.toPx()
            val halfH = 4.7.dp.toPx()
            boltPath.reset()
            boltPath.moveTo(cx + halfW * 0.22f, cy - halfH)
            boltPath.lineTo(cx - halfW, cy + halfH * 0.08f)
            boltPath.lineTo(cx - halfW * 0.04f, cy + halfH * 0.08f)
            boltPath.lineTo(cx - halfW * 0.22f, cy + halfH)
            boltPath.lineTo(cx + halfW, cy - halfH * 0.08f)
            boltPath.lineTo(cx + halfW * 0.04f, cy - halfH * 0.08f)
            boltPath.close()

            drawPath(
                path = boltPath,
                color = bgColor,
                style = Stroke(width = 2.0.dp.toPx(), join = StrokeJoin.Round),
            )
            drawPath(
                path = boltPath,
                color = palette.boltColor,
            )
        }
    }
}

/**
 * Isolated clock + battery icon status group. Reading [statusClockState] inside this narrow
 * composable keeps periodic ticks from recomposing surrounding reading stages.
 */
@Composable
internal fun ReaderClockBatteryRow(
    statusClockState: ReaderStatusClockState,
    textColor: Color,
    mutedColor: Color,
    bgColor: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val clockText = statusClockState.clockText
    val battery = statusClockState.battery

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = clockText,
            style = IgngTheme.type.meta,
            color = textColor,
            maxLines = 1,
        )
        if (battery != null) {
            ReaderBatteryIcon(
                battery = battery,
                mutedColor = mutedColor,
                bgColor = bgColor,
                isDark = isDark,
            )
        }
    }
}
