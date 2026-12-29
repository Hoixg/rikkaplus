package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.rikkahub.data.automation.AutomationRun
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.data.automation.PromptMode
import me.rerere.rikkahub.data.automation.RecordedCall
import me.rerere.rikkahub.data.automation.ScheduleKind
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.data.automation.TaskExecutionPrompt
import me.rerere.rikkahub.data.automation.TaskFlow
import me.rerere.rikkahub.data.automation.TaskMode
import me.rerere.rikkahub.data.automation.TaskNode
import me.rerere.rikkahub.data.automation.TriggerMode
import me.rerere.rikkahub.data.automation.selectDestination
import me.rerere.rikkahub.data.automation.TaskSchedule
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationToolEditingTest {
    private val assistantId = "11111111-1111-4111-8111-111111111111"
    private val definition = TaskDefinition(
        name = "检查服务器",
        prompt = "检查 CPU。\n检查磁盘。\n中文汇报。",
        assistantId = assistantId,
        mode = TaskMode.FOLLOW_UP,
        conversationId = "22222222-2222-4222-8222-222222222222",
        modelId = "33333333-3333-4333-8333-333333333333",
        schedule = TaskSchedule(
            kind = ScheduleKind.WEEKLY,
            timeMinutes = 600,
            timesMinutes = listOf(600, 1080),
            weekdays = setOf(1, 3),
            startDate = "2026-11-13",
            endDate = "2026-12-31",
        ),
        notify = false,
        resetContextBeforeRun = true,
    )

    private fun edit(arguments: String, current: TaskDefinition? = definition) =
        resolveAutomationDefinition(JsonInstant.parseToJsonElement(arguments).jsonObject, current, assistantId)

    private val taskId = "44444444-4444-4444-8444-444444444444"
    private val task get() = AutomationTask(taskId, assistantId, definition, true, "revision", 1000L, 0, 0)

    private fun prepare(action: String, changes: String = "{}", current: AutomationTask? = task): JsonObject =
        prepareAutomationMutation(buildJsonObject {
            put("action", action)
            put("id", taskId)
            put("revision", current?.revision)
            JsonInstant.parseToJsonElement(changes).jsonObject.forEach { (key, value) -> put(key, value) }
        }, current, assistantId)

    private fun changes(args: JsonObject): List<AutomationTaskChange> =
        JsonInstant.decodeFromJsonElement(args.getValue("task_changes"))

    @Test fun `renaming or replacing a prompt preserves every omitted field`() {
        assertEquals(definition.copy(name = "日报"), edit("""{"definition":{"name":"日报"}}"""))
        assertEquals(definition.copy(prompt = "新要求"), edit("""{"definition":{"prompt":"新要求"}}"""))
    }

    @Test fun `editing a flow cannot change a trigger node's user settings`() {
        val node = TaskNode.Trigger("trigger", taskId, "补跑")
        val linked = definition.copy(flow = TaskFlow(listOf(node)))
        fun updateFlow(next: TaskNode.Trigger, current: TaskDefinition): TaskDefinition = edit(
            """{"definition":{"flow":${JsonInstant.encodeToString(TaskFlow(listOf(next)))}}}""", current,
        )
        assertEquals(linked, updateFlow(node, linked))
        assertThrows(IllegalArgumentException::class.java) { updateFlow(node, definition) }
        assertThrows(IllegalArgumentException::class.java) { updateFlow(node.copy(taskId = assistantId), linked) }
        assertThrows(IllegalArgumentException::class.java) { updateFlow(node.copy(execution = TriggerMode.AI), linked) }
        assertThrows(IllegalArgumentException::class.java) { updateFlow(node.copy(condition = "always"), linked) }
    }

    @Test fun `a standalone AI trigger receives the task overview without execution prompt guidance`() {
        val node = TaskNode.Trigger(
            id = "retry", taskId = taskId, taskName = "补跑",
            execution = TriggerMode.AI, condition = "巡检失败时执行",
        )
        val snapshot = definition.copy(flow = TaskFlow(listOf(node))).forRun()
        assertEquals("Task overview:\n${snapshot.prompt}", automationPromptInstructions(snapshot).trimEnd())
    }

    @Test fun `a run sees names and reads one body from its frozen definition`() {
        val saved = definition.copy(executionPrompts = listOf(
            TaskExecutionPrompt("检查", "只查看当天结果"),
            TaskExecutionPrompt("补跑", "执行失败项目"),
        ))
        val run = AutomationRun("run", taskId, saved, 1000, true)
        val instructions = automationPromptInstructions(run.definition)
        assertTrue(instructions.contains("检查") && instructions.contains("补跑"))
        assertFalse(instructions.contains("只查看当天结果") || instructions.contains("执行失败项目"))
        assertEquals(
            saved.copy(executionPrompts = emptyList()),
            JsonInstant.decodeFromJsonElement<TaskDefinition>(automationDefinitionForQuery(saved, scheduled = true)),
        )
        val response = readAutomationPrompt(run.definition, " 检查 ")
        assertEquals(JsonPrimitive("只查看当天结果"), response["prompt"])
        assertFalse(response.toString().contains("执行失败项目"))
        assertTrue(runCatching { readAutomationPrompt(run.definition, "别的任务提示词") }.isFailure)
        assertTrue(automationPromptInstructions(saved.copy(mode = TaskMode.REGENERATE)).contains(saved.prompt))
    }

    @Test fun `edits to a named prompt preserve the other prompts and show its own approval diff`() {
        val saved = definition.copy(executionPrompts = listOf(
            TaskExecutionPrompt("检查", "查看日志"),
            TaskExecutionPrompt("补跑", "执行失败任务"),
        ))
        val prepared = prepare("update", """
            {"prompt_edits":[{"prompt_name":"检查","old_text":"日志","new_text":"结果"}]}
        """.trimIndent(), task.copy(definition = saved))
        val updated = JsonInstant.decodeFromJsonElement<TaskDefinition>(prepared.getValue("definition"))
        assertEquals(saved.prompt, updated.prompt)
        assertEquals(listOf(TaskExecutionPrompt("检查", "查看结果"), saved.executionPrompts.last()), updated.executionPrompts)
        assertEquals("执行提示词 · 检查", changes(prepared).single().field)
        assertEquals(saved.copy(name = "改名"), edit("""{"definition":{"name":"改名"}}""", saved))
        assertEquals(emptyList<TaskExecutionPrompt>(), edit("""{"definition":{"executionPrompts":[]}}""", saved).executionPrompts)
    }

    @Test fun `AI edits cannot change the selected trigger targets`() {
        val selected = definition.copy(allowedTriggerTaskIds = setOf("fallback"))
        assertEquals(selected.copy(name = "日报"), edit("""{"definition":{"name":"日报","allowedTriggerTaskIds":[]}}""", selected))
        val created = edit("""{"definition":{"name":"日报","prompt":"报告","schedule":{},"allowedTriggerTaskIds":["fallback"]}}""", null)
        assertTrue(created.allowedTriggerTaskIds.isEmpty())
    }

    @Test fun `scheduled queries mark only selected tasks as runnable`() {
        assertEquals(JsonPrimitive(true), taskSummary(task, setOf(task.id))["can_run"])
        assertEquals(JsonPrimitive(false), taskSummary(task, setOf("other"))["can_run"])
        assertFalse("can_run" in taskSummary(task))
    }

    @Test fun `nested schedule edits preserve the prompt weekdays and date range`() {
        val updated = edit("""{"definition":{"schedule":{"timesMinutes":[660,1080]}}}""")
        assertEquals(definition.copy(schedule = definition.schedule.copy(timesMinutes = listOf(660, 1080))), updated)
        val single = edit("""{"definition":{"schedule":{"timeMinutes":900}}}""")
        assertEquals(listOf(900), single.schedule.recurringTimes)
        assertEquals(definition.schedule.copy(timeMinutes = 900, timesMinutes = emptyList()), single.schedule)
    }

    @Test fun `one time scalar updates replace an existing multiple time schedule`() {
        val current = definition.copy(schedule = TaskSchedule(ScheduleKind.ONCE, atTimes = listOf(1000, 2000)))
        val single = edit("""{"definition":{"schedule":{"at":3000}}}""", current)
        assertEquals(listOf(3000L), single.schedule.onceTimes)
        val multiple = edit("""{"definition":{"schedule":{"at":3000,"atTimes":[3000,4000]}}}""", current)
        assertEquals(listOf(3000L, 4000L), multiple.schedule.onceTimes)
        assertEquals(current.prompt, multiple.prompt)
    }

    @Test fun `explicit null and false values clear settings instead of inheriting them`() {
        val updated =
            edit(
                """{"definition":{"modelId":null,"notify":false,"resetContextBeforeRun":false,"schedule":{"endDate":null}}}""",
                definition.copy(notify = true)
            )
        assertEquals(definition.copy(
            modelId = null,
            notify = false,
            resetContextBeforeRun = false,
            schedule = definition.schedule.copy(endDate = null)
        ), updated)
    }

    @Test fun `workspace style edits replace insert and delete prompt passages`() {
        val replaced = edit("""{"old_text":"检查 CPU。","new_text":"检查 CPU 和内存。"}""")
        assertEquals(definition.copy(prompt = "检查 CPU 和内存。\n检查磁盘。\n中文汇报。"), replaced)
        val inserted = edit("""{"old_text":"中文汇报。","new_text":"检查网络。\n中文汇报。"}""")
        assertEquals(definition.copy(prompt = "检查 CPU。\n检查磁盘。\n检查网络。\n中文汇报。"), inserted)
        val deleted = edit("""{"old_text":"检查磁盘。\n","new_text":""}""")
        assertEquals(definition.copy(prompt = "检查 CPU。\n中文汇报。"), deleted)
    }

    @Test fun `workspace matching and replace all are reused for prompt editing`() {
        val indented = definition.copy(prompt = "  检查 CPU。\n  中文汇报。")
        assertEquals(
            "  检查内存。\n  中文汇报。",
            edit("""{"old_text":"检查 CPU。\n中文汇报。","new_text":"检查内存。\n中文汇报。"}""", indented).prompt
        )
        val repeated = definition.copy(prompt = "日报\n日报")
        assertTrue(runCatching { edit("""{"old_text":"日报","new_text":"周报"}""", repeated) }.isFailure)
        assertEquals("周报\n周报", edit("""{"old_text":"日报","new_text":"周报","replace_all":true}""", repeated).prompt)
    }

    @Test fun `invalid text edits fail without producing a replacement definition`() {
        listOf(
            """{"old_text":"不存在的内容","new_text":"新内容"}""",
            """{"old_text":"检查 CPU。"}""",
            """{"new_text":"新内容"}""",
            """{"old_text":"","new_text":"新内容"}""",
            """{"definition":{"prompt":"新内容"},"old_text":"检查 CPU。","new_text":"其他内容"}""",
        ).forEach { assertTrue(it, runCatching { edit(it) }.isFailure) }
        assertTrue(runCatching { edit("""{"old_text":"检查 CPU。","new_text":"新内容"}""", null) }.isFailure)
    }

    @Test fun `creating a task uses existing defaults and cannot change the assistant scope`() {
        val created =
            edit(
                """{"definition":{"name":"日报","prompt":"报告","assistantId":"other","schedule":{"timesMinutes":[600,1080]}}}""",
                null
            )
        assertEquals(TaskDefinition(
            name = "日报",
            prompt = "报告",
            assistantId = assistantId,
            schedule = TaskSchedule(timesMinutes = listOf(600, 1080))
        ), created)
        created.validate()
        assertTrue(runCatching { edit("""{"definition":{"name":"日报","prompt":"报告"}}""", null) }.isFailure)
    }

    @Test fun `content edits retain the pending time and active run snapshot`() {
        val task = AutomationTask("task", assistantId, definition, true, "revision", 1000L, 0, 0)
        val run = AutomationRun("run", task.id, definition, 1000L, false)
        val updated = task.reconfigure(
            edit("""{"old_text":"检查 CPU。","new_text":"检查内存。"}"""),
            null,
            2000L,
            "new-revision"
        )
        assertEquals(task.nextRunAt, updated.nextRunAt)
        assertEquals(task.enabled, updated.enabled)
        assertEquals(definition, run.definition)
        assertEquals("检查内存。\n检查磁盘。\n中文汇报。", updated.definition.prompt)
    }

    @Test fun `one update prepares all field and prompt changes against the same revision`() {
        val before = task.copy(definition = definition.copy(prompt = "1\n2\n3"))
        val prepared = prepare("update", """
            {
                "enabled":false,
                "definition":{"name":"日报","schedule":{"timesMinutes":[660,1080]}},
                "prompt_edits":[{"old_text":"2","new_text":"3"},{"old_text":"3\n3","new_text":"3\n4"}]
            }
        """.trimIndent(), before)
        val final = JsonInstant.decodeFromJsonElement<TaskDefinition>(prepared.getValue("definition"))
        assertEquals(before.definition.copy(
            name = "日报",
            prompt = "1\n3\n4",
            schedule = before.definition.schedule.copy(timesMinutes = listOf(660, 1080)),
        ), final)
        assertEquals("update", prepared.getValue("action").jsonPrimitive.content)
        assertEquals(before.revision, prepared.getValue("revision").jsonPrimitive.content)
        assertEquals("false", prepared.getValue("enabled").jsonPrimitive.content)
        assertEquals(listOf("任务名称", "时间安排", "任务启停", "任务说明"), changes(prepared).map { it.field })
        assertTrue("prompt_edits" !in prepared)
        assertEquals("1\n2\n3", before.definition.prompt)
        assertTrue(before.enabled)
    }

    @Test fun `chat can insert a branch and preview its rule and destinations`() {
        val saved = definition.copy(executionPrompts = listOf(
            TaskExecutionPrompt("检查", "查看库存", PromptMode.DIRECT, listOf(RecordedCall("check_stock", buildJsonObject {}))),
            TaskExecutionPrompt("补跑", "补查缺少的记录"),
        ))
        val before = task.copy(definition = saved)
        val prepared = prepare("update", """
            {"definition":{"flow":{"nodes":[
                {"type":"action","id":"check","promptName":"检查","nextNodeId":"gate"},
                {"type":"branch","id":"gate","name":"库存分流","rules":[
                    {"kind":"NUMBER","field":"count","operator":"LESS","value":"5","targetNodeId":"retry"}
                ],"fallbackNodeId":null},
                {"type":"action","id":"retry","promptName":"补跑"}
            ]}}}
        """.trimIndent(), before)
        val updated = prepared.preparedDefinition(saved, emptyList())

        updated.validate()
        assertEquals(saved.executionPrompts, updated.executionPrompts)
        assertEquals(listOf("check", "gate", "retry"), updated.flow?.nodes?.map { it.id })
        val branch = updated.flow?.nodes?.get(1) as TaskNode.Branch
        assertEquals("retry", branch.selectDestination(0, buildJsonObject { put("count", 3) }))
        assertEquals(null, branch.selectDestination(0, buildJsonObject { put("count", 8) }))
        val preview = changes(prepared).single { it.field == "分流节点 · 库存分流" }.preview
        assertTrue(preview.contains("+数值 · count 小于 5 → 补跑"))
        assertTrue(preview.contains("+否则 → 结束任务"))
        assertEquals(prepared, prepareAutomationMutation(prepared, before, assistantId))
    }

    @Test fun `chat can add an output node and preview its field and destination`() {
        val saved = definition.copy(executionPrompts = listOf(TaskExecutionPrompt("检查", "查看库存")))
        val before = task.copy(definition = saved)
        val prepared = prepare("update", """
            {"definition":{"flow":{"nodes":[
                {"type":"action","id":"check","promptName":"检查","nextNodeId":"result"},
                {"type":"output","id":"result","name":"结果","field":"stdout","toolName":"check_stock","toolOccurrence":2}
            ]}}}
        """.trimIndent(), before)
        val updated = prepared.preparedDefinition(saved, emptyList())
        updated.validate()
        assertEquals(
            TaskNode.Output("result", "结果", "stdout", toolName = "check_stock", toolOccurrence = 2),
            updated.flow?.nodes?.last(),
        )
        val preview = changes(prepared).single { it.field == "输出文本 · 结果" }.preview
        assertTrue(preview.contains("+来源 · check_stock（第 2 次）"))
        assertTrue(preview.contains("+stdout"))
        assertTrue(preview.contains("+下一步 → 结束任务"))
    }

    @Test fun `chat can revise both branch destinations and remove the branch later`() {
        val prompts = listOf(
            TaskExecutionPrompt("检查", "查看库存"),
            TaskExecutionPrompt("补跑", "补查缺少的记录"),
        )
        val enabledFlow = edit("""
            {"definition":{"flow":{"nodes":[
                {"type":"action","id":"check","promptName":"检查","nextNodeId":"gate"},
                {"type":"branch","id":"gate","name":"库存分流","rules":[
                    {"kind":"NUMBER","field":"count","operator":"LESS","value":"5","targetNodeId":"retry"}
                ]},
                {"type":"action","id":"retry","promptName":"补跑"}
            ]}}}
        """.trimIndent(), definition.copy(executionPrompts = prompts))
        val before = task.copy(definition = enabledFlow)
        val changed = prepare("update", """
            {"definition":{"flow":{"nodes":[
                {"type":"action","id":"check","promptName":"检查","nextNodeId":"gate"},
                {"type":"branch","id":"gate","name":"库存分流","rules":[
                    {"kind":"NUMBER","field":"count","operator":"GREATER_OR_EQUAL","value":"10","targetNodeId":null}
                ],"fallbackNodeId":"retry"},
                {"type":"action","id":"retry","promptName":"补跑"}
            ]}}}
        """.trimIndent(), before)
        val updated = changed.preparedDefinition(enabledFlow, emptyList())
        updated.validate()
        val branch = updated.flow?.nodes?.get(1) as TaskNode.Branch
        assertEquals(null, branch.selectDestination(0, buildJsonObject { put("count", 10) }))
        assertEquals("retry", branch.selectDestination(0, buildJsonObject { put("count", 3) }))
        val preview = changes(changed).single().preview
        assertTrue(preview.contains("+数值 · count 大于等于 10 → 结束任务"))
        assertTrue(preview.contains("+否则 → 补跑"))

        val removed = prepare("update", """
            {"definition":{"flow":{"nodes":[
                {"type":"action","id":"check","promptName":"检查","nextNodeId":"retry"},
                {"type":"action","id":"retry","promptName":"补跑"}
            ]}}}
        """.trimIndent(), before.copy(definition = updated))
        val final = removed.preparedDefinition(updated, emptyList())
        final.validate()
        assertEquals(listOf("check", "retry"), final.flow?.nodes?.map { it.id })
        assertTrue(changes(removed).single { it.field == "分流节点 · 库存分流" }.preview.contains("-否则 → 补跑"))
        assertEquals(final.flow, edit("""{"definition":{"name":"改名"}}""", final).flow)
        val earlierSnapshot = buildJsonObject {
            put("definition", JsonObject(removed.getValue("definition").jsonObject - "flow"))
        }
        assertEquals(final.flow, earlierSnapshot.preparedDefinition(final, emptyList()).flow)
    }

    @Test fun `branch edits still require valid forward destinations`() {
        val saved = definition.copy(executionPrompts = listOf(TaskExecutionPrompt("检查", "查看库存")))
        val invalid = edit("""
            {"definition":{"flow":{"nodes":[
                {"type":"action","id":"check","promptName":"检查","nextNodeId":"gate"},
                {"type":"branch","id":"gate","name":"分流","rules":[
                    {"kind":"TIME","value":"06:00","endValue":"07:00","targetNodeId":"check"}
                ]}
            ]}}}
        """.trimIndent(), saved)
        assertTrue(runCatching { invalid.validate() }.isFailure)
    }

    @Test fun `adding and deleting a task leave the diff to task updates`() {
        val created = prepare("create", """{"definition":{"name":"日报","prompt":"报告","schedule":{}}}""", current = null)
        val deleted = prepare("delete")
        assertEquals("true", created.getValue("enabled").jsonPrimitive.content)
        assertTrue("task_changes" !in created)
        assertTrue("task_changes" !in deleted)
        assertEquals("检查服务器", deleted.getValue("task_preview").jsonObject.getValue("name").jsonPrimitive.content)
    }

    @Test fun `a stale or foreign task cannot produce an approval snapshot`() {
        assertTrue(runCatching { prepare("update", """{"revision":"stale"}""") }.isFailure)
        assertTrue(runCatching { prepare("delete", current = task.copy(assistantId = "other")) }.isFailure)
        assertTrue(runCatching { prepare("update", current = null) }.isFailure)
    }

    @Test fun `repreparing a frozen automatic update preserves omitted enabled state and its changes`() {
        val original = prepare("update", """{"definition":{"name":"更新任务"}}""")
        assertEquals(original, prepareAutomationMutation(original, task, assistantId))
        assertEquals(original, JsonInstant.decodeFromString<JsonObject>(JsonInstant.encodeToString(original)))
    }

    @Test fun `the prompt preview contains a limited set of changed lines and full counts`() {
        val old = (1..8).joinToString("\n") { "原行$it" }
        val new = (1..8).joinToString("\n") { "新行$it" }
        val before = task.copy(definition = definition.copy(prompt = "不变\n$old"))
        val change = automationTaskChanges(before, before.definition.copy(prompt = "不变\n$new")).single()
        assertEquals("任务说明", change.field)
        assertEquals(8, change.additions)
        assertEquals(8, change.deletions)
        assertEquals(listOf("-原行1", "-原行2", "-原行3", "+新行1", "+新行2", "+新行3"), change.preview.lines().drop(2))
    }
}
