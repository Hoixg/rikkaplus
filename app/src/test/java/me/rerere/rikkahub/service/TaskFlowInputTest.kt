package me.rerere.rikkahub.service

import kotlin.uuid.Uuid
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskFlowInputTest {
    @Test
    fun previousNodeOutputWinsOverEarlierResultsAndReplaySummary() {
        val start = UIMessage.user("执行节点")
        val earlier = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("""{"status":"ready"}""")))
        val call = UIMessagePart.Tool(
            toolCallId = "step",
            toolName = "query",
            input = "{}",
            output = listOf(UIMessagePart.Text("""{"status":"low","count":18}""")),
        )
        val replay = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(call, UIMessagePart.Text("已执行查询步骤")),
        )
        val history = listOf(earlier, start, replay)
        assertEquals(JsonPrimitive("low"), flowBranchInput(history, start.id)?.jsonObject?.get("status"))
        assertNull(flowBranchInput(listOf(earlier, replay), start.id))
    }

    @Test
    fun jsonAtEndOfReviewReplyIsAvailableToTheBranch() {
        val start = UIMessage.user("执行节点")
        val summary = UIMessage(role = MessageRole.ASSISTANT, modelId = Uuid.random(), parts = listOf(UIMessagePart.Text(
            "查询完成。\n```json\n{\"total\":4}\n```",
        )))
        assertEquals(JsonPrimitive(4), flowBranchInput(listOf(start, summary), start.id)?.jsonObject?.get("total"))
    }

    @Test
    fun finalTextResultTakesPrecedenceOverEarlierToolData() {
        val start = UIMessage.user("执行节点")
        val result = UIMessage(
            role = MessageRole.ASSISTANT,
            modelId = Uuid.random(),
            parts = listOf(
                UIMessagePart.Tool("a", "query", "{}", output = listOf(UIMessagePart.Text("""{"count":4}"""))),
                UIMessagePart.Text("部分失败"),
            ),
        )
        assertEquals(JsonPrimitive("部分失败"), flowBranchInput(listOf(start, result), start.id))
    }

    @Test
    fun outputUsesLastToolTextEvenWhenAiOrAnotherOutputNodeWroteLater() {
        val start = UIMessage.user("执行查询")
        val raw = """{"stdout":"检查完成","details":[{"count":0}]}"""
        val history = listOf(
            start,
            response(UIMessagePart.Tool("a", "query", "{}", output = listOf(UIMessagePart.Text("old")))),
            response(
                UIMessagePart.Tool("b", "query", "{}", output = listOf(UIMessagePart.Text(raw))),
                UIMessagePart.Text("AI 的最终回复"),
            ),
            response(UIMessagePart.Text("之前已展示的输出")),
        )
        assertEquals(raw, flowToolOutput(history, start.id, ""))
        assertEquals("检查完成", flowToolOutput(history, start.id, "stdout"))
        assertEquals("0", flowToolOutput(history, start.id, "details.0.count"))
        assertEquals("""{"count":0}""", flowToolOutput(history, start.id, "details.0"))
        assertNull(flowToolOutput(history, start.id, "unknown"))
    }

    @Test
    fun outputDoesNotReuseTextFromAnEarlierToolOrExecutionNode() {
        val earlier = UIMessage.user("上一执行节点")
        val start = UIMessage.user("当前执行节点")
        val textCall = UIMessagePart.Tool("a", "query", "{}", output = listOf(UIMessagePart.Text("旧结果")))
        val imageCall = UIMessagePart.Tool("b", "image", "{}", output = listOf(UIMessagePart.Image("content://image")))
        val history = listOf(earlier, response(textCall), start)
        assertNull(flowToolOutput(history, start.id, ""))
        assertNull(flowToolOutput(history + response(textCall, imageCall), start.id, ""))
        assertNull(flowToolOutput(history, Uuid.random(), ""))
    }

    @Test
    fun outputSelectsNamedToolAndItsOccurrenceWithinTheLastAction() {
        fun tool(id: String, name: String, text: String) =
            UIMessagePart.Tool(id, name, "{}", output = listOf(UIMessagePart.Text(text)))

        val start = UIMessage.user("当前执行节点")
        val history = listOf(
            response(tool("old", "query", "前一个节点")),
            start,
            response(tool("first", "query", """{"stdout":"第一次"}"""), tool("log", "log", "写日志")),
            response(tool("second", "query", """{"stdout":"第二次"}"""), tool("final", "log", "执行完毕")),
        )
        assertEquals("执行完毕", flowToolOutput(history, start.id, ""))
        assertEquals("第二次", flowToolOutput(history, start.id, "stdout", toolName = "query"))
        assertEquals("第一次", flowToolOutput(history, start.id, "stdout", toolName = "query", toolOccurrence = 1))
        assertNull(flowToolOutput(history, start.id, "stdout", toolName = "query", toolOccurrence = 3))
        assertNull(flowToolOutput(history, start.id, "", toolName = "missing"))
    }

    private fun response(vararg parts: UIMessagePart) = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = parts.toList(),
    )
}
