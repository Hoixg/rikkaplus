package me.rerere.rikkahub.data.automation

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.uuid.Uuid

@Serializable
data class TaskFlow(val nodes: List<TaskNode> = emptyList())

@Serializable
sealed interface TaskNode {
    val id: String

    @Serializable
    @SerialName("action")
    data class Action(
        override val id: String,
        val promptName: String,
        val nextNodeId: String? = null,
    ) : TaskNode

    @Serializable
    @SerialName("branch")
    data class Branch(
        override val id: String,
        val name: String,
        val rules: List<TaskBranchRule> = emptyList(),
        val fallbackNodeId: String? = null,
    ) : TaskNode

    @Serializable
    @SerialName("output")
    data class Output(
        override val id: String,
        val name: String = "输出文本",
        val field: String = "",
        val nextNodeId: String? = null,
        val toolName: String = "",
        val toolOccurrence: Int? = null,
    ) : TaskNode

    @Serializable
    @SerialName("trigger")
    data class Trigger(
        override val id: String,
        val taskId: String = "",
        val taskName: String = "",
        val nextNodeId: String? = null,
        val execution: TriggerMode = TriggerMode.DIRECT,
        val condition: String = "",
    ) : TaskNode
}

@Serializable
enum class TriggerMode(val label: String) {
    AI("AI 执行"), DIRECT("直接执行"),
}

@Serializable
data class TaskBranchRule(
    val kind: TaskRuleKind,
    val targetNodeId: String? = null,
    val field: String = "",
    val operator: TaskRuleOperator = TaskRuleOperator.EQUALS,
    val value: String = "",
    val endValue: String = "",
)

@Serializable
enum class TaskRuleKind { TIME, NUMBER, TEXT }

@Serializable
enum class TaskRuleOperator { EQUALS, NOT_EQUALS, LESS, LESS_OR_EQUAL, GREATER, GREATER_OR_EQUAL, CONTAINS }

internal val TaskNode.title: String
    get() = when (this) {
        is TaskNode.Action -> promptName
        is TaskNode.Branch -> name
        is TaskNode.Output -> name
        is TaskNode.Trigger -> taskName.takeIf { it.isNotBlank() }?.let { "触发任务 · $it" } ?: "触发任务"
    }

internal val TaskNode.linearNextNodeId: String?
    get() = when (this) {
        is TaskNode.Action -> nextNodeId
        is TaskNode.Output -> nextNodeId
        is TaskNode.Trigger -> nextNodeId
        is TaskNode.Branch -> null
    }

internal val TaskNode.Output.sourceLabel: String
    get() = when {
        toolName.isBlank() -> "最后调用的工具"
        toolOccurrence != null -> "${toolName.trim()}（第 $toolOccurrence 次）"
        else -> "最近一次 ${toolName.trim()}"
    }

internal val TaskRuleKind.label: String
    get() = when (this) {
        TaskRuleKind.TIME -> "时间段"
        TaskRuleKind.NUMBER -> "数值"
        TaskRuleKind.TEXT -> "文本"
    }

internal val TaskRuleOperator.label: String
    get() = when (this) {
        TaskRuleOperator.EQUALS -> "等于"
        TaskRuleOperator.NOT_EQUALS -> "不等于"
        TaskRuleOperator.LESS -> "小于"
        TaskRuleOperator.LESS_OR_EQUAL -> "小于等于"
        TaskRuleOperator.GREATER -> "大于"
        TaskRuleOperator.GREATER_OR_EQUAL -> "大于等于"
        TaskRuleOperator.CONTAINS -> "包含"
    }

internal val TaskBranchRule.conditionLabel: String
    get() = when {
        kind == TaskRuleKind.TIME && value.isNotBlank() && endValue.isNotBlank() -> "$value–$endValue"
        value.isBlank() || kind == TaskRuleKind.TIME -> kind.label
        else -> "${field.ifBlank { kind.label }} ${operator.label} $value"
    }

internal fun TaskFlow.validate(prompts: List<TaskExecutionPrompt>) {
    val positions = nodes.mapIndexed { index, node -> node.id to index }.toMap()
    require(positions.size == nodes.size && positions.keys.none { it.isBlank() }) { "节点 ID 不能为空或重复" }

    val actionNames = nodes.filterIsInstance<TaskNode.Action>().map { it.promptName.trim().lowercase() }
    val promptNames = prompts.map(TaskExecutionPrompt::nameKey)
    require(actionNames.size == actionNames.toSet().size && actionNames.toSet() == promptNames.toSet()) {
        "每条执行内容必须对应一个执行节点"
    }

    nodes.forEachIndexed { index, node ->
        fun checkDestination(target: String?) {
            if (target == null) return
            val targetIndex = requireNotNull(positions[target]) { "所选目标节点已不存在" }
            require(targetIndex > index) { "目标须为排在当前节点之后的节点" }
        }
        when (node) {
            is TaskNode.Action -> checkDestination(node.nextNodeId)
            is TaskNode.Output -> {
                node.validate()
                checkDestination(node.nextNodeId)
            }
            is TaskNode.Trigger -> {
                require(Uuid.parseOrNull(node.taskId) != null) { "请选择要触发的定时任务" }
                checkDestination(node.nextNodeId)
            }
            is TaskNode.Branch -> {
                require(node.name.isNotBlank()) { "请填写分流节点名称" }
                require(node.rules.isNotEmpty()) { "请为「${node.name}」添加分流规则" }
                node.rules.forEach { rule ->
                    rule.validate()
                    checkDestination(rule.targetNodeId)
                }
                checkDestination(node.fallbackNodeId)
            }
        }
    }
}

internal fun TaskNode.Output.validate() {
    require(name.isNotBlank()) { "请填写输出节点名称" }
    requireValidResultField(field)
    require(toolOccurrence == null || toolName.isNotBlank() && toolOccurrence > 0) {
        "调用次数须从 1 开始，并指定工具名称"
    }
}

internal fun TaskNode.Branch.selectDestination(minuteOfDay: Int, input: JsonElement?): String? {
    val match = rules.firstOrNull { it.matches(minuteOfDay, input) }
    return if (match != null) match.targetNodeId else fallbackNodeId
}

internal fun TaskBranchRule.validate() {
    if (kind != TaskRuleKind.TIME) requireValidResultField(field)
    when (kind) {
        TaskRuleKind.TIME -> {
            val start = timeMinutes(value)
            val end = timeMinutes(endValue)
            require(start != null && end != null) { "时间格式须为 HH:mm" }
            require(start != end) { "分流时段的开始和结束时间须不同" }
        }
        TaskRuleKind.NUMBER -> {
            require(value.trim().toBigDecimalOrNull() != null) { "请输入有效的比较数字" }
            require(operator != TaskRuleOperator.CONTAINS) { "请选择数值比较方式" }
        }
        TaskRuleKind.TEXT -> {
            require(value.isNotBlank()) { "请输入比较值" }
            require(operator == TaskRuleOperator.EQUALS ||
                operator == TaskRuleOperator.NOT_EQUALS || operator == TaskRuleOperator.CONTAINS
            ) { "请选择相等、不等或包含" }
        }
    }
}

private fun TaskBranchRule.matches(minuteOfDay: Int, input: JsonElement?): Boolean {
    if (kind == TaskRuleKind.TIME) {
        val start = timeMinutes(value) ?: return false
        val end = timeMinutes(endValue) ?: return false
        if (minuteOfDay !in 0..1439 || start == end) return false
        return if (start < end) minuteOfDay in start until end else minuteOfDay >= start || minuteOfDay < end
    }

    val actual = input.resultAt(field.trim()) as? JsonPrimitive ?: return false
    if (kind == TaskRuleKind.NUMBER) {
        val number = actual.content.trim().toBigDecimalOrNull() ?: return false
        val reference = value.trim().toBigDecimalOrNull() ?: return false
        val order = number.compareTo(reference)
        return when (operator) {
            TaskRuleOperator.EQUALS -> order == 0
            TaskRuleOperator.NOT_EQUALS -> order != 0
            TaskRuleOperator.LESS -> order < 0
            TaskRuleOperator.LESS_OR_EQUAL -> order <= 0
            TaskRuleOperator.GREATER -> order > 0
            TaskRuleOperator.GREATER_OR_EQUAL -> order >= 0
            TaskRuleOperator.CONTAINS -> false
        }
    }

    if (!actual.isString) return false
    return when (operator) {
        TaskRuleOperator.EQUALS -> actual.content == value
        TaskRuleOperator.NOT_EQUALS -> actual.content != value
        TaskRuleOperator.CONTAINS -> actual.content.contains(value)
        else -> false
    }
}

private val localTimePattern = Regex("""([01][0-9]|2[0-3]):([0-5][0-9])""")

private fun timeMinutes(value: String): Int? = localTimePattern.matchEntire(value.trim())?.let {
    it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt()
}

private fun requireValidResultField(field: String) {
    require(field.isResultFieldPath()) { "字段路径应使用点分隔" }
}

internal fun String.isResultFieldPath(): Boolean =
    isBlank() || trim().split('.').none { it.isBlank() }

internal fun JsonElement?.resultAt(path: String): JsonElement? {
    var element = this
    if (path.isNotEmpty()) {
        for (segment in path.split('.')) {
            element = when (val current = element) {
                is JsonObject -> current[segment]
                is JsonArray -> segment.toIntOrNull()?.let { current.getOrNull(it) }
                else -> null
            } ?: return null
        }
    }
    return element?.takeUnless { it is JsonNull }
}
