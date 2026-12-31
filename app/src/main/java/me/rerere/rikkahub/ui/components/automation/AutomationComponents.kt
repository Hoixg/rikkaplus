package me.rerere.rikkahub.ui.components.automation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.FileEdit
import me.rerere.hugeicons.stroke.GitBranch
import me.rerere.hugeicons.stroke.Play
import me.rerere.hugeicons.stroke.CalendarClock
import me.rerere.hugeicons.stroke.Text
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.automation.PromptMode
import me.rerere.rikkahub.data.automation.RunState
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.data.automation.TaskExecutionPrompt
import me.rerere.rikkahub.data.automation.TaskMode
import me.rerere.rikkahub.data.automation.TaskNode
import me.rerere.rikkahub.data.automation.conditionLabel
import me.rerere.rikkahub.data.automation.linearNextNodeId
import me.rerere.rikkahub.data.automation.sourceLabel
import me.rerere.rikkahub.data.automation.title
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.components.ui.ItemAction
import me.rerere.rikkahub.ui.components.ui.ItemActionMenu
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
    leadingIcon: ImageVector? = null,
    onClick: () -> Unit,
) = item(
    onClick = onClick,
    headlineContent = { Text(label) },
    supportingContent = value?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
    leadingContent = leadingIcon?.let { { CardGroupIcon(it) } },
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
        if (definition.visibleNodes().isNotEmpty()) AutomationTaskFlow(definition)
    }
}

internal enum class PromptPanel { ADD, CONTENT, STEPS, DELETE, ROUTE, INSERT_ACTION, INSERT_BRANCH, INSERT_OUTPUT, INSERT_TRIGGER }

internal fun TaskDefinition.visibleNodes(): List<TaskNode> = flow?.nodes ?: executionPrompts.map { prompt ->
    TaskNode.Action(id = prompt.name, promptName = prompt.name)
}

@Composable
internal fun AutomationTaskFlow(
    definition: TaskDefinition,
    onOpen: ((Int, PromptPanel) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val nodes = definition.visibleNodes()
    val titles = nodes.associate { it.id to it.title }
    val connected = mutableSetOf<String>()
    val hasFlow = definition.flow != null
    val sequential = !hasFlow && definition.directOnly
    if (hasFlow) nodes.firstOrNull()?.let { connected += it.id }
    nodes.forEach { node ->
        if (node.id !in connected) return@forEach
        if (node is TaskNode.Branch) {
            node.fallbackNodeId?.let { connected += it }
            node.rules.mapNotNullTo(connected) { it.targetNodeId }
        } else {
            node.linearNextNodeId?.let { connected += it }
        }
    }
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("任务流程", Modifier.weight(1f), style = MaterialTheme.typography.titleMediumEmphasized)
            if (onOpen != null) TextButton(onClick = { onOpen(nodes.size, PromptPanel.ADD) }) {
                Icon(HugeIcons.Add01, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("添加节点", Modifier.padding(start = 6.dp))
            }
        }

        if (nodes.isNotEmpty() && (hasFlow || sequential)) {
            Row(
                modifier = Modifier.padding(start = 14.dp, top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NodeIcon(HugeIcons.Play, branch = false)
                Text("任务开始", color = colors.primary, style = MaterialTheme.typography.labelLarge)
            }
        } else if (nodes.isEmpty() || nodes.size > 1) {
            Text(
                if (nodes.isEmpty()) "简单任务只需填写任务说明，需要分步执行时再添加节点。" else "由 AI 根据任务说明选择节点。",
                Modifier.padding(start = 4.dp, top = 4.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        } else {
            Spacer(Modifier.size(8.dp))
        }

        nodes.forEachIndexed { index, node ->
            key(node.id) {
                val previous = nodes.getOrNull(index - 1)
                val linkFromAbove = (index == 0 && (hasFlow || sequential)) ||
                    (index > 0 && (sequential || previous?.linearNextNodeId == node.id))
                if (linkFromAbove) {
                    Spacer(
                        Modifier.padding(start = 31.dp).size(width = 2.dp, height = 14.dp)
                            .background(colors.outline),
                    )
                } else if (index > 0) {
                    Spacer(Modifier.size(12.dp))
                }
                val unlinked = hasFlow && node.id !in connected
                when (node) {
                    is TaskNode.Action -> definition.executionPrompts.firstOrNull { it.matchesName(node.promptName) }?.let { entry ->
                        val next = nodes.getOrNull(index + 1)
                        val destination = when {
                            hasFlow && (entry.execution == PromptMode.DIRECT || next == null || node.nextNodeId != next.id) ->
                                titles[node.nextNodeId] ?: "结束任务"
                            sequential -> next?.title ?: "结束任务"
                            else -> null
                        }
                        ExecutionNodeCard(entry, index, destination, unlinked, onOpen)
                    }
                    is TaskNode.Branch -> BranchNodeCard(node, index, titles, unlinked, onOpen)
                    is TaskNode.Output -> LinearNodeCard(
                        node.name, if (node.field.isBlank()) node.sourceLabel else "${node.sourceLabel} · ${node.field}",
                        HugeIcons.Text, "编辑输出文本", index, titles[node.nextNodeId] ?: "结束任务", unlinked, onOpen,
                    )
                    is TaskNode.Trigger -> LinearNodeCard(
                        node.taskName.ifBlank { "触发任务" }, "触发任务 · ${node.execution.label}", HugeIcons.CalendarClock, "编辑触发任务",
                        index, titles[node.nextNodeId] ?: "结束任务", unlinked, onOpen,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExecutionNodeCard(
    entry: TaskExecutionPrompt,
    index: Int,
    destination: String?,
    unlinked: Boolean,
    onOpen: ((Int, PromptPanel) -> Unit)?,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val direct = entry.execution == PromptMode.DIRECT
    val stepSummary = if (entry.steps.isEmpty()) entry.execution.label else "${entry.execution.label} · ${entry.steps.size} 步"
    val previewClick = if (onOpen != null) Modifier else Modifier.clickable(
        onClickLabel = if (expanded) "收起提示词" else "查看提示词",
    ) { expanded = !expanded }
    Surface(shape = MaterialTheme.shapes.large, color = CustomColors.listItemColors.containerColor) {
        Column(previewClick) {
            NodeCardHeader(
                title = entry.name,
                subtitle = stepSummary,
                unlinked = unlinked,
                branch = false,
                icon = HugeIcons.FileEdit,
                modifier = if (onOpen == null) Modifier else Modifier.clickable(onClickLabel = "打开 Markdown") {
                    onOpen(index, PromptPanel.CONTENT)
                },
                trailing = {
                    if (onOpen != null) {
                        NodeActions(index, onOpen, canSetNext = !direct)
                    } else {
                        Icon(
                            if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                            contentDescription = null,
                            modifier = Modifier.padding(horizontal = 14.dp).size(18.dp),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                },
            )
            if (onOpen != null) {
                FlowRow(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(onClick = { onOpen(index, PromptPanel.CONTENT) }) { Text("Markdown") }
                    TextButton(onClick = { onOpen(index, PromptPanel.STEPS) }) { Text("执行步骤") }
                }
            }
            if (direct) {
                LinearRouteRow(destination ?: "未设置", onOpen?.let { { it(index, PromptPanel.ROUTE) } })
            } else if (destination != null) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 23.dp, end = 14.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(HugeIcons.ArrowRight01, null, Modifier.size(18.dp), tint = colors.primary)
                    Text(destination, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                }
            }
            AnimatedVisibility(expanded) {
                SelectionContainer {
                    MarkdownBlock(
                        content = entry.prompt,
                        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun LinearNodeCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    editLabel: String,
    index: Int,
    destination: String,
    unlinked: Boolean,
    onOpen: ((Int, PromptPanel) -> Unit)?,
) {
    val edit = onOpen?.let { { it(index, PromptPanel.ROUTE) } }
    Surface(shape = MaterialTheme.shapes.large, color = CustomColors.listItemColors.containerColor) {
        Column {
            NodeCardHeader(
                title = title,
                subtitle = subtitle,
                unlinked = unlinked,
                branch = false,
                icon = icon,
                modifier = if (edit == null) Modifier else Modifier.clickable(onClickLabel = editLabel, onClick = edit),
                trailing = { onOpen?.let { NodeActions(index, it, canSetNext = false) } },
            )
            LinearRouteRow(destination, edit)
        }
    }
}

@Composable
private fun LinearRouteRow(destination: String, onClick: (() -> Unit)?) {
    Surface(
        modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        val action = if (onClick == null) Modifier else Modifier.clickable(onClickLabel = "设置下一步", onClick = onClick)
        RouteRow("下一步", destination, action)
    }
}

@Composable
private fun BranchNodeCard(
    node: TaskNode.Branch,
    index: Int,
    titles: Map<String, String>,
    unlinked: Boolean,
    onOpen: ((Int, PromptPanel) -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val click = if (onOpen == null) Modifier else Modifier.clickable(onClickLabel = "编辑分流规则") {
        onOpen(index, PromptPanel.ROUTE)
    }
    Surface(shape = MaterialTheme.shapes.large, color = colors.secondaryContainer) {
        Column(click) {
            NodeCardHeader(
                title = node.name,
                subtitle = "分流节点",
                unlinked = unlinked,
                branch = true,
                icon = HugeIcons.GitBranch,
                trailing = { onOpen?.let { NodeActions(index, it, canSetNext = false) } },
            )
            Surface(
                modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                shape = MaterialTheme.shapes.medium,
                color = colors.surfaceContainerLow,
            ) {
                Column {
                    node.rules.forEach { rule ->
                        RouteRow(rule.conditionLabel, titles[rule.targetNodeId] ?: "结束任务")
                        HorizontalDivider(Modifier.padding(horizontal = 10.dp), color = colors.outlineVariant)
                    }
                    RouteRow("否则", titles[node.fallbackNodeId] ?: "结束任务")
                }
            }
        }
    }
}

@Composable
private fun RouteRow(condition: String, destination: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(condition, Modifier.weight(1f), color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
        Icon(HugeIcons.ArrowRight01, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        Text(destination, Modifier.weight(1f), color = colors.primary, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun NodeCardHeader(
    title: String,
    subtitle: String,
    unlinked: Boolean,
    branch: Boolean,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 14.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NodeIcon(icon, branch)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmallEmphasized)
            Text(subtitle, color = if (branch) colors.onSecondaryContainer else colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
            if (unlinked) Text("未连接", color = colors.error, style = MaterialTheme.typography.labelSmall)
        }
        trailing()
    }
}

@Composable
private fun NodeIcon(icon: ImageVector, branch: Boolean) {
    val colors = MaterialTheme.colorScheme
    CardGroupIcon(
        icon = icon,
        modifier = Modifier.size(36.dp),
        containerColor = if (branch) colors.secondary else colors.primaryContainer,
        contentColor = if (branch) colors.onSecondary else colors.onPrimaryContainer,
    )
}

@Composable
private fun NodeActions(index: Int, open: (Int, PromptPanel) -> Unit, canSetNext: Boolean) {
    ItemActionMenu(
        buildList {
            if (canSetNext) add(ItemAction("设置下一步", HugeIcons.ArrowRight01) { open(index, PromptPanel.ROUTE) })
            add(ItemAction("在上方添加节点", HugeIcons.Add01) { open(index, PromptPanel.ADD) })
            add(ItemAction("删除节点", HugeIcons.Delete01, destructive = true) { open(index, PromptPanel.DELETE) })
        },
    )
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
