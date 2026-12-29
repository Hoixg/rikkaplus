package me.rerere.rikkahub.data.ai.tools

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.agent.AgentEvent
import me.rerere.ai.agent.AgentFinishReason
import me.rerere.ai.agent.AgentHooks
import me.rerere.ai.agent.AgentRequest
import me.rerere.ai.agent.StepRequest
import me.rerere.ai.agent.runAgent
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.mcp.McpCommonOptions
import me.rerere.rikkahub.data.ai.mcp.McpManagementApproval
import me.rerere.rikkahub.data.ai.mcp.McpManagementOperation
import me.rerere.rikkahub.data.ai.mcp.McpOAuthState
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.mcp.McpTool
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.toSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpManagementToolsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Exercise the actual SettingsStore and preference serializers without platform-specific file renames.
    private val disk = object : DataStore<Preferences> {
        private val state = MutableStateFlow<Preferences>(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }
    private val store by lazy { SettingsStore(disk, scope) }
    private val base = McpServerConfig.StreamableHTTPServer(
        commonOptions = McpCommonOptions(name = "Test"),
        url = "https://example.com/mcp",
    )

    @After
    fun close() = runBlocking { scope.coroutineContext.job.cancelAndJoin() }

    private suspend fun enable() {
        store.awaitLoaded()
        store.update { it.copy(allowAiManageMcp = true, mcpServers = listOf(base)) }
    }

    private suspend fun call(name: String, arguments: JsonObjectBuilder.() -> Unit = {}): JsonObject {
        val tool = createMcpManagementTools(store).single { it.name == name }
        val text = tool.execute(buildJsonObject(arguments)).single() as UIMessagePart.Text
        return me.rerere.rikkahub.utils.JsonInstant.parseToJsonElement(text.text).jsonObject
    }

    @Test
    fun `management is off by default and revoking access blocks previously created tools`() = runBlocking {
        store.awaitLoaded()
        assertTrue(createMcpManagementTools(store).isEmpty())
        enable()
        val staleTools = createMcpManagementTools(store)
        store.update { it.copy(allowAiManageMcp = false) }
        staleTools.forEach { tool ->
            val attempt = runCatching {
                tool.execute(buildJsonObject {
                    put("server_id", base.id.toString())
                    put("name", "Test")
                    put("url", "https://new.example/mcp")
                })
            }
            assertTrue(attempt.exceptionOrNull() is IllegalStateException)
        }
        assertEquals(listOf(base), store.settingsFlow.value.mcpServers)
    }

    @Test
    fun `writing updates stored preferences used by the existing settings UI`() = runBlocking {
        enable()
        val result = call(McpManagementToolNames.WRITE) {
            put("name", "NewServer")
            put("url", "https://new.example/mcp")
            put("headers", buildJsonObject { put("X-Key", "secret") })
        }
        val saved = disk.data.first().toSettings().mcpServers.single { it.commonOptions.name == "NewServer" }
        assertEquals(result["server_id"]!!.jsonPrimitive.content, saved.id.toString())
        assertEquals(listOf("X-Key" to "secret"), saved.commonOptions.headers)
        assertFalse(result.toString().contains("secret"))
        assertFalse(call(McpManagementToolNames.LIST).toString().contains("secret"))
    }

    @Test
    fun `edits preserve latest OAuth headers and tool approvals`() = runBlocking {
        enable()
        val write = createMcpManagementTools(store).single { it.name == McpManagementToolNames.WRITE }
        val latestOptions = base.commonOptions.copy(
            headers = listOf("Authorization" to "header-secret"),
            tools = listOf(McpTool(name = "remove", needsApproval = true)),
            oauth = McpOAuthState(enabled = true, accessToken = "oauth-secret"),
        )
        store.update { it.copy(titlePrompt = "keep", mcpServers = listOf(base.copy(commonOptions = latestOptions))) }
        write.execute(buildJsonObject {
            put("server_id", base.id.toString())
            put("name", "Renamed")
        })
        val saved = store.settingsFlow.value.mcpServers.single()
        assertEquals(latestOptions.copy(name = "Renamed"), saved.commonOptions)
        assertEquals("keep", store.settingsFlow.value.titlePrompt)
        assertFalse(call(McpManagementToolNames.LIST).toString().contains("oauth-secret"))
    }

    @Test
    fun `write cannot delete another server and invalid edits leave stored data intact`() = runBlocking {
        enable()
        call(McpManagementToolNames.WRITE) {
            put("name", "Other")
            put("url", "https://other.example/mcp")
        }
        val before = store.settingsFlow.value.mcpServers
        assertTrue(runCatching {
            call(McpManagementToolNames.WRITE) {
                put("server_id", base.id.toString())
                put("url", "file:///invalid")
            }
        }.isFailure)
        assertEquals(before, store.settingsFlow.value.mcpServers)
        call(McpManagementToolNames.WRITE) {
            put("server_id", base.id.toString())
            put("enabled", false)
        }
        assertEquals(before.map { it.id }, store.settingsFlow.value.mcpServers.map { it.id })
    }

    @Test
    fun `delete waits for ordinary agent approval and denial keeps the connection`() = runBlocking {
        enable()
        val pending = deleteThroughAgent(ToolApprovalState.Auto)
        assertEquals(AgentFinishReason.AwaitingApproval(setOf("delete-call")), pending.reason)
        assertEquals(ToolApprovalState.Pending(), pending.message.getTools().single().approvalState)
        assertEquals(listOf(base), store.settingsFlow.value.mcpServers)
        deleteThroughAgent(ToolApprovalState.Denied("keep"))
        assertEquals(listOf(base), store.settingsFlow.value.mcpServers)
        val approved = deleteThroughAgent(ToolApprovalState.Approved)
        assertEquals(AgentFinishReason.Completed, approved.reason)
        val output = approved.message.getTools().single().output.single() as UIMessagePart.Text
        assertTrue(output.text.contains("\"deleted\":true"))
        assertTrue(store.settingsFlow.value.mcpServers.isEmpty())
    }

    @Test
    fun `renaming a pending deletion target requires a new approval`() = runBlocking {
        enable()
        val delete = createMcpManagementTools(store).single { it.name == McpManagementToolNames.DELETE }
        store.update {
            it.copy(mcpServers = listOf(base.copy(commonOptions = base.commonOptions.copy(name = "NewName"))))
        }
        assertTrue(runCatching {
            delete.execute(buildJsonObject {
                put("server_id", base.id.toString())
                put("name", "Test")
            })
        }.isFailure)
        assertEquals("NewName", store.settingsFlow.value.mcpServers.single().commonOptions.name)
    }

    @Test
    fun `all four management operations wait for approval and denial leaves settings intact`() = runBlocking {
        enable()
        managementCalls().forEach { call ->
            val pending = callThroughAgent(call.name, call.arguments)
            assertEquals(AgentFinishReason.AwaitingApproval(setOf("management-call")), pending.reason)
            assertEquals(ToolApprovalState.Pending(), pending.message.getTools().single().approvalState)
            val denied = callThroughAgent(call.name, call.arguments, ToolApprovalState.Denied("keep"))
            assertEquals(AgentFinishReason.Completed, denied.reason)
            val output = denied.message.getTools().single().output.single() as UIMessagePart.Text
            assertTrue(output.text.contains("Tool execution denied by user"))
            assertEquals(listOf(base), store.settingsFlow.value.mcpServers)
        }
    }

    @Test
    fun `all management operations resume through normal approval`() = runBlocking {
        enable()
        managementCalls().forEach { call ->
            store.update { it.copy(mcpServers = listOf(base)) }
            val finished = callThroughAgent(call.name, call.arguments, ToolApprovalState.Approved)
            assertEquals(AgentFinishReason.Completed, finished.reason)
            val output = finished.message.getTools().single().output.single() as UIMessagePart.Text
            assertFalse(output.text.contains("Exception"))
            val saved = store.settingsFlow.value.mcpServers
            when (call.operation) {
                McpManagementOperation.LIST -> assertEquals(listOf(base), saved)
                McpManagementOperation.CREATE -> assertEquals(2, saved.size)
                McpManagementOperation.EDIT -> assertEquals("https://edited.example/mcp", (saved.single() as McpServerConfig.StreamableHTTPServer).url)
                McpManagementOperation.DELETE -> assertTrue(saved.isEmpty())
            }
        }
    }

    @Test
    fun `exemptions apply only to the selected operation and existing tools read the latest policy`() = runBlocking {
        enable()
        val tools = createMcpManagementTools(store)
        McpManagementOperation.entries.forEach { exempt ->
            store.update {
                it.copy(mcpManagementApproval = McpManagementApproval().withExemption(exempt, true))
            }
            managementCalls().forEach { call ->
                assertEquals(call.operation != exempt, tools.single { it.name == call.name }.needsApproval(call.arguments))
            }
        }
        store.update { it.copy(mcpManagementApproval = it.mcpManagementApproval.copy(skipApproval = false)) }
        managementCalls().forEach { call ->
            assertTrue(tools.single { it.name == call.name }.needsApproval(call.arguments))
        }
        val persisted = disk.data.first().toSettings().mcpManagementApproval
        assertFalse(persisted.skipApproval)
        assertEquals(setOf(McpManagementOperation.DELETE.key), persisted.exemptOperations)

        store.update { it.copy(mcpManagementApproval = it.mcpManagementApproval.withExemption(McpManagementOperation.LIST, true)) }
        managementCalls().forEach { call ->
            assertEquals(call.operation != McpManagementOperation.LIST, tools.single { it.name == call.name }.needsApproval(call.arguments))
        }
        assertEquals(setOf("list"), disk.data.first().toSettings().mcpManagementApproval.exemptOperations)

        store.update { it.copy(mcpManagementApproval = it.mcpManagementApproval.withExemption(McpManagementOperation.LIST, false)) }
        assertEquals(McpManagementApproval(), disk.data.first().toSettings().mcpManagementApproval)
    }

    @Test
    fun `exempt reads and creates run immediately while edits and deletion still wait`() = runBlocking {
        enable()
        store.update {
            it.copy(mcpManagementApproval = McpManagementApproval(skipApproval = true, exemptOperations = setOf("list", "create")))
        }
        managementCalls().forEach { call ->
            val finished = callThroughAgent(call.name, call.arguments)
            if (call.operation in setOf(McpManagementOperation.LIST, McpManagementOperation.CREATE)) {
                assertEquals(AgentFinishReason.Completed, finished.reason)
                assertTrue(finished.message.getTools().single().isExecuted)
            } else {
                assertEquals(AgentFinishReason.AwaitingApproval(setOf("management-call")), finished.reason)
            }
        }
        val saved = store.settingsFlow.value.mcpServers
        assertEquals(2, saved.size)
        assertEquals(base, saved.single { it.id == base.id })
    }

    @Test
    fun `enabling exemptions without valid selections never bypasses approval`() = runBlocking {
        enable()
        val tools = createMcpManagementTools(store)
        listOf(emptySet(), setOf("all", "unknown")).forEach { selections ->
            store.update { it.copy(mcpManagementApproval = McpManagementApproval(skipApproval = true, exemptOperations = selections)) }
            managementCalls().forEach { call ->
                assertTrue(tools.single { it.name == call.name }.needsApproval(call.arguments))
            }
        }
    }

    @Test
    fun `create exemption cannot bypass edit approval using an invalid server id`() = runBlocking {
        enable()
        store.update {
            it.copy(mcpManagementApproval = McpManagementApproval(skipApproval = true, exemptOperations = setOf("create")))
        }
        val tool = createMcpManagementTools(store).single { it.name == McpManagementToolNames.WRITE }
        listOf("", "invalid", base.id.toString()).forEach { id ->
            assertTrue(tool.needsApproval(buildJsonObject { put("server_id", id) }))
        }
        assertTrue(tool.needsApproval(buildJsonObject { put("server_id", buildJsonObject {}) }))
        assertFalse(tool.needsApproval(buildJsonObject { put("server_id", JsonNull) }))
        assertFalse(tool.needsApproval(buildJsonObject {}))
    }

    private data class ManagementCall(val operation: McpManagementOperation, val name: String, val arguments: JsonObject)

    private fun managementCalls() = listOf(
        ManagementCall(McpManagementOperation.LIST, McpManagementToolNames.LIST, buildJsonObject {}),
        ManagementCall(McpManagementOperation.CREATE, McpManagementToolNames.WRITE, buildJsonObject {
            put("name", "Added")
            put("url", "https://added.example/mcp")
        }),
        ManagementCall(McpManagementOperation.EDIT, McpManagementToolNames.WRITE, buildJsonObject {
            put("server_id", base.id.toString())
            put("url", "https://edited.example/mcp")
        }),
        ManagementCall(McpManagementOperation.DELETE, McpManagementToolNames.DELETE, buildJsonObject {
            put("server_id", base.id.toString())
            put("name", "Test")
        }),
    )

    private suspend fun deleteThroughAgent(state: ToolApprovalState): AgentEvent.Finished {
        return callThroughAgent(McpManagementToolNames.DELETE, buildJsonObject {
            put("server_id", base.id.toString())
            put("name", "Test")
        }, state, "delete-call")
    }

    private suspend fun callThroughAgent(
        name: String,
        arguments: JsonObject,
        state: ToolApprovalState = ToolApprovalState.Auto,
        callId: String = "management-call",
    ): AgentEvent.Finished {
        val part = UIMessagePart.Tool(
            toolCallId = callId,
            toolName = name,
            input = arguments.toString(),
            approvalState = state,
        )
        val provider = object : Provider<ProviderSetting> {
            override suspend fun listModels(providerSetting: ProviderSetting): List<Model> = emptyList()
            override suspend fun generateText(
                providerSetting: ProviderSetting,
                messages: List<UIMessage>,
                params: TextGenerationParams,
            ) = TextGenerationResult("done", "test", UIMessage.assistant("done"))
            override suspend fun streamText(
                providerSetting: ProviderSetting,
                messages: List<UIMessage>,
                params: TextGenerationParams,
            ): Flow<StreamChunk> = error("No network or streaming in this test")
        }
        val hooks = object : AgentHooks {
            override suspend fun prepareStep(messages: List<UIMessage>) =
                StepRequest(messages, TextGenerationParams(Model(modelId = "test")))
        }
        return runAgent(AgentRequest(
            provider = provider,
            providerSetting = ProviderSetting.OpenAI(),
            messages = listOf(UIMessage(role = MessageRole.ASSISTANT, parts = listOf(part))),
            tools = createMcpManagementTools(store),
            stream = false,
        ), hooks).toList().last() as AgentEvent.Finished
    }
}
