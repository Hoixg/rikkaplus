package me.rerere.rikkahub.data.ai.tools

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.agent.runPendingTools
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.data.automation.PromptMode
import me.rerere.rikkahub.data.automation.RecordedCall
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.data.automation.TaskExecutionPrompt
import me.rerere.rikkahub.data.automation.TaskFlow
import me.rerere.rikkahub.data.automation.TaskNode
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock

class AutomationStepSelectionTest {
    private fun json(text: String) = JsonInstant.parseToJsonElement(text).jsonObject
    private val assistant = "11111111-1111-4111-8111-111111111111"
    private val id = "22222222-2222-4222-8222-222222222222"
    private val call = RecordedCall("read", json("""{"path":"test"}"""))
    private val prior = listOf(call, call.copy(tool = "second"), call.copy(tool = "third"))
    private val prompt = TaskExecutionPrompt("检查", "# 检查", PromptMode.DIRECT, prior)
    private val task = AutomationTask(id, assistant, TaskDefinition("日报", "检查", assistant,
        executionPrompts = listOf(prompt)), true, "v1", 10, 1, 1)
    private val success = UIMessagePart.Tool("one", call.tool, call.arguments.toString(),
        output = listOf(UIMessagePart.Text("ok")), startedAt = Clock.System.now(), finishedAt = Clock.System.now())
    private val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(success))
    private fun create(steps: String, messages: List<UIMessage>) = prepareAutomationMutation(json("""
        {"action":"create","id":"$id","definition":{"name":"日报","prompt":"检查","schedule":{},
          "executionPrompts":[{"name":"检查","prompt":"# 检查"}]},
          "recordings":[{"prompt_name":"检查","execution":"REVIEW","steps":$steps}]}
    """), null, assistant, messages)

    private fun update(selection: String, messages: List<UIMessage> = emptyList()) = prepareAutomationMutation(json("""
        {"action":"update","id":"$id","revision":"v1","recordings":[{"prompt_name":"检查",$selection}]}
    """), task, assistant, messages)

    @Test fun ordinaryChatCreatesWithReferencesAndVerifiedUploadsInOneApproval() = runBlocking {
        var history = message.copy(parts = listOf(success.copy(output = emptyList(), startedAt = null, finishedAt = null)))
        var count = 0
        runPendingTools(history, listOf(Tool("read", "") { count++; listOf(UIMessagePart.Text("ok")) })) { history = it }
        val ref = listAutomationSteps(listOf(history), null, 0).getValue("steps").jsonArray.single()
            .jsonObject.getValue("ref").jsonPrimitive.content
        for (steps in listOf("""[{"ref":"$ref"}]""", """[{"tool":"read","arguments":{"path":"test"}}]""")) {
            val prepared = create(steps, listOf(history))
            assertTrue(prepared.getValue("step_preview").toString().contains("执行后 AI 接手"))
            val snapshot = JsonInstant.decodeFromString<JsonObject>(JsonInstant.encodeToString(prepared))
            val saved = snapshot.preparedDefinition(null, listOf(history))
            saved.validate()
            assertEquals(prompt.copy(steps = listOf(call), execution = PromptMode.REVIEW), saved.executionPrompts.single())
            assertTrue(runCatching { snapshot.preparedDefinition(null, emptyList()) }.isFailure)
            assertTrue(automationNeedsApproval("create", emptySet()))
        }
        assertEquals(1, count)
    }

    @Test fun creationRejectsMissingFailedAndFabricatedSteps() {
        val steps = """[{"tool":"read","arguments":{"path":"test"}}]"""
        for (bad in listOf(
            message.copy(role = MessageRole.USER),
            message.copy(isSynthetic = true),
            message.copy(parts = listOf(success.copy(approvalState = ToolApprovalState.Denied("denied")))),
            message.copy(parts = listOf(success.copy(finishedAt = null))),
            message.copy(parts = listOf(success.copy(output = listOf(UIMessagePart.Text("""{"success":false}"""))))),
        )) assertTrue(runCatching { create(steps, listOf(bad)) }.isFailure)
        assertTrue(runCatching { create("""[{"tool":"read","arguments":{"path":"different"}}]""", listOf(message)) }.isFailure)
        assertTrue(runCatching { create("""[{"ref":"s1.1"}]""", listOf(message)) }.isFailure)
        assertTrue(runCatching { create("[]", listOf(message)) }.isFailure)
    }

    @Test fun editCanDropReorderAndReplaceWithoutReexecutingUnchangedCalls() {
        val saved = listAutomationSteps(emptyList(), task.definition, 0).getValue("steps").jsonArray
        assertEquals("s1.3", saved.last().jsonObject.getValue("ref").jsonPrimitive.content)
        val prepared = update("""
            "steps":[{"ref":"s1.3"},{"tool":"read","arguments":{"path":"test"}},{"ref":"s1.1"}]
        """, listOf(message))
        val updated = prepared.preparedDefinition(task.definition, listOf(message))
        assertEquals(listOf(prior[2], call, prior[0]), updated.executionPrompts.single().steps)
        assertEquals(PromptMode.DIRECT, updated.executionPrompts.single().execution)
        assertEquals(task.definition.schedule, updated.schedule)
        val changes = prepared.getValue("task_changes").jsonArray.single().jsonObject
        assertEquals("执行步骤 · 检查", changes.getValue("field").jsonPrimitive.content)
        assertTrue(changes.getValue("preview").jsonPrimitive.content.contains("-second"))
        assertEquals(prepared, prepareAutomationMutation(prepared, task, assistant, listOf(message)))
        assertTrue(runCatching { prepareAutomationMutation(prepared, task.copy(revision = "v2"), assistant) }.isFailure)
    }

    @Test fun uploadingStepsPreservesTheNodeAndItsRoute() {
        val flow = TaskFlow(listOf(TaskNode.Action("a", prompt.name)))
        val routed = task.copy(definition = task.definition.copy(flow = flow))
        val requested = json("""
            {"action":"update","id":"$id","revision":"v1",
             "definition":{"flow":null,"flowNodeId":"wrong"},
             "recordings":[{"prompt_name":"检查","steps":[{"ref":"s1.3"},{"ref":"s1.1"}]}]}
        """)
        val prepared = prepareAutomationMutation(requested, routed, assistant)
        val updated = prepared.preparedDefinition(routed.definition, emptyList())
        assertEquals(flow, updated.flow)
        assertEquals(null, updated.flowNodeId)
        assertEquals(listOf(prior[2], prior[0]), updated.executionPrompts.single().steps)
        updated.validate()
        assertEquals("a", updated.forRun().flowNodeId)
        assertEquals(updated.executionPrompts.single(), updated.forRun().procedure)
    }

    @Test fun modeChangeKeepsStepsAndExplicitClearReturnsToAI() {
        val review = update(""""execution":"REVIEW"""").preparedDefinition(task.definition, emptyList())
        assertEquals(prompt.copy(execution = PromptMode.REVIEW), review.executionPrompts.single())
        val clear = update(""""steps":[]""").preparedDefinition(task.definition, emptyList())
        assertEquals(TaskExecutionPrompt(prompt.name, prompt.prompt), clear.executionPrompts.single())
    }

    @Test fun editingMarkdownAndUploadingVerifiedStepsKeepsTheExistingReplayMode() {
        val input = json("""
            {"action":"update","id":"$id","revision":"v1",
             "prompt_edits":[{"prompt_name":"检查","old_text":"# 检查","new_text":"# 检查库存"}],
             "recordings":[{"prompt_name":"检查","steps":[{"tool":"read","arguments":{"path":"test"}}]}]}
        """)
        val prepared = prepareAutomationMutation(input, task, assistant, listOf(message))
        val saved = prepared.preparedDefinition(task.definition, listOf(message))
        assertEquals(prompt.copy(prompt = "# 检查库存", steps = listOf(call)), saved.executionPrompts.single())

        val result = taskSummary(task.copy(definition = saved), includeExecutionNodes = true)
        assertEquals(
            json("""{"name":"检查","execution":"DIRECT","saved_steps":1}"""),
            result.getValue("execution_nodes").jsonArray.single(),
        )
        assertFalse("execution_nodes" in taskSummary(task))
    }

    @Test fun anExplicitReplayModeCannotSilentlySaveAnEmptyPrompt() {
        val input = json("""
            {"action":"create","id":"$id","definition":{"name":"日报","prompt":"检查","schedule":{},
             "executionPrompts":[{"name":"检查","prompt":"# 检查","execution":"DIRECT"}]}}
        """)
        val error = runCatching { prepareAutomationMutation(input, null, assistant, listOf(message)) }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("recordings"))
    }

    @Test fun paginationAndNewCallsDoNotChangeAnApprovedReference() {
        val messages = List(23) { message.copy(id = kotlin.uuid.Uuid.random()) }
        val page = listAutomationSteps(messages, null, 0)
        assertEquals("20", page.getValue("next_offset").toString())
        assertEquals(3, listAutomationSteps(messages, null, 20).getValue("steps").jsonArray.size)
        val ref = page.getValue("steps").jsonArray.last().jsonObject.getValue("ref")
        val prepared = create("""[{"ref":$ref}]""", messages)
        val extra = message.copy(parts = listOf(success.copy(toolName = "new")))
        assertEquals(listOf(call), prepared.preparedDefinition(null, messages + extra).executionPrompts.single().steps)
        assertTrue(runCatching { prepared.preparedDefinition(null, messages.dropLast(1) + extra) }.isFailure)
    }

    @Test fun stepDiscoveryOnlyExistsInOrdinaryChat() {
        assertTrue(AUTOMATION_LIST_STEPS in automationActionsFor(null))
        assertFalse(automationNeedsApproval(AUTOMATION_LIST_STEPS, emptySet()))
        assertTrue(runCatching { requireAutomationAction(AUTOMATION_LIST_STEPS, setOf("x")) }.isFailure)
        val excluded = listOf("scheduled_task", "trial_steps", "termux_session_send", "media_generate", "ask_user")
        val chat = message.copy(parts = excluded.map { success.copy(toolName = it) })
        assertTrue(listAutomationSteps(listOf(chat), null, 0).getValue("steps").jsonArray.isEmpty())
    }
}
