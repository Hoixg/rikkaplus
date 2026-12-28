// Adapted from ExTV/rikkahub-agent, commit a88f5854b4d2e2706ea2ae8304a7d66a3f9f2bbc.
// SPDX-License-Identifier: AGPL-3.0-only
// 1.0 adaptations: local tool approval, current UI APIs and extension navigation.

@file:Suppress("ktlint:standard:function-naming")

package me.rerere.rikkahub.ui.pages.setting.shizuku

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.ui.toast.ToastType
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.phoneuse.PhoneUseManager
import me.rerere.rikkahub.phoneuse.PhoneUseRecovery
import me.rerere.rikkahub.shizuku.ShizukuManager
import me.rerere.rikkahub.shizuku.ShizukuStatus
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.pages.setting.SettingVM
import me.rerere.rikkahub.ui.pages.setting.components.IntegrationOverview
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import rikka.shizuku.Shizuku

// `moe.shizuku.manager` is only the Java namespace / permission prefix, never an installed
// package; the real application id is `moe.shizuku.privileged.api` (verified with
// `pm list packages`).
private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
private const val SHIZUKU_RELEASES_URL = "https://github.com/RikkaApps/Shizuku/releases/latest"

@Composable
fun SettingShizukuPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val toaster = LocalToaster.current
    var showHelp by rememberSaveable { mutableStateOf(false) }

    val phoneUseManager = koinInject<PhoneUseManager>()
    var autoRecover by remember { mutableStateOf(PhoneUseRecovery.isEnabled(ctx)) }
    var status by remember { mutableStateOf(ShizukuManager.status(ctx)) }
    fun refresh() {
        status = ShizukuManager.status(ctx)
    }

    // Live updates: binder appearing/dying, plus the async result of a permission request.
    DisposableEffect(Unit) {
        val binderReceived = Shizuku.OnBinderReceivedListener { refresh() }
        val binderDead = Shizuku.OnBinderDeadListener { refresh() }
        val permissionResult = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
            refresh()
            val granted = grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED
            toaster.show(
                ctx.getString(
                    if (granted) R.string.setting_shizuku_toast_permission_granted
                    else R.string.setting_shizuku_toast_permission_denied
                ),
                type = if (granted) ToastType.Success else ToastType.Error,
            )
        }
        ShizukuManager.addBinderReceivedListener(binderReceived)
        ShizukuManager.addBinderDeadListener(binderDead)
        ShizukuManager.addRequestPermissionResultListener(permissionResult)
        onDispose {
            ShizukuManager.removeBinderReceivedListener(binderReceived)
            ShizukuManager.removeBinderDeadListener(binderDead)
            ShizukuManager.removeRequestPermissionResultListener(permissionResult)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }

    fun openShizuku() {
        val launchIntent = ctx.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
        runCatching {
            ctx.startActivity(
                (launchIntent ?: Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_RELEASES_URL)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    val statusTitle = when (status) {
        ShizukuStatus.NOT_INSTALLED -> R.string.setting_shizuku_status_app_missing
        ShizukuStatus.NOT_RUNNING -> R.string.setting_shizuku_status_stopped
        ShizukuStatus.PERMISSION_DENIED -> R.string.setting_shizuku_status_permission_missing
        ShizukuStatus.READY -> R.string.setting_shizuku_status_service_running
    }
    val statusDescription = when (status) {
        ShizukuStatus.NOT_INSTALLED -> R.string.setting_shizuku_status_install_hint
        ShizukuStatus.NOT_RUNNING -> R.string.setting_shizuku_status_service_not_running
        ShizukuStatus.PERMISSION_DENIED -> R.string.setting_shizuku_status_authorize_hint
        ShizukuStatus.READY -> R.string.setting_shizuku_status_permission_granted
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.setting_shizuku_title)) },
                navigationIcon = { BackButton() },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding)
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            IntegrationOverview(
                icon = ImageVector.vectorResource(R.drawable.ic_shizuku_outline),
                status = stringResource(statusTitle),
                description = stringResource(statusDescription),
            ) {
                when (status) {
                    ShizukuStatus.PERMISSION_DENIED -> {
                        Button(onClick = ShizukuManager::requestPermission) {
                            Text(stringResource(R.string.setting_shizuku_grant_permission))
                        }
                        TextButton(onClick = ::openShizuku) { Text(stringResource(R.string.setting_shizuku_open_app)) }
                    }
                    ShizukuStatus.READY -> {
                        TextButton(onClick = ::openShizuku) { Text(stringResource(R.string.setting_shizuku_open_app)) }
                    }
                    ShizukuStatus.NOT_RUNNING, ShizukuStatus.NOT_INSTALLED -> {
                        Button(onClick = ::openShizuku) {
                            Text(stringResource(
                                if (status == ShizukuStatus.NOT_INSTALLED) R.string.setting_shizuku_get_app
                                else R.string.setting_shizuku_open_app
                            ))
                        }
                    }
                }
            }

            CardGroup(
                title = { Text(stringResource(R.string.setting_shizuku_section_tools)) },
            ) {
                switchItem(
                    checked = settings.shizukuApprovalRequired,
                    onCheckedChange = { enabled ->
                        vm.updateSettings { it.copy(shizukuApprovalRequired = enabled) }
                    },
                    headlineContent = { Text(stringResource(R.string.setting_shizuku_approval_required)) },
                    supportingContent = { Text(stringResource(R.string.setting_shizuku_approval_required_desc)) },
                )
                if (PhoneUseManager.isSupported) {
                    switchItem(
                        checked = autoRecover,
                        onCheckedChange = { enabled ->
                            val error = when {
                                enabled && (ShizukuManager.status(ctx) != ShizukuStatus.READY ||
                                    phoneUseManager.controller.value == null) -> R.string.setting_shizuku_phone_use_recovery_setup
                                !PhoneUseRecovery.setEnabled(ctx, enabled) -> R.string.setting_shizuku_phone_use_recovery_save_error
                                else -> null
                            }
                            if (error == null) autoRecover = enabled
                            else toaster.show(ctx.getString(error), type = ToastType.Error)
                        },
                        headlineContent = { Text(stringResource(R.string.setting_shizuku_phone_use_recovery)) },
                        supportingContent = { Text(stringResource(R.string.setting_shizuku_phone_use_recovery_desc)) },
                    )
                }
            }

            CardGroup {
                item(
                    onClick = { showHelp = true },
                    headlineContent = { Text(stringResource(R.string.setting_shizuku_section_help)) },
                    trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                )
            }
        }
    }
    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text(stringResource(R.string.setting_shizuku_help_title)) },
            text = { Text(stringResource(R.string.setting_shizuku_help_body)) },
            confirmButton = {
                TextButton(onClick = { showHelp = false }) { Text(stringResource(R.string.common_confirm)) }
            },
        )
    }
}
