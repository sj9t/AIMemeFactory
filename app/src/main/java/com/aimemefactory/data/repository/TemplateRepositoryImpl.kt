package com.aimemefactory.data.repository

import android.net.Uri
import com.aimemefactory.data.local.db.TemplateDao
import com.aimemefactory.data.local.db.TemplateEntity
import com.aimemefactory.data.local.storage.AssetCatalog
import com.aimemefactory.data.local.storage.PrivateMediaStorage
import com.aimemefactory.domain.model.Template
import com.aimemefactory.domain.repository.TemplateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID

class TemplateRepositoryImpl(
    private val templateDao: TemplateDao,
    private val assetCatalog: AssetCatalog,
    private val mediaStorage: PrivateMediaStorage,
) : TemplateRepository {

    override fun observeTemplates(
        query: String,
        category: String?,
        favoritesOnly: Boolean,
    ): Flow<List<Template>> =
        templateDao.observeFiltered(
            query = query.trim(),
            category = category?.takeIf { it.isNotBlank() && it != "All" },
            favoritesOnly = favoritesOnly,
        ).map { list -> list.map { it.toDomain() } }

    override fun observeCategories(): Flow<List<String>> = templateDao.observeCategories()

    override suspend fun seedBundledTemplatesIfNeeded() = withContext(Dispatchers.IO) {
        val bundled = assetCatalog.loadBundledTemplateEntities()
        templateDao.insertIgnore(bundled)
    }

    override suspend fun toggleFavorite(templateId: String) {
        templateDao.toggleFavorite(templateId)
    }

    override suspend fun importCustomTemplate(
        sourceUri: Uri,
        title: String,
        category: String,
        tags: String,
    ): Template {
        val id = "custom_${UUID.randomUUID().toString().take(8)}"
        val imported = mediaStorage.importCustomTemplate(id, sourceUri)
        val entity = TemplateEntity(
            id = id,
            title = title.trim().ifEmpty { "My Template" },
            category = category.trim().ifEmpty { "My Templates" },
            tags = tags.trim().ifEmpty { "custom,user" },
            assetPath = imported.relativePath,
            isBundled = false,
            isFavorite = true,
            aspectRatio = imported.aspectRatio.coerceIn(0.4f, 2.5f),
            license = "User Imported",
            createdAtEpochMs = System.currentTimeMillis(),
        )
        templateDao.upsert(entity)
        return entity.toDomain()
    }

    override suspend fun deleteCustomTemplate(templateId: String) {
        val entity = templateDao.getById(templateId) ?: return
        if (entity.isBundled) return
        templateDao.deleteCustomById(templateId)
        mediaStorage.deleteRelativeFile(entity.assetPath)
    }

    private fun TemplateEntity.toDomain() = Template(
        id = id,
        title = title,
        category = category,
        tags = tags,
        assetPath = assetPath,
        isBundled = isBundled,
        isFavorite = isFavorite,
        aspectRatio = aspectRatio,
        license = license,
        createdAtEpochMs = createdAtEpochMs,
    )
}
