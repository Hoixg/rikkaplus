package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.FileEdit
import me.rerere.hugeicons.stroke.Play
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.tools.AutomationApprovalOperation
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.switchItem

@Composable
internal fun AutomationSettingsSheet(
    settings: Settings,
    onApprovalChange: (AutomationApprovalOperation, Boolean) -> Unit,
    onBackgroundSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.automation_settings_title), style = MaterialTheme.typography.headlineSmallEmphasized)
            CardGroup(title = { Text(stringResource(R.string.automation_ai_approval_title)) }) {
                AutomationApprovalOperation.entries.forEach { operation ->
                    val (label, icon) = when (operation) {
                        AutomationApprovalOperation.CREATE -> R.string.automation_ai_approval_create to HugeIcons.Add01
                        AutomationApprovalOperation.UPDATE -> R.string.automation_ai_approval_update to HugeIcons.FileEdit
                        AutomationApprovalOperation.RUN -> R.string.automation_ai_approval_run to HugeIcons.Play
                        AutomationApprovalOperation.DELETE -> R.string.automation_ai_approval_delete to HugeIcons.Delete01
                    }
                    val required = operation.action !in settings.automationApprovalExemptions
                    switchItem(
                        checked = required,
                        enabled = !settings.init,
                        onCheckedChange = { onApprovalChange(operation, it) },
                        headlineContent = { Text(stringResource(label)) },
                        supportingContent = { Text(if (required) "需要审批" else "免审批") },
                        leadingContent = { CardGroupIcon(icon) },
                    )
                }
            }
            CardGroup {
                item(
                    onClick = onBackgroundSettings,
                    headlineContent = { Text(stringResource(R.string.automation_background_settings)) },
                    supportingContent = { Text("查看精确闹钟、通知和电池设置") },
                    leadingContent = { CardGroupIcon(HugeIcons.Clock01) },
                    trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                )
            }
        }
    }
}
