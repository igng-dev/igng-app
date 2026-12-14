package net.igng.bbs.feature.profile

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.igng.bbs.core.model.ReadingDay
import net.igng.core.designsystem.*
import java.time.*

@Composable
internal fun ReadingCalendar(month: YearMonth, days: List<ReadingDay>, onMonth: (YearMonth) -> Unit) {
    val colors = IgngTheme.colors
    var selected by remember(month) { mutableStateOf<Int?>(null) }
    val start = month.atDay(1).dayOfWeek.value - 1
    val entries = days.associateBy { LocalDate.parse(it.date).dayOfMonth }
    IgngTile(padding = PaddingValues(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { onMonth(month.minusMonths(1)) }, enabled = month > YearMonth.of(2000, 1)) { Text("上月") }
            Text(month.toString(), color = colors.textPrimary)
            TextButton(onClick = { onMonth(month.plusMonths(1)) }, enabled = month < YearMonth.now(ZoneOffset.UTC)) { Text("下月") }
        }
        Text("本月阅读 ${days.sumOf { it.seconds } / 60} 分钟 · 读完 ${days.sumOf { it.completed }} 次",
            color = colors.textSecondary, style = IgngTheme.type.caption)
        Row { "一二三四五六日".forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Text(it.toString(), color = colors.textMuted)
        } } }
        for (week in 0 until (start + month.lengthOfMonth() + 6) / 7) {
            Row {
                for (column in 0..6) {
                    val day = week * 7 + column - start + 1
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (day in 1..month.lengthOfMonth()) {
                            TextButton(onClick = { selected = day }, contentPadding = PaddingValues(0.dp)) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(day.toString(), color = if (day in entries) colors.accent else colors.textMuted)
                                    if (day in entries) LinearProgressIndicator(progress = { 1f }, modifier = Modifier.width(10.dp), color = colors.accent)
                                }
                            }
                        }
                    }
                }
            }
        }
        val row = entries[selected]
        Text(if (selected == null) "按 UTC 统计，点击日期查看详情" else "${selected} 日 · 阅读 ${row?.seconds ?: 0} 秒 · 读完 ${row?.completed ?: 0} 次",
            color = colors.textSecondary, style = IgngTheme.type.meta)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateRangeDialog(onDismiss: () -> Unit, onRange: (String, String) -> Unit) {
    val state = rememberDateRangePickerState()
    fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(enabled = state.selectedEndDateMillis != null, onClick = {
                val zone = ZoneId.systemDefault()
                val start = day(state.selectedStartDateMillis!!).atStartOfDay(zone)
                val end = day(state.selectedEndDateMillis!!).plusDays(1).atStartOfDay(zone)
                onRange(start.toInstant().toString(), end.toInstant().toString())
            }) { Text("下一步") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    ) { DateRangePicker(state, Modifier.height(490.dp), title = { Text("按本地日期清理") }) }
}
