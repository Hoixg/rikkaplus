package me.rerere.rikkahub.data.ai.tools

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.agent.runPendingTools
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.local.ASK_USER_TOOL_NAME
import me.rerere.rikkahub.data.ai.tools.local.MEDIA_GENERATE_TOOL
import me.rerere.rikkahub.data.automation.RecordedCall
import me.rerere.rikkahub.utils.JsonInstant

// Interactive replies, generated media, management calls and temporary session IDs cannot be replayed.
private val excluded = setOf(
    "scheduled_task", "trial_steps", "use_skill", ASK_USER_TOOL_NAME, MEDIA_GENERATE_TOOL, "text_to_speech",
    McpManagementToolNames.WRITE, McpManagementToolNames.DELETE, "workspace_shell_output", "workspace_shell_kill",
)

internal fun RecordedCall.repeatable() = tool !in excluded && !tool.startsWith("termux_session_") &&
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

/** Only the execution delegate appends calls. The model may inspect, prune or move successful calls. */
internal fun trialTools(
    tools: List<Tool>,
    edit: suspend ((List<RecordedCall>) -> List<RecordedCall>) -> List<RecordedCall>,
): List<Tool> = tools.map { tool ->
    if (tool.name in excluded) tool else tool.copy(execute = { args ->
        val output = tool.execute(args)
        if (args is JsonObject && !output.toolFailed()) {
            val step = RecordedCall(tool.name, args)
            if (step.repeatable()) edit { it + step }
        }
        output
    })
} + Tool(
    name = "trial_steps",
    description = "Inspect this trial's recorded calls. action=list, remove (index), move (index, to). Indices start at 1.",
    parameters = {
        InputSchema.Obj(buildJsonObject {
            put("action", buildJsonObject { put("type", "string") })
            for (key in listOf("index", "to")) put(key, buildJsonObject { put("type", "integer") })
        }, required = listOf("action"))
    },
    systemPrompt = { _, _ ->
        """This is a real trial of a single Markdown procedure. Execute it using the actual tools.
            |Successful calls are recorded with literal arguments. Prefer self-contained foreground commands.
            |Before finishing, use trial_steps to check the recording and remove exploratory, wrong and duplicate calls.
            |To correct a step, execute the corrected call, then remove the obsolete one and move the new call if needed.
            |Do not repeat side effects just for recording. Explain any failures or dependencies on transient data.
            |Only the user can adopt a recording.""".trimMargin()
    },
    execute = { args ->
        val data = args.jsonObject
        val steps = edit { old ->
            fun index(key: String) = requireNotNull(data[key]?.jsonPrimitive?.intOrNull?.minus(1)?.takeIf { it in old.indices })
            when (data["action"]?.jsonPrimitive?.content) {
                "list" -> old
                "remove" -> old.toMutableList().apply { removeAt(index("index")) }
                "move" -> old.toMutableList().apply { add(index("to"), removeAt(index("index"))) }
                else -> error("Expected list, remove or move")
            }
        }
        listOf(UIMessagePart.Text(JsonInstant.encodeToString(steps)))
    },
)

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
