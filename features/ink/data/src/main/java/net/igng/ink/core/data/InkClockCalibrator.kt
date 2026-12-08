package net.igng.ink.core.data

import android.os.Build
import android.os.SystemClock
import java.util.UUID
import net.igng.ink.core.model.InkReadingSyncTimingRequest

/**
 * Monotonic clock calibrator that anchors offline reading timestamps against the last observed
 * authoritative `server_time_ms` using [SystemClock.elapsedRealtime].
 *
 * Immune to device wall-clock changes, timezone jumps, and NTP adjustments during offline travel.
 */
class InkClockCalibrator(
    private val monoClockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()
    private val bootSessionId: String = UUID.randomUUID().toString()
    private var lastServerTimeMs: Long = 0L
    private var lastServerMonoMs: Long = 0L
    private var lastBootSessionId: String = ""

    fun recordServerTime(serverTimeMs: Long?) {
        val srv = serverTimeMs ?: return
        if (srv <= 0L) return
        val mono = monoClockMs()
        synchronized(lock) {
            lastServerTimeMs = srv
            lastServerMonoMs = mono
            lastBootSessionId = bootSessionId
        }
    }

    fun currentTiming(): InkReadingSyncTimingRequest {
        val nowMono = monoClockMs()
        val nowWall = wallClockMs()
        synchronized(lock) {
            if (lastServerTimeMs > 0L && lastBootSessionId == bootSessionId && nowMono >= lastServerMonoMs) {
                return InkReadingSyncTimingRequest(
                    calibratedAtMs = lastServerTimeMs + (nowMono - lastServerMonoMs),
                    clockConfidence = "HIGH",
                )
            }
        }
        return InkReadingSyncTimingRequest(
            calibratedAtMs = nowWall,
            clockConfidence = "LOW",
        )
    }

    companion object {
        fun friendlyDeviceName(): String {
            val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
            val model = Build.MODEL?.trim().orEmpty()
            if (model.isBlank()) return "Android 设备"
            return if (manufacturer.isNotBlank() && !model.startsWith(manufacturer, ignoreCase = true)) {
                "$manufacturer $model"
            } else {
                model
            }.take(80)
        }
    }
}
