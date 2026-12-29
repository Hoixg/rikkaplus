package me.rerere.ai.agent

import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.json

// 输出为空的工具会被当成没执行过，之后每一步都会再执行一次，所以换成占位文本
private const val EMPTY_TOOL_OUTPUT = "(no output)"

/** Execute a single batch without invoking a provider. Both live and recorded calls use current approvals. */
suspend fun runPendingTools(
    message: UIMessage,
    tools: List<Tool>,
    reviewApprovals: (suspend (UIMessage, List<UIMessagePart.Tool>) -> Map<String, ApprovalReview>)? = null,
    onUpdate: suspend (UIMessage) -> Unit,
): Set<String> = ToolExecution(message, tools, reviewApprovals, onUpdate).run()

private class ToolExecution(
    private var message: UIMessage,
    private val definitions: List<Tool>,
    private val reviewApprovals: (suspend (UIMessage, List<UIMessagePart.Tool>) -> Map<String, ApprovalReview>)?,
    private val onUpdate: suspend (UIMessage) -> Unit,
) {
    suspend fun run(): Set<String> {
        val pending = requestApprovals(message)
        if (pending.isEmpty()) executeTools()
        return pending
    }

    private suspend fun update(updated: UIMessage) {
        message = updated
        onUpdate(updated)
    }

    // 新的工具调用按定义判断是否需要审批，需要的标为 Pending；返回仍在等待审批的调用
    private suspend fun requestApprovals(current: UIMessage): Set<String> {
        val reviewable = mutableListOf<UIMessagePart.Tool>()
        val prepared = current.copy(
            parts = current.parts.map { part ->
                if (part is UIMessagePart.Tool && !part.isExecuted && part.approvalState == ToolApprovalState.Auto) {
                    val definition = findTool(part.toolName)
                    if (definition == null) {
                        part
                    } else {
                        try {
                            val parsed = runCatching { json.parseToJsonElement(part.input.ifBlank { "{}" }) }
                                .getOrElse { error("Invalid tool arguments JSON for ${part.toolName}: ${it.message}") }
                            val args = definition.prepareArguments(parsed)
                            val approval = if (definition.needsApproval(
                                    args
                                )) {
                                ToolApprovalState.Pending()
                            } else {
                                ToolApprovalState.Auto
                            }
                            part.copy(
                                input = args.toString(),
                                approvalState = approval,
                            ).also {
                                if (approval is ToolApprovalState.Pending && definition.canBeReviewed) reviewable += it
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            part.copy(output = errorOutput(e.message ?: "Invalid tool arguments"))
                        }
                    }
                } else {
                    part
                }
            }
        )
        val reviews = if (reviewable.isEmpty()) emptyMap() else reviewApprovals?.invoke(prepared, reviewable).orEmpty()
        val updated = if (reviews.isEmpty()) prepared else {
            val reviewedIds = reviewable.mapTo(HashSet()) { it.toolCallId }
            prepared.copy(parts = prepared.parts.map { part ->
                if (part !is UIMessagePart.Tool || part.toolCallId !in reviewedIds) return@map part
                val review = reviews[part.toolCallId] ?: return@map part
                part.copy(approvalState = if (review.approved) {
                    ToolApprovalState.AutoApproved(review.reason)
                } else {
                    ToolApprovalState.Pending(review.reason)
                })
            })
        }
        if (updated != current) update(updated)
        return updated.getTools().filter { it.isPending }.mapTo(LinkedHashSet()) { it.toolCallId }
    }

    // 按调用顺序逐个执行，每执行完一个就更新一次，中途取消时已经执行的结果不会丢
    private suspend fun executeTools() {
        val tools = message.getTools().filter { !it.isExecuted }
        for (tool in tools) {
            // 只给真正运行的工具计时；开始时先写一次，界面才能在执行中实时显示耗时
            val runs = when (tool.approvalState) {
                ToolApprovalState.Auto, ToolApprovalState.Approved, is ToolApprovalState.AutoApproved -> true
                else -> false
            }
            if (runs) updateTool(tool.toolCallId) { it.copy(startedAt = Clock.System.now(), finishedAt = null) }
            val output = execute(tool)
            updateTool(tool.toolCallId) {
                it.copy(output = output, finishedAt = if (runs) Clock.System.now() else it.finishedAt)
            }
        }
    }

    private suspend fun updateTool(toolCallId: String, transform: (UIMessagePart.Tool) -> UIMessagePart.Tool) {
        val current = message
        update(
            current.copy(
                parts = current.parts.map { part ->
                    if (part is UIMessagePart.Tool && part.toolCallId == toolCallId) transform(part) else part
                }
            )
        )
    }

    private suspend fun execute(tool: UIMessagePart.Tool): List<UIMessagePart> =
        when (val state = tool.approvalState) {
            is ToolApprovalState.Denied -> errorOutput(
                "Tool execution denied by user. Reason: ${state.reason.ifBlank { "No reason provided" }}"
            )

            is ToolApprovalState.Answered -> listOf(UIMessagePart.Text(state.answer))
            ToolApprovalState.Auto, ToolApprovalState.Approved, is ToolApprovalState.AutoApproved -> runTool(tool)
            is ToolApprovalState.Pending -> error("Tool ${tool.toolCallId} is still waiting for approval")
        }

    private suspend fun runTool(tool: UIMessagePart.Tool): List<UIMessagePart> = try {
        val definition = findTool(tool.toolName) ?: error("Tool ${tool.toolName} not found")
        val args = runCatching { json.parseToJsonElement(tool.input.ifBlank { "{}" }) }
            .getOrElse { error("Invalid tool arguments JSON for ${tool.toolName}: ${it.message}") }
        val approved = tool.approvalState == ToolApprovalState.Approved ||
            (tool.approvalState is ToolApprovalState.AutoApproved && definition.canBeReviewed)
        check(!definition.needsApproval(args) || approved) {
            "Explicit approval is required for ${tool.toolName}"
        }
        definition.execute(args).ifEmpty { listOf(UIMessagePart.Text(EMPTY_TOOL_OUTPUT)) }
    } catch (e: CancellationException) {
        // 取消必须向上传播，否则停止生成会被误报为工具执行错误
        throw e
    } catch (e: Throwable) {
        errorOutput("[${e.javaClass.name}] ${e.message}\n${e.stackTraceToString()}")
    }

    private fun findTool(name: String) = definitions.find { it.name == name }
}

private val Tool.canBeReviewed: Boolean get() = !requiresUserInput && !requiresManualApproval

private fun errorOutput(error: String): List<UIMessagePart> =
    listOf(UIMessagePart.Text(buildJsonObject { put("error", error) }.toString()))
