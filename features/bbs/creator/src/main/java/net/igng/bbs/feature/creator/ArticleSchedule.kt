package net.igng.bbs.feature.creator

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import net.igng.core.designsystem.IgngRadius
import net.igng.core.designsystem.IgngStroke
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile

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
    val colors = IgngTheme.colors
    val shape = RoundedCornerShape(IgngRadius.control)
    val dateLabel = value.toLocalDate().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
    val timeLabel = value.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(colors.tile)
                    .border(IgngStroke.hairline, colors.lineStrong, shape)
                    .clickable {
                        DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                onChange(LocalDate.of(y, m + 1, d).atTime(value.toLocalTime()))
                            },
                            value.year,
                            value.monthValue - 1,
                            value.dayOfMonth,
                        ).show()
                    }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CalendarMonth,
                    contentDescription = "选择日期",
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Column {
                    Text("发布日期", style = IgngTheme.type.meta, color = colors.textMuted)
                    Text(dateLabel, style = IgngTheme.type.bodyMedium, color = colors.textPrimary)
                }
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(colors.tile)
                    .border(IgngStroke.hairline, colors.lineStrong, shape)
                    .clickable {
                        TimePickerDialog(
                            context,
                            { _, h, m -> onChange(value.toLocalDate().atTime(h, m)) },
                            value.hour,
                            value.minute,
                            true,
                        ).show()
                    }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = "选择时间",
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Column {
                    Text("发布时间", style = IgngTheme.type.meta, color = colors.textMuted)
                    Text(timeLabel, style = IgngTheme.type.bodyMedium, color = colors.textPrimary)
                }
            }
        }
        Text(
            text = "北京时间（UTC+8）· 普通稿到点先发布，审核可继续。需先审的稿件等结论，未通过时限制查看。",
            style = IgngTheme.type.meta,
            color = colors.textSecondary,
        )
    }
}

@Composable
internal fun ArticleCalendar(
    dates: List<LocalDate>,
    selected: LocalDate?,
    choose: (LocalDate?) -> Unit,
) {
    val colors = IgngTheme.colors
    var month by remember {
        mutableStateOf(YearMonth.from(dates.firstOrNull() ?: LocalDate.now(beijing)))
    }
    IgngTile(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = {
                    month = month.minusMonths(1)
                    choose(null)
                },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(Icons.Rounded.ChevronLeft, contentDescription = "上月", tint = colors.textPrimary)
            }
            Text(
                text = month.format(DateTimeFormatter.ofPattern("yyyy 年 MM 月")),
                style = IgngTheme.type.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                modifier = Modifier
                    .clip(IgngTheme.radii.xs)
                    .clickable { choose(null) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
            IconButton(
                onClick = {
                    month = month.plusMonths(1)
                    choose(null)
                },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(Icons.Rounded.ChevronRight, contentDescription = "下月", tint = colors.textPrimary)
            }
        }
        Spacer(Modifier.height(6.dp))
        val start = month.atDay(1).dayOfWeek.value - 1
        Row(modifier = Modifier.fillMaxWidth()) {
            "一二三四五六日".forEach { weekday ->
                Text(
                    text = weekday.toString(),
                    style = IgngTheme.type.meta,
                    color = colors.textMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        repeat((month.lengthOfMonth() + start + 6) / 7) { week ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(7) { index ->
                    val day = week * 7 + index - start + 1
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (day in 1..month.lengthOfMonth()) {
                            val date = month.atDay(day)
                            if (date in dates) {
                                IgngTagChip(
                                    text = day.toString(),
                                    selected = date == selected,
                                    onClick = { choose(if (date == selected) null else date) },
                                )
                            } else {
                                Text(
                                    text = day.toString(),
                                    style = IgngTheme.type.meta,
                                    color = colors.textMuted,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
