package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.automation.AutomationRepository
import me.rerere.rikkahub.ui.components.automation.AutomationRunContent
import me.rerere.rikkahub.ui.components.automation.taskModelLabel
import me.rerere.rikkahub.ui.components.ui.cardGroupItemShape
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import java.time.Instant
import java.time.ZoneId

@Composable
internal fun AutomationHistorySheet(taskId: String, name: String?, repository: AutomationRepository, onDismiss: () -> Unit) {
    val entries by remember(taskId) { repository.historyFlow(taskId) }.collectAsStateWithLifecycle(emptyList())
    val settings = LocalSettings.current
    val nav = LocalNavController.current
    val zone = ZoneId.systemDefault()
    val days = remember(entries, zone) {
        entries.groupBy { Instant.ofEpochMilli(it.dueAt).atZone(zone).toLocalDate() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("运行记录", style = MaterialTheme.typography.headlineSmallEmphasized)
            name?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 590.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (days.isEmpty()) item {
                Text("尚未执行", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            days.forEach { (date, runs) ->
                item(key = date.toString()) {
                    Text(date.toString(), Modifier.padding(start = 10.dp, top = 8.dp, bottom = 5.dp),
                        style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary)
                }
                itemsIndexed(runs, key = { _, run -> run.id }) { index, run ->
                    Surface(
                        onClick = { run.conversationId?.let { onDismiss(); nav.navigate(Screen.Chat(it)) } },
                        enabled = run.conversationId != null,
                        shape = cardGroupItemShape(index, runs.size),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                val mode = when {
                                    run.definition.trial -> "AI 试运行 · ${run.definition.procedure?.name.orEmpty()}"
                                    run.manual -> "立即执行"
                                    else -> "定时执行"
                                }
                                val model = run.executionModelName.ifBlank { taskModelLabel(run.definition, settings) }
                                AutomationRunContent(run.state.label, run.dueAt, run.detail, "$mode · $model", includeDate = false)
                            }
                            if (run.conversationId != null) Icon(HugeIcons.ArrowRight01, "查看聊天")
                        }
                    }
                }
            }
        }
    }
}
