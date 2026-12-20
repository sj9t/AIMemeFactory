package com.aimemefactory.domain.repository

import android.net.Uri
import com.aimemefactory.domain.model.BackupConflictResolution
import com.aimemefactory.domain.model.BackupRestoreSummary
import com.aimemefactory.domain.model.EditHistoryEntry
import com.aimemefactory.domain.model.MemeDocument
import com.aimemefactory.domain.model.MemeProject
import com.aimemefactory.domain.model.ProjectSummary
import com.aimemefactory.domain.model.Template
import com.aimemefactory.domain.model.ThemeMode
import com.aimemefactory.domain.model.ExportFormat
import com.aimemefactory.domain.model.UserPreferences
import kotlinx.coroutines.flow.Flow

interface ProjectRepository {
    fun observeProjects(): Flow<List<ProjectSummary>>
    fun observeEditHistory(projectId: String): Flow<List<EditHistoryEntry>>
    suspend fun getProject(projectId: String): MemeProject?
    suspend fun createProjectFromTemplate(template: Template): MemeProject
    suspend fun createProjectFromImageUri(sourceUri: Uri, title: String? = null): MemeProject
    suspend fun createBlankProject(title: String = "Untitled Meme", aspectRatio: Float = 1f): MemeProject
    suspend fun saveProject(
        project: MemeProject,
        historyLabel: String? = null,
        regenerateThumbnail: Boolean = true,
    ): MemeProject
    suspend fun duplicateProject(projectId: String): MemeProject?
    suspend fun renameProject(projectId: String, newTitle: String)
    suspend fun deleteProject(projectId: String)
    suspend fun restoreHistorySnapshot(projectId: String, historyEntryId: Long): MemeProject?
    suspend fun importStickerImage(projectId: String, sourceUri: Uri): String
    suspend fun replaceBaseImage(projectId: String, sourceUri: Uri): Pair<String, Float>
}

interface TemplateRepository {
    fun observeTemplates(query: String, category: String?, favoritesOnly: Boolean): Flow<List<Template>>
    fun observeCategories(): Flow<List<String>>
    suspend fun seedBundledTemplatesIfNeeded()
    suspend fun toggleFavorite(templateId: String)
    suspend fun importCustomTemplate(sourceUri: Uri, title: String, category: String, tags: String): Template
    suspend fun deleteCustomTemplate(templateId: String)
}

interface SettingsRepository {
    val preferences: Flow<UserPreferences>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setUseDynamicColor(enabled: Boolean)
    suspend fun setDefaultExportFormat(format: ExportFormat)
}

interface BackupRepository {
    suspend fun exportBackupZip(destinationUri: Uri): Int
    suspend fun restoreBackupZip(
        sourceUri: Uri,
        conflictResolution: BackupConflictResolution,
    ): BackupRestoreSummary
}
