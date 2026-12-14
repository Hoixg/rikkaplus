package me.rerere.rikkahub.ui.components.automation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.uuid.Uuid
import me.rerere.ai.provider.Model
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.CheckList
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.FileEdit
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.automation.PromptMode
import me.rerere.rikkahub.data.automation.RunState
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.data.automation.TaskExecutionPrompt
import me.rerere.rikkahub.data.automation.TaskMode
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.components.ui.ItemAction
import me.rerere.rikkahub.ui.components.ui.ItemActionMenu
import me.rerere.rikkahub.ui.components.ui.cardGroupItemShape
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors

internal fun modeLabel(mode: TaskMode) = mode.label

internal fun taskModelLabel(definition: TaskDefinition, settings: Settings, followingModel: Model? = null): String {
    val model = definition.modelId?.let { runCatching { settings.findModelById(Uuid.parse(it)) }.getOrNull() }
        ?: followingModel?.takeIf { definition.modelId == null }
        ?: if (definition.modelId == null && definition.mode == TaskMode.NEW_CHAT) {
            settings.assistants.firstOrNull { it.id.toString() == definition.assistantId }?.let {
                settings.findModelById(it.chatModelId ?: settings.chatModelId)
            }
        } else null
    return model?.let {
        listOfNotNull(it.displayName.ifBlank { it.modelId }, it.findProvider(settings.providers)?.name).joinToString(" · ")
    } ?: if (definition.modelId != null) {
        "指定模型已删除"
    } else if (definition.mode == TaskMode.NEW_CHAT) {
        "跟随助手模型"
    } else {
        "跟随目标聊天模型"
    }
}

private val taskDateTimeFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val taskTimeFormat = DateTimeFormatter.ofPattern("HH:mm")

internal fun formatTaskTime(time: Long, includeDate: Boolean = true): String =
    Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(if (includeDate) taskDateTimeFormat else taskTimeFormat)

internal fun CardGroupScope.automationChoiceItem(
    label: String,
    value: String?,
    onClear: (() -> Unit)? = null,
    clearDescription: String = "清除$label",
    onClick: () -> Unit,
) = item(
    onClick = onClick,
    headlineContent = { Text(label) },
    supportingContent = value?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
    trailingContent = {
        if (onClear != null) {
            IconButton(onClick = onClear) { Icon(HugeIcons.Cancel01, clearDescription, Modifier.size(18.dp)) }
        } else {
            Icon(HugeIcons.ArrowRight01, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    },
)

@Composable
internal fun AutomationDefinitionDetails(definition: TaskDefinition, settings: Settings, enabled: Boolean?) {
    val nav = LocalNavController.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CardGroup {
            formItem(headlineContent = { Text("时间安排") }) {
                Text(definition.schedule.describe(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                enabled?.let { Text(if (it) "排程已启用" else "排程已停用", style = MaterialTheme.typography.bodySmall) }
            }
            item(headlineContent = { Text("执行方式") }, supportingContent = { Text(modeLabel(definition.mode)) })
            item(headlineContent = { Text("助手与模型") }, supportingContent = {
                val assistant = settings.assistants.firstOrNull { it.id.toString() == definition.assistantId }
                Text("${assistant?.name?.ifBlank { "默认助手" } ?: "助手已删除"} · ${taskModelLabel(definition, settings)}")
            })
            definition.conversationId?.let { id ->
                automationChoiceItem("目标聊天", "查看聊天") { nav.navigate(Screen.Chat(id)) }
            }
            item(headlineContent = { Text("执行结果通知") }, supportingContent = { Text(if (definition.notify) "开启" else "关闭") })
            if (definition.resetContextBeforeRun) item(
                headlineContent = { Text("每次清空上下文和记录", color = MaterialTheme.colorScheme.error) },
                supportingContent = { Text("执行前清除目标聊天的旧消息、分支和压缩摘要。") },
            )
        }
        if (definition.mode != TaskMode.REGENERATE || definition.executionPrompts.isNotEmpty()) CardGroup {
            formItem(headlineContent = { Text("任务说明") }) {
                SelectionContainer { Text(definition.prompt, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        if (definition.executionPrompts.isNotEmpty()) AutomationExecutionPromptList(definition.executionPrompts)
    }
}

internal enum class PromptPanel { CONTENT, STEPS, RENAME, DELETE }

@Composable
internal fun AutomationExecutionPromptList(
    prompts: List<TaskExecutionPrompt>,
    onOpen: ((Int, PromptPanel) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("执行提示词", Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized, color = colors.primary)
            if (onOpen != null) TextButton(onClick = { onOpen(prompts.size, PromptPanel.CONTENT) }) {
                Icon(HugeIcons.Add01, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("添加")
            }
        }
        if (prompts.size > 1) {
            Text(
                if (prompts.all { it.execution == PromptMode.DIRECT }) {
                    "全部为直接执行，每次按列表顺序运行，无需请求 AI。"
                } else {
                    "AI 根据任务说明按需选择提示词，任务完成后即结束。"
                },
                Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        if (prompts.isEmpty()) {
            Text(
                text = "暂无执行提示词",
                modifier = Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        } else Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            prompts.forEachIndexed { index, entry ->
                key(entry.name) {
                    ExecutionPromptItem(
                        entry = entry,
                        index = index,
                        count = prompts.size,
                        onOpen = onOpen,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExecutionPromptItem(
    entry: TaskExecutionPrompt,
    index: Int,
    count: Int,
    onOpen: ((Int, PromptPanel) -> Unit)?,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = cardGroupItemShape(index, count),
        color = CustomColors.listItemColors.containerColor,
    ) {
        Column {
            ListItem(
                modifier = Modifier
                    .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                    .clickable(onClickLabel = if (expanded) "收起" else "展开") { expanded = !expanded },
                colors = CustomColors.listItemColors,
                headlineContent = { Text(entry.name, style = MaterialTheme.typography.titleSmallEmphasized) },
                supportingContent = {
                    val summary = when {
                        onOpen != null || expanded -> entry.execution.label
                        entry.steps.isNotEmpty() -> "${entry.execution.label} · ${entry.steps.size} 步"
                        else -> "${entry.execution.label} · ${entry.prompt.trimStart()}"
                    }
                    Text(summary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                            contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.onSurfaceVariant,
                        )
                        if (onOpen != null) ItemActionMenu(
                            actions = listOf(
                                ItemAction("重命名", HugeIcons.PencilEdit01) { onOpen(index, PromptPanel.RENAME) },
                                ItemAction("删除提示词", HugeIcons.Delete01, destructive = true) { onOpen(index, PromptPanel.DELETE) },
                            ),
                        )
                    }
                },
            )
            AnimatedVisibility(visible = expanded) {
                if (onOpen == null) {
                    SelectionContainer {
                        MarkdownBlock(
                            content = entry.prompt,
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else {
                    val itemColors = ListItemDefaults.colors(containerColor = colors.surfaceContainer)
                    CardGroup(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                        item(
                            onClick = { onOpen(index, PromptPanel.CONTENT) },
                            colors = itemColors,
                            leadingContent = { Icon(HugeIcons.FileEdit, null, Modifier.size(20.dp), tint = colors.primary) },
                            headlineContent = { Text("任务内容.md") },
                            trailingContent = { Icon(HugeIcons.ArrowRight01, null, Modifier.size(18.dp)) },
                        )
                        item(
                            onClick = { onOpen(index, PromptPanel.STEPS) },
                            colors = itemColors,
                            leadingContent = { Icon(HugeIcons.CheckList, null, Modifier.size(20.dp), tint = colors.primary) },
                            headlineContent = { Text("执行步骤") },
                            trailingContent = {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (entry.steps.isEmpty()) "未添加" else "${entry.steps.size} 步")
                                    Icon(HugeIcons.ArrowRight01, null, Modifier.size(18.dp))
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AutomationRunContent(
    state: String,
    time: Long?,
    detail: String?,
    model: String? = null,
    includeDate: Boolean = true,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            time?.let {
                Text(formatTaskTime(it, includeDate), Modifier.align(Alignment.CenterVertically),
                    style = MaterialTheme.typography.titleSmallEmphasized)
            }
            AutomationRunStatus(state)
        }
        if (!model.isNullOrBlank()) Text(model, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun AutomationRunStatus(state: String) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (state) {
        RunState.FAILED.label -> colors.errorContainer to colors.onErrorContainer
        RunState.SUCCESS.label -> colors.tertiaryContainer to colors.onTertiaryContainer
        RunState.RUNNING.label, RunState.APPROVAL.label -> colors.primaryContainer to colors.onPrimaryContainer
        else -> colors.secondaryContainer to colors.onSecondaryContainer
    }
    Surface(shape = MaterialTheme.shapes.small, color = container, contentColor = content) {
        Text(state, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
    }
}
