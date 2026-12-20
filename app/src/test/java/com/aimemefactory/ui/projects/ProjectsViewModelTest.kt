package com.aimemefactory.ui.projects

import android.net.Uri
import app.cash.turbine.test
import com.aimemefactory.domain.model.BackupConflictResolution
import com.aimemefactory.domain.model.BackupRestoreSummary
import com.aimemefactory.domain.model.EditHistoryEntry
import com.aimemefactory.domain.model.MemeDocument
import com.aimemefactory.domain.model.MemeProject
import com.aimemefactory.domain.model.ProjectSummary
import com.aimemefactory.domain.model.Template
import com.aimemefactory.domain.repository.BackupRepository
import com.aimemefactory.domain.repository.ProjectRepository
import com.aimemefactory.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProjectsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeProjectsRepo : ProjectRepository {
        val listFlow = MutableStateFlow(
            listOf(
                ProjectSummary("p1", "Meme One", null, 1, 100L, 200L),
            ),
        )
        val historyFlow = MutableStateFlow(
            listOf(
                EditHistoryEntry(10L, "p1", "Initial", MemeDocument(), 100L),
            ),
        )

        override fun observeProjects(): Flow<List<ProjectSummary>> = listFlow
        override fun observeEditHistory(projectId: String): Flow<List<EditHistoryEntry>> = historyFlow
        override suspend fun getProject(projectId: String): MemeProject? = null
        override suspend fun createProjectFromTemplate(template: Template) = error("unused")
        override suspend fun createProjectFromImageUri(sourceUri: Uri, title: String?) = error("unused")
        override suspend fun createBlankProject(title: String, aspectRatio: Float): MemeProject {
            val created = MemeProject("p2", title, MemeDocument(), null, null, 300L, 300L)
            listFlow.value = listFlow.value + ProjectSummary("p2", title, null, 1, 300L, 300L)
            return created
        }
        override suspend fun saveProject(project: MemeProject, historyLabel: String?, regenerateThumbnail: Boolean) = project
        override suspend fun duplicateProject(projectId: String) = null
        override suspend fun renameProject(projectId: String, newTitle: String) {
            listFlow.value = listFlow.value.map { if (it.id == projectId) it.copy(title = newTitle) else it }
        }
        override suspend fun deleteProject(projectId: String) {
            listFlow.value = listFlow.value.filterNot { it.id == projectId }
        }
        override suspend fun restoreHistorySnapshot(projectId: String, historyEntryId: Long): MemeProject {
            return MemeProject(projectId, "Meme One", MemeDocument(), null, null, 100L, 400L)
        }
        override suspend fun importStickerImage(projectId: String, sourceUri: Uri) = ""
        override suspend fun replaceBaseImage(projectId: String, sourceUri: Uri) = "" to 1f
    }

    private class FakeBackupRepo : BackupRepository {
        override suspend fun exportBackupZip(destinationUri: Uri): Int = 1
        override suspend fun restoreBackupZip(
            sourceUri: Uri,
            conflictResolution: BackupConflictResolution,
        ): BackupRestoreSummary = BackupRestoreSummary(importedProjects = 2, skippedProjects = 0, importedTemplates = 1)
    }

    @Test
    fun `create rename delete and history work end to end`() = runTest {
        val repo = FakeProjectsRepo()
        val vm = ProjectsViewModel(repo, FakeBackupRepo())

        vm.uiState.test {
            val initial = expectMostRecentItem()
            assertEquals(1, initial.projects.size)

            var createdId = ""
            vm.createBlankProject { createdId = it }
            val afterCreate = expectMostRecentItem()
            assertEquals("p2", createdId)
            assertEquals(2, afterCreate.projects.size)

            vm.renameProject("p1", "Renamed Chai Meme")
            val afterRename = expectMostRecentItem()
            assertEquals("Renamed Chai Meme", afterRename.projects.first { it.id == "p1" }.title)

            vm.openHistory("p1")
            val withHistory = expectMostRecentItem()
            assertEquals(1, withHistory.historyEntries.size)

            vm.deleteProject("p2")
            val afterDelete = expectMostRecentItem()
            assertEquals(1, afterDelete.projects.size)

            cancelAndIgnoreRemainingEvents()
        }
    }
}
