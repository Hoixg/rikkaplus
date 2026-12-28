package me.rerere.rikkahub.data.automation

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class TaskFlowTest {
    @Test
    fun timeRangeMatchesStartAndCrossesMidnight() {
        val branch = TaskNode.Branch(
            id = "time",
            name = "按时间分流",
            rules = listOf(TaskBranchRule(TaskRuleKind.TIME, "night", value = "23:00", endValue = "07:00")),
            fallbackNodeId = "day",
        )

        assertEquals("day", branch.selectDestination(22 * 60 + 59, null))
        assertEquals("night", branch.selectDestination(23 * 60, null))
        assertEquals("night", branch.selectDestination(0, null))
        assertEquals("night", branch.selectDestination(6 * 60 + 59, null))
        assertEquals("day", branch.selectDestination(7 * 60, null))
    }

    @Test
    fun firstMatchingRuleCanEndInsteadOfUsingFallback() {
        val branch = TaskNode.Branch(
            id = "number",
            name = "按温度分流",
            rules = listOf(
                TaskBranchRule(TaskRuleKind.NUMBER, field = "hourly.0.temperature",
                    operator = TaskRuleOperator.GREATER_OR_EQUAL, value = "30"),
                TaskBranchRule(TaskRuleKind.NUMBER, "warm", "hourly.0.temperature",
                    TaskRuleOperator.GREATER, "20"),
            ),
            fallbackNodeId = "default",
        )

        assertNull(branch.selectDestination(0, Json.parseToJsonElement("""{"hourly":[{"temperature":30.0}]}""")))
        assertEquals("warm", branch.selectDestination(0, Json.parseToJsonElement("""{"hourly":[{"temperature":25.5}]}""")))
        assertEquals("default", branch.selectDestination(0, Json.parseToJsonElement("""{"hourly":[{"temperature":"未知"}]}""")))
        assertEquals("default", branch.selectDestination(0, JsonNull))
    }

    @Test
    fun textUsesSpecifiedFieldAndFallsBackWhenUnavailable() {
        val branch = TaskNode.Branch(
            id = "status",
            name = "按仓库状态分流",
            rules = listOf(TaskBranchRule(TaskRuleKind.TEXT, "restock", field = "stock.status", value = "low")),
            fallbackNodeId = "default",
        )

        assertEquals("restock", branch.selectDestination(0, Json.parseToJsonElement("""{"stock":{"status":"low"}}""")))
        assertEquals("default", branch.selectDestination(0, Json.parseToJsonElement("""{"stock":{"status":null}}""")))
        assertEquals("default", branch.selectDestination(0, Json.parseToJsonElement("""{"status":"low"}""")))
    }

    @Test
    fun missingTextDoesNotSatisfyNotEquals() {
        val branch = TaskNode.Branch(
            id = "status",
            name = "按状态分流",
            rules = listOf(TaskBranchRule(TaskRuleKind.TEXT, "investigate",
                operator = TaskRuleOperator.NOT_EQUALS, value = "ready")),
        )

        assertNull(branch.selectDestination(0, JsonNull))
        assertNull(branch.selectDestination(0, JsonPrimitive(false)))
        assertNull(branch.selectDestination(0, JsonPrimitive("ready")))
        assertEquals("investigate", branch.selectDestination(0, JsonPrimitive("waiting")))
    }

    @Test
    fun graphRoundTripsAndRejectsInvalidDestinationsAndRules() {
        val prompts = listOf(TaskExecutionPrompt("发通知", "发送通知"))
        val rule = TaskBranchRule(TaskRuleKind.TIME, "notify", value = "08:30", endValue = "17:30")
        val branch = TaskNode.Branch("time", "办公时段", listOf(rule))
        val action = TaskNode.Action("notify", "发通知")
        val valid = TaskFlow(listOf(branch, action))

        valid.validate(prompts)
        val encoded = Json.encodeToString(TaskFlow.serializer(), valid)
        assertEquals(valid, Json.decodeFromString(TaskFlow.serializer(), encoded))

        listOf(
            TaskFlow(listOf(branch, action.copy(id = branch.id))),
            TaskFlow(listOf(branch, action.copy(nextNodeId = branch.id))),
            TaskFlow(listOf(branch.copy(fallbackNodeId = "missing"), action)),
            TaskFlow(listOf(branch.copy(rules = listOf(rule.copy(endValue = "08:30"))), action)),
            TaskFlow(listOf(branch.copy(rules = emptyList()), action)),
            TaskFlow(listOf(branch, action.copy(promptName = "其他内容"))),
            TaskFlow(listOf(branch, action, action.copy(id = "duplicate-prompt"))),
        ).forEach { graph ->
            assertThrows(IllegalArgumentException::class.java) { graph.validate(prompts) }
        }
    }

    @Test
    fun outputNodeRetainsItsFieldAndForwardLinkInRunSnapshots() {
        val prompts = listOf(
            TaskExecutionPrompt("查询", "查询公交", PromptMode.DIRECT),
            TaskExecutionPrompt("归档", "归档结果", PromptMode.DIRECT),
        )
        val output = TaskNode.Output(
            "output", "输出查询结果", "stdout", nextNodeId = "archive", toolName = "check", toolOccurrence = 2,
        )
        val flow = TaskFlow(listOf(TaskNode.Action("query", "查询", "output"), output, TaskNode.Action("archive", "归档")))
        flow.validate(prompts)
        val roundTrip = Json.decodeFromString(TaskFlow.serializer(), Json.encodeToString(TaskFlow.serializer(), flow))
        assertEquals(flow, roundTrip)

        val definition = TaskDefinition(executionPrompts = prompts, flow = roundTrip).forRun()
        assertEquals("query", definition.flowNodeId)
        val next = definition.atFlowNode("output", "query")
        assertNull(next.procedure)
        assertEquals("query", next.flowPreviousActionId)
        assertEquals("归档", next.atFlowNode(checkNotNull(output.nextNodeId), "query").procedure?.name)

        listOf(
            output.copy(field = "bad..field"),
            output.copy(nextNodeId = "query"),
            output.copy(toolOccurrence = 0),
            output.copy(toolName = ""),
        ).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                flow.copy(nodes = listOf(flow.nodes.first(), invalid, flow.nodes.last())).validate(prompts)
            }
        }
    }
}
