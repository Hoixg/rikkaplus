package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.serialization.json.buildJsonObject
import me.rerere.rikkahub.data.automation.RecordedCall
import me.rerere.rikkahub.data.automation.TaskExecutionPrompt
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Rule
import org.junit.Test

class AutomationExecutionPromptEditorTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun markdownAndExecutionStepsOpenSeparately() {
        val prompt = TaskExecutionPrompt("巡检", "检查库存", steps = listOf(RecordedCall("check_stock", buildJsonObject {})))
        val settings = Settings()
        ui.setContent {
            CompositionLocalProvider(LocalSettings provides settings) {
                MaterialTheme {
                    AutomationExecutionPromptEditor(
                        prompts = listOf(prompt),
                        taskId = "editor-test",
                        onChange = { error("查看和取消不应修改提示词") },
                    )
                }
            }
        }
        ui.onNodeWithText("任务内容.md").assertDoesNotExist()
        ui.onNodeWithText("巡检").performClick()
        ui.onNodeWithText("执行步骤").assertIsDisplayed()
        ui.onNodeWithText("检查库存").assertDoesNotExist()
        ui.onNodeWithText("任务内容.md").performClick()
        ui.onNodeWithText("检查库存").assertIsDisplayed()
        ui.onNodeWithText("AI 试运行").assertDoesNotExist()
        ui.onNodeWithText("取消").performClick()

        ui.onNodeWithText("执行步骤").performClick()
        ui.onNodeWithText("AI 试运行").assertDoesNotExist()
        ui.onNodeWithText("1. check_stock").assertIsDisplayed()
        ui.onNodeWithText("检查库存").assertDoesNotExist()
        ui.onNodeWithText("导入").assertDoesNotExist()
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithText("巡检").performClick()
        ui.onNodeWithText("执行步骤").assertDoesNotExist()
    }
}
