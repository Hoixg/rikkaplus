package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.CalendarClock
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.Play
import me.rerere.hugeicons.stroke.Stop
import me.rerere.rikkahub.data.automation.AutomationRun
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.ui.components.automation.AutomationRunStatus
import me.rerere.rikkahub.ui.components.automation.formatTaskTime
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon

@Composable
internal fun AutomationTaskCard(
    task: AutomationTask, run: AutomationRun?, busy: Boolean, assistant: String, model: String,
    onEdit: () -> Unit, onEnabledChange: (Boolean) -> Unit, onRun: () -> Unit, onHistory: () -> Unit, onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onEdit,
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 14.dp, top = 10.dp, end = 12.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CardGroupIcon(
                    HugeIcons.CalendarClock,
                    modifier = Modifier.padding(top = 3.dp),
                    containerColor = if (task.enabled) colors.secondaryContainer else colors.surfaceContainerHighest,
                    contentColor = if (task.enabled) colors.onSecondaryContainer else colors.onSurfaceVariant,
                )
                Column(Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        task.definition.name,
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(task.definition.schedule.describe(), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "$assistant · $model",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = colors.onSurfaceVariant,
                    )
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(HugeIcons.MoreVertical, "更多任务操作") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("运行记录") }, leadingIcon = { Icon(HugeIcons.Clock01, null) },
                            onClick = { menu = false; onHistory() })
                        DropdownMenuItem(text = { Text("删除任务", color = MaterialTheme.colorScheme.error) }, enabled = run == null && !busy,
                            leadingIcon = { Icon(HugeIcons.Delete01, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; onDelete() })
                    }
                }
            }
            HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 4.dp), color = colors.outlineVariant.copy(alpha = 0.55f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Switch(
                    checked = task.enabled,
                    enabled = !busy,
                    onCheckedChange = onEnabledChange,
                    modifier = Modifier.semantics { contentDescription = "启用排程" },
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (run != null) {
                        AutomationRunStatus(run.state.label)
                    } else {
                        val next = when {
                            !task.enabled -> "排程已停用"
                            task.nextRunAt == null -> "暂无后续安排"
                            else -> "下次 ${formatTaskTime(task.nextRunAt)}"
                        }
                        Text(next, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                }
                FilledTonalButton(enabled = !busy, onClick = onRun) {
                    Icon(if (run == null) HugeIcons.Play else HugeIcons.Stop, null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(if (run == null) "立即执行" else "取消本次")
                }
            }
        }
    }
}
