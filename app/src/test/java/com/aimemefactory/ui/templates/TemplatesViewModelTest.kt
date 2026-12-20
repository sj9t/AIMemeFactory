package com.aimemefactory.ui.templates

import android.net.Uri
import app.cash.turbine.test
import com.aimemefactory.domain.model.EditHistoryEntry
import com.aimemefactory.domain.model.MemeDocument
import com.aimemefactory.domain.model.MemeProject
import com.aimemefactory.domain.model.ProjectSummary
import com.aimemefactory.domain.model.Template
import com.aimemefactory.domain.repository.ProjectRepository
import com.aimemefactory.domain.repository.TemplateRepository
import com.aimemefactory.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TemplatesViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeTemplateRepo : TemplateRepository {
        val items = MutableStateFlow(
            listOf(
                Template("1", "Desi Chai Card", "Desi & Hinglish", "chai,hindi,warm", "a.png", true, false, 1f, "CC0", 1L),
                Template("2", "Two Panel Compare", "Comparison", "vs,compare", "b.png", true, true, 1f, "CC0", 2L),
            ),
        )

        override fun observeTemplates(query: String, category: String?, favoritesOnly: Boolean): Flow<List<Template>> =
            items.map { list ->
                list.filter { t ->
                    (!favoritesOnly || t.isFavorite) &&
                        (category == null || category == "All" || t.category == category) &&
                        (query.isBlank() || t.title.contains(query, ignoreCase = true) || t.tags.contains(query, ignoreCase = true))
                }
            }

        override fun observeCategories(): Flow<List<String>> = items.map { list -> list.map { it.category }.distinct() }
        override suspend fun seedBundledTemplatesIfNeeded() {}
        override suspend fun toggleFavorite(templateId: String) {
            items.value = items.value.map { if (it.id == templateId) it.copy(isFavorite = !it.isFavorite) else it }
        }
        override suspend fun importCustomTemplate(sourceUri: Uri, title: String, category: String, tags: String) =
            items.value.first()
        override suspend fun deleteCustomTemplate(templateId: String) {}
    }

    private class NoOpProjectRepo : ProjectRepository {
        override fun observeProjects(): Flow<List<ProjectSummary>> = MutableStateFlow(emptyList())
        override fun observeEditHistory(projectId: String): Flow<List<EditHistoryEntry>> = MutableStateFlow(emptyList())
        override suspend fun getProject(projectId: String): MemeProject? = null
        override suspend fun createProjectFromTemplate(template: Template) =
            MemeProject("new-1", template.title, MemeDocument(), null, template.id, 1L, 1L)
        override suspend fun createProjectFromImageUri(sourceUri: Uri, title: String?) = error("unused")
        override suspend fun createBlankProject(title: String, aspectRatio: Float) = error("unused")
        override suspend fun saveProject(project: MemeProject, historyLabel: String?, regenerateThumbnail: Boolean) = project
        override suspend fun duplicateProject(projectId: String) = null
        override suspend fun renameProject(projectId: String, newTitle: String) {}
        override suspend fun deleteProject(projectId: String) {}
        override suspend fun restoreHistorySnapshot(projectId: String, historyEntryId: Long) = null
        override suspend fun importStickerImage(projectId: String, sourceUri: Uri) = ""
        override suspend fun replaceBaseImage(projectId: String, sourceUri: Uri) = "" to 1f
    }

    @Test
    fun `search query, category, and favorites filter templates`() = runTest {
        val templateRepo = FakeTemplateRepo()
        val vm = TemplatesViewModel(templateRepo, NoOpProjectRepo())

        vm.uiState.test {
            val initial = expectMostRecentItem()
            assertEquals(2, initial.templates.size)

            vm.setQuery("chai")
            val searched = expectMostRecentItem()
            assertEquals(1, searched.templates.size)
            assertEquals("Desi Chai Card", searched.templates.first().title)

            vm.setQuery("")
            expectMostRecentItem()

            vm.toggleFavoritesOnly()
            val favs = expectMostRecentItem()
            assertEquals(1, favs.templates.size)
            assertTrue(favs.templates.first().isFavorite)

            cancelAndIgnoreRemainingEvents()
        }
    }
}
