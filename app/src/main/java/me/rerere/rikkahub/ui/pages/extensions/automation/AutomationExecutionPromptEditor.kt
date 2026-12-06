package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.automation.TaskExecutionPrompt
import me.rerere.rikkahub.data.automation.validateExecutionPrompts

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
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (current == null) "添加执行提示词" else "编辑执行提示词",
                style = MaterialTheme.typography.titleLargeEmphasized,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Surface(
                shape = MaterialTheme.shapes.largeIncreased,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column {
                    AutomationWritingField(
                        value = name,
                        onValueChange = {
                            name = it
                            error = null
                        },
                        label = "名称",
                        placeholder = "例如：异常补跑",
                        singleLine = true,
                        error = error,
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    AutomationWritingField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = "内容",
                        placeholder = "写下具体步骤",
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(
                    enabled = name.isNotBlank() && prompt.isNotBlank(),
                    onClick = {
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
                ) { Text(if (current == null) "添加" else "完成") }
            }
        }
    }
}

@Composable
internal fun AutomationWritingField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String? = null,
    singleLine: Boolean = false,
    error: String? = null,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = placeholder?.let { hint -> { Text(hint) } },
        supportingText = error?.let { message -> { Text(message) } },
        textStyle = if (singleLine) MaterialTheme.typography.titleMediumEmphasized else MaterialTheme.typography.bodyMedium,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        maxLines = if (singleLine) 1 else 8,
        isError = error != null,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            errorContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent,
        ),
    )
}
