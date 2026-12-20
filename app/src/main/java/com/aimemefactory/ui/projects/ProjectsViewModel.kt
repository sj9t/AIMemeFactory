package com.aimemefactory.ui.projects

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aimemefactory.domain.model.BackupConflictResolution
import com.aimemefactory.domain.model.EditHistoryEntry
import com.aimemefactory.domain.model.ProjectSummary
import com.aimemefactory.domain.repository.BackupRepository
import com.aimemefactory.domain.repository.ProjectRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProjectsUiState(
    val projects: List<ProjectSummary> = emptyList(),
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val historyProjectId: String? = null,
    val historyEntries: List<EditHistoryEntry> = emptyList(),
    val pendingRestoreUri: Uri? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ProjectsViewModel(
    private val projectRepository: ProjectRepository,
    private val backupRepository: BackupRepository,
) : ViewModel() {

    private val historyProjectId = MutableStateFlow<String?>(null)
    private val localStatus = MutableStateFlow(LocalStatus())

    private data class LocalStatus(
        val isBusy: Boolean = false,
        val statusMessage: String? = null,
        val pendingRestoreUri: Uri? = null,
    )

    private val historyEntriesFlow = historyProjectId.flatMapLatest { pid ->
        if (pid == null) flowOf(emptyList()) else projectRepository.observeEditHistory(pid)
    }

    val uiState: StateFlow<ProjectsUiState> = combine(
        projectRepository.observeProjects(),
        historyProjectId,
        historyEntriesFlow,
        localStatus,
    ) { projects, selectedHistoryId, historyEntries, status ->
        ProjectsUiState(
            projects = projects,
            isBusy = status.isBusy,
            statusMessage = status.statusMessage,
            historyProjectId = selectedHistoryId,
            historyEntries = historyEntries,
            pendingRestoreUri = status.pendingRestoreUri,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ProjectsUiState(),
    )

    fun createBlankProject(onCreated: (String) -> Unit) {
        viewModelScope.launch {
            setBusy(true)
            runCatching { projectRepository.createBlankProject() }
                .onSuccess { project ->
                    setBusy(false)
                    onCreated(project.id)
                }
                .onFailure { err ->
                    setError("Failed to create project: ${err.message}")
                }
        }
    }

    fun importPhotoAsProject(uri: Uri, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            setBusy(true)
            runCatching { projectRepository.createProjectFromImageUri(uri) }
                .onSuccess { project ->
                    setBusy(false)
                    onCreated(project.id)
                }
                .onFailure { err ->
                    setError("Could not import image: ${err.message}")
                }
        }
    }

    fun duplicateProject(projectId: String) {
        viewModelScope.launch {
            runCatching { projectRepository.duplicateProject(projectId) }
                .onSuccess { showMessage("Project duplicated") }
                .onFailure { err -> setError("Duplicate failed: ${err.message}") }
        }
    }

    fun renameProject(projectId: String, newTitle: String) {
        viewModelScope.launch {
            runCatching { projectRepository.renameProject(projectId, newTitle) }
                .onFailure { err -> setError("Rename failed: ${err.message}") }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            runCatching { projectRepository.deleteProject(projectId) }
                .onSuccess { showMessage("Project deleted") }
                .onFailure { err -> setError("Delete failed: ${err.message}") }
        }
    }

    fun openHistory(projectId: String) {
        historyProjectId.value = projectId
    }

    fun closeHistory() {
        historyProjectId.value = null
    }

    fun restoreHistorySnapshot(projectId: String, historyEntryId: Long, onRestored: (String) -> Unit) {
        viewModelScope.launch {
            setBusy(true)
            runCatching { projectRepository.restoreHistorySnapshot(projectId, historyEntryId) }
                .onSuccess { restored ->
                    setBusy(false)
                    closeHistory()
                    if (restored != null) {
                        showMessage("Revision restored")
                        onRestored(restored.id)
                    }
                }
                .onFailure { err ->
                    setError("Restore failed: ${err.message}")
                }
        }
    }

    fun exportBackup(destinationUri: Uri) {
        viewModelScope.launch {
            setBusy(true)
            runCatching { backupRepository.exportBackupZip(destinationUri) }
                .onSuccess { count ->
                    localStatus.update {
                        it.copy(isBusy = false, statusMessage = "Backed up $count project(s) to ZIP")
                    }
                }
                .onFailure { err ->
                    setError("Backup failed: ${err.message}")
                }
        }
    }

    fun requestRestoreFromUri(uri: Uri) {
        localStatus.update { it.copy(pendingRestoreUri = uri) }
    }

    fun cancelPendingRestore() {
        localStatus.update { it.copy(pendingRestoreUri = null) }
    }

    fun confirmRestore(resolution: BackupConflictResolution) {
        val uri = localStatus.value.pendingRestoreUri ?: return
        localStatus.update { it.copy(pendingRestoreUri = null, isBusy = true) }
        viewModelScope.launch {
            runCatching { backupRepository.restoreBackupZip(uri, resolution) }
                .onSuccess { summary ->
                    localStatus.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "Restored ${summary.importedProjects} project(s), ${summary.importedTemplates} template(s)",
                        )
                    }
                }
                .onFailure { err ->
                    setError("Restore failed: ${err.message}")
                }
        }
    }

    fun consumeStatusMessage() {
        localStatus.update { it.copy(statusMessage = null) }
    }

    private fun setBusy(busy: Boolean) {
        localStatus.update { it.copy(isBusy = busy) }
    }

    private fun showMessage(msg: String) {
        localStatus.update { it.copy(isBusy = false, statusMessage = msg) }
    }

    private fun setError(msg: String) {
        localStatus.update { it.copy(isBusy = false, statusMessage = msg) }
    }
}
