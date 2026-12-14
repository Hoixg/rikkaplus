package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.automation.AutomationRepository
import me.rerere.rikkahub.data.automation.PromptMode
import me.rerere.rikkahub.data.automation.RecordedCall
import me.rerere.rikkahub.data.automation.RunState
import me.rerere.rikkahub.data.automation.TaskExecutionPrompt
import me.rerere.rikkahub.ui.components.automation.AutomationExecutionPromptList
import me.rerere.rikkahub.ui.components.automation.PromptPanel
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.ui.components.RikkaConfirmDialog
import org.koin.compose.koinInject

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
            placeholder = if (hasExecutionPrompts) "写下任务目标和何时读取哪条执行提示词" else "写下任务要做什么",
        )
    }
}

@Composable
internal fun AutomationExecutionPromptEditor(
    prompts: List<TaskExecutionPrompt>,
    taskId: String,
    assistantId: String,
    isNewTask: Boolean,
    canStart: Boolean,
    onTrial: (List<TaskExecutionPrompt>, String) -> Unit,
    onChange: (List<TaskExecutionPrompt>) -> Unit,
) {
    var selected by rememberSaveable(taskId) { mutableStateOf<Int?>(null) }
    var panel by rememberSaveable(taskId) { mutableStateOf(PromptPanel.CONTENT) }
    AutomationExecutionPromptList(prompts) { index, target ->
        selected = index
        panel = target
    }

    val index = selected ?: return
    val dismiss = { selected = null }
    fun withPrompt(entry: TaskExecutionPrompt) = prompts.toMutableList().apply {
        if (index == size) add(entry) else this[index] = entry
    }
    fun applyPrompt(entry: TaskExecutionPrompt) {
        onChange(withPrompt(entry))
        dismiss()
    }
    fun nameTaken(name: String) = prompts.indices.any { it != index && prompts[it].matchesName(name) }
    when (panel) {
        PromptPanel.CONTENT -> AutomationMarkdownSheet(
            current = prompts.getOrNull(index),
            nameTaken = ::nameTaken,
            onConfirm = ::applyPrompt,
            onDismiss = dismiss,
        )
        PromptPanel.STEPS -> AutomationStepsSheet(
            prompt = prompts[index],
            taskId = taskId,
            assistantId = assistantId,
            isNewTask = isNewTask,
            canStart = canStart,
            onTrial = { onTrial(withPrompt(it), it.name) },
            onConfirm = ::applyPrompt,
            onDismiss = dismiss,
        )
        PromptPanel.RENAME -> AutomationPromptNameDialog(
            prompt = prompts[index],
            nameTaken = ::nameTaken,
            onConfirm = ::applyPrompt,
            onDismiss = dismiss,
        )
        PromptPanel.DELETE -> RikkaConfirmDialog(
            show = true,
            title = "删除提示词？",
            confirmText = "删除",
            dismissText = "取消",
            onConfirm = {
                onChange(prompts.filterIndexed { i, _ -> i != index })
                dismiss()
            },
            onDismiss = dismiss,
        ) { Text("将移除「${prompts[index].name}」的正文和执行步骤。") }
    }
}

@Composable
private fun AutomationPromptNameDialog(
    prompt: TaskExecutionPrompt,
    nameTaken: (String) -> Boolean,
    onConfirm: (TaskExecutionPrompt) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(prompt.name) }
    val duplicate = nameTaken(name)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名提示词") },
        text = { PromptNameField(name, duplicate) { name = it } },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !duplicate,
                onClick = { onConfirm(prompt.copy(name = name.trim())) },
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun PromptNameField(name: String, duplicate: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = name,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("提示词名称") },
        placeholder = { Text("例如：异常补跑") },
        singleLine = true,
        shape = MaterialTheme.shapes.large,
        isError = duplicate,
        supportingText = if (duplicate) { { Text("执行提示词名称不能重复") } } else null,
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
    val duplicate = current == null && nameTaken(name)
    val changed = current != null && body != current.prompt
    AutomationPromptEditorSheet(
        title = if (current == null) "添加执行提示词" else "任务内容.md",
        confirmLabel = if (current == null) "添加" else "完成",
        confirmEnabled = name.isNotBlank() && !duplicate && body.isNotBlank(),
        onDismiss = onDismiss,
        onConfirm = {
            onConfirm(if (current != null && !changed) current else TaskExecutionPrompt(name.trim(), body))
        },
    ) {
        if (current == null) PromptNameField(name, duplicate) { name = it }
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
    taskId: String,
    assistantId: String,
    isNewTask: Boolean,
    canStart: Boolean,
    onTrial: (TaskExecutionPrompt) -> Unit,
    onConfirm: (TaskExecutionPrompt) -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmTrial by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable(stateSaver = Saver<TaskExecutionPrompt, String>(
        save = { JsonInstant.encodeToString(it) }, restore = { JsonInstant.decodeFromString(it) },
    )) { mutableStateOf(prompt) }
    val repository = koinInject<AutomationRepository>()
    val nav = LocalNavController.current
    val history by remember(taskId) { repository.historyFlow(taskId) }.collectAsStateWithLifecycle(emptyList())
    val trial = history.firstOrNull {
        it.definition.trial && it.definition.assistantId == assistantId &&
            it.definition.procedure?.let { procedure ->
                procedure.matchesName(prompt.name) && procedure.prompt == prompt.prompt
            } == true
    }
    val recorded = trial?.definition?.procedure?.steps.orEmpty()
    val canAdopt = trial?.state == RunState.SUCCESS && recorded.isNotEmpty() && recorded != draft.steps
    var showRecording by rememberSaveable(trial?.id) { mutableStateOf(draft.steps.isEmpty()) }
    val preview = canAdopt && showRecording
    if (confirmTrial) AlertDialog(
        onDismissRequest = { confirmTrial = false },
        title = { Text("保存任务并试运行？") },
        text = {
            Text((if (isNewTask) "新任务先保存为停用状态。" else "将保存当前任务的修改。") +
                "AI 会在新聊天中真实执行「${prompt.name}」并记录工具参数。删除记录不会撤销已执行的操作。")
        },
        confirmButton = {
            TextButton(enabled = canStart, onClick = { confirmTrial = false; onTrial(draft) }) { Text("保存并试运行") }
        },
        dismissButton = { TextButton(onClick = { confirmTrial = false }) { Text("取消") } },
    )
    AutomationPromptEditorSheet(
        title = "执行步骤",
        onDismiss = onDismiss,
        confirmLabel = if (preview) "采用试运行步骤" else "完成",
        onConfirm = {
            if (preview) {
                draft = draft.copy(steps = recorded)
                showRecording = false
            } else {
                onConfirm(draft)
            }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(prompt.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
            TextButton(enabled = canStart, onClick = { confirmTrial = true }) { Text("AI 试运行") }
        }
        if (trial != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("试运行${trial.state.label} · ${recorded.size} 步", Modifier.weight(1f))
                trial.conversationId?.let { id ->
                    TextButton(onClick = { nav.navigate(Screen.Chat(id)) }) { Text("查看聊天") }
                }
            }
            if (trial.detail.isNotBlank()) {
                Text(trial.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (canAdopt) {
                TextButton(onClick = { showRecording = !showRecording }) {
                    Text(when {
                        !preview -> "查看试运行步骤"
                        draft.steps.isEmpty() -> "暂不采用"
                        else -> "返回已选步骤"
                    })
                }
            } else if (trial.state == RunState.SUCCESS && recorded.isEmpty()) {
                Text("没有可复用的成功调用，请检查试运行聊天。", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (preview) {
            RecordedSteps(recorded)
        } else if (draft.steps.isEmpty()) {
            Text(
                "当前由 AI 执行。试运行并采用步骤后，可选择直接执行或执行后由 AI 复查。",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            ConnectedChoiceButtons(
                options = PromptMode.entries, selected = draft.execution,
                onSelect = { draft = draft.copy(execution = it) },
            ) { option, selected ->
                ConnectedChoiceLabel(if (option == PromptMode.REVIEW) "执行后复查" else option.label, selected)
            }
            Text(when (draft.execution) {
                PromptMode.AI -> "由 AI 按任务内容执行，保留已选步骤。"
                PromptMode.DIRECT -> "按原参数执行已选步骤，沿用工具审批设置。全部提示词均为直接执行时无需请求 AI。"
                PromptMode.REVIEW -> "先运行步骤，再由 AI 检查实际输出，不重复调用工具。"
            }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("已选步骤 · ${draft.steps.size}", style = MaterialTheme.typography.labelLarge)
            RecordedSteps(draft.steps) { position ->
                showRecording = false
                val remaining = draft.steps.filterIndexed { i, _ -> position != i }
                draft = draft.copy(steps = remaining, execution = if (remaining.isEmpty()) PromptMode.AI else draft.execution)
            }
        }
    }
}

@Composable
private fun AutomationPromptEditorSheet(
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
private fun RecordedSteps(steps: List<RecordedCall>, remove: ((Int) -> Unit)? = null) {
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
                trailingContent = remove?.let { { TextButton(onClick = { it(index) }) { Text("移除") } } },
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
        Text(
            text = if (initialPreview) name else "Markdown",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = { open.launch(arrayOf("text/*", "application/octet-stream")) }) { Text("导入") }
        TextButton(enabled = content.isNotBlank(), onClick = {
            export.launch(name.trim().ifBlank { "任务内容" }.removeSuffix(".md") + ".md")
        }) { Text("导出") }
        TextButton(enabled = preview || content.isNotBlank(), onClick = { preview = !preview }) {
            Text(if (preview) "编辑" else "预览")
        }
    }
    if (preview) SelectionContainer { MarkdownBlock(content, Modifier.fillMaxWidth()) }
    else AutomationPromptBody(content, onChange, "任务内容.md", "用 Markdown 写下目标、步骤和完成条件")
}
