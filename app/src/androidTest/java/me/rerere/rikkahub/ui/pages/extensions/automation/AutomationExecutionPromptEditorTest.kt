package me.rerere.rikkahub.ui.pages.extensions.automation

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import kotlinx.serialization.json.buildJsonObject
import me.rerere.rikkahub.data.automation.PromptMode
import me.rerere.rikkahub.data.automation.RecordedCall
import me.rerere.rikkahub.data.automation.TaskBranchRule
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.data.automation.TaskExecutionPrompt
import me.rerere.rikkahub.data.automation.TaskFlow
import me.rerere.rikkahub.data.automation.TaskNode
import me.rerere.rikkahub.data.automation.TaskRuleKind
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Assert.assertEquals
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
                        definition = TaskDefinition(executionPrompts = listOf(prompt)),
                        taskId = "editor-test",
                        onChange = { error("查看和取消不应修改提示词") },
                    )
                }
            }
        }
        ui.onNodeWithText("执行步骤").assertIsDisplayed()
        ui.onNodeWithText("检查库存").assertDoesNotExist()
        ui.onNodeWithText("Markdown").performClick()
        ui.onNodeWithText("检查库存").assertIsDisplayed()
        ui.onNodeWithText("AI 试运行").assertDoesNotExist()
        ui.onNodeWithText("取消").performClick()

        ui.onNodeWithText("执行步骤").performClick()
        ui.onNodeWithText("AI 试运行").assertDoesNotExist()
        ui.onNodeWithText("1. check_stock").assertIsDisplayed()
        ui.onNodeWithText("检查库存").assertDoesNotExist()
        ui.onNodeWithText("文件").assertDoesNotExist()
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithText("执行步骤").assertIsDisplayed()
        ui.onNodeWithText("1. check_stock").assertDoesNotExist()
    }

    @Test
    fun renamingFromMarkdownKeepsStepsAndLinks() {
        val prompt = TaskExecutionPrompt("巡检", "检查库存", steps = listOf(RecordedCall("check_stock", buildJsonObject {})))
        val action = TaskNode.Action("check", "巡检", nextNodeId = "result")
        val result = TaskNode.Action("result", "汇总")
        val definition = mutableStateOf(
            TaskDefinition(
                executionPrompts = listOf(prompt, TaskExecutionPrompt("汇总", "统计库存")),
                flow = TaskFlow(listOf(action, result)),
            ),
        )
        ui.setContent {
            CompositionLocalProvider(LocalSettings provides Settings()) {
                MaterialTheme {
                    AutomationExecutionPromptEditor(
                        definition = definition.value,
                        taskId = "rename-test",
                        onChange = { definition.value = it },
                    )
                }
            }
        }

        ui.onAllNodesWithText("Markdown")[0].performClick()
        ui.onNode(hasSetTextAction()).performTextReplacement("夜间巡检")
        ui.onNodeWithText("完成").performClick()

        ui.runOnIdle {
            assertEquals(prompt.copy(name = "夜间巡检"), definition.value.executionPrompts.first())
            assertEquals(listOf(action.copy(promptName = "夜间巡检"), result), definition.value.flow?.nodes)
        }
    }

    @Test
    fun branchConditionsAndDestinationsAreVisibleBeforeEditing() {
        val definition = TaskDefinition(
            executionPrompts = listOf(TaskExecutionPrompt("巡检", "检查库存")),
            flow = TaskFlow(
                listOf(
                    TaskNode.Branch(
                        id = "branch",
                        name = "分时处理",
                        rules = listOf(TaskBranchRule(TaskRuleKind.TIME, "check", value = "06:00", endValue = "07:00")),
                    ),
                    TaskNode.Action("check", "巡检"),
                ),
            ),
        )
        ui.setContent {
            MaterialTheme {
                AutomationExecutionPromptEditor(
                    definition = definition,
                    taskId = "branch-test",
                    onChange = { error("预览节点不应修改任务") },
                )
            }
        }

        ui.onNodeWithText("任务开始").assertIsDisplayed()
        ui.onNodeWithText("06:00–07:00", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("否则", useUnmergedTree = true).assertIsDisplayed()
        ui.onAllNodesWithText("巡检", useUnmergedTree = true).assertCountEquals(2)
        ui.onAllNodesWithText("结束任务", useUnmergedTree = true).assertCountEquals(2)
        ui.onNodeWithText("分时处理").performClick()
        ui.onNodeWithText("开始时间").assertIsDisplayed()
        ui.onNodeWithText("结束时间").assertIsDisplayed()
    }

    @Test
    fun directNodeShowsNextRouteAndCanAppendOutput() {
        val prompt = TaskExecutionPrompt("巡检", "检查库存", PromptMode.DIRECT, listOf(RecordedCall("check_stock", buildJsonObject {})))
        val check = TaskNode.Action("check", "巡检")
        val definition = mutableStateOf(TaskDefinition(executionPrompts = listOf(prompt), flow = TaskFlow(listOf(check))))
        ui.setContent {
            MaterialTheme {
                AutomationExecutionPromptEditor(definition.value, "output-test") { definition.value = it }
            }
        }

        ui.onNodeWithText("下一步", useUnmergedTree = true).assertIsDisplayed().performClick()
        ui.onNodeWithText("设置下一步").assertIsDisplayed()
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithText("添加节点").performClick()
        ui.onNodeWithText("输出文本").performClick()
        ui.onNodeWithText("工具来源 · 最后调用的工具").performClick()
        ui.onNodeWithText("check_stock").performClick()
        ui.onAllNodesWithText("JSON 字段（可选）", useUnmergedTree = true)[0].assertIsDisplayed()
        ui.onNodeWithText("添加", substring = false).performClick()

        ui.runOnIdle {
            val nodes = checkNotNull(definition.value.flow).nodes
            val output = nodes.last() as TaskNode.Output
            assertEquals("check_stock", output.toolName)
            assertEquals(check.copy(nextNodeId = output.id), nodes.first())
        }
    }
}
