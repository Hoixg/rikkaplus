package me.rerere.rikkahub.data.automation

import me.rerere.rikkahub.data.model.Conversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class AutomationTaskTest {
    private val definition = TaskDefinition(
        name = "task",
        prompt = "old prompt",
        assistantId = "11111111-1111-4111-8111-111111111111",
        schedule = TaskSchedule(ScheduleKind.INTERVAL, intervalMinutes = 15),
    )
    private val task =
        AutomationTask("task-id", definition.assistantId, definition, true, "old-revision", 1_801_000, 1000, 1000)

    @Test fun `chat shortcut matches only tasks set to continue the current conversation`() {
        val conversation = Conversation.ofId(Uuid.random(), Uuid.parse(definition.assistantId))
        val bound = definition.copy(mode = TaskMode.FOLLOW_UP, conversationId = conversation.id.toString())

        assertTrue(bound.continuesConversation(conversation))
        assertFalse(bound.copy(conversationId = null).continuesConversation(conversation))
        assertFalse(bound.continuesConversation(conversation.copy(id = Uuid.random())))
        assertFalse(bound.continuesConversation(conversation.copy(assistantId = Uuid.random())))
        assertFalse(bound.copy(mode = TaskMode.NEW_CHAT).continuesConversation(conversation))
        assertFalse(bound.copy(mode = TaskMode.REGENERATE).continuesConversation(conversation))
    }

    @Test fun `single prompts and named prompts use the existing definition format`() {
        val saved = AutomationConverters.decodeDefinition("""{"prompt":"旧任务说明"}""")
        assertEquals("旧任务说明", saved.prompt)
        assertTrue(saved.executionPrompts.isEmpty())

        val named = definition.copy(executionPrompts = listOf(
            TaskExecutionPrompt("早间检查", "检查当天的运行结果"),
            TaskExecutionPrompt("异常补跑", "仅在结果异常时补跑"),
        ))
        named.validate()
        assertEquals(named, AutomationConverters.decodeDefinition(AutomationConverters.encodeDefinition(named)))
        assertTrue(runCatching { named.copy(prompt = "").validateContent() }.isFailure)
        assertTrue(runCatching {
            named.copy(executionPrompts = listOf(TaskExecutionPrompt(" Report ", "A"), TaskExecutionPrompt("report", "B")))
                .validateContent()
        }.isFailure)
    }

    @Test fun `triggered task cannot chain even if its saved setting allows it`() {
        val sourceTask = task.copy(definition = definition.copy(allowedTriggerTaskIds = setOf("fallback")))
        val parent = AutomationRun("run-id", sourceTask.id, sourceTask.definition, 1000, false, RunState.RUNNING)
        val target = task.copy(id = "fallback", definition = definition.copy(allowedTriggerTaskIds = setOf(task.id)))
        val childDefinition = parent.definitionForTriggeredTask(target, sourceTask)
        assertEquals(definition.copy(isTriggeredRun = true), childDefinition)
        assertEquals(setOf(task.id), target.definition.allowedTriggerTaskIds)

        val restored = AutomationConverters.decodeDefinition(AutomationConverters.encodeDefinition(childDefinition))
        val child = AutomationRun("child", target.id, restored, 1000, true, RunState.RUNNING)
        assertTrue(runCatching { child.definitionForTriggeredTask(sourceTask, target) }.isFailure)
        assertTrue(runCatching { parent.definitionForTriggeredTask(task, sourceTask) }.isFailure)
        assertTrue(runCatching { parent.definitionForTriggeredTask(target.copy(id = "unselected"), sourceTask) }.isFailure)
        assertTrue(runCatching { parent.definitionForTriggeredTask(target.copy(assistantId = "other"), sourceTask) }.isFailure)
        assertTrue(runCatching { parent.copy(state = RunState.SUCCESS).definitionForTriggeredTask(target, sourceTask) }.isFailure)
    }

    @Test fun `removing a selected task revokes it for the current run and additions apply to new runs`() {
        val saved = definition.copy(allowedTriggerTaskIds = setOf("removed", "kept"))
        val run = AutomationRun("run-id", task.id, saved, 1000, false, RunState.RUNNING)
        val updated = task.copy(definition = definition.copy(allowedTriggerTaskIds = setOf("kept", "new")))
        assertEquals(setOf("kept"), run.allowedTriggerTaskIds(updated))
        assertTrue(runCatching { run.definitionForTriggeredTask(task.copy(id = "removed"), updated) }.isFailure)
        assertTrue(runCatching { run.definitionForTriggeredTask(task.copy(id = "new"), updated) }.isFailure)
        assertEquals(definition.copy(isTriggeredRun = true), run.definitionForTriggeredTask(task.copy(id = "kept"), updated))
    }

    @Test fun `trigger node queues only its current user-selected target`() {
        val node = TaskNode.Trigger("trigger", "22222222-2222-4222-8222-222222222222", "补跑")
        val source = task.copy(definition = definition.copy(prompt = "", flow = TaskFlow(listOf(node))))
        source.definition.validate()
        assertTrue(source.definition.directOnly)
        val target = task.copy(id = node.taskId)
        val run = AutomationRun("run-id", source.id, source.definition.forRun(), 1000, false, RunState.RUNNING)
        val restored = AutomationConverters.decodeDefinition(AutomationConverters.encodeDefinition(run.definition))
        assertEquals(node, restored.flow?.nodes?.single())
        assertEquals(node.id, restored.flowNodeId)
        assertTrue(run.definitionForTriggeredTask(target, source, node.id).isTriggeredRun)
        assertThrows(IllegalArgumentException::class.java) { run.definitionForTriggeredTask(target, source) }
        assertThrows(IllegalArgumentException::class.java) { run.definitionForTriggeredTask(target, source, "other-node") }
        assertThrows(IllegalArgumentException::class.java) {
            run.definitionForTriggeredTask(target.copy(id = "different-target"), source, node.id)
        }
        assertThrows(IllegalArgumentException::class.java) {
            run.definitionForTriggeredTask(target, source.copy(definition = definition), node.id)
        }
        assertThrows(IllegalArgumentException::class.java) {
            run.copy(definition = restored.copy(isTriggeredRun = true)).definitionForTriggeredTask(target, source, node.id)
        }
    }

    @Test fun `only explicit target IDs grant permission after restoring a task definition`() {
        assertTrue(AutomationConverters.decodeDefinition("{}").allowedTriggerTaskIds.isEmpty())
        assertTrue(AutomationConverters.decodeDefinition("""{"allowRunningOtherTasks":true}""").allowedTriggerTaskIds.isEmpty())
        val selected = definition.copy(allowedTriggerTaskIds = setOf("fallback-b", "fallback-c"))
        assertEquals(selected, AutomationConverters.decodeDefinition(AutomationConverters.encodeDefinition(selected)))
    }

    @Test fun `AI trigger uses the current node and only exposes its user-selected target`() {
        val target = task.copy(id = "22222222-2222-4222-8222-222222222222")
        val other = task.copy(id = "33333333-3333-4333-8333-333333333333")
        val trigger = TaskNode.Trigger(
            "fallback", target.id, "补跑", execution = TriggerMode.AI, condition = "巡检失败时触发",
        )
        val source = task.copy(definition = definition.copy(
            flow = TaskFlow(listOf(trigger)),
            allowedTriggerTaskIds = setOf(other.id),
        ))
        source.definition.validate()
        assertFalse(source.definition.directOnly)
        val snapshot = source.definition.forRun()
        val restored = AutomationConverters.decodeDefinition(AutomationConverters.encodeDefinition(snapshot))
        assertEquals(trigger, restored.activeAiTrigger)
        val run = AutomationRun("run-id", source.id, restored, 1000, false, RunState.RUNNING)
        assertEquals(emptySet<String>(), run.allowedTriggerTaskIds(source))
        assertTrue(run.definitionForTriggeredTask(target, source, trigger.id).isTriggeredRun)
        assertThrows(IllegalArgumentException::class.java) { run.definitionForTriggeredTask(other, source) }
        assertThrows(IllegalArgumentException::class.java) { run.definitionForTriggeredTask(other, source, trigger.id) }
        val child = restored.copy(isTriggeredRun = true)
        assertNull(child.activeAiTrigger)
        assertTrue(child.directOnly)
        val legacy = AutomationConverters.decodeDefinition(
            """{"flow":{"nodes":[{"type":"trigger","id":"fallback","taskId":"${target.id}"}]}}"""
        ).forRun()
        assertTrue(legacy.directOnly)
        assertNull(legacy.activeAiTrigger)
    }

    @Test fun `reordering and deduplicating times preserves an unconsumed late alarm`() {
        val before = definition.copy(schedule = TaskSchedule(timesMinutes = listOf(600, 1080)))
        val calendar = task.copy(definition = before, nextRunAt = 1000)
        val after = before.copy(
            prompt = "new prompt",
            schedule = before.schedule.copy(timesMinutes = listOf(1080, 600, 600))
        )
        val updated = calendar.reconfigure(after, null, 2000, "revision")
        assertEquals(1000L, updated.nextRunAt)
        assertTrue(updated.enabled)
        assertTrue(TaskSchedule(timeMinutes = 600).sameTimingAs(TaskSchedule(timesMinutes = listOf(600))))
    }

    @Test fun `chosen date task stays enabled while later times remain and content editing retains them`() {
        val before = definition.copy(schedule = TaskSchedule(ScheduleKind.ONCE, atTimes = listOf(1000, 3000)))
        val calendar = task.copy(definition = before, nextRunAt = 3000)
        val after = before.copy(
            prompt = "new prompt",
            schedule = before.schedule.copy(atTimes = listOf(3000, 1000, 1000))
        )
        val updated = calendar.reconfigure(after, null, 2000, "revision")
        assertEquals(3000L, updated.nextRunAt)
        assertTrue(updated.enabled)
        assertNull(updated.definition.schedule.next(3000, 0))
    }

    @Test
    fun `editing content keeps the unconsumed slot even when its alarm is late`() {
        val edited = task.reconfigure(definition.copy(prompt = "new prompt"), null, 2_000_000, "new-revision")
        assertEquals(task.nextRunAt, edited.nextRunAt)
        assertEquals(task.createdAt, edited.createdAt)
        assertEquals("new prompt", edited.definition.prompt)
        assertEquals("new-revision", edited.revision)
        assertTrue(edited.enabled)
    }

    @Test
    fun `editing a consumed one time task keeps the latest disabled state`() {
        val consumed = task.copy(
            definition = definition.copy(schedule = TaskSchedule(ScheduleKind.ONCE, at = 1000)),
            enabled = false,
            nextRunAt = null
        )
        val edited = consumed.reconfigure(consumed.definition.copy(prompt = "new prompt"), null, 2000, "new-revision")
        assertFalse(edited.enabled)
        assertNull(edited.nextRunAt)
        assertTrue(runCatching { consumed.reconfigure(edited.definition, true, 2000, "new-revision") }.isFailure)
    }

    @Test
    fun `changing an interval keeps the original schedule anchor`() {
        val edited = task.reconfigure(
            definition.copy(schedule = definition.schedule.copy(intervalMinutes = 30)),
            null,
            2_000_000,
            "new-revision"
        )
        assertEquals(3_601_000L, edited.nextRunAt)
        assertEquals(1000L, edited.createdAt)
    }

    @Test
    fun `disabling while editing cancels future scheduling and keeps the run snapshot`() {
        val running = AutomationRun("run-id", task.id, task.definition, 1000, false, RunState.RUNNING)
        val edited = task.reconfigure(definition.copy(prompt = "new prompt"), false, 2000, "new-revision")
        assertFalse(edited.enabled)
        assertNull(edited.nextRunAt)
        assertEquals("old prompt", running.definition.prompt)
        assertEquals(RunState.RUNNING, running.state)
    }
}
