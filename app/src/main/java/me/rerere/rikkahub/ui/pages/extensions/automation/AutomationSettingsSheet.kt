package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.automation_settings_title), style = MaterialTheme.typography.titleLargeEmphasized)
            Text(stringResource(R.string.automation_ai_approval_desc), style = MaterialTheme.typography.bodyMedium)
            CardGroup(title = { Text(stringResource(R.string.automation_ai_approval_title)) }) {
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
                )
            }
        }
    }
}
