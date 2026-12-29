package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.data.automation.TaskNode
import me.rerere.rikkahub.data.automation.conditionLabel
import me.rerere.rikkahub.data.automation.label
import me.rerere.rikkahub.data.automation.sourceLabel
import me.rerere.rikkahub.data.automation.title
import me.rerere.rikkahub.utils.generateUnifiedDiff

@Serializable
internal data class AutomationTaskChange(val field: String, val additions: Int, val deletions: Int, val preview: String)

private const val PREVIEW_LINES_PER_SIDE = 3
private const val PREVIEW_LINE_LENGTH = 240
internal const val AUTOMATION_PROMPT_FIELD = "任务说明"
internal const val AUTOMATION_EXECUTION_PROMPT_PREFIX = "执行提示词 · "

internal fun automationTaskChanges(
    before: AutomationTask,
    after: TaskDefinition,
    enabled: Boolean? = null,
    modelLabel: (String) -> String = { it },
): List<AutomationTaskChange> {
    val oldFields = before.definition.fields(before.enabled, modelLabel)
    val newFields = after.fields(enabled ?: before.enabled, modelLabel)
    return (oldFields.keys + newFields.keys).mapNotNull { field ->
        val diff = generateUnifiedDiff(oldFields[field].orEmpty(), newFields[field].orEmpty(), "scheduled-task", 0)
            ?: return@mapNotNull null
        val lines = diff.lineSequence().drop(2)
        var additions = 0
        var deletions = 0
        val preview = buildString {
            appendLine("--- a/scheduled-task")
            appendLine("+++ b/scheduled-task")
            for (line in lines) {
                val include = when {
                    line.startsWith('+') -> ++additions <= PREVIEW_LINES_PER_SIDE
                    line.startsWith('-') -> ++deletions <= PREVIEW_LINES_PER_SIDE
                    else -> false
                }
                if (include) {
                    appendLine(if (line.length > PREVIEW_LINE_LENGTH) line.take(PREVIEW_LINE_LENGTH) + "…" else line)
                }
            }
        }
        AutomationTaskChange(field, additions, deletions, preview.trimEnd('\n'))
    }
}

private fun TaskDefinition.fields(enabled: Boolean, modelLabel: (String) -> String): Map<String, String> = buildMap {
    put("任务名称", name)
    put("时间安排", schedule.describe())
    put("执行方式", mode.label)
    conversationId?.let { put("目标聊天", it) }
    userMessageId?.let { put("用户消息", it) }
    put("模型", modelId?.let(modelLabel) ?: "默认模型")
    put("任务启停", if (enabled) "启用" else "停用")
    put("执行结果通知", if (notify) "开启" else "关闭")
    put("执行前清空聊天记录", if (resetContextBeforeRun) "是" else "否")
    prompt.takeIf { it.isNotEmpty() }?.let { put(AUTOMATION_PROMPT_FIELD, it) }
    executionPrompts.forEach {
        put(AUTOMATION_EXECUTION_PROMPT_PREFIX + it.name, it.prompt)
        if (it.steps.isNotEmpty()) put("执行步骤 · ${it.name}", buildString {
            append("${it.execution.label} · ${it.steps.size} 步")
            it.steps.forEach { step -> append("\n${step.tool} ${step.arguments}") }
        })
    }

    flow?.nodes?.takeIf { it.isNotEmpty() }?.let { nodes ->
        val duplicateTitles = nodes.groupingBy { it.title }.eachCount().filterValues { it > 1 }.keys
        val titles = nodes.associate { node ->
            node.id to if (node.title in duplicateTitles) "${node.title} (${node.id})" else node.title
        }
        fun destination(id: String?) = if (id == null) "结束任务" else titles[id] ?: id
        put("流程起点", destination(nodes.first().id))
        for (node in nodes) {
            val title = titles.getValue(node.id)
            when (node) {
                is TaskNode.Action -> put("下一步 · $title", destination(node.nextNodeId))
                is TaskNode.Output -> put("输出文本 · $title", buildString {
                    appendLine("来源 · ${node.sourceLabel}")
                    appendLine(node.field.trim().ifBlank { "完整工具结果" })
                    append("下一步 → ${destination(node.nextNodeId)}")
                })
                is TaskNode.Trigger -> put(title, buildString {
                    appendLine(node.execution.label)
                    if (node.condition.isNotBlank()) appendLine("触发条件 · ${node.condition}")
                    append("下一步 → ${destination(node.nextNodeId)}")
                })
                is TaskNode.Branch -> put("分流节点 · $title", buildString {
                    node.rules.forEach { rule ->
                        appendLine("${rule.kind.label} · ${rule.conditionLabel} → ${destination(rule.targetNodeId)}")
                    }
                    append("否则 → ${destination(node.fallbackNodeId)}")
                })
            }
        }
    }
}
