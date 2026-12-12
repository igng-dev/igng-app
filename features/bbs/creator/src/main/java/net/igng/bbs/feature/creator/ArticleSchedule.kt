package net.igng.bbs.feature.creator

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.DateTimeFormatter
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme

internal val beijing: ZoneId = ZoneId.of("Asia/Shanghai")

internal fun defaultTime() = LocalDate.now(beijing).plusDays(1).atTime(20, 0)

internal fun parsePlan(iso: String?) =
    runCatching { Instant.parse(iso).atZone(beijing).toLocalDateTime() }.getOrNull()

internal fun planText(iso: String?) =
    parsePlan(iso)
        ?.let { it.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) + " 北京时间" }
        .orEmpty()

internal fun LocalDateTime.asUtc() = atZone(beijing).toInstant().toString()

@Composable
internal fun PlanPicker(value: LocalDateTime, onChange: (LocalDateTime) -> Unit) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IgngTagChip(
            value.toLocalDate().toString(),
            onClick = {
                DatePickerDialog(
                        context,
                        { _, y, m, d ->
                            onChange(LocalDate.of(y, m + 1, d).atTime(value.toLocalTime()))
                        },
                        value.year,
                        value.monthValue - 1,
                        value.dayOfMonth,
                    )
                    .show()
            },
        )
        IgngTagChip(
            value.toLocalTime().toString(),
            onClick = {
                TimePickerDialog(
                        context,
                        { _, h, m -> onChange(value.toLocalDate().atTime(h, m)) },
                        value.hour,
                        value.minute,
                        true,
                    )
                    .show()
            },
        )
    }
    Text("北京时间（UTC+8） · 到点已通过审核才会发布，错过时间需重新安排。", color = IgngTheme.colors.textSecondary)
}

@Composable
internal fun ArticleCalendar(
    dates: List<LocalDate>,
    selected: LocalDate?,
    choose: (LocalDate?) -> Unit,
) {
    var month by remember {
        mutableStateOf(YearMonth.from(dates.firstOrNull() ?: LocalDate.now(beijing)))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        IgngTagChip(
            "上月",
            onClick = {
                month = month.minusMonths(1)
                choose(null)
            },
        )
        IgngTagChip(month.toString(), onClick = { choose(null) })
        IgngTagChip(
            "下月",
            onClick = {
                month = month.plusMonths(1)
                choose(null)
            },
        )
    }
    val start = month.atDay(1).dayOfWeek.value - 1
    Row {
        "一二三四五六日"
            .forEach {
                Text(
                    it.toString(),
                    modifier = Modifier.weight(1f),
                    color = IgngTheme.colors.textMuted,
                )
            }
    }
    repeat((month.lengthOfMonth() + start + 6) / 7) { week ->
        Row {
            repeat(7) { index ->
                val day = week * 7 + index - start + 1
                Box(Modifier.weight(1f).padding(vertical = 3.dp)) {
                    if (day in 1..month.lengthOfMonth()) {
                        val date = month.atDay(day)
                        if (date in dates)
                            IgngTagChip(
                                day.toString(),
                                selected = date == selected,
                                onClick = { choose(if (date == selected) null else date) },
                            )
                        else Text(day.toString(), color = IgngTheme.colors.textMuted)
                    }
                }
            }
        }
    }
}
