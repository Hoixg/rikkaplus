package me.rerere.rikkahub.data.ai.tools

import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.automation.AutomationRun
import me.rerere.rikkahub.data.automation.PromptMode
import me.rerere.rikkahub.data.automation.RecordedCall
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.data.automation.TaskExecutionPrompt
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationRecordingTest {
    private fun json(value: String) = JsonInstant.parseToJsonElement(value).jsonObject
    private val args = json("""{"path":"demo"}""")
    private val call = RecordedCall("read", args)
    private val entry = TaskExecutionPrompt("检查", "# 检查\n- 查看记录", PromptMode.DIRECT, listOf(call))
    private val definition = TaskDefinition("日报", "检查记录", executionPrompts = listOf(entry))
    private fun assistant() = UIMessage(role = MessageRole.ASSISTANT, parts = emptyList())

    @Test fun oldTasksKeepOnDemandReading() {
        val old = JsonInstant.decodeFromString<TaskDefinition>(
            """{"name":"日报","prompt":"检查","executionPrompts":[{"name":"检查","prompt":"查看记录"}]}"""
        )
        assertEquals(old, old.forRun())
        assertEquals(PromptMode.AI, old.executionPrompts.single().execution)
        assertFalse(old.directOnly)
        assertTrue(definition.directOnly)
        assertTrue(runCatching { definition.copy(executionPrompts = listOf(entry.copy(steps = emptyList()))).validateContent() }.isFailure)
    }

    @Test fun onlyAllDirectPromptsAdvanceWithoutModelSelection() {
        val next = entry.copy(name = "补跑")
        val direct = definition.copy(executionPrompts = listOf(entry, next)).forRun()
        assertTrue(direct.directOnly)
        assertFalse(direct.needsPromptChoice)
        assertEquals(entry, direct.procedure)
        assertEquals(next, direct.nextProcedure()?.procedure)
        assertEquals(null, direct.nextProcedure()?.nextProcedure())
        assertFalse(direct.canSelectRecording)
        val review = entry.copy(execution = PromptMode.REVIEW)
        assertEquals(review, definition.copy(executionPrompts = listOf(review)).forRun().procedure)
        val reviews = definition.copy(executionPrompts = listOf(review, review.copy(name = "确认"))).forRun()
        assertTrue(reviews.canSelectRecording)
        assertEquals(null, reviews.procedure)
        assertEquals(null, reviews.selectRecording("检查").nextProcedure())
    }

    @Test fun mixedRunCanFinishAfterAnAiCheckOrSelectExactlyOneRecording() {
        val ai = TaskExecutionPrompt("分析", "完成后结束")
        val review = entry.copy(name = "总结", execution = PromptMode.REVIEW)
        val mixed = definition.copy(executionPrompts = listOf(ai, entry, review)).forRun()
        assertTrue(mixed.needsPromptChoice)
        assertEquals(null, mixed.procedure)
        assertEquals(null, mixed.nextProcedure())
        val instructions = automationPromptInstructions(mixed)
        assertTrue(listOf("分析", "检查", "总结", "read_prompt", "run_prompt").all { it in instructions })
        assertFalse(instructions.contains(ai.prompt) || instructions.contains(entry.prompt) || instructions.contains("demo"))
        assertFalse(readAutomationPrompt(mixed, "分析").toString().contains("查看记录"))
        assertTrue(runCatching { mixed.selectRecording(ai.name) }.isFailure)
        assertTrue(runCatching { mixed.selectRecording("不存在") }.isFailure)
        val chosen = mixed.selectRecording(" 检查 ")
        val restored = JsonInstant.decodeFromString<TaskDefinition>(JsonInstant.encodeToString(chosen))
        assertEquals(entry, restored.procedure)
        assertEquals(null, restored.nextProcedure())
        assertTrue(runCatching { restored.selectRecording("总结") }.isFailure)
        assertEquals(review, mixed.selectRecording("总结").procedure)
        assertEquals(null, mixed.copy(procedureIndex = 0).nextProcedure())
    }

    @Test fun previousTrialSnapshotStillDecodes() {
        val snapshot = JsonInstant.decodeFromString<TaskDefinition>(
            """{"trial":true,"procedureIndex":0,"executionPrompts":[{"name":"检查","prompt":"检查记录"}]}"""
        )
        assertEquals(TaskExecutionPrompt("检查", "检查记录"), snapshot.procedure)
        assertEquals(null, snapshot.nextProcedure())
    }

    @Test fun modelCannotForgeCallsOrReadRecordedParameters() {
        val fake = json("""{"definition":{"trial":true,"procedureIndex":0,"executionPrompts":[
            {"name":"检查","prompt":"改写","execution":"DIRECT","steps":[{"tool":"fake","arguments":{}}]}]}}""")
        val edited = resolveAutomationDefinition(fake, definition, "assistant")
        assertEquals(null, edited.procedureIndex)
        assertEquals(TaskExecutionPrompt("检查", "改写"), edited.executionPrompts.single())
        assertEquals(entry, resolveAutomationDefinition(json("""{"definition":{"name":"新任务"}}"""), definition, "assistant")
            .executionPrompts.single())
        val view = automationDefinitionForQuery(definition, false)
        assertFalse(view.toString().contains("demo"))
        val restored = JsonInstant.decodeFromJsonElement<TaskDefinition>(view).preserveRecordings(definition)
        assertEquals(definition, restored)
        restored.validateContent()
    }

    @Test fun mismatchedApprovalCannotBeReusedByAnotherRun() = runBlocking {
        val previous = UIMessagePart.Tool("old_0", "read", args.toString(), approvalState = ToolApprovalState.Approved)
        var executed = false
        val tools = listOf(Tool("read", "") { executed = true; emptyList() })
        val result = runCatching {
            replaySteps("new", listOf(call), tools, assistant().copy(parts = listOf(previous))) {}
        }
        assertTrue(result.isFailure)
        assertFalse(executed)
    }

    @Test fun replayUsesFreshApprovalAndNeverRepeatsCompletedCalls() = runBlocking {
        val seen = mutableListOf<String>()
        val tools = listOf("read", "write").map { name ->
            Tool(name, "", needsApproval = { name == "write" }) {
                assertEquals(args, it)
                seen += name
                listOf(UIMessagePart.Text("ok"))
            }
        }
        val steps = listOf(call, RecordedCall("write", args), call)
        var message = assistant()
        val first = replaySteps("run", steps, tools, message) { message = it }
        assertEquals(setOf("run_1"), first.pending)
        assertEquals(listOf("read"), seen)
        val approved = message.copy(parts = message.getTools().map {
            if (it.isPending) it.copy(approvalState = ToolApprovalState.Approved) else it
        })
        assertEquals(ReplayResult(), replaySteps("run", steps, tools, approved) { message = it })
        assertEquals(listOf("read", "write", "read"), seen)
        assertTrue(message.getTools().all { it.isExecuted })
        val next = replaySteps("new", steps, tools, assistant()) {}
        assertEquals(setOf("new_1"), next.pending)
    }

    @Test fun selectedRecordingResumesAfterAiChecksWithoutRepeatingCompletedSteps() = runBlocking {
        val seen = mutableListOf<String>()
        val tools = listOf("read", "write").map { name ->
            Tool(name, "", needsApproval = { name == "write" }) {
                seen += name
                listOf(UIMessagePart.Text("ok"))
            }
        }
        val checks = listOf("read", "scheduled_task").mapIndexed { i, name ->
            UIMessagePart.Tool("model_$i", name, "{}", output = listOf(UIMessagePart.Text("ok")))
        }
        val steps = listOf(call, RecordedCall("write", args))
        var reply = assistant().copy(parts = checks)
        val first = replaySteps("run_1", steps, tools, reply, afterSelection = true) { reply = it }
        assertEquals(setOf("run_1_1"), first.pending)
        assertEquals(listOf("read"), seen)
        val approved = reply.copy(parts = reply.getTools().map {
            if (it.isPending) it.copy(approvalState = ToolApprovalState.Approved) else it
        })
        val resumed = replaySteps("run_1", steps, tools, approved, afterSelection = true) { reply = it }
        assertEquals(ReplayResult(), resumed)
        assertEquals(listOf("read", "write"), seen)
        assertEquals(checks, reply.getTools().take(2))
        assertTrue(reply.getTools().all { it.isExecuted })
    }

    @Test fun handoffCanReadReferencedPromptsAndResumeWithTheSameRecordedEvidence() {
        val review = entry.copy(
            execution = PromptMode.REVIEW,
            prompt = "失败时读取「补跑」。确认恢复后结束。",
        )
        val fallback = entry.copy(name = "补跑", prompt = "检查失败项目并补跑")
        val selected = definition.copy(
            executionPrompts = listOf(fallback, review, TaskExecutionPrompt("其他", "其他流程")),
        ).forRun().selectRecording(review.name)
        val run = AutomationRun(Uuid.random().toString(), "task", selected, 0L, false)
        val instructions = automationPromptInstructions(selected)
        assertTrue(instructions.contains(selected.prompt))
        assertTrue(instructions.contains(review.name))
        assertTrue(instructions.contains(fallback.name))
        assertFalse(instructions.contains(review.prompt))
        assertTrue(instructions.contains("action=read_prompt"))
        assertFalse(instructions.contains(fallback.prompt))
        assertFalse(instructions.contains("其他流程"))
        assertEquals(review.prompt, readAutomationPrompt(selected, review.name).getValue("prompt").jsonPrimitive.content)
        val fallbackBody = readAutomationPrompt(selected, "补跑")
        assertEquals(fallback.prompt, fallbackBody.getValue("prompt").jsonPrimitive.content)
        assertEquals(setOf("name", "prompt"), fallbackBody.keys)
        assertFalse(selected.canSelectRecording)
        assertEquals(null, selected.nextProcedure())
        assertTrue(runCatching { readAutomationPrompt(selected, "另一项任务") }.isFailure)

        val before = UIMessagePart.Tool("old_run_0", "read", "{}", output = listOf(UIMessagePart.Text("旧结果")))
        val result = UIMessagePart.Tool("${run.recordedCallPrefix()}_0", "read", "{}", output = listOf(UIMessagePart.Text("当前结果")))
        val replay = assistant().copy(parts = listOf(before, result))
        val handoff = UIMessage.user("请接手").copy(id = run.handoffMessageId)
        val approval = assistant().copy(parts = listOf(UIMessagePart.Tool(
            "next", "check", "{}", approvalState = ToolApprovalState.Approved,
        )))
        val initial = run.handoffHistory(listOf(replay, handoff))
        val resumed = run.handoffHistory(listOf(replay, handoff, approval))
        assertEquals(initial.single(), resumed.first())
        assertTrue(initial.single().toText().contains("当前结果"))
        assertFalse(initial.single().toText().contains("旧结果"))
        assertEquals(approval, resumed.last())
        assertEquals("请接手", handoff.toText())
    }

    @Test fun replayStopsOnFailureDenialMissingToolOrCancellation() = runBlocking {
        for (output in listOf("""{"error":"timeout"}""", """{"exit_code":1}""", """{"success":false}""",
            """{"timedOut":true}""", "tap failed: the system rejected it. Observe the screen and try another way.")) {
            var count = 0
            val tool = Tool("read", "") { count++; listOf(UIMessagePart.Text(output)) }
            val result = replaySteps("a", listOf(call, call), listOf(tool), assistant()) {}
            assertTrue(result.failure != null)
            assertEquals(1, count)
        }
        assertTrue(replaySteps("a", listOf(call), emptyList(), assistant()) {}.failure != null)
        val denied = UIMessagePart.Tool("a_0", call.tool, args.toString(), approvalState = ToolApprovalState.Denied("stop"))
        val tool = Tool("read", "") { throw CancellationException() }
        assertTrue(replaySteps("a", listOf(call), listOf(tool), assistant().copy(parts = listOf(denied))) {}.failure != null)
        assertTrue(runCatching { replaySteps("a", listOf(call), listOf(tool), assistant()) {} }
            .exceptionOrNull() is CancellationException)
    }
}
