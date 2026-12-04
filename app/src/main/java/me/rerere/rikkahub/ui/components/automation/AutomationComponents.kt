package me.rerere.rikkahub.ui.components.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.Model
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.automation.RunState
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.data.automation.TaskMode
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.context.LocalNavController
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.uuid.Uuid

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
        if (definition.mode != TaskMode.REGENERATE) CardGroup(title = { Text("执行提示词") }) {
            formItem { SelectionContainer { Text(definition.prompt, style = MaterialTheme.typography.bodyMedium) } }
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
