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
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.tools.AutomationApprovalOperation
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.switchItem

@Composable
internal fun AutomationSettingsSheet(
    settings: Settings,
    onApprovalChange: (AutomationApprovalOperation, Boolean) -> Unit,
    onBackgroundSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.automation_settings_title),
                modifier = Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.titleLargeEmphasized,
            )
            CardGroup(title = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.automation_ai_approval_title))
                    Text(
                        stringResource(R.string.automation_ai_approval_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }) {
                AutomationApprovalOperation.entries.forEach { operation ->
                    val label = when (operation) {
                        AutomationApprovalOperation.CREATE -> R.string.automation_ai_approval_create
                        AutomationApprovalOperation.UPDATE -> R.string.automation_ai_approval_update
                        AutomationApprovalOperation.RUN -> R.string.automation_ai_approval_run
                        AutomationApprovalOperation.DELETE -> R.string.automation_ai_approval_delete
                    }
                    switchItem(
                        checked = operation.action !in settings.automationApprovalExemptions,
                        enabled = !settings.init,
                        onCheckedChange = { onApprovalChange(operation, it) },
                        headlineContent = { Text(stringResource(label)) },
                    )
                }
            }
            CardGroup {
                item(
                    onClick = onBackgroundSettings,
                    headlineContent = { Text(stringResource(R.string.automation_background_settings)) },
                    trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                )
            }
        }
    }
}
