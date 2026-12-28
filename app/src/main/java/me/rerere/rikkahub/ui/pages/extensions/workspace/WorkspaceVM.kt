package me.rerere.rikkahub.ui.pages.extensions.workspace

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.service.BackgroundShellManager
import me.rerere.workspace.RootfsInstallProgress
import me.rerere.workspace.SharedEnvironmentInfo

data class SharedEnvironmentState(
    val loading: Boolean = false,
    val info: SharedEnvironmentInfo? = null,
    val error: String? = null,
)

class WorkspaceVM(
    private val repository: WorkspaceRepository,
    private val terminalSessionManager: WorkspaceTerminalSessionManager,
    private val backgroundShellManager: BackgroundShellManager,
) : ViewModel() {
    val workspaces = repository.listFlow()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val mutableEnvironment = MutableStateFlow(SharedEnvironmentState())
    val sharedEnvironment = mutableEnvironment.asStateFlow()

    fun refreshSharedEnvironment() {
        if (sharedEnvironment.value.loading) return
        mutableEnvironment.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                mutableEnvironment.value = SharedEnvironmentState(info = repository.sharedEnvironmentInfo())
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableEnvironment.update { it.copy(loading = false, error = error.message ?: "读取共享环境失败") }
            }
        }
    }

    fun create(name: String, independentEnvironment: Boolean = false) {
        viewModelScope.launch {
            runCatching { repository.create(name, independentEnvironment) }
        }
    }

    fun rename(workspace: WorkspaceEntity, name: String) {
        viewModelScope.launch {
            runCatching { repository.rename(workspace.id, name) }
        }
    }

    private val _deleteFailure = MutableStateFlow<WorkspaceDeleteFailure?>(null)
    val deleteFailure = _deleteFailure.asStateFlow()

    fun dismissDeleteFailure() {
        _deleteFailure.value = null
    }

    fun delete(workspace: WorkspaceEntity, force: Boolean = false) {
        viewModelScope.launch {
            terminalSessionManager.closeWorkspace(workspace.root)
            backgroundShellManager.killWorkspace(workspace.id)
            try {
                repository.delete(workspace.id, force)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // 只有终止云沙箱会走到这里, 其余类型保持原来的行为
                if (!workspace.isSandbox() || force) throw error
                _deleteFailure.value = WorkspaceDeleteFailure(
                    workspace = workspace,
                    error = error.toWorkspaceError(R.string.workspace_sandbox_delete_failed),
                )
            }
        }
    }
}

data class WorkspaceDeleteFailure(val workspace: WorkspaceEntity, val error: WorkspaceError)
