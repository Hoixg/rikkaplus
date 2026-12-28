@file:Suppress("ktlint:standard:function-naming")

package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.tools.local.TermuxIntegration
import me.rerere.rikkahub.data.model.TermuxConfig
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupValue
import me.rerere.rikkahub.ui.components.ui.permission.PermissionManager
import me.rerere.rikkahub.ui.components.ui.permission.PermissionTermux
import me.rerere.rikkahub.ui.components.ui.permission.rememberPermissionState
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.pages.setting.components.IntegrationOverview
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel

@Composable
fun SettingTermuxPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val config = settings.termuxConfig
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val permission = rememberPermissionState(PermissionTermux)
    PermissionManager(permission)
    var state by remember { mutableStateOf(TermuxIntegration.state(context)) }
    var verifying by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<TermuxParameter?>(null) }
    var showHelp by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { state = TermuxIntegration.state(context) }
    LaunchedEffect(permission.allRequiredPermissionsGranted) { state = TermuxIntegration.state(context) }

    fun update(transform: (TermuxConfig) -> TermuxConfig) {
        vm.updateSettings { it.copy(termuxConfig = transform(it.termuxConfig).normalized()) }
    }

    fun openTermux() {
        context.packageManager.getLaunchIntentForPackage("com.termux")?.let(context::startActivity)
            ?: uriHandler.openUri("https://github.com/termux/termux-app/releases")
    }

    fun verify() {
        if (verifying) return
        if (!permission.allRequiredPermissionsGranted) {
            permission.requestPermissions()
            return
        }
        verifying = true
        scope.launch {
            try {
                val check = TermuxIntegration.verify(context, config.verifyTimeoutMs)
                result = when (check) {
                    TermuxIntegration.VerifyResult.Ok -> "连接检查通过"
                    TermuxIntegration.VerifyResult.NotInstalled -> "请先安装并打开 Termux"
                    TermuxIntegration.VerifyResult.NoPermission -> "请授予 Termux 命令执行权限"
                    TermuxIntegration.VerifyResult.TimedOut -> "连接检查超时，请确认已允许外部应用并打开 Termux"
                    is TermuxIntegration.VerifyResult.UnexpectedOutput -> "返回内容异常：${check.stdout}"
                    is TermuxIntegration.VerifyResult.OtherError -> check.message
                }
                update {
                    val timestamp = if (check == TermuxIntegration.VerifyResult.Ok) System.currentTimeMillis() else 0L
                    it.copy(lastVerifiedAtMs = timestamp)
                }
            } finally {
                verifying = false
                state = TermuxIntegration.state(context)
            }
        }
    }

    val status = when (state) {
        TermuxIntegration.State.NOT_INSTALLED -> "未安装"
        TermuxIntegration.State.NO_PERMISSION -> "等待授权"
        TermuxIntegration.State.READY -> "已获命令执行权限"
    }
    val description = when (state) {
        TermuxIntegration.State.NOT_INSTALLED -> "安装后打开 Termux，完成首次初始化。"
        TermuxIntegration.State.NO_PERMISSION -> "授权 RikkaPlus 后即可测试连接。"
        TermuxIntegration.State.READY -> when {
            verifying -> "正在检查连接…"
            result != null -> result.orEmpty()
            config.lastVerifiedAtMs > 0 -> "上次连接检查通过"
            else -> "尚未检查连接"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Termux") },
                navigationIcon = { BackButton() },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding)
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            IntegrationOverview(HugeIcons.ComputerTerminal01, status, description) {
                when (state) {
                    TermuxIntegration.State.NOT_INSTALLED -> Button(onClick = ::openTermux) { Text("获取 Termux") }
                    TermuxIntegration.State.NO_PERMISSION -> Button(onClick = { permission.requestPermissions() }) {
                        Text("授予权限")
                    }
                    TermuxIntegration.State.READY -> Button(onClick = ::verify, enabled = !verifying) {
                        Text("检查连接")
                    }
                }
                if (state != TermuxIntegration.State.NOT_INSTALLED) {
                    TextButton(onClick = ::openTermux) { Text("打开 Termux") }
                }
            }

            CardGroup(title = { Text("AI 工具") }) {
                switchItem(
                    checked = config.approvalRequired,
                    onCheckedChange = { enabled -> update { it.copy(approvalRequired = enabled) } },
                    headlineContent = { Text("执行前审批") },
                    supportingContent = { Text("命令执行、会话启动、输入和关闭需要确认") },
                )
            }
            CardGroup(title = { Text("执行参数") }) {
                item(
                    onClick = {
                        editing = TermuxParameter("默认工作目录", config.defaultWorkingDir) { value ->
                            update { it.copy(defaultWorkingDir = value) }
                        }
                    },
                    headlineContent = { Text("默认工作目录") },
                    supportingContent = { Text(config.defaultWorkingDir, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                )
                val parameters = listOf(
                    numberParameter("命令超时", config.commandTimeoutMs.toInt() / 1000, "秒", 5..600) { value ->
                        update { it.copy(commandTimeoutMs = value * 1000L) }
                    },
                    numberParameter("连接检查超时", config.verifyTimeoutMs.toInt() / 1000, "秒", 3..30) { value ->
                        update { it.copy(verifyTimeoutMs = value * 1000L) }
                    },
                    numberParameter("标准输出上限", config.maxStdoutBytes, "字节", 1000..64000) { value ->
                        update { it.copy(maxStdoutBytes = value) }
                    },
                    numberParameter("错误输出上限", config.maxStderrBytes, "字节", 500..16000) { value ->
                        update { it.copy(maxStderrBytes = value) }
                    },
                )
                parameters.forEach { parameter ->
                    item(
                        onClick = { editing = parameter },
                        headlineContent = { Text(parameter.title) },
                        trailingContent = { CardGroupValue("${parameter.value} ${parameter.unit}") },
                    )
                }
                switchItem(
                    checked = config.aptWrapEnabled,
                    onCheckedChange = { enabled -> update { it.copy(aptWrapEnabled = enabled) } },
                    headlineContent = { Text("包管理兼容处理") },
                    supportingContent = { Text("避免 apt 停在配置确认提示，保留已有配置文件") },
                )
            }
            CardGroup {
                item(
                    onClick = { showHelp = true },
                    headlineContent = { Text("设置帮助") },
                    trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                )
            }
        }
    }

    editing?.let { parameter -> TermuxParameterDialog(parameter) { editing = null } }
    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("设置 Termux") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("完成 Termux 初始化后，在 ~/.termux/termux.properties 中加入以下配置，再重新打开 Termux。")
                    SelectionContainer { Text("allow-external-apps=true") }
                    Text("在助手的「本地工具」中开启 Termux。持久会话首次使用时会安装 tmux。")
                }
            },
            confirmButton = { TextButton(onClick = { showHelp = false }) { Text(stringResource(R.string.common_confirm)) } },
        )
    }
}

private data class TermuxParameter(
    val title: String,
    val value: String,
    val unit: String = "",
    val range: IntRange? = null,
    val onSave: (String) -> Unit,
)

private fun numberParameter(
    title: String,
    value: Int,
    unit: String,
    range: IntRange,
    onSave: (Int) -> Unit,
) = TermuxParameter(title, value.toString(), unit, range) { input ->
    onSave(input.toInt().coerceIn(range))
}

@Composable
private fun TermuxParameterDialog(parameter: TermuxParameter, onDismiss: () -> Unit) {
    val range = parameter.range
    var text by rememberSaveable(parameter.title) { mutableStateOf(parameter.value) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(parameter.title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { if (range == null || it.all(Char::isDigit)) text = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(parameter.unit.ifBlank { "路径" }) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (range == null) KeyboardType.Text else KeyboardType.Number,
                ),
                supportingText = range?.let { { Text("${it.first}–${it.last}") } },
            )
        },
        confirmButton = {
            TextButton(
                enabled = range == null || text.toIntOrNull() != null,
                onClick = {
                    parameter.onSave(text)
                    onDismiss()
                },
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
