@file:Suppress("ktlint:standard:function-naming")

package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.CalendarClock
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.automation.AutomationRepository
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.components.automation.taskModelLabel
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.utils.plus
import org.koin.compose.koinInject

@Composable
fun AutomationPage() {
    val repository = koinInject<AutomationRepository>()
    val settingsStore = koinInject<SettingsStore>()
    val chat = koinInject<ChatService>()
    val tasks by repository.tasks.collectAsStateWithLifecycle(emptyList())
    val runs by repository.activeRuns.collectAsStateWithLifecycle(emptyList())
    val runsByTask = remember(runs) { runs.associateBy { it.taskId } }
    val nav = LocalNavController.current
    val settings = LocalSettings.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<AutomationTask?>(null) }
    var history by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    fun action(id: String, block: suspend () -> Unit) {
        if (id in busy) return
        busy += id
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message }
            finally { busy -= id }
        }
    }
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = { LargeFlexibleTopAppBar(title = { Text(stringResource(R.string.automation_title)) }, navigationIcon = { BackButton() },
            actions = {
                IconButton(onClick = { showSettings = true }) {
                    Icon(HugeIcons.Settings03, stringResource(R.string.automation_settings_title))
                }
            }, scrollBehavior = scrollBehavior, colors = CustomColors.topBarColors) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { nav.navigate(Screen.AutomationEditor()) },
            icon = { Icon(HugeIcons.Add01, null) }, text = { Text("新建任务") }) },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        if (tasks.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CardGroupIcon(HugeIcons.CalendarClock)
                    Text("还没有定时任务", style = MaterialTheme.typography.titleLargeEmphasized)
                }
            }
        } else LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = padding + PaddingValues(16.dp, 4.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(tasks, key = { it.id }) { task ->
                val run = runsByTask[task.id]
                val assistant = settings.assistants.firstOrNull { it.id.toString() == task.assistantId }
                AutomationTaskCard(
                    task = task,
                    run = run,
                    busy = task.id in busy,
                    model = run?.executionModelName?.takeIf { it.isNotBlank() }
                        ?: if (task.definition.directOnly) "直接执行" else taskModelLabel(task.definition, settings),
                    assistant = assistant?.name?.ifBlank { "默认助手" } ?: "助手已删除",
                    onEdit = { nav.navigate(Screen.AutomationEditor(task.id)) },
                    onEnabledChange = { enabled -> action(task.id) { repository.setEnabled(task.id, enabled, task.revision) } },
                    onRun = { action(task.id) {
                        if (run != null) chat.cancelAutomation(run.id) else {
                            repository.queue(task.id, task.revision)
                            repository.kick()
                        }
                    } },
                    onHistory = { history = task.id },
                    onDelete = { deleting = task },
                )
            }
        }
    }
    deleting?.let { task -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除任务？") },
        text = { Text("删除“${task.definition.name}”及其运行记录，生成的聊天仍保留。") },
        confirmButton = { TextButton(onClick = { deleting = null; action(task.id) { repository.delete(task.id, task.revision) } }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }) }
    history?.let { id -> AutomationHistorySheet(id, tasks.firstOrNull { it.id == id }?.definition?.name, repository) { history = null } }
    if (showSettings) {
        AutomationSettingsSheet(
            settings = settings,
            onApprovalChange = { operation, required ->
                scope.launch {
                    settingsStore.update { latest ->
                        val exemptions = latest.automationApprovalExemptions
                        val updated = if (required) exemptions - operation.action else exemptions + operation.action
                        latest.copy(automationApprovalExemptions = updated)
                    }
                }
            },
            onBackgroundSettings = {
                showSettings = false
                nav.navigate(Screen.SettingBackground)
            },
            onDismiss = { showSettings = false },
        )
    }
    AutomationError(error) { error = null }
}

@Composable
internal fun AutomationBackgroundButton() {
    val nav = LocalNavController.current
    IconButton(onClick = { nav.navigate(Screen.SettingBackground) }) {
        Icon(HugeIcons.Settings03, "后台运行与权限")
    }
}

@Composable
internal fun AutomationError(error: String?, onDismiss: () -> Unit) {
    if (error != null) AlertDialog(onDismissRequest = onDismiss, title = { Text("操作未完成") }, text = { Text(error) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } })
}
