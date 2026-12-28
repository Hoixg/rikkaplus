package me.rerere.rikkahub.service

import kotlin.uuid.Uuid
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.automation.resultAt
import me.rerere.rikkahub.utils.JsonInstant

/** Branches use the previous execution node's output, never messages from an earlier run. */
internal fun flowBranchInput(messages: List<UIMessage>, nodeMessageId: Uuid): JsonElement? {
    for (message in messages.afterFlowAction(nodeMessageId).asReversed()) {
        if (message.role != MessageRole.ASSISTANT) continue
        for (part in message.parts.asReversed()) {
            val texts = when (part) {
                // Ignore the display-only completion line that follows a replay.
                is UIMessagePart.Text -> if (message.modelId != null) listOf(part) else emptyList()
                is UIMessagePart.Tool -> if (part.isExecuted) part.output.filterIsInstance<UIMessagePart.Text>() else emptyList()
                else -> emptyList()
            }
            for (text in texts.asReversed()) {
                val raw = text.text.trim()
                if (raw.isNotEmpty()) return parseFlowValue(raw)
            }
        }
    }
    return null
}

internal fun flowToolOutput(
    messages: List<UIMessage>,
    nodeMessageId: Uuid,
    field: String,
    toolName: String = "",
    toolOccurrence: Int? = null,
): String? {
    val name = toolName.trim()
    val calls = messages.afterFlowAction(nodeMessageId).asSequence()
        .filter { it.role == MessageRole.ASSISTANT }
        .flatMap { it.getTools().asSequence() }
        .filter { it.isExecuted && (name.isEmpty() || it.toolName == name) }
    val call = (if (toolOccurrence == null) calls.lastOrNull() else calls.elementAtOrNull(toolOccurrence - 1))
        ?: return null
    val texts = call.output.filterIsInstance<UIMessagePart.Text>().map { it.text }.filter(String::isNotBlank)
    if (field.isBlank()) return texts.joinToString("\n").takeIf(String::isNotEmpty)
    return texts.asReversed().firstNotNullOfOrNull { text ->
        when (val value = parseFlowValue(text.trim()).resultAt(field.trim())) {
            is JsonPrimitive -> value.content
            null -> null
            else -> value.toString()
        }
    }
}

private fun List<UIMessage>.afterFlowAction(nodeMessageId: Uuid): List<UIMessage> {
    val start = indexOfLast { it.id == nodeMessageId }
    return if (start < 0) emptyList() else subList(start + 1, size)
}

private fun parseFlowValue(raw: String): JsonElement {
    val ending = raw.length - 3
    val opening = if (raw.endsWith("```")) raw.substring(0, ending).lastIndexOf("```") else -1
    val value = if (opening >= 0) {
        raw.substring(opening + 3, ending).removePrefix("json").trim()
    } else raw
    return when (val element = runCatching { JsonInstant.parseToJsonElement(value) }.getOrNull()) {
        is JsonObject, is JsonArray, JsonNull -> checkNotNull(element)
        is JsonPrimitive -> if (element.isString || element.doubleOrNull != null || element.booleanOrNull != null) {
            element
        } else JsonPrimitive(raw)
        null -> JsonPrimitive(raw)
    }
}
