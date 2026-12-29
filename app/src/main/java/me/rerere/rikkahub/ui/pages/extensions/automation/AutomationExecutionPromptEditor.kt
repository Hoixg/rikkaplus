package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.CalendarClock
import me.rerere.hugeicons.stroke.FileEdit
import me.rerere.hugeicons.stroke.GitBranch
import me.rerere.hugeicons.stroke.Text
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.data.automation.PromptMode
import me.rerere.rikkahub.data.automation.RecordedCall
import me.rerere.rikkahub.data.automation.TaskBranchRule
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.data.automation.TaskExecutionPrompt
import me.rerere.rikkahub.data.automation.TaskFlow
import me.rerere.rikkahub.data.automation.TaskNode
import me.rerere.rikkahub.data.automation.TaskRuleKind
import me.rerere.rikkahub.ui.components.automation.AutomationTaskFlow
import me.rerere.rikkahub.ui.components.automation.PromptPanel
import me.rerere.rikkahub.data.automation.title
import me.rerere.rikkahub.ui.components.automation.visibleNodes
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.ui.components.RikkaConfirmDialog

@Composable
internal fun AutomationTaskOverviewSheet(
    overview: String,
    hasExecutionPrompts: Boolean,
    onChange: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf(overview) }
    AutomationPromptEditorSheet(
        title = "编辑任务说明",
        onDismiss = onDismiss,
        onConfirm = { onChange(draft); onDismiss() },
    ) {
        AutomationPromptBody(
            value = draft,
            onValueChange = { draft = it },
            label = "任务说明",
            placeholder = if (hasExecutionPrompts) "写下任务目标及执行节点共用的要求" else "写下任务要做什么",
        )
    }
}

@Composable
internal fun AutomationExecutionPromptEditor(
    definition: TaskDefinition,
    taskId: String,
    startNewFlow: Boolean = false,
    triggerTasks: List<AutomationTask> = emptyList(),
    onChange: (TaskDefinition) -> Unit,
) {
    var selected by rememberSaveable(taskId) { mutableStateOf<Int?>(null) }
    var panel by rememberSaveable(taskId) { mutableStateOf(PromptPanel.CONTENT) }
    val nodes = definition.visibleNodes()
    AutomationTaskFlow(definition) { index, target ->
        selected = index
        panel = target
    }

    val index = selected ?: return
    val node = nodes.getOrNull(index)
    val dismiss = { selected = null }
    val prompts = definition.executionPrompts
    val insertingAction = panel == PromptPanel.INSERT_ACTION
    val current = (node as? TaskNode.Action)?.takeUnless { insertingAction }?.let { action ->
        prompts.firstOrNull { it.matchesName(action.promptName) }
    }
    fun nameTaken(name: String) = nodes.any { candidate ->
        (insertingAction || candidate != node) && candidate.title.equals(name.trim(), ignoreCase = true)
    }
    fun applyPrompt(entry: TaskExecutionPrompt) {
        val updatedPrompts = if (current == null) prompts + entry else prompts.map { if (it == current) entry else it }
        val flow = definition.flow ?: when {
            insertingAction -> linearFlow(prompts)
            startNewFlow && prompts.isEmpty() -> TaskFlow()
            else -> null
        }
        val updatedFlow = when {
            flow == null -> null
            insertingAction -> flow.insertNode(
                index,
                TaskNode.Action(Uuid.random().toString(), entry.name, nextNodeId = flow.nodes.getOrNull(index)?.id),
            )
            current == null -> flow.insertNode(flow.nodes.size, TaskNode.Action(Uuid.random().toString(), entry.name))
            else -> flow.copy(nodes = flow.nodes.map {
                if (it is TaskNode.Action && it.id == node?.id) it.copy(promptName = entry.name) else it
            })
        }
        onChange(definition.copy(executionPrompts = updatedPrompts, flow = updatedFlow))
        dismiss()
    }
    when (panel) {
        PromptPanel.ADD -> AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("添加节点") },
            text = {
                CardGroup {
                    item(
                        onClick = { panel = if (node == null) PromptPanel.CONTENT else PromptPanel.INSERT_ACTION },
                        leadingContent = { CardGroupIcon(HugeIcons.FileEdit) },
                        headlineContent = { Text("执行节点") },
                        supportingContent = { Text("添加 Markdown 指令或执行步骤") },
                    )
                    item(
                        onClick = { panel = PromptPanel.INSERT_BRANCH },
                        leadingContent = { CardGroupIcon(HugeIcons.GitBranch) },
                        headlineContent = { Text("分流节点") },
                        supportingContent = { Text("按条件选择下一步") },
                    )
                    item(
                        onClick = { panel = PromptPanel.INSERT_TRIGGER },
                        leadingContent = { CardGroupIcon(HugeIcons.CalendarClock) },
                        headlineContent = { Text("触发任务") },
                        supportingContent = { Text("将指定的定时任务加入执行队列") },
                    )
                    if (nodes.take(index).any { it is TaskNode.Action }) item(
                        onClick = { panel = PromptPanel.INSERT_OUTPUT },
                        leadingContent = { CardGroupIcon(HugeIcons.Text) },
                        headlineContent = { Text("输出文本") },
                        supportingContent = { Text("把上一步的工具结果写到聊天中") },
                    )
                }
            },
            confirmButton = { TextButton(onClick = dismiss) { Text("取消") } },
        )
        PromptPanel.CONTENT, PromptPanel.INSERT_ACTION -> AutomationMarkdownSheet(
            current = current,
            nameTaken = ::nameTaken,
            onConfirm = ::applyPrompt,
            onDismiss = dismiss,
        )
        PromptPanel.STEPS -> current?.let {
            AutomationStepsSheet(prompt = it, onConfirm = ::applyPrompt, onDismiss = dismiss)
        }
        PromptPanel.DELETE -> if (node != null) RikkaConfirmDialog(
            show = true,
            title = "删除节点？",
            confirmText = "删除",
            dismissText = "取消",
            onConfirm = {
                val remaining = definition.flow?.nodes?.filter { it.id != node.id }
                    ?.map { it.replaceDestination(node.id, null) }
                onChange(definition.copy(
                    executionPrompts = prompts.filter { it != current },
                    flow = remaining?.takeIf { it.isNotEmpty() }?.let(::TaskFlow),
                ))
                dismiss()
            },
            onDismiss = dismiss,
        ) { Text(if (definition.flow == null) "将移除「${node.title}」。" else "移除「${node.title}」，指向它的路线将改为结束任务。") }
        PromptPanel.ROUTE, PromptPanel.INSERT_BRANCH, PromptPanel.INSERT_OUTPUT, PromptPanel.INSERT_TRIGGER -> {
            val editingFlow = rememberSaveable(index, panel, saver = Saver<TaskFlow, String>(
                save = { JsonInstant.encodeToString(it) }, restore = { JsonInstant.decodeFromString<TaskFlow>(it) },
            )) { definition.flow ?: linearFlow(prompts) }
            val inserting = panel != PromptPanel.ROUTE
            val source = if (inserting) {
                val id = rememberSaveable(index, panel) { Uuid.random().toString() }
                val next = editingFlow.nodes.getOrNull(index)?.id
                if (panel == PromptPanel.INSERT_TRIGGER) TaskNode.Trigger(id, nextNodeId = next) else {
                    val output = panel == PromptPanel.INSERT_OUTPUT
                    val baseName = if (output) "输出文本" else "分流"
                    val name = generateSequence(1) { it + 1 }
                        .map { if (it == 1) baseName else "$baseName $it" }
                        .first { candidate -> nodes.none { it.title.equals(candidate, ignoreCase = true) } }
                    if (output) TaskNode.Output(id, name, nextNodeId = next) else TaskNode.Branch(
                        id,
                        name,
                        rules = listOf(TaskBranchRule(TaskRuleKind.TIME)),
                        fallbackNodeId = next,
                    )
                }
            } else {
                editingFlow.nodes.getOrNull(index)
            }
            if (source != null) AutomationNodeRoutingEditor(
                node = source,
                laterNodes = editingFlow.nodes.drop(if (inserting) index else index + 1),
                inserting = inserting,
                converting = definition.flow == null && prompts.isNotEmpty(),
                triggerTasks = triggerTasks,
                earlierTools = if (source is TaskNode.Output) {
                    editingFlow.nodes.take(index).filterIsInstance<TaskNode.Action>()
                        .flatMap { action -> prompts.firstOrNull { it.matchesName(action.promptName) }?.steps.orEmpty() }
                        .map(RecordedCall::tool).distinct()
                } else emptyList(),
                nameTaken = { name -> if (inserting) nodes.any { it.title.equals(name.trim(), ignoreCase = true) } else nameTaken(name) },
                onDismiss = dismiss,
                onConfirm = { edited ->
                    val updatedFlow = if (inserting) editingFlow.insertNode(index, edited) else {
                        editingFlow.copy(nodes = editingFlow.nodes.map { if (it.id == edited.id) edited else it })
                    }
                    onChange(definition.copy(flow = updatedFlow))
                    dismiss()
                },
            )
        }
    }
}

private fun linearFlow(prompts: List<TaskExecutionPrompt>): TaskFlow {
    val actions = prompts.map { TaskNode.Action(Uuid.random().toString(), it.name) }
    return TaskFlow(actions.mapIndexed { index, action -> action.copy(nextNodeId = actions.getOrNull(index + 1)?.id) })
}

private fun TaskFlow.insertNode(index: Int, node: TaskNode): TaskFlow {
    val successor = nodes.getOrNull(index)
    if (successor != null) {
        val rewired = nodes.map { it.replaceDestination(successor.id, node.id) }.toMutableList()
        rewired.add(index, node)
        return TaskFlow(rewired)
    }
    val last = nodes.lastOrNull()
    val existing = if (last != null && nodes.none { it is TaskNode.Branch }) {
        nodes.dropLast(1) + last.replaceDestination(null, node.id)
    } else nodes
    return TaskFlow(existing + node)
}

private fun TaskNode.replaceDestination(from: String?, to: String?): TaskNode = when (this) {
    is TaskNode.Action -> if (nextNodeId == from) copy(nextNodeId = to) else this
    is TaskNode.Output -> if (nextNodeId == from) copy(nextNodeId = to) else this
    is TaskNode.Trigger -> if (nextNodeId == from) copy(nextNodeId = to) else this
    is TaskNode.Branch -> copy(
        rules = rules.map { if (it.targetNodeId == from) it.copy(targetNodeId = to) else it },
        fallbackNodeId = if (fallbackNodeId == from) to else fallbackNodeId,
    )
}

@Composable
private fun PromptNameField(name: String, duplicate: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = name,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("节点名称") },
        placeholder = { Text("例如：异常补跑") },
        singleLine = true,
        shape = MaterialTheme.shapes.large,
        isError = duplicate,
        supportingText = if (duplicate) { { Text("节点名称不能重复") } } else null,
    )
}

@Composable
private fun AutomationMarkdownSheet(
    current: TaskExecutionPrompt?,
    nameTaken: (String) -> Boolean,
    onConfirm: (TaskExecutionPrompt) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(current?.name.orEmpty()) }
    var body by rememberSaveable { mutableStateOf(current?.prompt.orEmpty()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val duplicate = nameTaken(name)
    val changed = current != null && body != current.prompt
    AutomationPromptEditorSheet(
        title = if (current == null) "添加执行节点" else "编辑 Markdown",
        confirmLabel = if (current == null) "添加" else "完成",
        confirmEnabled = name.isNotBlank() && !duplicate && body.isNotBlank(),
        onDismiss = onDismiss,
        onConfirm = {
            onConfirm(if (current != null && !changed) current.copy(name = name.trim()) else TaskExecutionPrompt(name.trim(), body))
        },
    ) {
        PromptNameField(name, duplicate) { name = it }
        if (changed && !current?.steps.isNullOrEmpty()) {
            Text("修改正文后将清除原有步骤，恢复为 AI 执行。", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        MarkdownProcedure(
            name = name,
            content = body,
            initialPreview = current != null,
            onChange = { body = it; error = null },
            onError = { error = it },
        )
    }
}

@Composable
private fun AutomationStepsSheet(
    prompt: TaskExecutionPrompt,
    onConfirm: (TaskExecutionPrompt) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by rememberSaveable(stateSaver = Saver<TaskExecutionPrompt, String>(
        save = { JsonInstant.encodeToString(it) }, restore = { JsonInstant.decodeFromString(it) },
    )) { mutableStateOf(prompt) }
    AutomationPromptEditorSheet(
        title = "执行步骤",
        onDismiss = onDismiss,
        onConfirm = { onConfirm(draft) },
    ) {
        Text(prompt.name, style = MaterialTheme.typography.titleSmallEmphasized)
        if (draft.steps.isEmpty()) {
            Text(
                "可以在聊天里让 AI 上传此节点的执行步骤。",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            ConnectedChoiceButtons(
                options = PromptMode.entries, selected = draft.execution,
                onSelect = { draft = draft.copy(execution = it) },
            ) { option, selected ->
                ConnectedChoiceLabel(if (option == PromptMode.REVIEW) "AI 接手" else option.label, selected)
            }
            Text(when (draft.execution) {
                PromptMode.AI -> "由 AI 按任务内容执行，保留已选步骤。"
                PromptMode.DIRECT -> "按原参数执行已选步骤，沿用工具审批设置。全部提示词均为直接执行时无需请求 AI。"
                PromptMode.REVIEW -> "先运行已保存的步骤，再由 AI 根据任务说明和执行结果继续。"
            }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${draft.steps.size} 步", style = MaterialTheme.typography.labelLarge)
            ExecutionSteps(draft.steps) { position ->
                val remaining = draft.steps.filterIndexed { i, _ -> position != i }
                draft = draft.copy(steps = remaining, execution = if (remaining.isEmpty()) PromptMode.AI else draft.execution)
            }
        }
    }
}

@Composable
internal fun AutomationPromptEditorSheet(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmLabel: String = "完成",
    confirmEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLargeEmphasized,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                content()
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(onClick = onConfirm, enabled = confirmEnabled) { Text(confirmLabel) }
            }
        }
    }
}

@Composable
private fun AutomationPromptBody(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        shape = MaterialTheme.shapes.large,
        minLines = 6,
        maxLines = 12,
    )
}

@Composable
private fun ExecutionSteps(steps: List<RecordedCall>, onRemove: (Int) -> Unit) {
    var expanded by remember(steps) { mutableStateOf<Int?>(null) }
    CardGroup {
        steps.forEachIndexed { index, step ->
            val open = expanded == index
            item(
                onClick = { expanded = if (open) null else index },
                headlineContent = { Text("${index + 1}. ${step.tool}", style = MaterialTheme.typography.titleSmall) },
                supportingContent = {
                    if (open) SelectionContainer { Text(step.arguments.toString()) }
                    else Text(step.arguments.toString(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                trailingContent = { TextButton(onClick = { onRemove(index) }) { Text("删除") } },
            )
        }
    }
}

@Composable
private fun MarkdownProcedure(
    name: String,
    content: String,
    initialPreview: Boolean,
    onChange: (String) -> Unit,
    onError: (String) -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var preview by rememberSaveable { mutableStateOf(initialPreview) }
    var showFileActions by rememberSaveable { mutableStateOf(false) }
    fun document(block: suspend () -> Unit) = scope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e.message ?: "文件读写失败")
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) document {
            onChange(withContext(Dispatchers.IO) {
                checkNotNull(resolver.openInputStream(uri)).bufferedReader().use { it.readText() }
            })
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) document {
            withContext(Dispatchers.IO) {
                checkNotNull(resolver.openOutputStream(uri)).bufferedWriter().use { it.write(content) }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box {
            TextButton(onClick = { showFileActions = true }) { Text("文件") }
            DropdownMenu(expanded = showFileActions, onDismissRequest = { showFileActions = false }) {
                DropdownMenuItem(
                    text = { Text("导入 Markdown") },
                    onClick = {
                        showFileActions = false
                        open.launch(arrayOf("text/*", "application/octet-stream"))
                    },
                )
                DropdownMenuItem(
                    text = { Text("导出 Markdown") },
                    enabled = content.isNotBlank(),
                    onClick = {
                        showFileActions = false
                        export.launch(name.trim().ifBlank { "任务内容" }.removeSuffix(".md") + ".md")
                    },
                )
            }
        }
        Spacer(Modifier.weight(1f))
        TextButton(enabled = preview || content.isNotBlank(), onClick = { preview = !preview }) {
            Text(if (preview) "编辑" else "预览")
        }
    }
    if (preview) SelectionContainer { MarkdownBlock(content, Modifier.fillMaxWidth()) }
    else AutomationPromptBody(content, onChange, "任务内容.md", "用 Markdown 写下目标、步骤和完成条件")
}
