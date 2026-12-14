@file:Suppress("ktlint:standard:function-naming")

package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.ModelType
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.File01
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.automation.AutomationAlarms
import me.rerere.rikkahub.data.automation.AutomationRepository
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.data.automation.ScheduleKind
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.data.automation.TaskMode
import me.rerere.rikkahub.data.automation.TaskSchedule
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.getChatModelOf
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.ui.components.ai.AssistantPickerSheet
import me.rerere.rikkahub.ui.components.ai.ModelListSheet
import me.rerere.rikkahub.ui.components.ai.rememberModelListState
import me.rerere.rikkahub.ui.components.automation.automationChoiceItem
import me.rerere.rikkahub.ui.components.automation.modeLabel
import me.rerere.rikkahub.ui.components.automation.taskModelLabel
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.JsonInstant
import org.koin.compose.koinInject

private enum class TaskPicker { ASSISTANT, CONVERSATION, MESSAGE, TRIGGER_TASKS }
private enum class EditorSection(val label: String) {
    CONTENT("任务内容"), SCHEDULE("时间安排"), EXECUTION("执行设置"),
}

@Composable
fun AutomationEditorPage(taskId: String?) {
    val repository = koinInject<AutomationRepository>()
    val conversations = koinInject<ConversationRepository>()
    val store = koinInject<SettingsStore>()
    val settings by store.settingsFlow.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val nav = LocalNavController.current
    val scope = rememberCoroutineScope()
    var definition by rememberSaveable(taskId, stateSaver = Saver<TaskDefinition?, String>(
        save = { it?.let { value -> JsonInstant.encodeToString(value) } },
        restore = { JsonInstant.decodeFromString<TaskDefinition>(it) },
    )) { mutableStateOf<TaskDefinition?>(null) }
    var revision by rememberSaveable(taskId) { mutableStateOf<String?>(null) }
    val id by rememberSaveable(taskId) { mutableStateOf(taskId ?: Uuid.random().toString()) }
    var enabled by rememberSaveable(taskId) { mutableStateOf(false) }
    var missing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    LifecycleResumeEffect(taskId) {
        if (taskId == null) enabled = AutomationAlarms.allowed(context)
        onPauseOrDispose {}
    }
    LaunchedEffect(taskId) {
        if (definition != null) return@LaunchedEffect
        val loadedSettings = store.awaitLoaded()
        val existing = taskId?.let { repository.task(it) }
        if (taskId != null && existing == null) { missing = true; return@LaunchedEffect }
        definition = existing?.definition ?: TaskDefinition(assistantId = loadedSettings.assistantId.toString(),
            schedule = TaskSchedule(at = System.currentTimeMillis() + 3_600_000))
        revision = existing?.revision
        enabled = existing?.enabled ?: AutomationAlarms.allowed(context)
    }
    fun change(value: TaskDefinition) { definition = value }
    val current = definition
    var picker by rememberSaveable(taskId) { mutableStateOf<TaskPicker?>(null) }
    var target by remember { mutableStateOf<Conversation?>(null) }
    LaunchedEffect(current?.conversationId) {
        target = current?.conversationId?.let { conversations.getConversationById(Uuid.parse(it)) }
    }
    val targetList by remember(current?.assistantId) {
        conversations.getConversationsOfAssistant(Uuid.parse(current?.assistantId ?: settings.assistantId.toString()))
    }.collectAsStateWithLifecycle(emptyList())
    val assistant = settings.assistants.firstOrNull { it.id.toString() == current?.assistantId }
    val modelPicker = rememberModelListState(current?.modelId?.let(Uuid::parse), settings.providers, ModelType.CHAT)
    var interval by rememberSaveable(taskId) { mutableStateOf<String?>(null) }
    val runs by repository.activeRuns.collectAsStateWithLifecycle(emptyList())
    val tasks by repository.tasks.collectAsStateWithLifecycle(emptyList())
    val triggerChoices = remember(tasks, current?.assistantId, id) {
        tasks.filter { it.assistantId == current?.assistantId && it.id != id }
    }
    val hasActiveRun = runs.any { it.taskId == id }
    var section by rememberSaveable(taskId) { mutableStateOf(EditorSection.CONTENT) }
    var editingOverview by rememberSaveable(taskId) { mutableStateOf(false) }
    val sectionState = rememberSaveableStateHolder()

    fun save(value: TaskDefinition, trialName: String? = null) {
        val scheduleError = if (value.schedule.kind == ScheduleKind.INTERVAL &&
            (interval ?: value.schedule.intervalMinutes.toString()).toIntOrNull()?.let { it >= 15 } != true
        ) "执行间隔至少为 15 分钟" else runCatching { value.schedule.validate() }.exceptionOrNull()?.message
        val validationError = runCatching { value.validate() }.exceptionOrNull()
        if (validationError != null || scheduleError != null) {
            section = when {
                runCatching { value.validateContent() }.isFailure -> EditorSection.CONTENT
                scheduleError != null -> EditorSection.SCHEDULE
                else -> EditorSection.EXECUTION
            }
            error = if (section == EditorSection.SCHEDULE) scheduleError else validationError?.message
            return
        }
        saving = true
        scope.launch {
            try {
                val saved = value.copy(name = value.name.trim(), prompt = value.prompt.trim())
                val newRevision = repository.save(
                    id, saved, if (taskId == null) enabled && trialName == null else null, revision,
                )
                if (trialName == null) nav.popBackStack() else {
                    change(saved)
                    revision = newRevision
                    repository.queue(id, newRevision, trialName = trialName)
                    repository.kick()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            } finally {
                saving = false
            }
        }
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(if (taskId == null) "新建定时任务" else "编辑定时任务") },
                    navigationIcon = { BackButton() },
                    actions = { AutomationBackgroundButton() },
                    colors = CustomColors.topBarColors,
                )
                if (current != null) ConnectedChoiceButtons(
                    options = EditorSection.entries,
                    selected = section,
                    onSelect = { section = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) { tab, selected ->
                    ConnectedChoiceLabel(tab.label, selected)
                }
            }
        },
        bottomBar = {
            Surface(color = CustomColors.topBarColors.containerColor) {
                Button(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                    enabled = current != null && !saving,
                    onClick = { current?.let { save(it) } },
                ) {
                    Text(when {
                        saving -> "正在保存…"
                        taskId != null -> "保存修改"
                        !enabled -> "保存为停用任务"
                        revision != null -> "保存并启用任务"
                        else -> "创建任务"
                    })
                }
            }
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        if (current == null) Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            if (missing) Text("任务已删除") else CircularProgressIndicator()
        } else sectionState.SaveableStateProvider(section.name) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (hasActiveRun) item {
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
                        Text("本次运行继续使用启动时的任务内容和模型。", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
                when (section) {
                    EditorSection.CONTENT -> {
                        item {
                            AutomationTaskContentFields(
                                definition = current,
                                onNameChange = { change(current.copy(name = it)) },
                                onEditOverview = { editingOverview = true },
                                onChooseMessage = { section = EditorSection.EXECUTION },
                            )
                        }
                        item(key = "executionPrompts") {
                            AutomationExecutionPromptEditor(
                                prompts = current.executionPrompts,
                                taskId = id,
                                assistantId = current.assistantId,
                                isNewTask = taskId == null,
                                canStart = !saving && !hasActiveRun,
                                onTrial = { entries, name -> save(current.copy(executionPrompts = entries), name) },
                                onChange = { change(current.copy(executionPrompts = it)) },
                            )
                        }
                    }
                    EditorSection.SCHEDULE -> item {
                        AutomationScheduleEditor(current.schedule, interval, onIntervalChange = { value ->
                            interval = value
                            value.toIntOrNull()?.let { change(current.copy(schedule = current.schedule.copy(intervalMinutes = it))) }
                        }, onChange = { change(current.copy(schedule = it)) })
                        if (taskId == null && !enabled) TextButton(onClick = { nav.navigate(Screen.SettingBackground) }) {
                            Text("授权精确闹钟后可启用自动执行")
                        }
                    }
                    EditorSection.EXECUTION -> {
                        item {
                            CardGroup(title = { Text("执行方式") }) {
                                formItem {
                                    ConnectedChoiceButtons(
                                        options = TaskMode.entries,
                                        selected = current.mode,
                                        onSelect = { mode ->
                                            if (mode != current.mode) change(current.copy(
                                                mode = mode,
                                                conversationId = null,
                                                userMessageId = null,
                                                resetContextBeforeRun = false,
                                            ))
                                        },
                                    ) { mode, selected -> ConnectedChoiceLabel(modeLabel(mode), selected) }
                                    Text(
                                        when (current.mode) {
                                            TaskMode.NEW_CHAT -> "每次新建聊天，结果独立保存。"
                                            TaskMode.FOLLOW_UP -> "聊天空闲后发送，用户消息优先。"
                                            TaskMode.REGENERATE -> "复制所选消息及上下文，另建聊天生成。"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                automationChoiceItem("助手", assistant?.name?.ifBlank { "默认助手" } ?: "选择助手") {
                                    picker = TaskPicker.ASSISTANT
                                }
                                if (current.mode != TaskMode.NEW_CHAT) automationChoiceItem(
                                    "目标聊天", target?.title?.ifBlank { "未命名聊天" } ?: "选择聊天",
                                ) { picker = TaskPicker.CONVERSATION }
                                if (current.mode == TaskMode.REGENERATE) automationChoiceItem(
                                    "用户消息", target?.currentMessages?.firstOrNull { it.id.toString() == current.userMessageId }
                                        ?.toText()?.ifBlank { "附件消息" } ?: "选择消息",
                                ) { picker = TaskPicker.MESSAGE }
                                automationChoiceItem(
                                    if (current.directOnly) "试运行模型" else "模型",
                                    taskModelLabel(current, settings, target?.let { settings.getChatModelOf(it) }),
                                    onClear = if (current.modelId != null) { { change(current.copy(modelId = null)) } } else null,
                                    clearDescription = "跟随默认模型",
                                ) { modelPicker.open() }
                                if (current.mode == TaskMode.FOLLOW_UP) switchItem(
                                    checked = current.resetContextBeforeRun,
                                    onCheckedChange = { change(current.copy(resetContextBeforeRun = it)) },
                                    headlineContent = { Text("每次清空上下文和记录") },
                                    supportingContent = { Text("执行前清除目标聊天的旧消息、分支和压缩摘要。") },
                                )
                            }
                        }
                        item {
                            CardGroup(title = { Text("触发与通知") }) {
                                val selected = triggerChoices.filter { it.id in current.allowedTriggerTaskIds }
                                automationChoiceItem("可执行的定时任务", when (selected.size) {
                                    0 -> "添加已有任务"
                                    1 -> selected.first().definition.name
                                    else -> "已选 ${selected.size} 项"
                                }) { picker = TaskPicker.TRIGGER_TASKS }
                                switchItem(current.notify, { change(current.copy(notify = it)) }) { Text("执行结果通知") }
                            }
                        }
                    }
                }
            }
        }
    }
    if (current != null) {
        if (editingOverview) AutomationTaskOverviewSheet(
            overview = current.prompt,
            hasExecutionPrompts = current.executionPrompts.isNotEmpty(),
            onChange = { change(current.copy(prompt = it)) },
            onDismiss = { editingOverview = false },
        )
        ModelListSheet(modelPicker) { change(current.copy(modelId = it.id.toString())) }
        if (picker == TaskPicker.ASSISTANT) (assistant ?: settings.assistants.firstOrNull())?.let { AssistantPickerSheet(settings, it, onAssistantSelected = { selected ->
            val assistantId = selected.id.toString()
            change(current.copy(assistantId = assistantId, conversationId = null, userMessageId = null,
                allowedTriggerTaskIds = current.allowedTriggerTaskIds.takeIf { assistantId == current.assistantId }.orEmpty()))
            picker = null
        }, onDismiss = { picker = null }) }
        if (picker == TaskPicker.TRIGGER_TASKS) AutomationTriggerTaskPicker(
            choices = triggerChoices,
            selectedIds = current.allowedTriggerTaskIds,
            onConfirm = { change(current.copy(allowedTriggerTaskIds = it)); picker = null },
            onDismiss = { picker = null },
        )
        if (picker == TaskPicker.CONVERSATION || picker == TaskPicker.MESSAGE) {
            val choices = if (picker == TaskPicker.CONVERSATION) targetList.map { it.id.toString() to it.title.ifBlank { "未命名聊天" } }
                else target?.currentMessages.orEmpty().filter { it.role == MessageRole.USER }.map { it.id.toString() to it.toText().ifBlank { "附件消息" } }
            AlertDialog(onDismissRequest = { picker = null }, title = { Text(if (picker == TaskPicker.CONVERSATION) "选择聊天" else "选择用户消息") },
                text = { LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    if (choices.isEmpty()) item { Text("没有可选内容") }
                    items(choices, key = { it.first }) { (choiceId, label) -> TextButton(onClick = {
                        change(if (picker == TaskPicker.CONVERSATION) current.copy(conversationId = choiceId, userMessageId = null) else current.copy(userMessageId = choiceId)); picker = null
                    }) { Text(label, maxLines = 3, overflow = TextOverflow.Ellipsis) } }
                } }, confirmButton = { TextButton(onClick = { picker = null }) { Text("取消") } })
        }
    }
    AutomationError(error) { error = null }
}

@Composable
private fun AutomationTaskContentFields(
    definition: TaskDefinition,
    onNameChange: (String) -> Unit,
    onEditOverview: () -> Unit,
    onChooseMessage: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val showsInstructions = definition.mode != TaskMode.REGENERATE || definition.executionPrompts.isNotEmpty()
    CardGroup {
        formItem {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("任务名称", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                val nameStyle = MaterialTheme.typography.titleMediumEmphasized
                BasicTextField(
                    value = definition.name,
                    onValueChange = onNameChange,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp).semantics { contentDescription = "任务名称" },
                    textStyle = nameStyle.copy(color = colors.onSurface),
                    singleLine = true,
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    decorationBox = { input ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (definition.name.isEmpty()) Text("输入任务名称", style = nameStyle, color = colors.onSurfaceVariant)
                            input()
                        }
                    },
                )
            }
        }
        if (showsInstructions) {
            item(
                onClick = onEditOverview,
                leadingContent = { CardGroupIcon(HugeIcons.File01) },
                headlineContent = { Text("任务说明") },
                supportingContent = {
                    Text(
                        text = definition.prompt.trim().ifEmpty { "填写任务目标" },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingContent = { Text(if (definition.prompt.isBlank()) "填写" else "编辑", color = colors.primary) },
            )
        } else {
            automationChoiceItem("执行内容", "使用「执行设置」中选定的消息", onClick = onChooseMessage)
        }
    }
}

@Composable
private fun AutomationTriggerTaskPicker(
    choices: List<AutomationTask>,
    selectedIds: Set<String>,
    onConfirm: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(selectedIds.toList()) }
    val selection = selected.intersect(choices.map { it.id })
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("可执行的定时任务", style = MaterialTheme.typography.headlineSmallEmphasized)
            Text("AI 只能触发你选中的任务。", color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium)
            if (choices.isEmpty()) Text("同一助手下暂无其他定时任务。")
            else LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 400.dp)) {
                items(choices, key = { it.id }) { task ->
                    val checked = task.id in selected
                    ListItem(
                        trailingContent = { Checkbox(checked, onCheckedChange = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.toggleable(checked, role = Role.Checkbox) {
                            selected = if (it) selected + task.id else selected - task.id
                        },
                    ) { Text(task.definition.name) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Text("已选 ${selection.size} 项", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(onClick = { onConfirm(selection) }) { Text("确定") }
            }
        }
    }
}
