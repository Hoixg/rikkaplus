package me.rerere.rikkahub.data.automation

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.data.model.Conversation
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.uuid.Uuid

@Serializable
enum class TaskMode(val label: String) {
    NEW_CHAT("新建聊天"),
    FOLLOW_UP("继续聊天"),
    REGENERATE("重新生成"),
}

@Serializable
enum class ScheduleKind { ONCE, DAILY, WEEKLY, INTERVAL }

@Serializable
data class TaskSchedule(
    val kind: ScheduleKind = ScheduleKind.DAILY,
    val at: Long = 0,
    val timeMinutes: Int = 540,
    val intervalMinutes: Int = 1440,
    val weekdays: Set<Int> = setOf(1, 2, 3, 4, 5),
    val startDate: String? = null,
    val endDate: String? = null,
    val timesMinutes: List<Int> = emptyList(),
    val atTimes: List<Long> = emptyList(),
) {
    val recurringTimes: List<Int> get() = timesMinutes.ifEmpty { listOf(timeMinutes) }.distinct().sorted()
    val onceTimes: List<Long> get() = atTimes.ifEmpty { listOf(at) }.distinct().sorted()

    fun withRecurringTimes(times: List<Int>): TaskSchedule {
        require(times.isNotEmpty()) { "请至少保留一个执行时间" }
        val ordered = times.distinct().sorted()
        return copy(timeMinutes = ordered.first(), timesMinutes = ordered)
    }

    fun withOnceTimes(times: List<Long>): TaskSchedule {
        require(times.isNotEmpty()) { "请至少保留一个执行时间" }
        val ordered = times.distinct().sorted()
        return copy(at = ordered.first(), atTimes = ordered)
    }

    fun sameTimingAs(other: TaskSchedule): Boolean = kind == other.kind && when (kind) {
        ScheduleKind.ONCE -> onceTimes == other.onceTimes
        ScheduleKind.INTERVAL -> intervalMinutes == other.intervalMinutes
        ScheduleKind.DAILY, ScheduleKind.WEEKLY -> recurringTimes == other.recurringTimes &&
            startDate == other.startDate && endDate == other.endDate &&
            (kind != ScheduleKind.WEEKLY || weekdays == other.weekdays)
    }

    fun validate() {
        require(
            kind !in setOf(ScheduleKind.DAILY, ScheduleKind.WEEKLY) || recurringTimes.all { it in 0..1439 }
        ) { "执行时间无效" }
        require(kind != ScheduleKind.INTERVAL || intervalMinutes >= 15) { "执行间隔至少为 15 分钟" }
        require(kind != ScheduleKind.WEEKLY || (weekdays.all { it in 1..7 } && weekdays.isNotEmpty())) {
            "请至少选择一个有效的星期"
        }
        val start = startDate?.let(LocalDate::parse)
        val end = endDate?.let(LocalDate::parse)
        require(start == null || end == null || start <= end) { "结束日期不能早于开始日期" }
        require(kind != ScheduleKind.ONCE || onceTimes.all { it > 0 }) { "请选择执行日期和时间" }
    }

    /** Local calendar schedules follow time-zone changes; intervals retain their original anchor. */
    fun next(now: Long, anchor: Long, zone: ZoneId = ZoneId.systemDefault()): Long? = when (kind) {
        ScheduleKind.ONCE -> onceTimes.firstOrNull { it > now }
        ScheduleKind.INTERVAL -> {
            val period = intervalMinutes.toLong() * 60_000
            anchor + ((now - anchor).coerceAtLeast(0) / period + 1) * period
        }
        ScheduleKind.DAILY, ScheduleKind.WEEKLY -> {
            val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val first = maxOf(today, startDate?.let(LocalDate::parse) ?: today)
            val end = endDate?.let(LocalDate::parse)
            (0L..7L).firstNotNullOfOrNull { offset ->
                val day = first.plusDays(offset)
                if ((end != null && day > end) ||
                    (kind == ScheduleKind.WEEKLY && day.dayOfWeek.value !in weekdays)) {
                    null
                } else {
                    recurringTimes.map { minutes ->
                        day.atTime(LocalTime.of(minutes / 60, minutes % 60)).atZone(zone)
                            .withEarlierOffsetAtOverlap().toInstant().toEpochMilli()
                    }.filter { it > now }.minOrNull()
                }
            }
        }
    }

    fun describe(): String {
        val time = recurringTimes.joinToString("、") { "%02d:%02d".format(java.util.Locale.ROOT, it / 60, it % 60) }
        val range = listOfNotNull(startDate?.let { "从 $it 起" }, endDate?.let { "至 $it 止" }).joinToString("，")
        val text = when (kind) {
            ScheduleKind.ONCE -> {
                val dates = onceTimes.map { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) }
                val date = dates.first().toLocalDate()
                if (dates.all { it.toLocalDate() == date }) {
                    "$date " + dates.joinToString("、") {
                        it.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                    }
                } else {
                    dates.joinToString(
                        "、"
                    ) { it.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) }
                }
            }
            ScheduleKind.DAILY -> "每天 $time"
            ScheduleKind.WEEKLY -> weekdays.filter { it in 1..7 }.sorted().joinToString(
                "、"
            ) { "周${"一二三四五六日"[it - 1]}" } +
                " $time"
            ScheduleKind.INTERVAL -> "每 $intervalMinutes 分钟"
        }
        return if (range.isBlank() ||
            kind !in setOf(ScheduleKind.DAILY, ScheduleKind.WEEKLY)) {
            text
        } else {
            "$text · $range"
        }
    }
}

@Serializable
enum class PromptMode(val label: String) {
    AI("AI 执行"), DIRECT("直接执行"), REVIEW("执行后 AI 接手"),
}

@Serializable
data class RecordedCall(val tool: String, val arguments: JsonObject)

@Serializable
data class TaskExecutionPrompt(
    val name: String,
    val prompt: String,
    val execution: PromptMode = PromptMode.AI,
    val steps: List<RecordedCall> = emptyList(),
) {
    internal val nameKey: String get() = name.trim().lowercase()

    internal fun matchesName(value: String): Boolean = nameKey == value.trim().lowercase()
}

internal fun List<TaskExecutionPrompt>.validateExecutionPrompts() {
    require(all { it.name.isNotBlank() && it.prompt.isNotBlank() }) { "请填写每条执行提示词的名称和内容" }
    require(all { it.execution == PromptMode.AI || it.steps.isNotEmpty() }) { "请先让 AI 在聊天中上传执行步骤" }
    require(distinctBy(TaskExecutionPrompt::nameKey).size == size) { "执行提示词名称不能重复" }
}

@Serializable
data class TaskDefinition(
    val name: String = "",
    val prompt: String = "",
    val assistantId: String = "",
    val mode: TaskMode = TaskMode.NEW_CHAT,
    val conversationId: String? = null,
    val userMessageId: String? = null,
    val modelId: String? = null,
    val schedule: TaskSchedule = TaskSchedule(),
    val notify: Boolean = true,
    val resetContextBeforeRun: Boolean = false,
    val allowedTriggerTaskIds: Set<String> = emptySet(),
    val executionPrompts: List<TaskExecutionPrompt> = emptyList(),
    // Only populated on the run snapshot. Resume from the same procedure after tool approval.
    val procedureIndex: Int? = null,
    val flow: TaskFlow? = null,
    val flowNodeId: String? = null,
    val flowPreviousActionId: String? = null,
    val isTriggeredRun: Boolean = false,
) {
    val procedure get() = procedureIndex?.let { executionPrompts[it] }
    private val hasTriggerNode get() = flow?.nodes?.any { it is TaskNode.Trigger } == true
    internal val hasAiTrigger get() = !isTriggeredRun &&
        flow?.nodes?.any { it is TaskNode.Trigger && it.execution == TriggerMode.AI } == true
    internal val activeAiTrigger: TaskNode.Trigger?
        get() = (flow?.nodes?.firstOrNull { it.id == flowNodeId } as? TaskNode.Trigger)
            ?.takeIf { !isTriggeredRun && it.execution == TriggerMode.AI }
    val directOnly get() = (executionPrompts.isNotEmpty() || hasTriggerNode) &&
        !hasAiTrigger && executionPrompts.all { it.execution == PromptMode.DIRECT }

    val hasFlow get() = flow?.nodes?.isNotEmpty() == true
    val needsPromptChoice get() = !hasFlow && executionPrompts.size > 1 && !directOnly
    internal val canSelectRecording get() = needsPromptChoice && procedureIndex == null &&
        executionPrompts.any { it.execution != PromptMode.AI }

    internal fun forRun(): TaskDefinition {
        val first = flow?.nodes?.firstOrNull()
        if (first != null) return atFlowNode(first.id, previousActionId = null)
        return if (directOnly || executionPrompts.singleOrNull()?.execution == PromptMode.REVIEW) {
            copy(procedureIndex = 0)
        } else this
    }

    internal fun atFlowNode(nodeId: String, previousActionId: String?): TaskDefinition {
        val node = checkNotNull(flow).nodes.single { it.id == nodeId }
        val index = (node as? TaskNode.Action)?.let { action ->
            executionPrompts.indexOfFirst { it.matchesName(action.promptName) }.also { check(it >= 0) }
        }
        return copy(flowNodeId = node.id, flowPreviousActionId = previousActionId, procedureIndex = index)
    }

    internal fun selectRecording(name: String): TaskDefinition {
        require(canSelectRecording) { "当前任务无需选择执行步骤" }
        val index = executionPrompts.indexOfFirst { it.matchesName(name) }
        require(index >= 0) { "当前任务没有该执行提示词" }
        require(executionPrompts[index].execution != PromptMode.AI) { "请用 read_prompt 读取该提示词并由 AI 执行" }
        return copy(procedureIndex = index)
    }

    internal fun nextProcedure(): TaskDefinition? {
        if (hasFlow || !directOnly) return null
        val next = (procedureIndex ?: return null) + 1
        return if (next in executionPrompts.indices) copy(procedureIndex = next) else null
    }

    /** Restore recorded calls, keep saved routes when omitted, and clear per-run state. */
    internal fun preserveRecordings(previous: TaskDefinition?): TaskDefinition = copy(
        procedureIndex = null,
        flow = flow ?: previous?.flow,
        flowNodeId = null,
        flowPreviousActionId = null,
        isTriggeredRun = false,
        executionPrompts = executionPrompts.map { entry ->
            val old = previous?.executionPrompts?.find { it.matchesName(entry.name) && it.prompt == entry.prompt }
            old?.copy(name = entry.name) ?: TaskExecutionPrompt(entry.name, entry.prompt)
        },
    )

    fun validate() {
        validateContent()
        Uuid.parse(assistantId)
        modelId?.let(Uuid::parse)
        require(mode == TaskMode.NEW_CHAT || conversationId != null) { "请选择目标聊天" }
        require(mode != TaskMode.REGENERATE || userMessageId != null) { "请选择要重新生成的用户消息" }
        require(!resetContextBeforeRun || mode == TaskMode.FOLLOW_UP) { "只有继续聊天任务支持执行前清空上下文和记录" }
        conversationId?.let(Uuid::parse)
        userMessageId?.let(Uuid::parse)
        schedule.validate()
    }

    internal fun validateContent() {
        require(name.isNotBlank()) { "请输入任务名称" }
        require((executionPrompts.isEmpty() && (mode == TaskMode.REGENERATE || hasTriggerNode)) || prompt.isNotBlank()) {
            "请填写任务说明"
        }
        executionPrompts.validateExecutionPrompts()
        if (hasFlow) {
            require(executionPrompts.isNotEmpty() || hasTriggerNode) { "请至少添加一个执行节点或触发任务节点" }
            checkNotNull(flow).validate(executionPrompts)
        }
    }

    /** Called once after reserving a follow-up run; approval continuations keep this run's messages. */
    internal fun prepareConversation(conversation: Conversation): Conversation =
        if (mode == TaskMode.FOLLOW_UP && resetContextBeforeRun) {
            // Compression checkpoints and alternative branches live in messageNodes.
            conversation.copy(messageNodes = emptyList(), chatSuggestions = emptyList())
        } else {
            conversation
        }

    internal fun continuesConversation(conversation: Conversation): Boolean =
        mode == TaskMode.FOLLOW_UP && matchesTarget(conversation)

    private fun matchesTarget(conversation: Conversation): Boolean =
        conversation.id.toString() == conversationId && conversation.assistantId.toString() == assistantId

    fun validateTarget(target: Conversation?) {
        if (mode == TaskMode.NEW_CHAT) return
        require(target != null && matchesTarget(target)) { "目标聊天已删除或不属于所选助手" }
        if (mode == TaskMode.REGENERATE) {
            require(target.currentMessages.any {
                it.role == MessageRole.USER && it.id.toString() == userMessageId
            }) { "所选用户消息已删除或当前分支已改变" }
        }
    }
}
