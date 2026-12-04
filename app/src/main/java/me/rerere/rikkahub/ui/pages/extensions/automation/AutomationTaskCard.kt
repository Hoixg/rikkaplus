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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import me.rerere.hugeicons.stroke.Calendar03
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.rikkahub.data.automation.AutomationRun
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.ui.components.automation.AutomationRunStatus
import me.rerere.rikkahub.ui.components.automation.formatTaskTime

@Composable
internal fun AutomationTaskCard(
    task: AutomationTask, run: AutomationRun?, busy: Boolean, assistant: String, model: String,
    onEdit: () -> Unit, onEnabledChange: (Boolean) -> Unit, onRun: () -> Unit, onHistory: () -> Unit, onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Surface(onClick = onEdit, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, top = 5.dp, end = 8.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(task.definition.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Switch(
                    checked = task.enabled,
                    enabled = !busy,
                    onCheckedChange = onEnabledChange,
                    modifier = Modifier.padding(start = 8.dp).semantics { contentDescription = "启用排程" },
                )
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
            Row(Modifier.padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Icon(HugeIcons.Calendar03, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text(task.definition.schedule.describe(), style = MaterialTheme.typography.bodyMedium)
            }
            Text("$assistant · $model", Modifier.padding(top = 4.dp, end = 8.dp),
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    run?.let { AutomationRunStatus(it.state.label) }
                    val next = task.nextRunAt?.let { "下次 ${formatTaskTime(it)}" } ?: if (task.enabled) "暂无后续安排" else "排程已停用"
                    Text(next, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(enabled = !busy, onClick = onRun) { Text(if (run == null) "立即执行" else "取消本次") }
            }
        }
    }
}
