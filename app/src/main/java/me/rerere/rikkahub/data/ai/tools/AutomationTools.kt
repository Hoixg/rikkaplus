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
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.automation.AutomationRepository
import me.rerere.rikkahub.data.automation.AutomationRun
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.data.automation.PromptMode
import me.rerere.rikkahub.data.automation.RunState
import me.rerere.rikkahub.data.automation.TaskDefinition
import me.rerere.rikkahub.data.automation.TaskMode
import me.rerere.rikkahub.data.automation.TaskNode
import me.rerere.rikkahub.data.automation.TaskRuleKind
import me.rerere.rikkahub.data.automation.TaskRuleOperator
import me.rerere.rikkahub.data.automation.TriggerMode
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.utils.JsonInstant
import kotlin.uuid.Uuid

internal val automationReadActions = setOf("list", "get", "options", "history")
internal const val AUTOMATION_READ_PROMPT = "read_prompt"
internal const val AUTOMATION_RUN_PROMPT = "run_prompt"
internal const val AUTOMATION_TRIGGER_NODE = "trigger_node"
internal enum class AutomationApprovalOperation(val action: String) {
    CREATE("create"), UPDATE("update"), RUN("run"), DELETE("delete"),
}

internal val automationWriteActions = AutomationApprovalOperation.entries.mapTo(linkedSetOf()) { it.action } + "cancel"

internal fun automationNeedsApproval(action: String, exemptions: Set<String>): Boolean =
    action == "cancel" || action == "save" || (action in automationWriteActions && action !in exemptions)

internal fun automationActionsFor(
    scheduledTargets: Set<String>?,
    hasExecutionPrompts: Boolean = false,
    canSelectRecording: Boolean = false,
    canTriggerCurrentNode: Boolean = false,
): Set<String> = when {
    scheduledTargets == null -> automationReadActions + automationWriteActions + AUTOMATION_LIST_STEPS
    else -> buildSet {
        addAll(automationReadActions)
        if (canTriggerCurrentNode) add(AUTOMATION_TRIGGER_NODE)
        else if (scheduledTargets.isNotEmpty()) add("run")
        if (hasExecutionPrompts) add(AUTOMATION_READ_PROMPT)
        if (canSelectRecording) add(AUTOMATION_RUN_PROMPT)
    }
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
    getMessages: () -> List<UIMessage>,
    onRecordingSelected: ((AutomationRun) -> Unit)? = null,
): List<Tool> {
    val assistant = assistantId.toString()
    val conversation = conversationId.toString()
    val scheduledRun = repository.forConversation(conversation)
    val scheduledTargets = scheduledRun?.let { repository.allowedTriggerTaskIds(it) }
    val triggerNode = scheduledRun?.definition?.activeAiTrigger
    val promptScope = scheduledRun?.definition?.takeIf { it.executionPrompts.isNotEmpty() }
    val runInstructions = scheduledRun?.definition?.takeIf { triggerNode != null || promptScope != null }
        ?.let(::automationPromptInstructions)
    val actions = automationActionsFor(
        scheduledTargets, promptScope != null, promptScope?.canSelectRecording == true && onRecordingSelected != null,
        canTriggerCurrentNode = triggerNode != null,
    )
    val executionScope = when {
        triggerNode != null ->
            "This is an AI trigger node. Check its instructions and the current run's results to decide whether to trigger " +
                "the configured task. When justified, call scheduled_task with only action=trigger_node. If the condition " +
                "is not met or evidence is insufficient, briefly explain why and finish without calling it. The configured next node runs either way."
        scheduledTargets == null ->
            "Run a task only on request. When asked to schedule the workflow just tested, save the relevant verified calls in recordings in the same create/update. Markdown alone does not save executable steps."
        scheduledTargets.isNotEmpty() ->
            "This scheduled run may use run only for tasks the user selected. Find them with list and use only IDs marked can_run=true, when the saved instructions call for it. The triggered run cannot trigger other tasks."
        else -> "This scheduled run may query saved tasks."
    }
    val stepHelp = if (scheduledRun != null) "" else """
            If asked to reuse a tested workflow, upload saved steps, or configure DIRECT/REVIEW, find the relevant successful calls before saving. Use list_steps without id for calls in this chat; use it with task id and revision for already saved steps. Pass next_offset as offset to find more. Reuse verified calls without repeating their side effects. For an authorized new trial or changed arguments, wait for the tool to succeed before saving.
            Send the ordered steps in top-level recordings in the same create/update as any prompt or routing changes. Example: [{"prompt_name":"Check","execution":"DIRECT","steps":[{"ref":"<ref from list_steps>"}]}]. Use the exact tool and arguments from a successful call if a ref is unavailable. Never replace a requested replay with Markdown alone; if no reusable call exists, explain which step is missing before saving it as a replay.
            DIRECT replays with fixed arguments without AI. REVIEW replays first, then AI continues. Use the requested mode. For edits, send the final step order including unchanged steps and omit deleted ones, or use steps=[] to clear all steps. After saving, check execution_nodes in the response and report the actual saved step count and mode.
        """.trimIndent()
    val flowHelp = if (scheduledRun != null) "" else """
            To add, edit or delete a node in ordinary chat, read the task with get first. Submit the full ordered list of nodes in definition.flow.nodes in the same update. Omit flow for other changes.
            Keep the other nodes, their IDs and links, and any unchanged rules. Give new nodes distinct IDs. The first node is the entry. Every action node references one executionPrompts entry by promptName. For an existing task without a flow, use its named prompts to create matching action nodes, adding named prompts in definition.executionPrompts if needed.
            Insert a node by linking its predecessor to the new node, or make it the first node if it is the entry. When removing a node, update every link to that node to the intended following node or null. Links can only point forward in the list. A null destination ends the task.
            Branch nodes use an ordered rules list. The first matching rule follows targetNodeId. If none match, follow fallbackNodeId. For TIME set value and endValue to HH:mm. NUMBER compares a numeric value and TEXT compares text. Use field for a dotted JSON path from the previous result. To compare the whole result, omit field for NUMBER or TEXT.
            An output node writes tool text from the last executed action node into the task chat without a model call. By default it uses the last call. Set toolName for the last call of a named tool and optionally toolOccurrence to select its Nth call (starting at 1). Optional field selects a dotted JSON path. Set nextNodeId to continue.
            For existing trigger nodes, preserve taskId, taskName, execution, and condition exactly when changing routing.
        """.trimIndent()
    return listOf(Tool(
        name = "scheduled_task",
        requiresManualApproval = true,
        description = """
            Query and manage scheduled tasks of the current assistant. Read actions: list, get, options, history.
            For questions about existing tasks, call list DIRECTLY with only action=list. No conversation lookup, options, recent_chats or conversation_search is needed first; the current assistant is already known.
            list returns task IDs, names, modes, linked conversation IDs and schedules. Use get for a task definition or history for its runs, using the ID from list. During a scheduled run, get omits named execution prompts. An empty list means no tasks for this assistant; do not search chats to invent task state.
            Ordinary chats can use create, update, delete, run, cancel. The app applies the user's approval settings to each final operation. Send all changes to one task in one operation.
            Only CREATE schedules when the human explicitly requests future/recurring work. Requests to list, inspect or check existing tasks are read operations and should use this tool directly. Other ordinary requests mean do the work now.
            A saved task prompt is one execution's content, never permission to schedule another task.
            options is NOT task lookup or a required preflight. By default it only returns fresh task/request UUIDs and current_conversation_id. Use it only when preparing a create/run operation or selecting configuration.
            Set include_models=true only when selecting an explicit model override. Set include_conversations=true only when selecting another target chat for FOLLOW_UP/REGENERATE. Neither list is loaded by default.
            With target_conversation_id, options returns that chat's selected-branch user message IDs for REGENERATE. For a task targeting this chat, use current_conversation_id without enumerating chats.
            create: use a fresh id from options, definition, enabled (default true). update: use id and revision from list/get, then send all changed fields together. Omitted fields, including nested schedule fields and enabled, keep their saved values. Change the enabled state using update. Check the result before saying the change succeeded.
            $stepHelp
            Keep definition.prompt (task overview) brief: state the goal and which named execution prompts to read and when.
            Write executionPrompts[].prompt in Markdown, like a skill, with detailed steps, tools, constraints, fallbacks and output rules.
            Changing a procedure body clears its saved steps unless recordings explicitly supplies verified steps. Use a named prompt even for a single detailed procedure, and separate procedures that can be selected independently. Preserve the user's requirements without repeating the details in the overview. Short standalone tasks can still use definition.prompt alone.
            Example: overview "Read Check to verify today's result. If it failed, read Retry." Put the check steps and success criteria in Check, and the retry steps and limits in Retry.
            When updating a task with named prompts, edit the affected named prompt for changes to steps or rules. Update the overview when the goal or prompt selection changes.
            For partial prompt edits, include prompt_edits in update, with old_text, new_text and optional replace_all in each item. Set prompt_name only when editing an existing named execution prompt. Edits apply in order using workspace_edit_file matching. Include an anchor in new_text to insert content, or use new_text="" to delete it. Send all passages in one update. Do not also replace the edited prompt via definition.
            $flowHelp
            delete/run/cancel require id and revision from list/get. run also requires a fresh request_id from options; retries MUST reuse it. cancel requires run_id from get.
            definition fields: name, prompt (task overview), executionPrompts (optional array of {name, prompt} objects with unique names; AI execution requires a model with tool support), mode (NEW_CHAT/FOLLOW_UP/REGENERATE), conversationId, userMessageId, modelId, notify, resetContextBeforeRun, schedule.
            NEW_CHAT starts a chat; FOLLOW_UP appends to conversationId when idle; REGENERATE copies the selected user message and preceding context into a NEW chat (prompt can be empty if executionPrompts is empty).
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
                    val queryHelp = "Query existing tasks: list directly, then get/history by task ID. options only prepares IDs or explicitly requested model/chat choices; never use it before list/get/history."
                    put("description", if (triggerNode == null) queryHelp else "$queryHelp trigger_node takes no other fields and queues only the current node's configured task.")
                    put("enum", JsonArray(actions.map(::JsonPrimitive)))
                })
                listOf("id", "revision", "request_id", "run_id", "target_conversation_id").forEach { put(it, field("string")) }
                if (promptScope != null) {
                    put("prompt_name", buildJsonObject {
                        put("type", "string")
                        put("description", "Exact name of one execution prompt from this run.")
                    })
                }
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
                if (scheduledTargets == null) {
                    put("offset", field("integer"))
                    put("recordings", recordingSchema())
                }
                put("enabled", field("boolean"))
                put("prompt_edits", buildJsonObject {
                    put("type", "array")
                    put("description", "update only: all prompt replacements, applied in order. Use an empty new_text to delete a passage.")
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("prompt_name", buildJsonObject {
                                put("type", "string")
                                put("description", "Use the existing execution prompt's name when editing its steps or rules. Omit to edit the task overview.")
                            })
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
                        listOf("name", "mode").forEach { put(it, field("string")) }
                        put("prompt", buildJsonObject {
                            put("type", "string")
                            put("description", "Task overview: a short goal and when to read each named execution prompt. For a short standalone task, this can contain the full instruction.")
                        })
                        put("executionPrompts", buildJsonObject {
                            put("type", "array")
                            put("description", "Named Markdown procedures, including a single detailed procedure. For uploaded steps and replay mode, also include top-level recordings in the same request. Omit to keep prompts or use [] to clear them.")
                            put("items", buildJsonObject {
                                put("type", "object")
                                put("properties", buildJsonObject {
                                    put("name", field("string"))
                                    put("prompt", buildJsonObject {
                                        put("type", "string")
                                        put("description", "Markdown instructions for this procedure: steps, tools, rules, fallbacks and expected output as applicable.")
                                    })
                                })
                                put("required", buildJsonArray { add("name"); add("prompt") })
                            })
                        })
                        if (scheduledTargets == null) put("flow", automationFlowSchema())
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
                "When writing detailed task content, use definition.prompt for the brief goal and prompt selection, and executionPrompts for the steps and rules. " +
                "Creating schedules requires an explicit future/recurring-work request. $executionScope " +
                "Never retry a denied task operation without new human instructions." +
                runInstructions?.let { "\n$it" }.orEmpty()
        },
        needsApproval = {
            automationNeedsApproval(it.jsonObject.text("action").orEmpty(), store.settingsFlow.value.automationApprovalExemptions)
        },
        prepareArguments = { input ->
            val args = input.jsonObject
            val action = args.text("action").orEmpty()
            require(action in actions) { "当前会话不支持此操作" }
            if (action == AUTOMATION_TRIGGER_NODE) require(args.size == 1) { "触发任务节点只需要 action，目标已由用户选定" }
            if (action !in automationWriteActions) {
                input
            } else {
                val targetId = args.text("id")
                val sourceRun = scheduledRun ?: repository.forConversation(conversation)
                requireAutomationAction(action, sourceRun?.let { repository.allowedTriggerTaskIds(it) }, targetId)
                val current = targetId?.let { repository.task(it) }
                val settings = store.settingsFlow.value
                val messages = getMessages()
                val prepared = prepareAutomationMutation(args, current, assistant, messages) { id ->
                    runCatching { settings.findModelById(Uuid.parse(id)) }.getOrNull()
                        ?.displayName?.takeIf { it.isNotBlank() }?.let { "$it ($id)" } ?: id
                }
                if ("definition" in prepared) {
                    repository.validate(prepared.preparedDefinition(current?.definition, messages))
                }
                prepared
            }
        },
        execute = execute@{ input ->
            val args = input.jsonObject
            fun text(key: String) = args[key]?.jsonPrimitive?.contentOrNull
            val action = text("action").orEmpty()
            if (action == AUTOMATION_TRIGGER_NODE) {
                require(args.size == 1 && scheduledRun != null && triggerNode != null) { "仅能触发当前节点中选定的任务" }
                val status = queueAutomationTrigger(repository, scheduledRun, triggerNode)
                return@execute listOf(UIMessagePart.Text(JsonPrimitive(status).toString()))
            }
            if (action == AUTOMATION_RUN_PROMPT) {
                require(action in actions && scheduledRun != null && onRecordingSelected != null) { "当前会话不支持执行步骤" }
                val name = requireNotNull(args.text("prompt_name")) { "请指定执行提示词名称" }
                val selected = repository.selectRecording(scheduledRun.id, name)
                onRecordingSelected(selected)
                return@execute listOf(UIMessagePart.Text("已选择「${selected.definition.procedure?.name}」的执行步骤"))
            }
            if (action == AUTOMATION_READ_PROMPT) {
                val definition = requireNotNull(promptScope) { "仅可在当前定时任务运行时读取执行提示词" }
                val result = readAutomationPrompt(definition, args.text("prompt_name"))
                return@execute listOf(UIMessagePart.Text(result.toString()))
            }
            val sourceRun = scheduledRun ?: if (action in automationWriteActions || action == "save" || action == AUTOMATION_LIST_STEPS) {
                repository.forConversation(conversation)
            } else null
            val targetId = text("id")
            val allowedTargets = sourceRun?.let { repository.allowedTriggerTaskIds(it) }
            requireAutomationAction(action, allowedTargets, targetId)
            val task = targetId?.let { repository.task(it) }
            require(task == null || task.assistantId == assistant) { "找不到当前助手的任务" }
            fun requireTask() = requireAutomationTask(task, assistant, text("revision"))
            val result = when (action) {
                AUTOMATION_LIST_STEPS -> listAutomationSteps(
                    getMessages(), if (targetId == null) null else requireTask().definition,
                    args["offset"]?.jsonPrimitive?.intOrNull ?: 0,
                )
                "list" -> buildJsonArray { repository.tasks(assistantId.toString()).forEach { add(taskSummary(it, allowedTargets)) } }
                "get" -> buildJsonObject {
                    val current = requireNotNull(task) { "任务不存在" }
                    taskSummary(current, allowedTargets).forEach { (key, value) -> put(key, value) }
                    put("definition", automationDefinitionForQuery(current.definition, scheduledRun != null))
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
                    val definition = args.preparedDefinition(old?.definition, getMessages())
                        .copy(assistantId = assistant, allowedTriggerTaskIds = old?.definition?.allowedTriggerTaskIds.orEmpty())
                    repository.save(id, definition, args["enabled"]?.jsonPrimitive?.booleanOrNull, old?.revision)
                    taskSummary(requireNotNull(repository.task(id)), includeExecutionNodes = true)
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

/** Both execution modes queue the same target once per run and node. */
internal suspend fun queueAutomationTrigger(
    repository: AutomationRepository,
    run: AutomationRun,
    node: TaskNode.Trigger,
): String {
    val target = checkNotNull(repository.task(node.taskId)) {
        "「${node.taskName}」已删除，请重新选择要触发的定时任务"
    }
    val queued = checkNotNull(repository.queue(
        target.id,
        target.revision,
        requestId = run.flowMessageId(node.id, "trigger").toString(),
        triggeredByRunId = run.id,
        triggerNodeId = node.id,
    ))
    repository.kick()
    return if (queued.state == RunState.SKIPPED) {
        "已跳过「${target.definition.name}」：${queued.detail}。"
    } else {
        "已将「${target.definition.name}」加入执行队列。"
    }
}

private fun automationFlowSchema(): JsonObject {
    fun string(description: String, nullable: Boolean = false) = buildJsonObject {
        if (nullable) put("type", buildJsonArray { add("string"); add("null") }) else put("type", "string")
        put("description", description)
    }
    return buildJsonObject {
        put("type", "object")
        put("description", "Optional complete node graph. Omit to keep saved routing.")
        put("properties", buildJsonObject {
            put("nodes", buildJsonObject {
                put("type", "array")
                put("description", "The first node is the entry. Destinations can skip nodes and must point to later node IDs.")
                put("items", buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("type", buildJsonObject {
                            put("type", "string")
                            put("enum", buildJsonArray { add("action"); add("branch"); add("output"); add("trigger") })
                        })
                        put("id", string("Unique node ID. Keep the ID when editing an existing node."))
                        put("promptName", string("Action only. Exact name of an executionPrompts entry."))
                        put("nextNodeId", string("Action, output or trigger. Next node ID. Null or omitted ends the task.", nullable = true))
                        put("taskId", string("Trigger only. Preserve the target task ID of the existing node. Only the user can add a trigger or change its target in the task editor."))
                        put("taskName", string("Trigger only. Preserve the saved target task name."))
                        put("execution", buildJsonObject {
                            put("type", "string")
                            put("enum", JsonArray(TriggerMode.entries.map { JsonPrimitive(it.name) }))
                            put("description", "Trigger only. Preserve the user's execution mode; omitted mode defaults to DIRECT.")
                        })
                        put("condition", string("Trigger only. Preserve the user's condition for AI execution."))
                        put("name", string("Branch or output display name. Defaults to 输出文本 for output."))
                        put("field", string("Output only. Optional dotted JSON path, such as stdout. Omit for all tool text."))
                        put("toolName", string("Output only. Exact name of a tool from the last executed action. Defaults to the last tool."))
                        put("toolOccurrence", buildJsonObject {
                            put("type", buildJsonArray { add("integer"); add("null") })
                            put("minimum", 1)
                            put("description", "Output only. With toolName, choose the Nth call of that tool. Omit for its last call.")
                        })
                        put("fallbackNodeId", string("Branch only. Destination when no rule matches. Null or omitted ends the task.", nullable = true))
                        put("rules", buildJsonObject {
                            put("type", "array")
                            put("description", "Branch only. At least one ordered rule. Use the first matching rule.")
                            put("items", buildJsonObject {
                                put("type", "object")
                                put("properties", buildJsonObject {
                                    put("kind", buildJsonObject {
                                        put("type", "string")
                                        put("enum", JsonArray(TaskRuleKind.entries.map { JsonPrimitive(it.name) }))
                                    })
                                    put("targetNodeId", string("Destination on match. Null or omitted ends the task.", nullable = true))
                                    put("field", string("Optional dotted path in the previous result."))
                                    put("operator", buildJsonObject {
                                        put("type", "string")
                                        put("enum", JsonArray(TaskRuleOperator.entries.map { JsonPrimitive(it.name) }))
                                        put("description", "Defaults to EQUALS. For TEXT use EQUALS, NOT_EQUALS or CONTAINS.")
                                    })
                                    put("value", string("Comparison value as text, or HH:mm for the start of a TIME range."))
                                    put("endValue", string("TIME only. End of the range in HH:mm."))
                                })
                                put("required", buildJsonArray { add("kind"); add("value") })
                            })
                        })
                    })
                    put("required", buildJsonArray { add("type"); add("id") })
                })
            })
        })
        put("required", buildJsonArray { add("nodes") })
    }
}

private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

internal fun automationPromptInstructions(definition: TaskDefinition): String = buildString {
    if (definition.hasFlow && definition.procedure != null) {
        appendLine("Complete only the current execution node: ${definition.procedure?.name}. The configured links determine which nodes run next. Read other prompts if needed as supporting information.")
        val nodes = checkNotNull(definition.flow).nodes
        val action = nodes.firstOrNull { it.id == definition.flowNodeId } as? TaskNode.Action
        val branch = nodes.firstOrNull { it.id == action?.nextNodeId } as? TaskNode.Branch
        val outputRules = branch?.rules.orEmpty().filter { it.kind != TaskRuleKind.TIME }
        val fields = outputRules.map { it.field.trim() }.filter(String::isNotEmpty).distinct()
        if (fields.isNotEmpty()) {
            appendLine("The next branch reads the node result. Put available values in a final JSON object at these field paths: ${JsonArray(fields.map(::JsonPrimitive))}.")
        } else if (outputRules.isNotEmpty()) {
            appendLine("The next branch compares the entire node result. Return the corresponding number or text as the final result.")
        }
    } else if (definition.activeAiTrigger == null) {
        appendLine("Use the task overview to decide what this run needs. Finish when the task's completion condition is met.")
    }
    if (definition.prompt.isNotBlank() &&
        (definition.hasFlow || definition.mode == TaskMode.REGENERATE || definition.procedure?.execution == PromptMode.REVIEW)
    ) {
        appendLine("Task overview:")
        appendLine(definition.prompt)
    }
    if (definition.executionPrompts.isNotEmpty()) {
        val names = JsonArray(definition.executionPrompts.map { JsonPrimitive(it.name) })
        appendLine("Available execution prompts: $names")
        appendLine("Use scheduled_task action=read_prompt with the exact prompt_name to read a prompt when needed.")
    }
    if (definition.canSelectRecording) {
        val recordings = definition.executionPrompts.filter { it.execution != PromptMode.AI }
        appendLine("Saved procedures (name to mode): ${JsonObject(recordings.associate { it.name to JsonPrimitive(it.execution.name) })}")
        append("If needed, call scheduled_task action=run_prompt with ONE exact prompt_name from the saved procedures as your final and only tool call in that step. The app executes its saved steps. DIRECT then ends the run. REVIEW hands the results back to AI to finish the task.")
    }
}

internal fun readAutomationPrompt(definition: TaskDefinition, name: String?): JsonObject {
    require(!name.isNullOrBlank()) { "请指定执行提示词名称" }
    val prompt = definition.executionPrompts.firstOrNull { it.matchesName(name) } ?: error("当前任务没有该执行提示词")
    return buildJsonObject {
        put("name", prompt.name)
        put("prompt", prompt.prompt)
    }
}

internal fun automationDefinitionForQuery(definition: TaskDefinition, scheduled: Boolean) =
    JsonInstant.encodeToJsonElement(definition.copy(
        executionPrompts = if (scheduled) emptyList() else definition.executionPrompts.map { it.copy(steps = emptyList()) },
        flow = if (scheduled) null else definition.flow,
        flowNodeId = null,
        flowPreviousActionId = null,
        isTriggeredRun = false,
    ))

private fun requireAutomationTask(task: AutomationTask?, assistantId: String, revision: String?): AutomationTask {
    val current = requireNotNull(task?.takeIf { it.assistantId == assistantId }) { "任务已删除或不属于当前助手" }
    require(revision == current.revision) { "任务已变化，请重新读取后操作" }
    return current
}

internal fun JsonObject.preparedDefinition(previous: TaskDefinition?, messages: List<UIMessage>): TaskDefinition =
    JsonInstant.decodeFromJsonElement<TaskDefinition>(getValue("definition"))
        .preserveRecordings(previous)
        .withRecordingSelection(this, previous, messages)

internal fun prepareAutomationMutation(
    args: JsonObject,
    task: AutomationTask?,
    assistantId: String,
    messages: List<UIMessage> = emptyList(),
    modelLabel: (String) -> String = { it },
): JsonObject {
    val action = args.text("action")
    val id = args.text("id") ?: error("缺少任务 ID")
    Uuid.parse(id)
    require(task == null || task.assistantId == assistantId) { "找不到当前助手的任务" }
    val current = if (action == "create") null else requireAutomationTask(task, assistantId, args.text("revision"))
    return when (action) {
        "create", "update" -> {
            val entries = args["definition"]?.jsonObject?.get("executionPrompts")?.jsonArray.orEmpty()
            require(entries.none { it.jsonObject["steps"]?.jsonArray.orEmpty().isNotEmpty() }) {
                "请用顶层 recordings 提交执行步骤，executionPrompts 仅填写 name 和 prompt"
            }
            val definition = resolveAutomationDefinition(args, current?.definition, assistantId)
                .withRecordingSelection(args, current?.definition, messages)
            val selectedPrompts = args["recordings"]?.jsonArray.orEmpty().mapNotNull {
                it.jsonObject.text("prompt_name")?.trim()?.lowercase()
            }.toSet()
            for (entry in entries) {
                val requestedMode = entry.jsonObject.text("execution") ?: continue
                if (requestedMode == PromptMode.AI.name) continue
                val name = entry.jsonObject.text("name").orEmpty()
                if (name.trim().lowercase() in selectedPrompts) continue
                val actual = definition.executionPrompts.firstOrNull { it.matchesName(name) }
                require(actual != null && actual.execution.name == requestedMode && actual.steps.isNotEmpty()) {
                    "「$name」尚未配置 $requestedMode 的可执行步骤，请通过 list_steps 选取成功记录，在顶层 recordings 提交步骤和执行方式"
                }
            }
            val enabled = args["enabled"]?.takeUnless { it is JsonNull }?.let { value ->
                require(value is JsonPrimitive && !value.isString) { "enabled 必须是布尔值" }
                requireNotNull(value.booleanOrNull) { "enabled 必须是布尔值" }
            } ?: true.takeIf { action == "create" }
            buildJsonObject {
                put("action", action)
                put("id", id)
                put("revision", current?.revision)
                put("enabled", enabled)
                put("definition", automationDefinitionForQuery(definition, scheduled = false))
                args["recordings"]?.let { put("recordings", it) }
                if (current == null && definition.executionPrompts.any { it.steps.isNotEmpty() }) {
                    put("step_preview", buildJsonArray {
                        for (entry in definition.executionPrompts.filter { it.steps.isNotEmpty() }) {
                            add("${entry.name} · ${entry.execution.label} · ${entry.steps.size} 步")
                            entry.steps.forEachIndexed { i, step -> add("${i + 1}. ${step.tool} ${step.arguments}".take(240)) }
                        }
                    })
                }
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
        putAll(changes - setOf("allowedTriggerTaskIds", "flowNodeId", "flowPreviousActionId", "isTriggeredRun"))
        (changes["schedule"] as? JsonObject)?.let { schedule ->
            put("schedule", JsonObject((saved["schedule"] as? JsonObject).orEmpty().toMutableMap().apply {
                putAll(schedule)
                if ("timeMinutes" in schedule && "timesMinutes" !in schedule) put("timesMinutes", JsonArray(emptyList()))
                if ("at" in schedule && "atTimes" !in schedule) put("atTimes", JsonArray(emptyList()))
            }))
        }
    }
    val definition = JsonInstant.decodeFromJsonElement<TaskDefinition>(JsonObject(merged)).copy(assistantId = assistantId)
    val savedTriggers = current?.flow?.nodes.orEmpty().filterIsInstance<TaskNode.Trigger>().associateBy { it.id }
    require(definition.flow?.nodes.orEmpty().filterIsInstance<TaskNode.Trigger>().all { node ->
        savedTriggers[node.id]?.copy(nextNodeId = node.nextNodeId) == node
    }) { "添加触发任务节点或修改目标、执行方式和条件需在定时任务编辑页操作" }
    val edits = args["prompt_edits"]?.jsonArray ?: listOf(args).filter {
        "old_text" in it || "new_text" in it || "replace_all" in it
    }
    if (edits.isEmpty()) return definition.preserveRecordings(current)
    require(current != null) { "提示词局部编辑只用于修改已有任务" }
    var prompt = definition.prompt
    val executionPrompts = definition.executionPrompts.toMutableList()
    for (element in edits) {
        val edit = element.jsonObject
        val promptName = edit.text("prompt_name")
        if (promptName == null) {
            require("prompt" !in changes) { "任务说明的局部编辑和完整替换只能提交一种" }
            prompt = applyAutomationPromptEdit(prompt, edit)
        } else {
            require("executionPrompts" !in changes) { "执行提示词的局部编辑和完整替换只能提交一种" }
            val index = executionPrompts.indexOfFirst { it.matchesName(promptName) }
            require(index >= 0) { "找不到执行提示词：$promptName" }
            val existing = executionPrompts[index]
            executionPrompts[index] = existing.copy(prompt = applyAutomationPromptEdit(existing.prompt, edit))
        }
    }
    return definition.copy(prompt = prompt, executionPrompts = executionPrompts).preserveRecordings(current)
}

private fun applyAutomationPromptEdit(prompt: String, edit: JsonObject): String {
    val oldText = (edit["old_text"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: error("缺少 old_text")
    val newText = (edit["new_text"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: error("缺少 new_text")
    val replaceAll = edit["replace_all"]?.jsonPrimitive?.booleanOrNull ?: false
    return replaceText(prompt, oldText, newText, replaceAll).updated
}

internal fun taskSummary(
    task: AutomationTask,
    allowedTargets: Set<String>? = null,
    includeExecutionNodes: Boolean = false,
) = buildJsonObject {
    put("id", task.id); put("revision", task.revision); put("name", task.definition.name)
    put("schedule", task.definition.schedule.describe()); put("enabled", task.enabled); put("next_run_at", task.nextRunAt)
    put("mode", task.definition.mode.name)
    put("conversation_id", task.definition.conversationId)
    put("model_id", task.definition.modelId)
    allowedTargets?.let { put("can_run", task.id in it) }
    if (includeExecutionNodes) put("execution_nodes", buildJsonArray {
        task.definition.executionPrompts.forEach { entry ->
            add(buildJsonObject {
                put("name", entry.name)
                put("execution", entry.execution.name)
                put("saved_steps", entry.steps.size)
            })
        }
    })
}
