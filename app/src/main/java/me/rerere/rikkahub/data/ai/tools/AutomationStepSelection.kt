package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.automation.PromptMode
import me.rerere.rikkahub.data.automation.RecordedCall
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.utils.JsonInstant
import java.security.MessageDigest

internal const val AUTOMATION_LIST_STEPS = "list_steps"
private const val PAGE_SIZE = 20

internal fun recordingSchema() = buildJsonObject {
    fun field(type: String) = buildJsonObject { put("type", type) }
    put("type", "array")
    put("description", "Include in the same create/update whenever the user wants to reuse tested calls or asks for DIRECT or REVIEW. One entry per named prompt. Use steps=[] to clear steps. For a new replay, set execution explicitly.")
    put("items", buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add("prompt_name") })
        put("properties", buildJsonObject {
            put("prompt_name", field("string"))
            put("execution", buildJsonObject {
                put("type", "string")
                put("description", "DIRECT replays the uploaded calls, REVIEW replays then hands off to AI, AI runs the prompt. Omit to retain the mode for an existing named prompt with steps.")
                put("enum", buildJsonArray { PromptMode.entries.forEach { add(it.name) } })
            })
            put("steps", buildJsonObject {
                put("type", "array")
                put("description", "Final ordered steps, including reused steps you want to keep. Use refs from list_steps or the exact tool and arguments of a successful call in this chat.")
                put("items", buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("ref", field("string"))
                        put("tool", field("string"))
                        put("arguments", field("object"))
                    })
                })
            })
        })
    })
}

private data class Step(val ref: String, val call: RecordedCall, val prompt: String? = null)

// A new tool call or a different branch must never shift the references in a pending approval.
private fun chatSteps(messages: List<UIMessage>) = sequence {
    val digest = MessageDigest.getInstance("SHA-256")
    for (message in messages.asReversed()) {
        if (message.role != MessageRole.ASSISTANT || message.isSynthetic) continue
        for (tool in message.getTools().asReversed()) {
            if (!tool.isExecuted || tool.startedAt == null || tool.finishedAt == null) continue
            when (tool.approvalState) {
                ToolApprovalState.Auto, ToolApprovalState.Approved, is ToolApprovalState.AutoApproved -> Unit
                else -> continue
            }
            val arguments = runCatching { JsonInstant.parseToJsonElement(tool.input) as? JsonObject }.getOrNull() ?: continue
            val call = RecordedCall(tool.toolName, arguments)
            if (!call.repeatable() || tool.output.toolFailed()) continue
            val key = "${message.id}/${tool.toolCallId}/${tool.toolName}/${tool.input}"
            yield(Step("c" + digest.digest(key.encodeToByteArray()).toHexString(0, 8), call))
        }
    }
}

// Saved indices are scoped to the task ID and revision checked by scheduled_task.
private fun savedSteps(task: TaskDefinition) = sequence {
    task.executionPrompts.forEachIndexed { i, prompt ->
        prompt.steps.forEachIndexed { j, call -> yield(Step("s${i + 1}.${j + 1}", call, prompt.name)) }
    }
}

internal fun listAutomationSteps(messages: List<UIMessage>, task: TaskDefinition?, offset: Int): JsonObject {
    require(offset >= 0) { "offset 不能为负数" }
    val source = if (task == null) chatSteps(messages) else savedSteps(task)
    val page = source.drop(offset).take(PAGE_SIZE + 1).toList()
    val entries = page.take(PAGE_SIZE)
    return buildJsonObject {
        put("steps", buildJsonArray {
            for (step in if (task == null) entries.asReversed() else entries) add(buildJsonObject {
                put("ref", step.ref)
                step.prompt?.let { put("prompt_name", it) }
                put("tool", step.call.tool)
                val args = step.call.arguments.toString()
                put("preview", if (args.length > 320) args.take(320) + "…" else args)
            })
        })
        if (page.size > PAGE_SIZE) put("next_offset", offset + PAGE_SIZE)
    }
}

/** Resolve again at approval time from the selected chat branch and the revision-checked task. */
internal fun TaskDefinition.withRecordingSelection(
    args: JsonObject,
    previous: TaskDefinition?,
    messages: List<UIMessage>,
): TaskDefinition {
    val edits = args["recordings"]?.jsonArray ?: return this
    val prompts = executionPrompts.toMutableList()
    val changed = mutableSetOf<Int>()
    val requested = edits.flatMap { it.jsonObject["steps"]?.jsonArray.orEmpty() }.mapTo(mutableSetOf()) { it.jsonObject }
    val available = mutableMapOf<JsonObject, RecordedCall>()
    if (requested.isNotEmpty()) {
        val saved = previous?.let(::savedSteps) ?: emptySequence()
        for (step in saved + chatSteps(messages)) {
            val ref = buildJsonObject { put("ref", step.ref) }
            if (requested.remove(ref)) available[ref] = step.call
            if (step.prompt == null) {
                // A literal upload has to match a successful call, including the exact arguments.
                val literal = JsonInstant.encodeToJsonElement(step.call).jsonObject
                if (requested.remove(literal)) available[literal] = step.call
            }
            if (requested.isEmpty()) break
        }
    }
    require(requested.isEmpty()) { "步骤未成功执行或引用已失效，请先执行新参数，或用 list_steps 选择有效步骤" }
    for (edit in edits) {
        val row = edit.jsonObject
        val name = row["prompt_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val index = prompts.indexOfFirst { it.matchesName(name) }
        require(index >= 0 && changed.add(index)) { "执行提示词不存在或重复：$name" }
        val entry = prompts[index]
        val steps = row["steps"]?.jsonArray?.map { available.getValue(it.jsonObject) } ?: entry.steps
        val mode = row["execution"]?.jsonPrimitive?.content?.let { value ->
            requireNotNull(PromptMode.entries.find { it.name == value }) { "请选择 AI、DIRECT 或 REVIEW" }
        } ?: if (steps.isEmpty()) {
            PromptMode.AI
        } else {
            previous?.executionPrompts?.firstOrNull { it.matchesName(entry.name) }?.execution ?: entry.execution
        }
        require(steps.isNotEmpty() || mode == PromptMode.AI) { "请先执行工具，再通过 list_steps 选择成功记录" }
        prompts[index] = entry.copy(execution = mode, steps = steps)
    }
    return copy(executionPrompts = prompts)
}
