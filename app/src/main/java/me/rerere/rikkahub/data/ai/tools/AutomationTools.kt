package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.automation.AutomationRepository
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.utils.JsonInstant
import kotlin.uuid.Uuid

internal val automationReadActions = setOf("list", "get", "options", "history")
internal enum class AutomationApprovalOperation(val action: String) {
    CREATE("create"), UPDATE("update"), RUN("run"), DELETE("delete"),
}

internal val automationWriteActions = AutomationApprovalOperation.entries.mapTo(linkedSetOf()) { it.action } + "cancel"

internal fun automationNeedsApproval(action: String, exemptions: Set<String>): Boolean =
    action == "cancel" || action == "save" || (action in automationWriteActions && action !in exemptions)

internal fun automationActionsFor(scheduledTargets: Set<String>?): Set<String> = when {
    scheduledTargets == null -> automationReadActions + automationWriteActions
    scheduledTargets.isNotEmpty() -> automationReadActions + "run"
    else -> automationReadActions
}

internal fun requireAutomationAction(action: String, scheduledTargets: Set<String>?, targetId: String? = null) {
    require(action in automationActionsFor(scheduledTargets) || (scheduledTargets == null && action == "save")) {
        when {
            scheduledTargets == null -> "未知操作"
            action == "run" -> "用户未选择允许执行的定时任务"
            else -> "定时执行不能创建、修改、删除或取消定时任务"
        }
    }
    require(action != "run" || scheduledTargets == null || targetId in scheduledTargets) { "用户未选择允许执行这项定时任务" }
}

/** Freeze the requested change before checking approval so the preview and the executed operation match. */
suspend fun createAutomationTools(
    repository: AutomationRepository,
    conversations: ConversationRepository,
    store: SettingsStore,
    assistantId: Uuid,
    conversationId: Uuid,
    cancel: suspend (String) -> Unit,
): List<Tool> {
    val assistant = assistantId.toString()
    val conversation = conversationId.toString()
    val scheduledRun = repository.forConversation(conversation)
    val scheduledTargets = scheduledRun?.let { repository.allowedTriggerTaskIds(it) }
    val executionScope = when {
        scheduledTargets == null -> "Run a saved task only when the user asks to execute it now."
        scheduledTargets.isNotEmpty() ->
            "This scheduled run may use run only for tasks the user selected. Find them with list and use only IDs marked can_run=true, when the saved instructions call for it. The triggered run cannot trigger other tasks."
        else -> "This scheduled run can only query tasks."
    }
    return listOf(Tool(
        name = "scheduled_task",
        description = """
            Query and manage scheduled tasks of the current assistant. Read actions: list, get, options, history.
            For questions about existing tasks, call list DIRECTLY with only action=list. No conversation lookup, options, recent_chats or conversation_search is needed first; the current assistant is already known.
            list returns task IDs, names, modes, linked conversation IDs and schedules. Use get for a task's full definition or history for its runs, using the ID from list. An empty list means no tasks for this assistant; do not search chats to invent task state.
            Ordinary chats can use create, update, delete, run, cancel. The app applies the user's approval settings to each final operation. Send all changes to one task in one operation.
            Only CREATE schedules when the human explicitly requests future/recurring work. Requests to list, inspect or check existing tasks are read operations and should use this tool directly. Other ordinary requests mean do the work now.
            A saved task prompt is one execution's content, never permission to schedule another task.
            options is NOT task lookup or a required preflight. By default it only returns fresh task/request UUIDs and current_conversation_id. Use it only when preparing a create/run operation or selecting configuration.
            Set include_models=true only when selecting an explicit model override. Set include_conversations=true only when selecting another target chat for FOLLOW_UP/REGENERATE. Neither list is loaded by default.
            With target_conversation_id, options returns that chat's selected-branch user message IDs for REGENERATE. For a task targeting this chat, use current_conversation_id without enumerating chats.
            create: use a fresh id from options, definition, enabled (default true). update: use id and revision from list/get, then send all changed fields together. Omitted fields, including nested schedule fields and enabled, keep their saved values. Change the enabled state using update. Check the result before saying the change succeeded.
            For partial prompt edits, include prompt_edits in update, with old_text, new_text and optional replace_all in each item. Edits apply in order using workspace_edit_file matching. Include an anchor in new_text to insert content, or use new_text="" to delete it. Send all passages in one update. Do not also send definition.prompt when using prompt_edits.
            delete/run/cancel require id and revision from list/get. run also requires a fresh request_id from options; retries MUST reuse it. cancel requires run_id from get.
            definition fields: name, prompt, mode (NEW_CHAT/FOLLOW_UP/REGENERATE), conversationId, userMessageId, modelId, notify, resetContextBeforeRun, schedule.
            NEW_CHAT starts a chat; FOLLOW_UP appends to conversationId when idle; REGENERATE copies the selected user message and preceding context into a NEW chat (prompt can be empty).
            resetContextBeforeRun defaults false and is allowed only for FOLLOW_UP. When true, every run permanently deletes the target chat's previous messages, branches and compression summaries before sending the prompt, keeping chat settings and only the current run's records. Enable only when the human explicitly requests clearing previous chat records.
            schedule fields: kind (ONCE/DAILY/WEEKLY/INTERVAL), at (one ONCE Unix epoch millisecond instant), atTimes (optional ONCE array of Unix epoch millisecond instants), timeMinutes (one recurring time, minutes after midnight), timesMinutes (optional DAILY/WEEKLY array of minutes after midnight), intervalMinutes (>=15), weekdays (1=Mon..7=Sun), startDate/endDate (inclusive yyyy-MM-dd, nullable).
            Multiple times belong to ONE task: DAILY at 10:00 and 18:00 uses timesMinutes=[600,1080]; WEEKLY also sets weekdays. For several runs on a chosen date, use ONCE with atTimes containing those absolute instants. Nonempty arrays take precedence over their scalar at/timeMinutes; repeated and unordered times are sorted and deduplicated for scheduling. ONCE stops after its last instant. Do not create separate tasks for each time unless requested.
            Arrays replace the saved array; null clears nullable fields such as modelId or endDate. Updating timeMinutes alone switches to that single recurring time; updating at alone switches to that single ONCE instant, clearing the corresponding multi-time array.
            Defaults: DAILY at 09:00, interval 1440 minutes, weekdays Mon-Fri. Requires exact-alarm access to enable; use enabled=false to save a disabled task. run does not change future scheduling.
            $executionScope After denial, do not retry without a new human request.
        """.trimIndent(),
        parameters = {
            fun field(type: String) = buildJsonObject { put("type", type) }
            InputSchema.Obj(buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("description", "Query existing tasks: list directly, then get/history by task ID. options only prepares IDs or explicitly requested model/chat choices; never use it before list/get/history.")
                    put("enum", JsonArray(automationActionsFor(scheduledTargets).map(::JsonPrimitive)))
                })
                listOf("id", "revision", "request_id", "run_id", "target_conversation_id").forEach { put(it, field("string")) }
                put("include_models", buildJsonObject {
                    put("type", "boolean")
                    put("default", false)
                    put("description", "options only: load configured model choices when selecting a model override. Default false.")
                })
                put("include_conversations", buildJsonObject {
                    put("type", "boolean")
                    put("default", false)
                    put("description", "options only: load this assistant's chat choices when selecting another target chat. Default false. Not needed for querying tasks.")
                })
                put("enabled", field("boolean"))
                put("prompt_edits", buildJsonObject {
                    put("type", "array")
                    put("description", "update only: all prompt replacements, applied in order. Use an empty new_text to delete a passage.")
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("old_text", field("string"))
                            put("new_text", field("string"))
                            put("replace_all", field("boolean"))
                        })
                        put("required", buildJsonArray { add("old_text"); add("new_text") })
                    })
                })
                put("definition", buildJsonObject {
                    put("type", "object")
                    put("description", "create: task definition with name, prompt and schedule. update: only changed fields; omitted fields and nested schedule fields are preserved.")
                    put("properties", buildJsonObject {
                        listOf("name", "prompt", "mode").forEach { put(it, field("string")) }
                        listOf("conversationId", "userMessageId", "modelId").forEach {
                            put(it, buildJsonObject { put("type", buildJsonArray { add("string"); add("null") }) })
                        }
                        put("notify", field("boolean"))
                        put("resetContextBeforeRun", buildJsonObject {
                            put("type", "boolean")
                            put("description", "FOLLOW_UP only, default false. Permanently delete old chat messages, branches and compression summaries before every run. Requires an explicit human request to clear previous records.")
                        })
                        put("schedule", buildJsonObject {
                            put("type", "object")
                            put("properties", buildJsonObject {
                                put("kind", field("string"))
                                listOf("at", "timeMinutes", "intervalMinutes").forEach { put(it, field("integer")) }
                                listOf("weekdays", "timesMinutes", "atTimes").forEach {
                                    put(it, buildJsonObject { put("type", "array"); put("items", field("integer")) })
                                }
                                listOf("startDate", "endDate").forEach {
                                    put(it, buildJsonObject { put("type", buildJsonArray { add("string"); add("null") }) })
                                }
                            })
                        })
                    })
                })
            }, required = listOf("action"))
        },
        systemPrompt = { _, _ ->
            "For questions about existing scheduled tasks, use scheduled_task action=list directly, then get/history only as needed. " +
                "Do not first query chats or call options. Current conversation ID is $conversationId; task scope is already the current assistant. " +
                "options prepares IDs; chat/model choices are loaded only with include_conversations/include_models=true. " +
                "Use one create or update call per task. Send all changed fields together and use prompt_edits for multiple prompt passages. Do not request an extra save. " +
                "Creating schedules requires an explicit future/recurring-work request. $executionScope " +
                "Never retry a denied task operation without new human instructions."
        },
        needsApproval = {
            automationNeedsApproval(it.jsonObject.text("action").orEmpty(), store.settingsFlow.value.automationApprovalExemptions)
        },
        prepareArguments = { input ->
            val args = input.jsonObject
            val action = args.text("action").orEmpty()
            require(action in automationReadActions || action in automationWriteActions) { "未知操作" }
            if (action in automationReadActions) {
                input
            } else {
                val targetId = args.text("id")
                val sourceRun = scheduledRun ?: repository.forConversation(conversation)
                requireAutomationAction(action, sourceRun?.let { repository.allowedTriggerTaskIds(it) }, targetId)
                val current = targetId?.let { repository.task(it) }
                val settings = store.settingsFlow.value
                val prepared = prepareAutomationMutation(args, current, assistant) { id ->
                    runCatching { settings.findModelById(Uuid.parse(id)) }.getOrNull()
                        ?.displayName?.takeIf { it.isNotBlank() }?.let { "$it ($id)" } ?: id
                }
                prepared["definition"]?.let { repository.validate(JsonInstant.decodeFromJsonElement<TaskDefinition>(it)) }
                prepared
            }
        },
        execute = { input ->
            val args = input.jsonObject
            fun text(key: String) = args[key]?.jsonPrimitive?.contentOrNull
            val action = text("action").orEmpty()
            val sourceRun = scheduledRun ?: if (action in automationWriteActions || action == "save") {
                repository.forConversation(conversation)
            } else null
            val targetId = text("id")
            val allowedTargets = sourceRun?.let { repository.allowedTriggerTaskIds(it) }
            requireAutomationAction(action, allowedTargets, targetId)
            val task = targetId?.let { repository.task(it) }
            require(task == null || task.assistantId == assistant) { "找不到当前助手的任务" }
            fun requireTask() = requireAutomationTask(task, assistant, text("revision"))
            val result = when (action) {
                "list" -> buildJsonArray { repository.tasks(assistantId.toString()).forEach { add(taskSummary(it, allowedTargets)) } }
                "get" -> buildJsonObject {
                    val current = requireNotNull(task) { "任务不存在" }
                    taskSummary(current, allowedTargets).forEach { (key, value) -> put(key, value) }
                    put("definition", JsonInstant.encodeToJsonElement(current.definition))
                    put("active_runs", JsonArray(repository.active().filter { it.taskId == text("id") }.map { JsonInstant.encodeToJsonElement(it.id) }))
                }
                "options" -> buildAutomationOptions(
                    arguments = args,
                    conversationId = conversationId,
                    models = { buildJsonArray { store.awaitLoaded().providers.forEach { provider -> provider.models.forEach {
                        if (it.type == me.rerere.ai.provider.ModelType.CHAT) add(buildJsonObject {
                            put("id", it.id.toString()); put("name", it.displayName); put("provider", provider.name)
                        })
                    } } } },
                    conversations = { buildJsonArray { conversations.getRecentConversations(assistantId, 30).forEach {
                        add(buildJsonObject { put("id", it.id.toString()); put("title", it.title) })
                    } } },
                    userMessages = { id ->
                        val target = requireNotNull(conversations.getConversationById(id)) { "目标聊天不存在" }
                        require(target.assistantId == assistantId) { "目标聊天不属于当前助手" }
                        buildJsonArray { target.currentMessages.filter { it.role == me.rerere.ai.core.MessageRole.USER }.forEach {
                            add(buildJsonObject { put("id", it.id.toString()); put("preview", it.toText().take(200)) })
                        } }
                    },
                )
                "history" -> buildJsonArray { requireNotNull(task); repository.history(task.id).forEach {
                    add(buildJsonObject { put("id", it.id); put("state", it.state.name); put("detail", it.detail); put("conversation_id", it.conversationId); put("due_at", it.dueAt) })
                } }
                "create", "update", "save" -> {
                    // Continue an already approved save from a chat written by the previous app version.
                    val old = if (action == "update" || action == "save" && text("revision") != null) requireTask() else null
                    val id = text("id") ?: error("缺少任务 ID")
                    val definition = JsonInstant.decodeFromJsonElement<TaskDefinition>(args.getValue("definition"))
                        .copy(assistantId = assistant, allowedTriggerTaskIds = old?.definition?.allowedTriggerTaskIds.orEmpty())
                    repository.save(id, definition, args["enabled"]?.jsonPrimitive?.booleanOrNull, old?.revision)
                    taskSummary(requireNotNull(repository.task(id)))
                }
                "delete" -> {
                    val current = requireTask()
                    repository.delete(current.id, current.revision)
                    JsonPrimitive("已删除任务")
                }
                "run" -> {
                    val current = requireTask()
                    val request = text("request_id") ?: error("请先用 options 获取执行请求 ID")
                    Uuid.parse(request)
                    val queued = repository.queue(current.id, current.revision, request, triggeredByRunId = sourceRun?.id)
                    repository.kick()
                    JsonPrimitive("执行 ${queued?.id}：${queued?.state?.label}")
                }
                "cancel" -> {
                    val current = requireTask()
                    val run = repository.run(text("run_id") ?: error("缺少运行 ID"))
                    require(run?.taskId == current.id) { "运行记录不属于该任务" }
                    cancel(run!!.id)
                    JsonPrimitive("已取消本次执行")
                }
                else -> error("未知操作")
            }
            listOf(UIMessagePart.Text(result.toString()))
        },
    ))
}

private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

private fun requireAutomationTask(task: AutomationTask?, assistantId: String, revision: String?): AutomationTask {
    val current = requireNotNull(task?.takeIf { it.assistantId == assistantId }) { "任务已删除或不属于当前助手" }
    require(revision == current.revision) { "任务已变化，请重新读取后操作" }
    return current
}

internal fun prepareAutomationMutation(
    args: JsonObject,
    task: AutomationTask?,
    assistantId: String,
    modelLabel: (String) -> String = { it },
): JsonObject {
    val action = args.text("action")
    val id = args.text("id") ?: error("缺少任务 ID")
    Uuid.parse(id)
    require(task == null || task.assistantId == assistantId) { "找不到当前助手的任务" }
    val current = if (action == "create") null else requireAutomationTask(task, assistantId, args.text("revision"))
    return when (action) {
        "create", "update" -> {
            val definition = resolveAutomationDefinition(args, current?.definition, assistantId)
            val enabled = args["enabled"]?.takeUnless { it is JsonNull }?.let { value ->
                require(value is JsonPrimitive && !value.isString) { "enabled 必须是布尔值" }
                requireNotNull(value.booleanOrNull) { "enabled 必须是布尔值" }
            } ?: true.takeIf { action == "create" }
            buildJsonObject {
                put("action", action)
                put("id", id)
                put("revision", current?.revision)
                put("enabled", enabled)
                put("definition", JsonInstant.encodeToJsonElement(definition))
                if (current != null) {
                    put("task_changes", JsonInstant.encodeToJsonElement(automationTaskChanges(current, definition, enabled, modelLabel)))
                }
            }
        }
        "delete", "run", "cancel" -> {
            val before = requireNotNull(current)
            buildJsonObject {
                put("action", action)
                put("id", id)
                put("revision", before.revision)
                put("task_preview", taskSummary(before))
                when (action) {
                    "run" -> put("request_id", Uuid.parse(args.text("request_id") ?: error("请先用 options 获取执行请求 ID")).toString())
                    "cancel" -> put("run_id", args.text("run_id") ?: error("缺少运行 ID"))
                }
            }
        }
        else -> error("未知操作")
    }
}

/** Apply partial fields and reuse the workspace's existing text replacers. */
internal fun resolveAutomationDefinition(args: JsonObject, current: TaskDefinition?, assistantId: String): TaskDefinition {
    val changes = args["definition"]?.jsonObject ?: if (current != null) JsonObject(emptyMap()) else error("缺少任务定义")
    require(current != null || changes.keys.containsAll(listOf("name", "prompt", "schedule"))) {
        "创建任务需要 name、prompt 和 schedule"
    }
    val saved = current?.let { JsonInstant.encodeToJsonElement(it).jsonObject } ?: JsonObject(emptyMap())
    val merged = saved.toMutableMap().apply {
        putAll(changes - "allowedTriggerTaskIds")
        (changes["schedule"] as? JsonObject)?.let { schedule ->
            put("schedule", JsonObject((saved["schedule"] as? JsonObject).orEmpty().toMutableMap().apply {
                putAll(schedule)
                if ("timeMinutes" in schedule && "timesMinutes" !in schedule) put("timesMinutes", JsonArray(emptyList()))
                if ("at" in schedule && "atTimes" !in schedule) put("atTimes", JsonArray(emptyList()))
            }))
        }
    }
    val definition = JsonInstant.decodeFromJsonElement<TaskDefinition>(JsonObject(merged)).copy(assistantId = assistantId)
    val edits = args["prompt_edits"]?.jsonArray ?: listOf(args).filter {
        "old_text" in it || "new_text" in it || "replace_all" in it
    }
    if (edits.isEmpty()) return definition
    require(current != null) { "提示词局部编辑只用于修改已有任务" }
    require("prompt" !in changes) { "请使用提示词局部编辑或完整替换，不要同时提交" }
    val prompt = edits.fold(definition.prompt) { text, element ->
        val edit = element.jsonObject
        val oldText = (edit["old_text"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: error("缺少 old_text")
        val newText = (edit["new_text"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: error("缺少 new_text")
        val replaceAll = edit["replace_all"]?.jsonPrimitive?.booleanOrNull ?: false
        replaceText(text, oldText, newText, replaceAll).updated
    }
    return definition.copy(prompt = prompt)
}

internal fun taskSummary(task: AutomationTask, allowedTargets: Set<String>? = null) = buildJsonObject {
    put("id", task.id); put("revision", task.revision); put("name", task.definition.name)
    put("schedule", task.definition.schedule.describe()); put("enabled", task.enabled); put("next_run_at", task.nextRunAt)
    put("mode", task.definition.mode.name)
    put("conversation_id", task.definition.conversationId)
    put("model_id", task.definition.modelId)
    allowedTargets?.let { put("can_run", task.id in it) }
}
