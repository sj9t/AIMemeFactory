package com.aimemefactory.domain.model

/**
 * Lightweight summary of a saved meme project for listing in the Projects screen.
 */
data class ProjectSummary(
    val id: String,
    val title: String,
    val thumbnailRelativePath: String?,
    val layerCount: Int,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

/**
 * Full saved project loaded for editing or backup.
 */
data class MemeProject(
    val id: String,
    val title: String,
    val document: MemeDocument,
    val thumbnailRelativePath: String?,
    val lastTemplateId: String?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

/**
 * Persistent revision entry recorded in Room for project history inspection and restore.
 */
data class EditHistoryEntry(
    val id: Long,
    val projectId: String,
    val actionLabel: String,
    val document: MemeDocument,
    val createdAtEpochMs: Long,
)
