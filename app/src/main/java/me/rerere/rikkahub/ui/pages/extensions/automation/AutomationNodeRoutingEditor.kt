package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.data.automation.TaskBranchRule
import me.rerere.rikkahub.data.automation.TaskNode
import me.rerere.rikkahub.data.automation.TaskRuleKind
import me.rerere.rikkahub.data.automation.TaskRuleOperator
import me.rerere.rikkahub.data.automation.TriggerMode
import me.rerere.rikkahub.data.automation.validate
import me.rerere.rikkahub.ui.components.automation.automationChoiceItem
import me.rerere.rikkahub.data.automation.conditionLabel
import me.rerere.rikkahub.data.automation.isResultFieldPath
import me.rerere.rikkahub.data.automation.label
import me.rerere.rikkahub.data.automation.title
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.utils.JsonInstant
import java.time.LocalTime

@Composable
internal fun AutomationNodeRoutingEditor(
    node: TaskNode,
    laterNodes: List<TaskNode>,
    inserting: Boolean,
    converting: Boolean,
    earlierTools: List<String>,
    triggerTasks: List<AutomationTask>,
    nameTaken: (String) -> Boolean,
    onDismiss: () -> Unit,
    onConfirm: (TaskNode) -> Unit,
) {
    var draft by rememberSaveable(node.id, stateSaver = Saver<TaskNode, String>(
        save = { JsonInstant.encodeToString(it) },
        restore = { JsonInstant.decodeFromString<TaskNode>(it) },
    )) { mutableStateOf(node) }
    var expandedRule by rememberSaveable(node.id) { mutableStateOf<Int?>(null) }
    val originalOutput = node as? TaskNode.Output
    var customTool by rememberSaveable(node.id) {
        mutableStateOf(originalOutput?.toolName?.let { it.isNotBlank() && it !in earlierTools } == true)
    }
    var occurrence by rememberSaveable(node.id) { mutableStateOf(originalOutput?.toolOccurrence?.toString().orEmpty()) }
    val occurrenceNumber = occurrence.toIntOrNull()?.takeIf { it > 0 }
    val branch = draft as? TaskNode.Branch
    val validation = branch?.rules?.map { rule ->
        runCatching { rule.validate() }.exceptionOrNull()?.message
    }.orEmpty()
    val valid = when (val current = draft) {
        is TaskNode.Action -> true
        is TaskNode.Trigger -> triggerTasks.any { it.id == current.taskId }
        is TaskNode.Output -> current.name.isNotBlank() && !nameTaken(current.name) && current.field.isResultFieldPath() &&
            (!customTool || current.toolName.isNotBlank()) && (occurrence.isBlank() || occurrenceNumber != null)
        is TaskNode.Branch -> current.name.isNotBlank() && !nameTaken(current.name) &&
            current.rules.isNotEmpty() && validation.all { it == null }
    }
    val destinations = listOf(null to "结束任务") + laterNodes.map { it.id to it.title }

    fun editRule(index: Int, change: (TaskBranchRule) -> TaskBranchRule) {
        val current = draft as TaskNode.Branch
        draft = current.copy(rules = current.rules.mapIndexed { position, rule ->
            if (position == index) change(rule) else rule
        })
    }

    fun moveRule(index: Int, targetIndex: Int) {
        val current = draft as TaskNode.Branch
        val reordered = current.rules.toMutableList()
        reordered.add(targetIndex, reordered.removeAt(index))
        draft = current.copy(rules = reordered)
        expandedRule = targetIndex
    }

    AutomationPromptEditorSheet(
        title = when {
            node is TaskNode.Output -> if (inserting) "添加输出文本" else "编辑输出文本"
            node is TaskNode.Trigger -> if (inserting) "添加触发任务" else "编辑触发任务"
            inserting -> "添加分流节点"
            node is TaskNode.Branch -> "分流规则"
            else -> "设置下一步"
        },
        confirmLabel = if (inserting) "添加" else "完成",
        confirmEnabled = valid,
        onDismiss = onDismiss,
        onConfirm = {
            onConfirm(when (val current = draft) {
                is TaskNode.Action -> current
                is TaskNode.Trigger -> current.copy(condition = current.condition.trim())
                is TaskNode.Branch -> current.copy(name = current.name.trim())
                is TaskNode.Output -> current.copy(
                    name = current.name.trim(),
                    field = current.field.trim(),
                    toolName = current.toolName.trim(),
                    toolOccurrence = occurrenceNumber,
                )
            })
        },
    ) {
        if (converting) Text(
            "设置后会按节点之间的路线运行。请确认每个节点的去向。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (val current = draft) {
            is TaskNode.Action -> {
                Text(current.promptName, style = MaterialTheme.typography.titleSmallEmphasized)
                NodeDropdown("下一步", current.nextNodeId, destinations) {
                    draft = current.copy(nextNodeId = it)
                }
            }
            is TaskNode.Trigger -> {
                if (triggerTasks.isEmpty()) {
                    Text("当前助手没有其他可选的定时任务。", style = MaterialTheme.typography.bodyMedium)
                } else {
                    NodeDropdown(
                        label = "目标任务",
                        selected = current.taskId,
                        choices = triggerTasks.map { it.id to it.definition.name },
                        placeholder = if (current.taskId.isBlank()) "请选择" else "任务已不可用",
                    ) { id ->
                        draft = current.copy(taskId = id, taskName = triggerTasks.first { it.id == id }.definition.name)
                    }
                    ConnectedChoiceButtons(
                        options = TriggerMode.entries,
                        selected = current.execution,
                        onSelect = { draft = current.copy(execution = it) },
                    ) { mode, selected ->
                        ConnectedChoiceLabel(mode.label, selected)
                    }
                    if (current.execution == TriggerMode.AI) {
                        OutlinedTextField(
                            value = current.condition,
                            onValueChange = { draft = current.copy(condition = it) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("触发条件（可选）") },
                            placeholder = { Text("例如：只有巡检失败时才触发") },
                            minLines = 2,
                            maxLines = 5,
                            shape = MaterialTheme.shapes.large,
                        )
                        Text(
                            "AI 根据任务说明和本次运行结果，判断是否触发所选任务。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    NodeDropdown("下一步", current.nextNodeId, destinations) {
                        draft = current.copy(nextNodeId = it)
                    }
                }
            }
            is TaskNode.Output -> {
                NodeField("节点名称", current.name, error = if (nameTaken(current.name)) "节点名称不能重复" else null) {
                    draft = current.copy(name = it)
                }
                val choices: List<Pair<String?, String>> = listOf("" to "最后调用的工具") +
                    earlierTools.map { it to it } + (null to "手动填写工具名称")
                NodeDropdown("工具来源", if (customTool) null else current.toolName, choices) { tool ->
                    customTool = tool == null
                    occurrence = ""
                    draft = current.copy(toolName = tool.orEmpty())
                }
                if (customTool) {
                    NodeField("工具名称", current.toolName, placeholder = "例如 termux_run_command") {
                        draft = current.copy(toolName = it)
                    }
                }
                if (current.toolName.isNotBlank()) {
                    NodeField(
                        "同名工具第几次调用（可选）",
                        occurrence,
                        placeholder = "留空取最后一次",
                        error = if (occurrence.isBlank() || occurrenceNumber != null) null else "请输入从 1 开始的整数",
                        keyboardType = KeyboardType.Number,
                    ) { occurrence = it }
                }
                Text(
                    "只读取本轮上一个执行节点的工具结果。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                NodeField(
                    "JSON 字段（可选）",
                    current.field,
                    placeholder = "留空输出完整工具结果",
                    error = if (current.field.isResultFieldPath()) null else "字段路径应使用点分隔",
                ) { draft = current.copy(field = it) }
                NodeDropdown("下一步", current.nextNodeId, destinations) { draft = current.copy(nextNodeId = it) }
            }
            is TaskNode.Branch -> {
                val duplicate = nameTaken(current.name)
                NodeField("节点名称", current.name, error = if (duplicate) "节点名称不能重复" else null) {
                    draft = current.copy(name = it)
                }
                val multipleRules = current.rules.size > 1
                if (multipleRules) {
                    Text("按顺序匹配，采用第一条命中的规则。", style = MaterialTheme.typography.bodySmall)
                }
                current.rules.forEachIndexed { index, rule ->
                    val expanded = !multipleRules || expandedRule == index
                    CardGroup {
                        if (multipleRules) item(
                            onClick = { expandedRule = if (expanded) null else index },
                            headlineContent = { Text(rule.conditionLabel) },
                            supportingContent = { Text(destinations.firstOrNull { it.first == rule.targetNodeId }?.second.orEmpty()) },
                            trailingContent = {
                                Icon(if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01, null)
                            },
                        )
                        if (expanded) formItem {
                            BranchRuleFields(rule, destinations, validation.getOrNull(index)) { edited ->
                                editRule(index) { edited }
                            }
                            if (multipleRules) Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(enabled = index > 0, onClick = { moveRule(index, index - 1) }) {
                                    Icon(HugeIcons.ArrowUp01, "上移规则")
                                }
                                IconButton(enabled = index < current.rules.lastIndex, onClick = { moveRule(index, index + 1) }) {
                                    Icon(HugeIcons.ArrowDown01, "下移规则")
                                }
                                TextButton(onClick = {
                                    draft = current.copy(rules = current.rules.filterIndexed { position, _ -> position != index })
                                    expandedRule = null
                                }) { Text("删除规则", color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
                TextButton(onClick = {
                    draft = current.copy(rules = current.rules + TaskBranchRule(TaskRuleKind.TIME))
                    expandedRule = current.rules.size
                }) { Text("添加规则") }
                NodeDropdown("未命中时", current.fallbackNodeId, destinations) {
                    draft = current.copy(fallbackNodeId = it)
                }
            }
        }
    }
}

@Composable
private fun BranchRuleFields(
    rule: TaskBranchRule,
    destinations: List<Pair<String?, String>>,
    error: String?,
    onChange: (TaskBranchRule) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NodeDropdown("条件", rule.kind, TaskRuleKind.entries.map { it to it.label }) { kind ->
            if (kind != rule.kind) onChange(TaskBranchRule(kind, targetNodeId = rule.targetNodeId))
        }
        if (rule.kind == TaskRuleKind.TIME) {
            BranchTimeFields(rule, onChange)
        } else {
            var showField by rememberSaveable(rule.kind) { mutableStateOf(rule.field.isNotBlank()) }
            val operators = if (rule.kind == TaskRuleKind.NUMBER) {
                TaskRuleOperator.entries.filter { it != TaskRuleOperator.CONTAINS }
            } else {
                listOf(TaskRuleOperator.EQUALS, TaskRuleOperator.NOT_EQUALS, TaskRuleOperator.CONTAINS)
            }
            NodeDropdown("比较", rule.operator, operators.map { it to it.label }) { onChange(rule.copy(operator = it)) }
            NodeField("比较值", rule.value) {
                onChange(rule.copy(value = it))
            }
            if (showField) {
                NodeField(
                    label = "结果字段（可选）",
                    value = rule.field,
                    placeholder = "默认比较整个结果",
                ) { onChange(rule.copy(field = it)) }
            } else {
                TextButton(onClick = { showField = true }) { Text("指定结果字段") }
            }
        }
        val hasValues = rule.value.isNotBlank() && (rule.kind != TaskRuleKind.TIME || rule.endValue.isNotBlank())
        if (error != null && hasValues) {
            Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        NodeDropdown("命中后", rule.targetNodeId, destinations) { onChange(rule.copy(targetNodeId = it)) }
    }
}

private enum class RuleTimeBoundary(val label: String) {
    START("开始时间"), END("结束时间"),
}

@Composable
private fun BranchTimeFields(rule: TaskBranchRule, onChange: (TaskBranchRule) -> Unit) {
    var editingTime by rememberSaveable { mutableStateOf<RuleTimeBoundary?>(null) }
    val start = rule.value
    val end = rule.endValue
    CardGroup {
        automationChoiceItem(RuleTimeBoundary.START.label, start.ifBlank { "请选择" }) {
            editingTime = RuleTimeBoundary.START
        }
        automationChoiceItem(RuleTimeBoundary.END.label, end.ifBlank { "请选择" }) {
            editingTime = RuleTimeBoundary.END
        }
    }
    editingTime?.let { boundary ->
        val editingStart = boundary == RuleTimeBoundary.START
        val previous = if (editingStart) start else end
        val time = runCatching { LocalTime.parse(previous.trim()) }.getOrNull()
        AutomationTimePickerDialog(
            initialMinutes = time?.let { it.hour * 60 + it.minute } ?: if (editingStart) 8 * 60 else 18 * 60,
            title = boundary.label,
            onDismiss = { editingTime = null },
            onSelect = { minutes ->
                val value = formatAutomationClockTime(minutes)
                onChange(if (editingStart) rule.copy(value = value) else rule.copy(endValue = value))
                editingTime = null
            },
        )
    }
}

@Composable
private fun NodeField(
    label: String,
    value: String,
    placeholder: String? = null,
    error: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        supportingText = error?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        isError = error != null,
        shape = MaterialTheme.shapes.large,
    )
}

@Composable
private fun <T> NodeDropdown(
    label: String,
    selected: T,
    choices: List<Pair<T, String>>,
    placeholder: String = "",
    onSelect: (T) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val title = choices.firstOrNull { it.first == selected }?.second ?: placeholder
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label · $title", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(HugeIcons.ArrowDown01, null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { (value, title) ->
                DropdownMenuItem(text = { Text(title) }, onClick = {
                    expanded = false
                    onSelect(value)
                })
            }
        }
    }
}
