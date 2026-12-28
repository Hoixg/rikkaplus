package me.rerere.rikkahub.ui.components.message

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.WORKSPACE_RESULT_ID
import me.rerere.rikkahub.data.model.Assistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.uuid.Uuid

class EditedWorkspaceFilesTest {
    private val local = Uuid.parse("88af0001-0000-0000-0000-000000000001")
    private val sandbox = Uuid.parse("88af0002-0000-0000-0000-000000000002")
    private val assistant = Assistant(workspaceId = local, extraWorkspaceIds = setOf(sandbox))
    private val path = "/workspace/result.md"

    @Test
    fun `identical paths in different workspaces stay distinct`() {
        val files = listOf(result(workspaceId = local), result(workspaceId = sandbox))
            .mapNotNull { it.editedWorkspaceFile(assistant) }
            .distinct()

        assertEquals(
            listOf(EditedWorkspaceFile(local.toString(), path), EditedWorkspaceFile(sandbox.toString(), path)),
            files,
        )
    }

    @Test
    fun `older labeled results use their target without falling back to the primary workspace`() {
        val tool = result(label = "sandbox#88af0002")

        assertEquals(EditedWorkspaceFile(sandbox.toString(), path), tool.editedWorkspaceFile(assistant))
        assertNull(tool.editedWorkspaceFile(assistant.copy(extraWorkspaceIds = emptySet())))
        assertEquals(EditedWorkspaceFile(local.toString(), path), result().editedWorkspaceFile(assistant))
    }

    private fun result(workspaceId: Uuid? = null, label: String? = null) = UIMessagePart.Tool(
        toolCallId = "test",
        toolName = "workspace_edit_file",
        input = buildJsonObject {
            put("path", path)
            label?.let { put("workspace", it) }
        }.toString(),
        output = listOf(
            UIMessagePart.Text(
                text = "edited",
                metadata = workspaceId?.let { id -> buildJsonObject { put(WORKSPACE_RESULT_ID, id.toString()) } },
            )
        ),
    )
}
