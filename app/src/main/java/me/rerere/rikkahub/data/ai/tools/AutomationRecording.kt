package me.rerere.rikkahub.data.ai.tools

import java.util.UUID
import kotlin.uuid.Uuid
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.ai.agent.runPendingTools
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.local.ASK_USER_TOOL_NAME
import me.rerere.rikkahub.data.ai.tools.local.MEDIA_GENERATE_TOOL
import me.rerere.rikkahub.data.automation.AutomationRun
import me.rerere.rikkahub.data.automation.RecordedCall
import me.rerere.rikkahub.utils.JsonInstant

// Interactive replies, generated media, management calls and temporary session IDs cannot be replayed.
private val excluded = setOf(
    "scheduled_task", "trial_steps", "use_skill", ASK_USER_TOOL_NAME, MEDIA_GENERATE_TOOL, "text_to_speech",
    McpManagementToolNames.WRITE, McpManagementToolNames.DELETE, "workspace_shell_output", "workspace_shell_kill",
)

internal fun RecordedCall.repeatable() = tool !in excluded && tool != READ_DOCUMENT_TOOL && !tool.startsWith("termux_session_") &&
    !tool.startsWith("shizuku_task_") && !tool.startsWith("media_task_") &&
    listOf("background", "interactive", "run_in_background").none { arguments[it].toString() == "true" }

internal fun List<UIMessagePart>.toolFailed(): Boolean = filterIsInstance<UIMessagePart.Text>().any { part ->
    if (part.text.startsWith("Failed to execute MCP tool:") ||
        part.text.lineSequence().first().contains(" failed: the system rejected it.")) return@any true
    if (!part.text.trimStart().startsWith("{")) return@any false
    val data = runCatching { JsonInstant.parseToJsonElement(part.text) as? JsonObject }.getOrNull() ?: return@any false
    fun value(key: String) = (data[key] as? JsonPrimitive)?.contentOrNull
    data["error"]?.toString() !in listOf(null, "null", "false", "\"\"") ||
        value("success") == "false" || value("isError") == "true" || value("ok") == "false" ||
        value("timedOut") == "true" || value("timed_out") == "true" ||
        (value("exitCode") ?: value("exit_code"))?.toIntOrNull()?.let { it != 0 } == true ||
        (value("execution_status") ?: value("status"))?.lowercase() in listOf("failed", "error", "cancelled", "timeout")
}

internal data class ReplayResult(val pending: Set<String> = emptySet(), val failure: String? = null)

/** Resume the same assistant message after approval. Never carry approval or output across runs. */
internal suspend fun replaySteps(
    prefix: String,
    steps: List<RecordedCall>,
    tools: List<Tool>,
    initial: UIMessage,
    afterSelection: Boolean = false,
    publish: suspend (UIMessage) -> Unit,
): ReplayResult {
    var message = initial
    // A selected recording shares the assistant reply with the AI's earlier checks and run_prompt.
    val calls = message.getTools()
    val offset = if (afterSelection) calls.takeWhile {
        it.isExecuted && !it.toolCallId.startsWith("${prefix}_")
    }.size else 0
    val existing = calls.drop(offset)
    require(steps.isNotEmpty() && existing.size <= steps.size && existing.dropLast(1).all { it.isExecuted })
    for ((index, step) in steps.withIndex()) {
        currentCoroutineContext().ensureActive()
        require(step.repeatable()) { "步骤不支持直接执行：${step.tool}" }
        val call = UIMessagePart.Tool("${prefix}_$index", step.tool, step.arguments.toString())
        val previous = existing.getOrNull(index)
        if (previous != null) {
            require(previous.toolCallId == call.toolCallId && previous.toolName == call.toolName &&
                JsonInstant.parseToJsonElement(previous.input) == step.arguments) { "待审批步骤已变化" }
        } else {
            message = message.copy(parts = message.parts + call)
        }
        if (previous?.isExecuted != true) {
            val pending = runPendingTools(message, tools) {
                message = it
                publish(it)
            }
            if (pending.isNotEmpty()) return ReplayResult(pending)
        }
        if (message.getTools()[offset + index].output.toolFailed()) {
            return ReplayResult(failure = "第 ${index + 1} 步 ${step.tool} 执行失败，已停止后续步骤")
        }
    }
    return ReplayResult()
}

internal fun AutomationRun.flowMessageId(nodeId: String, stage: String = "start"): Uuid =
    Uuid.parse(UUID.nameUUIDFromBytes("$id:$nodeId:$stage".encodeToByteArray()).toString())

internal val AutomationRun.handoffMessageId
    get() = definition.flowNodeId?.let { flowMessageId(it, "handoff") } ?: Uuid.parse(id)

internal fun AutomationRun.recordedCallPrefix(procedureIndex: Int? = definition.procedureIndex) =
    "call_${id.replace("-", "")}_$procedureIndex"

/** Use only this handoff's evidence. Keep tool results in their original chat message on disk. */
internal fun AutomationRun.handoffHistory(history: List<UIMessage>): List<UIMessage> {
    val start = history.indexOfLast { it.id == handoffMessageId }
    if (start < 0) return history
    val request = history[start]
    val replay = history.getOrNull(start - 1)
    val calls = replay?.getTools().orEmpty().filter { it.toolCallId.startsWith("${recordedCallPrefix()}_") }
    val evidence = buildList {
        addAll(request.parts)
        if (definition.hasFlow) {
            add(UIMessagePart.Text("\n当前节点的执行说明：\n${checkNotNull(definition.procedure).prompt}"))
        }
        if (calls.isNotEmpty()) {
            (replay?.parts?.lastOrNull() as? UIMessagePart.Text)?.let { add(it) }
            add(UIMessagePart.Text("\n以下是已执行步骤返回的数据。"))
            calls.forEachIndexed { index, call ->
                add(UIMessagePart.Text("\n${index + 1}. ${call.toolName}\n"))
                addAll(call.output)
            }
        }
    }
    return listOf(request.copy(parts = evidence)) + history.drop(start + 1)
}
