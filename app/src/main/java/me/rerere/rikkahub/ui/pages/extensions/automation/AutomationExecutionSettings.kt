package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.AiMagic
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.CalendarClock
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Message01
import me.rerere.hugeicons.stroke.Notification01
import me.rerere.hugeicons.stroke.Play
import me.rerere.hugeicons.stroke.UserCircle
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.data.automation.TaskMode
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.components.automation.automationChoiceItem
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.cardGroupItemShape
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.theme.CustomColors

@Composable
internal fun AutomationExecutionSettings(
    definition: TaskDefinition,
    assistantName: String,
    modelLabel: String?,
    target: Conversation?,
    triggerLabel: String?,
    onChange: (TaskDefinition) -> Unit,
    onPick: (TaskPicker) -> Unit,
    onPickModel: () -> Unit,
) {
    var choosingMode by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CardGroup {
            automationChoiceItem("执行方式", definition.mode.label, leadingIcon = HugeIcons.Play) {
                choosingMode = true
            }
            automationChoiceItem("助手", assistantName, leadingIcon = HugeIcons.UserCircle) {
                onPick(TaskPicker.ASSISTANT)
            }
            if (modelLabel != null) automationChoiceItem(
                "模型",
                modelLabel,
                leadingIcon = HugeIcons.AiMagic,
                onClear = if (definition.modelId != null) { { onChange(definition.copy(modelId = null)) } } else null,
                clearDescription = "跟随默认模型",
                onClick = onPickModel,
            )
        }
        if (definition.mode != TaskMode.NEW_CHAT) CardGroup(title = { Text("目标会话") }) {
            automationChoiceItem(
                "聊天",
                target?.title?.ifBlank { "未命名聊天" } ?: "选择聊天",
                leadingIcon = HugeIcons.BubbleChat,
            ) { onPick(TaskPicker.CONVERSATION) }
            if (definition.mode == TaskMode.REGENERATE && target != null) {
                val message = target.currentMessages.firstOrNull { it.id.toString() == definition.userMessageId }
                automationChoiceItem(
                    "用户消息",
                    message?.toText()?.ifBlank { "附件消息" } ?: "选择消息",
                    leadingIcon = HugeIcons.Message01,
                ) { onPick(TaskPicker.MESSAGE) }
            }
            if (definition.mode == TaskMode.FOLLOW_UP) switchItem(
                checked = definition.resetContextBeforeRun,
                onCheckedChange = { onChange(definition.copy(resetContextBeforeRun = it)) },
                headlineContent = { Text("每次清空上下文和记录") },
                supportingContent = { Text("执行前清除目标聊天的旧消息、分支和压缩摘要。") },
                leadingContent = { CardGroupIcon(HugeIcons.Delete01) },
            )
        }
        CardGroup {
            switchItem(
                checked = definition.notify,
                onCheckedChange = { onChange(definition.copy(notify = it)) },
                leadingContent = { CardGroupIcon(HugeIcons.Notification01) },
            ) { Text("执行结果通知") }
            if (triggerLabel != null) {
                automationChoiceItem("AI 可触发的任务（旧设置）", triggerLabel, leadingIcon = HugeIcons.CalendarClock) {
                    onPick(TaskPicker.TRIGGER_TASKS)
                }
            }
        }
    }
    if (choosingMode) AutomationChoiceSheet(
        title = "执行方式",
        options = TaskMode.entries.map { mode ->
            AutomationOption(mode, mode.label, when (mode) {
                TaskMode.NEW_CHAT -> "每次新建聊天，独立保存执行结果。"
                TaskMode.FOLLOW_UP -> "在绑定的聊天中执行。聊天正忙时排队等待。"
                TaskMode.REGENERATE -> "复制所选消息及之前的上下文，在新聊天中重新生成。"
            })
        },
        selected = definition.mode,
        onSelect = { mode ->
            choosingMode = false
            if (mode != definition.mode) {
                onChange(definition.copy(
                    mode = mode,
                    conversationId = null,
                    userMessageId = null,
                    resetContextBeforeRun = false,
                ))
            }
        },
        onDismiss = { choosingMode = false },
    )
}

internal data class AutomationOption<T : Any>(
    val value: T,
    val title: String,
    val description: String? = null,
)

@Composable
internal fun <T : Any> AutomationChoiceSheet(
    title: String,
    options: List<AutomationOption<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Text(
            title,
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            style = MaterialTheme.typography.headlineSmallEmphasized,
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).selectableGroup(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (options.isEmpty()) item {
                Text("没有可选内容", Modifier.padding(4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            itemsIndexed(options, key = { _, option -> option.value }) { index, option ->
                val checked = option.value == selected
                ListItem(
                    modifier = Modifier.clip(cardGroupItemShape(index, options.size))
                        .selectable(selected = checked, role = Role.RadioButton) { onSelect(option.value) },
                    supportingContent = option.description?.let { { Text(it) } },
                    trailingContent = { RadioButton(selected = checked, onClick = null) },
                    colors = if (checked) ListItemDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        headlineColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        supportingColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) else CustomColors.listItemColors,
                ) {
                    Text(option.title, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
