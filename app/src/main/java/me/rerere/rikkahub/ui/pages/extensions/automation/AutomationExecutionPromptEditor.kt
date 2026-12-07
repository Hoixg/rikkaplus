package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.automation.TaskExecutionPrompt
import me.rerere.rikkahub.data.automation.validateExecutionPrompts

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
internal fun AutomationExecutionPromptSheet(
    index: Int,
    prompts: List<TaskExecutionPrompt>,
    onChange: (List<TaskExecutionPrompt>) -> Unit,
    onDismiss: () -> Unit,
) {
    val current = prompts.getOrNull(index)
    var name by rememberSaveable(index) { mutableStateOf(current?.name.orEmpty()) }
    var prompt by rememberSaveable(index) { mutableStateOf(current?.prompt.orEmpty()) }
    var error by rememberSaveable(index) { mutableStateOf<String?>(null) }
    AutomationPromptEditorSheet(
        title = if (current == null) "添加执行提示词" else "编辑执行提示词",
        confirmLabel = if (current == null) "添加" else "完成",
        confirmEnabled = name.isNotBlank() && prompt.isNotBlank(),
        onDismiss = onDismiss,
        onDelete = current?.let {
            {
                onChange(prompts.filterIndexed { position, _ -> position != index })
                onDismiss()
            }
        },
        onConfirm = {
            val entry = TaskExecutionPrompt(name.trim(), prompt)
            val updated = prompts.toMutableList().apply {
                if (current == null) add(entry) else this[index] = entry
            }
            error = runCatching { updated.validateExecutionPrompts() }.exceptionOrNull()?.message
            if (error == null) {
                onChange(updated)
                onDismiss()
            }
        },
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                error = null
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("名称") },
            placeholder = { Text("例如：异常补跑") },
            singleLine = true,
            shape = MaterialTheme.shapes.large,
            isError = error != null,
            supportingText = error?.let { message -> { Text(message) } },
        )
        AutomationPromptBody(
            value = prompt,
            onValueChange = { prompt = it },
            label = "执行内容",
            placeholder = "写下具体步骤和执行规则",
        )
    }
}

@Composable
private fun AutomationPromptEditorSheet(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmLabel: String = "完成",
    confirmEnabled: Boolean = true,
    onDelete: (() -> Unit)? = null,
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
                if (onDelete != null) TextButton(onClick = onDelete) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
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
