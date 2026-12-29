package me.rerere.rikkahub.ui.components.message.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.CalendarClock
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.FileEdit
import me.rerere.hugeicons.stroke.Play
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.tools.AUTOMATION_EXECUTION_PROMPT_PREFIX
import me.rerere.rikkahub.data.ai.tools.AUTOMATION_PROMPT_FIELD
import me.rerere.rikkahub.data.ai.tools.AUTOMATION_LIST_STEPS
import me.rerere.rikkahub.data.ai.tools.AUTOMATION_READ_PROMPT
import me.rerere.rikkahub.data.ai.tools.AUTOMATION_RUN_PROMPT
import me.rerere.rikkahub.data.ai.tools.AUTOMATION_TRIGGER_NODE
import me.rerere.rikkahub.data.ai.tools.AutomationTaskChange
import me.rerere.rikkahub.ui.components.automation.AutomationDefinitionDetails
import me.rerere.rikkahub.ui.components.automation.AutomationRunContent
import me.rerere.rikkahub.ui.components.automation.formatTaskTime
import me.rerere.rikkahub.ui.components.automation.modeLabel
import me.rerere.rikkahub.ui.components.automation.taskModelLabel
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.ui.richtext.DiffAddedColor
import me.rerere.ui.richtext.DiffRemovedColor
import me.rerere.ui.richtext.DiffView

object AutomationToolUI : ToolUIRenderer {
    override val toolName = "scheduled_task"
    override fun icon(context: ToolUIContext) = when (context.arguments.getStringContent("action")) {
        "list", "get", "options", AUTOMATION_READ_PROMPT, AUTOMATION_LIST_STEPS -> HugeIcons.Search01
        "history" -> HugeIcons.Clock01
        "create" -> HugeIcons.Add01
        "update", "set_enabled" -> HugeIcons.FileEdit
        "save" -> HugeIcons.Tick01
        "delete" -> HugeIcons.Delete01
        "run", AUTOMATION_RUN_PROMPT, AUTOMATION_TRIGGER_NODE -> HugeIcons.Play
        "cancel" -> HugeIcons.Cancel01
        else -> HugeIcons.CalendarClock
    }

    @Composable
    override fun title(context: ToolUIContext): String {
        val data = remember(context) { AutomationToolPresentation(context) }
        val title = if (data.savedChange || data.compactOperation && context.tool.isExecuted && data.error == null) {
            data.status ?: data.title
        } else {
            data.title
        }
        return listOfNotNull(title, data.task?.name?.takeIf { it.isNotBlank() }).joinToString(" · ")
    }

    override fun hasSummary(context: ToolUIContext): Boolean {
        val data = AutomationToolPresentation(context)
        return data.showSummary && (data.savedChange || data.isTaskChange && context.tool.isPending ||
            !data.compactOperation || data.changes != null || data.stepPreview.isNotEmpty() || data.error != null)
    }

    @Composable
    override fun Summary(context: ToolUIContext) {
        val data = remember(context) { AutomationToolPresentation(context) }
        if (data.changes != null && data.error == null) {
            TaskChangeComparison(data.changes)
            return
        }
        Column(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            data.status?.takeUnless { data.savedChange && data.task != null }?.let {
                Text(it, style = MaterialTheme.typography.labelMedium,
                    color = if (data.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (data.error != null) {
                Text(data.error.lineSequence().first(), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            } else {
                data.task?.let {
                    TaskPreview(it, showName = false, pendingSave = context.tool.isPending && data.action == "save")
                    if (it.definition?.resetContextBeforeRun == true) Text(
                        "每次执行前清空目标聊天记录", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    )
                }
                data.stepPreview.take(4).forEach { step ->
                    Text(step, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                data.tasks.take(2).forEach { task ->
                    Text(task.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                data.runs.firstOrNull()?.let { AutomationRunContent(it.state, it.time, null) }
            }
        }
    }

    @Composable
    override fun Preview(context: ToolUIContext, onDismissRequest: () -> Unit) {
        val data = remember(context) { AutomationToolPresentation(context) }
        val settings = LocalSettings.current
        val nav = LocalNavController.current
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 640.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                val taskName = data.task?.name?.takeIf { it.isNotBlank() }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(taskName ?: data.title, style = MaterialTheme.typography.titleLargeEmphasized)
                    val subtitle = listOfNotNull(data.title.takeIf { taskName != null }, data.status).joinToString(" · ")
                    if (subtitle.isNotEmpty()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (data.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            data.task?.let { task ->
                if (data.changes == null) {
                    item {
                        val definition = task.definition
                        if (definition != null && (context.tool.isPending || !data.compactOperation)) {
                            AutomationDefinitionDetails(definition, settings, task.enabled)
                        } else {
                            TaskPreview(task, showName = false, compact = false)
                        }
                    }
                }
            }
            data.changes?.let { changes ->
                item {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        TaskChangeComparison(changes, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                    }
                }
            }
            data.error?.let { item { Text(it, style = MaterialTheme.typography.bodySmall) } }
            data.executionPromptBody?.let { body -> item { Text(body, style = MaterialTheme.typography.bodyMedium) } }
            items(data.tasks) { task ->
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) { TaskPreview(task, compact = false) }
                }
            }
            items(data.runs) { run ->
                Surface(
                    onClick = { run.conversationId?.let { onDismissRequest(); nav.navigate(Screen.Chat(it)) } },
                    enabled = run.conversationId != null,
                    shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) { AutomationRunContent(run.state, run.time, run.detail) }
                        if (run.conversationId != null) Icon(HugeIcons.ArrowRight01, "查看聊天")
                    }
                }
            }
            items(data.stepPreview) { Text(it, style = MaterialTheme.typography.bodyMedium) }
            data.choices.forEach { (title, choices) ->
                item { Text(title, style = MaterialTheme.typography.titleMediumEmphasized) }
                if (choices.isEmpty()) item { Text("暂无可选内容", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(choices) { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

@Composable
private fun TaskChangeComparison(changes: List<AutomationTaskChange>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        if (changes.isEmpty()) {
            Text(
                text = stringResource(R.string.automation_no_changes),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            changes.forEachIndexed { index, change ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                TaskChangeDetail(change)
            }
        }
    }
}

@Composable
private fun TaskChangeDetail(change: AutomationTaskChange) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(change.field, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            if (change.field == AUTOMATION_PROMPT_FIELD || change.field.startsWith(AUTOMATION_EXECUTION_PROMPT_PREFIX)) {
                if (change.additions > 0) Text("+${change.additions}", style = MaterialTheme.typography.labelSmall, color = DiffAddedColor)
                if (change.deletions > 0) Text("−${change.deletions}", style = MaterialTheme.typography.labelSmall, color = DiffRemovedColor)
            }
        }
        DiffView(change.preview, Modifier.fillMaxWidth(), showFileHeader = false, wrapLines = true)
    }
}

@Composable
private fun TaskPreview(task: AutomationTaskPreview, showName: Boolean = true, compact: Boolean = true, pendingSave: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showName) Text(task.name, style = MaterialTheme.typography.titleSmallEmphasized, maxLines = if (compact) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
        if (task.schedule.isNotBlank()) Text(task.schedule, maxLines = if (compact) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        task.definition?.let { Text("${modeLabel(it.mode)} · ${taskModelLabel(it, LocalSettings.current)}", style = MaterialTheme.typography.bodySmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (task.enabled != null) Text(
            if (pendingSave) { if (task.enabled) "保存后启用排程" else "保存后停用排程" }
            else if (!task.enabled) "已停用" else task.nextRunAt?.let { "下次：${formatTaskTime(it)}" } ?: "排程已启用",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
