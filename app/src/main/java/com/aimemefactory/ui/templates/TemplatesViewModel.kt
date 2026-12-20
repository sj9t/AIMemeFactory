package com.aimemefactory.ui.templates

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aimemefactory.domain.model.Template
import com.aimemefactory.domain.repository.ProjectRepository
import com.aimemefactory.domain.repository.TemplateRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TemplatesUiState(
    val query: String = "",
    val selectedCategory: String = "All",
    val favoritesOnly: Boolean = false,
    val categories: List<String> = listOf("All"),
    val templates: List<Template> = emptyList(),
    val statusMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class TemplatesViewModel(
    private val templateRepository: TemplateRepository,
    private val projectRepository: ProjectRepository,
) : ViewModel() {

    private data class FilterParams(
        val query: String = "",
        val category: String = "All",
        val favoritesOnly: Boolean = false,
    )

    private val filterParams = MutableStateFlow(FilterParams())
    private val statusMessage = MutableStateFlow<String?>(null)

    private val templatesFlow = filterParams.flatMapLatest { params ->
        templateRepository.observeTemplates(
            query = params.query,
            category = params.category,
            favoritesOnly = params.favoritesOnly,
        )
    }

    val uiState: StateFlow<TemplatesUiState> = combine(
        filterParams,
        templateRepository.observeCategories(),
        templatesFlow,
        statusMessage,
    ) { params, dbCategories, templates, message ->
        val allCategories = listOf("All") + dbCategories.filter { it != "All" }
        TemplatesUiState(
            query = params.query,
            selectedCategory = params.category,
            favoritesOnly = params.favoritesOnly,
            categories = allCategories,
            templates = templates,
            statusMessage = message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TemplatesUiState(),
    )

    fun setQuery(query: String) {
        filterParams.update { it.copy(query = query) }
    }

    fun selectCategory(category: String) {
        filterParams.update { it.copy(selectedCategory = category) }
    }

    fun toggleFavoritesOnly() {
        filterParams.update { it.copy(favoritesOnly = !it.favoritesOnly) }
    }

    fun toggleFavorite(templateId: String) {
        viewModelScope.launch {
            templateRepository.toggleFavorite(templateId)
        }
    }

    fun useTemplate(template: Template, onProjectCreated: (String) -> Unit) {
        viewModelScope.launch {
            runCatching { projectRepository.createProjectFromTemplate(template) }
                .onSuccess { project -> onProjectCreated(project.id) }
                .onFailure { err -> statusMessage.value = "Failed to open template: ${err.message}" }
        }
    }

    fun importCustomTemplate(uri: Uri, title: String, category: String, tags: String) {
        viewModelScope.launch {
            runCatching { templateRepository.importCustomTemplate(uri, title, category, tags) }
                .onSuccess { statusMessage.value = "Added \"${it.title}\" to templates" }
                .onFailure { err -> statusMessage.value = "Import failed: ${err.message}" }
        }
    }

    fun deleteCustomTemplate(templateId: String) {
        viewModelScope.launch {
            templateRepository.deleteCustomTemplate(templateId)
            statusMessage.value = "Custom template deleted"
        }
    }

    fun consumeStatusMessage() {
        statusMessage.value = null
    }
}
