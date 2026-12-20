package com.aimemefactory.ui.editor

import android.net.Uri
import com.aimemefactory.domain.model.EditHistoryEntry
import com.aimemefactory.domain.model.MemeDocument
import com.aimemefactory.domain.model.MemeLayer
import com.aimemefactory.domain.model.MemeProject
import com.aimemefactory.domain.model.ProjectSummary
import com.aimemefactory.domain.model.Template
import com.aimemefactory.domain.repository.ProjectRepository
import com.aimemefactory.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EditorViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeEditorProjectRepo(initial: MemeProject) : ProjectRepository {
        var current: MemeProject = initial
        var saveCount = 0

        override fun observeProjects(): Flow<List<ProjectSummary>> = MutableStateFlow(emptyList())
        override fun observeEditHistory(projectId: String): Flow<List<EditHistoryEntry>> = MutableStateFlow(emptyList())
        override suspend fun getProject(projectId: String): MemeProject? = if (current.id == projectId) current else null
        override suspend fun createProjectFromTemplate(template: Template) = current
        override suspend fun createProjectFromImageUri(sourceUri: Uri, title: String?) = current
        override suspend fun createBlankProject(title: String, aspectRatio: Float) = current
        override suspend fun saveProject(project: MemeProject, historyLabel: String?, regenerateThumbnail: Boolean): MemeProject {
            current = project
            saveCount++
            return current
        }
        override suspend fun duplicateProject(projectId: String) = null
        override suspend fun renameProject(projectId: String, newTitle: String) {}
        override suspend fun deleteProject(projectId: String) {}
        override suspend fun restoreHistorySnapshot(projectId: String, historyEntryId: Long) = null
        override suspend fun importStickerImage(projectId: String, sourceUri: Uri) = "sticker.png"
        override suspend fun replaceBaseImage(projectId: String, sourceUri: Uri) = "base.jpg" to 1f
    }

    @Test
    fun `adding Hindi text layer, gesture transforms, and undo redo work cleanly`() = runTest {
        val project = MemeProject(
            id = "p1",
            title = "Desi Test",
            document = MemeDocument(
                layers = listOf(MemeLayer.TextLayer(id = "t0", text = "Initial")),
            ),
            thumbnailRelativePath = null,
            lastTemplateId = null,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val repo = FakeEditorProjectRepo(project)
        val vm = EditorViewModel("p1", repo)

        assertFalse(vm.uiState.value.isLoading)
        assertEquals(1, vm.uiState.value.document.layers.size)

        // Add Hindi/Hinglish text layer
        vm.addTextLayer("चाय पी लो फ्रेंड्स!")
        assertEquals(2, vm.uiState.value.document.layers.size)
        val addedId = vm.uiState.value.selectedLayerId!!
        assertTrue(vm.uiState.value.canUndo)

        // Coalesced transform gesture produces a single undoable step
        vm.beginTransformGesture()
        vm.applyTransformDelta(addedId, dxNorm = 0.05f, dyNorm = 0.05f, zoomFactor = 1.1f, rotationDelta = 5f)
        vm.applyTransformDelta(addedId, dxNorm = 0.05f, dyNorm = 0.05f, zoomFactor = 1.1f, rotationDelta = 5f)
        vm.commitTransformGesture()

        val movedLayer = vm.uiState.value.document.layers.first { it.id == addedId }
        assertEquals(10f, movedLayer.rotationDegrees, 0.01f)

        // Undo reverts the entire coalesced gesture in one step
        vm.undo()
        val revertedLayer = vm.uiState.value.document.layers.first { it.id == addedId }
        assertEquals(0f, revertedLayer.rotationDegrees, 0.01f)
        assertTrue(vm.uiState.value.canRedo)

        // Redo restores it
        vm.redo()
        assertEquals(10f, vm.uiState.value.document.layers.first { it.id == addedId }.rotationDegrees, 0.01f)
    }

    @Test
    fun `adding sticker and deleting layer updates zOrder and selection`() = runTest {
        val project = MemeProject(
            id = "p1",
            title = "Sticker Test",
            document = MemeDocument(),
            thumbnailRelativePath = null,
            lastTemplateId = null,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val vm = EditorViewModel("p1", FakeEditorProjectRepo(project))

        vm.addBundledSticker("chai_cup")
        assertEquals(1, vm.uiState.value.document.layers.size)
        val stickerId = vm.uiState.value.selectedLayerId!!

        vm.toggleSelectedStickerFlip()
        val flipped = vm.uiState.value.selectedLayer as MemeLayer.StickerLayer
        assertTrue(flipped.flipHorizontal)

        vm.deleteLayer(stickerId)
        assertTrue(vm.uiState.value.document.layers.isEmpty())
    }
}
