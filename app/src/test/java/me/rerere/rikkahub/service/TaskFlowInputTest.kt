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
}
