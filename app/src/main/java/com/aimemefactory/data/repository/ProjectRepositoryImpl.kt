package com.aimemefactory.data.repository

import android.net.Uri
import com.aimemefactory.data.local.db.EditHistoryDao
import com.aimemefactory.data.local.db.EditHistoryEntity
import com.aimemefactory.data.local.db.ProjectDao
import com.aimemefactory.data.local.db.ProjectEntity
import com.aimemefactory.data.local.storage.PrivateMediaStorage
import com.aimemefactory.data.rendering.MemeBitmapRenderer
import com.aimemefactory.domain.model.EditHistoryEntry
import com.aimemefactory.domain.model.MemeDocument
import com.aimemefactory.domain.model.MemeLayer
import com.aimemefactory.domain.model.MemeProject
import com.aimemefactory.domain.model.ProjectSummary
import com.aimemefactory.domain.model.StickerSource
import com.aimemefactory.domain.model.Template
import com.aimemefactory.domain.repository.ProjectRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.util.UUID

class ProjectRepositoryImpl(
    private val projectDao: ProjectDao,
    private val editHistoryDao: EditHistoryDao,
    private val mediaStorage: PrivateMediaStorage,
    private val bitmapRenderer: MemeBitmapRenderer,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : ProjectRepository {

    override fun observeProjects(): Flow<List<ProjectSummary>> =
        projectDao.observeAll().map { entities ->
            entities.map { entity ->
                ProjectSummary(
                    id = entity.id,
                    title = entity.title,
                    thumbnailRelativePath = entity.thumbnailRelativePath,
                    layerCount = entity.layerCount,
                    createdAtEpochMs = entity.createdAtEpochMs,
                    updatedAtEpochMs = entity.updatedAtEpochMs,
                )
            }
        }

    override fun observeEditHistory(projectId: String): Flow<List<EditHistoryEntry>> =
        editHistoryDao.observeForProject(projectId).map { list ->
            list.mapNotNull { entity ->
                val doc = decodeDocument(entity.documentJson) ?: return@mapNotNull null
                EditHistoryEntry(
                    id = entity.id,
                    projectId = entity.projectId,
                    actionLabel = entity.actionLabel,
                    document = doc,
                    createdAtEpochMs = entity.createdAtEpochMs,
                )
            }
        }

    override suspend fun getProject(projectId: String): MemeProject? {
        val entity = projectDao.getById(projectId) ?: return null
        val doc = decodeDocument(entity.documentJson) ?: MemeDocument()
        return MemeProject(
            id = entity.id,
            title = entity.title,
            document = doc,
            thumbnailRelativePath = entity.thumbnailRelativePath,
            lastTemplateId = entity.lastTemplateId,
            createdAtEpochMs = entity.createdAtEpochMs,
            updatedAtEpochMs = entity.updatedAtEpochMs,
        )
    }

    override suspend fun createProjectFromTemplate(template: Template): MemeProject {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val doc = MemeDocument(
            canvasAspectRatio = template.aspectRatio.coerceIn(0.4f, 2.5f),
            backgroundColorArgb = 0xFF1E222BL,
            baseImageRelativePath = if (template.isBundled) null else template.assetPath,
            bundledTemplateAssetPath = if (template.isBundled) template.assetPath else null,
            layers = listOf(
                MemeLayer.TextLayer(
                    id = UUID.randomUUID().toString(),
                    x = 0.5f,
                    y = 0.12f,
                    zIndex = 0,
                    text = "TOP TEXT / ऊपर टेक्स्ट",
                ),
            ),
        )
        val project = MemeProject(
            id = id,
            title = template.title,
            document = doc,
            thumbnailRelativePath = null,
            lastTemplateId = template.id,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        return saveProject(project, historyLabel = "Created from ${template.title}", regenerateThumbnail = true)
    }

    override suspend fun createProjectFromImageUri(sourceUri: Uri, title: String?): MemeProject {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val imported = mediaStorage.importBaseImage(id, sourceUri)
        val doc = MemeDocument(
            canvasAspectRatio = imported.aspectRatio.coerceIn(0.4f, 2.5f),
            backgroundColorArgb = 0xFF181A20L,
            baseImageRelativePath = imported.relativePath,
            layers = listOf(
                MemeLayer.TextLayer(
                    id = UUID.randomUUID().toString(),
                    x = 0.5f,
                    y = 0.13f,
                    zIndex = 0,
                    text = "CAPTION HERE",
                ),
            ),
        )
        val project = MemeProject(
            id = id,
            title = title?.takeIf { it.isNotBlank() } ?: "Photo Meme",
            document = doc,
            thumbnailRelativePath = null,
            lastTemplateId = null,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        return saveProject(project, historyLabel = "Imported Photo", regenerateThumbnail = true)
    }

    override suspend fun createBlankProject(title: String, aspectRatio: Float): MemeProject {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val doc = MemeDocument(
            canvasAspectRatio = aspectRatio.coerceIn(0.4f, 2.5f),
            backgroundColorArgb = 0xFFFFFFFFL,
            layers = listOf(
                MemeLayer.TextLayer(
                    id = UUID.randomUUID().toString(),
                    x = 0.5f,
                    y = 0.5f,
                    zIndex = 0,
                    text = "WRITE YOUR MEME",
                ),
            ),
        )
        val project = MemeProject(
            id = id,
            title = title,
            document = doc,
            thumbnailRelativePath = null,
            lastTemplateId = null,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        return saveProject(project, historyLabel = "Created Blank Canvas", regenerateThumbnail = true)
    }

    override suspend fun saveProject(
        project: MemeProject,
        historyLabel: String?,
        regenerateThumbnail: Boolean,
    ): MemeProject {
        val now = System.currentTimeMillis()
        val docJson = json.encodeToString(MemeDocument.serializer(), project.document)

        val thumbPath = if (regenerateThumbnail) {
            val bmp = bitmapRenderer.renderThumbnail(project.document)
            try {
                mediaStorage.saveThumbnail(project.id, bmp)
            } finally {
                bmp.recycle()
            }
        } else {
            project.thumbnailRelativePath
        }

        val updated = project.copy(
            thumbnailRelativePath = thumbPath,
            updatedAtEpochMs = now,
        )
        projectDao.upsert(
            ProjectEntity(
                id = updated.id,
                title = updated.title,
                documentJson = docJson,
                thumbnailRelativePath = updated.thumbnailRelativePath,
                lastTemplateId = updated.lastTemplateId,
                layerCount = updated.document.layers.size,
                createdAtEpochMs = updated.createdAtEpochMs,
                updatedAtEpochMs = updated.updatedAtEpochMs,
            ),
        )

        if (historyLabel != null) {
            editHistoryDao.insert(
                EditHistoryEntity(
                    projectId = updated.id,
                    actionLabel = historyLabel,
                    documentJson = docJson,
                    createdAtEpochMs = now,
                ),
            )
            editHistoryDao.pruneOldEntries(updated.id, keepCount = 100)
        }
        return updated
    }

    override suspend fun duplicateProject(projectId: String): MemeProject? {
        val existing = getProject(projectId) ?: return null
        val newId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val pathMap = mediaStorage.duplicateProjectMedia(existing.id, newId)

        val doc = existing.document
        val remappedDoc = doc.copy(
            baseImageRelativePath = doc.baseImageRelativePath?.let { pathMap[it] ?: it },
            layers = doc.layers.map { layer ->
                if (layer is MemeLayer.StickerLayer && layer.source is StickerSource.LocalFile) {
                    val newPath = pathMap[layer.source.relativePath] ?: layer.source.relativePath
                    layer.copy(source = StickerSource.LocalFile(newPath))
                } else {
                    layer
                }
            },
        )
        val duplicate = existing.copy(
            id = newId,
            title = "${existing.title} (Copy)",
            document = remappedDoc,
            thumbnailRelativePath = existing.thumbnailRelativePath?.let { pathMap[it] },
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        return saveProject(duplicate, historyLabel = "Duplicated", regenerateThumbnail = true)
    }

    override suspend fun renameProject(projectId: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        projectDao.updateTitle(projectId, trimmed, System.currentTimeMillis())
    }

    override suspend fun deleteProject(projectId: String) {
        projectDao.deleteById(projectId)
        mediaStorage.deleteProjectMedia(projectId)
    }

    override suspend fun restoreHistorySnapshot(projectId: String, historyEntryId: Long): MemeProject? {
        val project = getProject(projectId) ?: return null
        val entry = editHistoryDao.getById(historyEntryId) ?: return null
        if (entry.projectId != projectId) return null
        val restoredDoc = decodeDocument(entry.documentJson) ?: return null
        return saveProject(
            project.copy(document = restoredDoc),
            historyLabel = "Restored: ${entry.actionLabel}",
            regenerateThumbnail = true,
        )
    }

    override suspend fun importStickerImage(projectId: String, sourceUri: Uri): String {
        return mediaStorage.importStickerImage(projectId, sourceUri).relativePath
    }

    override suspend fun replaceBaseImage(projectId: String, sourceUri: Uri): Pair<String, Float> {
        val imported = mediaStorage.importBaseImage(projectId, sourceUri)
        return imported.relativePath to imported.aspectRatio
    }

    private fun decodeDocument(rawJson: String): MemeDocument? =
        runCatching { json.decodeFromString(MemeDocument.serializer(), rawJson) }.getOrNull()
}
