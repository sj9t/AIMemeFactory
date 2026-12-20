package com.aimemefactory.data.backup

import android.content.Context
import android.net.Uri
import com.aimemefactory.data.local.db.EditHistoryDao
import com.aimemefactory.data.local.db.EditHistoryEntity
import com.aimemefactory.data.local.db.ProjectDao
import com.aimemefactory.data.local.db.ProjectEntity
import com.aimemefactory.data.local.db.TemplateDao
import com.aimemefactory.data.local.db.TemplateEntity
import com.aimemefactory.data.local.storage.PrivateMediaStorage
import com.aimemefactory.domain.model.BackupConflictResolution
import com.aimemefactory.domain.model.BackupRestoreSummary
import com.aimemefactory.domain.model.MemeDocument
import com.aimemefactory.domain.model.MemeLayer
import com.aimemefactory.domain.model.StickerSource
import com.aimemefactory.domain.repository.BackupRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class BackupManifest(
    val schemaVersion: Int = 1,
    val exportedAtEpochMs: Long,
    val projects: List<BackupProjectRecord>,
    val editHistory: List<BackupHistoryRecord>,
    val customTemplates: List<BackupTemplateRecord>,
)

@Serializable
data class BackupProjectRecord(
    val id: String,
    val title: String,
    val documentJson: String,
    val thumbnailRelativePath: String?,
    val lastTemplateId: String?,
    val layerCount: Int,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

@Serializable
data class BackupHistoryRecord(
    val projectId: String,
    val actionLabel: String,
    val documentJson: String,
    val createdAtEpochMs: Long,
)

@Serializable
data class BackupTemplateRecord(
    val id: String,
    val title: String,
    val category: String,
    val tags: String,
    val assetPath: String,
    val isFavorite: Boolean,
    val aspectRatio: Float,
    val license: String,
    val createdAtEpochMs: Long,
)

/**
 * Pure JVM archive reader/writer with strict Zip-Slip protection so backup & restore
 * roundtrips can be verified in unit tests without Android dependencies.
 */
object BackupArchiveCodec {

    private const val MANIFEST_ENTRY = "backup_manifest.json"
    private const val MEDIA_PREFIX = "media/"
    private const val MAX_ENTRY_BYTES = 32L * 1024L * 1024L

    val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    fun writeArchive(
        outputStream: OutputStream,
        manifest: BackupManifest,
        mediaRootDir: File,
        referencedRelativePaths: Set<String>,
    ) {
        ZipOutputStream(BufferedOutputStream(outputStream)).use { zip ->
            val manifestBytes = json.encodeToString(BackupManifest.serializer(), manifest).toByteArray(Charsets.UTF_8)
            zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
            zip.write(manifestBytes)
            zip.closeEntry()

            val rootCanonical = mediaRootDir.canonicalFile
            for (relPath in referencedRelativePaths.sorted()) {
                val cleanRel = relPath.trimStart('/').replace('\\', '/')
                if (cleanRel.contains("..")) continue
                val file = File(mediaRootDir, cleanRel)
                if (!file.exists() || !file.isFile) continue
                if (!file.canonicalFile.path.startsWith(rootCanonical.path + File.separator)) continue

                zip.putNextEntry(ZipEntry("$MEDIA_PREFIX$cleanRel"))
                FileInputStream(file).use { input ->
                    input.copyTo(zip)
                }
                zip.closeEntry()
            }
        }
    }

    data class ExtractedArchive(
        val manifest: BackupManifest,
        val stagingMediaDir: File,
    )

    fun readArchive(
        inputStream: InputStream,
        stagingDir: File,
    ): ExtractedArchive {
        if (stagingDir.exists()) stagingDir.deleteRecursively()
        stagingDir.mkdirs()
        val stagingCanonical = stagingDir.canonicalFile

        var manifest: BackupManifest? = null

        ZipInputStream(BufferedInputStream(inputStream)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name.replace('\\', '/')
                if (!entry.isDirectory) {
                    if (name == MANIFEST_ENTRY) {
                        val text = readBoundedBytes(zip, MAX_ENTRY_BYTES).toString(Charsets.UTF_8)
                        manifest = json.decodeFromString(BackupManifest.serializer(), text)
                    } else if (name.startsWith(MEDIA_PREFIX)) {
                        val relPath = name.removePrefix(MEDIA_PREFIX)
                        val outFile = File(stagingDir, relPath)
                        val outCanonical = outFile.canonicalFile
                        if (!outCanonical.path.startsWith(stagingCanonical.path + File.separator)) {
                            throw SecurityException("Blocked unsafe ZIP path: $name")
                        }
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { out ->
                            copyBounded(zip, out, MAX_ENTRY_BYTES)
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        val parsed = manifest ?: throw IllegalArgumentException("Backup archive missing $MANIFEST_ENTRY")
        return ExtractedArchive(manifest = parsed, stagingMediaDir = stagingDir)
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Long): ByteArray {
        val buffer = ByteArray(8192)
        var total = 0L
        val out = java.io.ByteArrayOutputStream()
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) throw IllegalArgumentException("ZIP entry exceeds size limit")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun copyBounded(input: InputStream, output: OutputStream, maxBytes: Long) {
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) throw IllegalArgumentException("ZIP media entry exceeds size limit")
            output.write(buffer, 0, read)
        }
    }
}

class ZipBackupManager(
    private val context: Context,
    private val projectDao: ProjectDao,
    private val historyDao: EditHistoryDao,
    private val templateDao: TemplateDao,
    private val mediaStorage: PrivateMediaStorage,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : BackupRepository {

    override suspend fun exportBackupZip(destinationUri: Uri): Int = withContext(Dispatchers.IO) {
        val projects = projectDao.getAllOnce()
        val customTemplates = templateDao.getCustomTemplatesOnce()

        val referencedPaths = mutableSetOf<String>()
        val projectRecords = projects.map { entity ->
            entity.thumbnailRelativePath?.let { referencedPaths.add(it) }
            collectDocumentMediaPaths(entity.documentJson, referencedPaths)
            BackupProjectRecord(
                id = entity.id,
                title = entity.title,
                documentJson = entity.documentJson,
                thumbnailRelativePath = entity.thumbnailRelativePath,
                lastTemplateId = entity.lastTemplateId,
                layerCount = entity.layerCount,
                createdAtEpochMs = entity.createdAtEpochMs,
                updatedAtEpochMs = entity.updatedAtEpochMs,
            )
        }

        val historyRecords = projects.flatMap { project ->
            historyDao.getForProjectOnce(project.id).map { h ->
                collectDocumentMediaPaths(h.documentJson, referencedPaths)
                BackupHistoryRecord(
                    projectId = h.projectId,
                    actionLabel = h.actionLabel,
                    documentJson = h.documentJson,
                    createdAtEpochMs = h.createdAtEpochMs,
                )
            }
        }

        val templateRecords = customTemplates.map { t ->
            referencedPaths.add(t.assetPath)
            BackupTemplateRecord(
                id = t.id,
                title = t.title,
                category = t.category,
                tags = t.tags,
                assetPath = t.assetPath,
                isFavorite = t.isFavorite,
                aspectRatio = t.aspectRatio,
                license = t.license,
                createdAtEpochMs = t.createdAtEpochMs,
            )
        }

        val manifest = BackupManifest(
            exportedAtEpochMs = System.currentTimeMillis(),
            projects = projectRecords,
            editHistory = historyRecords,
            customTemplates = templateRecords,
        )

        context.contentResolver.openOutputStream(destinationUri)?.use { out ->
            BackupArchiveCodec.writeArchive(
                outputStream = out,
                manifest = manifest,
                mediaRootDir = mediaStorage.mediaRootDir,
                referencedRelativePaths = referencedPaths,
            )
        } ?: error("Unable to open backup destination")

        projects.size
    }

    override suspend fun restoreBackupZip(
        sourceUri: Uri,
        conflictResolution: BackupConflictResolution,
    ): BackupRestoreSummary = withContext(Dispatchers.IO) {
        val stagingDir = File(context.cacheDir, "restore_staging_${UUID.randomUUID()}")
        try {
            val extracted = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                BackupArchiveCodec.readArchive(input, stagingDir)
            } ?: error("Unable to open backup archive")

            val manifest = extracted.manifest
            var importedProjects = 0
            var skippedProjects = 0
            var importedTemplates = 0

            val idRemap = mutableMapOf<String, String>()

            for (proj in manifest.projects) {
                val existing = projectDao.getById(proj.id)
                if (existing != null && conflictResolution == BackupConflictResolution.SKIP) {
                    skippedProjects++
                    continue
                }

                val targetId = if (existing != null && conflictResolution == BackupConflictResolution.KEEP_BOTH) {
                    UUID.randomUUID().toString()
                } else {
                    proj.id
                }
                idRemap[proj.id] = targetId

                val rewrittenDocJson = copyProjectMediaFromStaging(
                    stagingDir = extracted.stagingMediaDir,
                    oldProjectId = proj.id,
                    newProjectId = targetId,
                    documentJson = proj.documentJson,
                )
                val newThumbPath = proj.thumbnailRelativePath?.let { oldThumb ->
                    copySingleStagedMedia(extracted.stagingMediaDir, oldThumb, proj.id, targetId)
                }

                val targetTitle = if (existing != null && conflictResolution == BackupConflictResolution.KEEP_BOTH) {
                    "${proj.title} (Restored)"
                } else {
                    proj.title
                }

                projectDao.upsert(
                    ProjectEntity(
                        id = targetId,
                        title = targetTitle,
                        documentJson = rewrittenDocJson,
                        thumbnailRelativePath = newThumbPath,
                        lastTemplateId = proj.lastTemplateId,
                        layerCount = proj.layerCount,
                        createdAtEpochMs = proj.createdAtEpochMs,
                        updatedAtEpochMs = proj.updatedAtEpochMs,
                    ),
                )
                importedProjects++
            }

            for (h in manifest.editHistory) {
                val mappedProjectId = idRemap[h.projectId] ?: continue
                val rewrittenHistoryJson = rewriteProjectPathsInJson(h.documentJson, h.projectId, mappedProjectId)
                historyDao.insert(
                    EditHistoryEntity(
                        projectId = mappedProjectId,
                        actionLabel = h.actionLabel,
                        documentJson = rewrittenHistoryJson,
                        createdAtEpochMs = h.createdAtEpochMs,
                    ),
                )
            }

            for (tpl in manifest.customTemplates) {
                val existingTpl = templateDao.getById(tpl.id)
                if (existingTpl != null && conflictResolution == BackupConflictResolution.SKIP) continue
                val stagedFile = File(extracted.stagingMediaDir, tpl.assetPath)
                if (stagedFile.exists()) {
                    val dst = mediaStorage.resolveRelativeFile(tpl.assetPath)
                    dst.parentFile?.mkdirs()
                    stagedFile.copyTo(dst, overwrite = true)
                }
                templateDao.upsert(
                    TemplateEntity(
                        id = tpl.id,
                        title = tpl.title,
                        category = tpl.category,
                        tags = tpl.tags,
                        assetPath = tpl.assetPath,
                        isBundled = false,
                        isFavorite = tpl.isFavorite,
                        aspectRatio = tpl.aspectRatio,
                        license = tpl.license,
                        createdAtEpochMs = tpl.createdAtEpochMs,
                    ),
                )
                importedTemplates++
            }

            BackupRestoreSummary(
                importedProjects = importedProjects,
                skippedProjects = skippedProjects,
                importedTemplates = importedTemplates,
            )
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    private fun collectDocumentMediaPaths(documentJson: String, out: MutableSet<String>) {
        val doc = runCatching { json.decodeFromString(MemeDocument.serializer(), documentJson) }.getOrNull() ?: return
        doc.baseImageRelativePath?.let { out.add(it) }
        doc.layers.filterIsInstance<MemeLayer.StickerLayer>().forEach { sticker ->
            val src = sticker.source
            if (src is StickerSource.LocalFile) out.add(src.relativePath)
        }
    }

    private fun copyProjectMediaFromStaging(
        stagingDir: File,
        oldProjectId: String,
        newProjectId: String,
        documentJson: String,
    ): String {
        val oldDir = File(stagingDir, "projects/$oldProjectId")
        if (oldDir.exists()) {
            oldDir.walkTopDown().filter { it.isFile }.forEach { srcFile ->
                val relInside = srcFile.relativeTo(oldDir).path.replace('\\', '/')
                val dstFile = mediaStorage.resolveRelativeFile("projects/$newProjectId/$relInside")
                dstFile.parentFile?.mkdirs()
                srcFile.copyTo(dstFile, overwrite = true)
            }
        }
        return rewriteProjectPathsInJson(documentJson, oldProjectId, newProjectId)
    }

    private fun copySingleStagedMedia(
        stagingDir: File,
        oldRelPath: String,
        oldProjectId: String,
        newProjectId: String,
    ): String? {
        val newRelPath = if (oldProjectId == newProjectId) {
            oldRelPath
        } else {
            oldRelPath.replace("projects/$oldProjectId/", "projects/$newProjectId/")
        }
        val stagedFile = File(stagingDir, oldRelPath)
        if (!stagedFile.exists()) return null
        val dstFile = mediaStorage.resolveRelativeFile(newRelPath)
        dstFile.parentFile?.mkdirs()
        stagedFile.copyTo(dstFile, overwrite = true)
        return newRelPath
    }

    private fun rewriteProjectPathsInJson(
        documentJson: String,
        oldProjectId: String,
        newProjectId: String,
    ): String {
        if (oldProjectId == newProjectId) return documentJson
        val doc = runCatching { json.decodeFromString(MemeDocument.serializer(), documentJson) }.getOrNull()
            ?: return documentJson
        val oldPrefix = "projects/$oldProjectId/"
        val newPrefix = "projects/$newProjectId/"
        val updated = doc.copy(
            baseImageRelativePath = doc.baseImageRelativePath?.replace(oldPrefix, newPrefix),
            layers = doc.layers.map { layer ->
                if (layer is MemeLayer.StickerLayer && layer.source is StickerSource.LocalFile) {
                    layer.copy(
                        source = StickerSource.LocalFile(
                            layer.source.relativePath.replace(oldPrefix, newPrefix),
                        ),
                    )
                } else {
                    layer
                }
            },
        )
        return json.encodeToString(MemeDocument.serializer(), updated)
    }
}
