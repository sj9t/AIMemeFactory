package com.aimemefactory.data.local.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val title: String,
    val documentJson: String,
    val thumbnailRelativePath: String?,
    val lastTemplateId: String?,
    val layerCount: Int,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "edit_history",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["projectId", "createdAtEpochMs"])],
)
data class EditHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectId: String,
    val actionLabel: String,
    val documentJson: String,
    val createdAtEpochMs: Long,
)

@Entity(
    tableName = "templates",
    indices = [Index(value = ["category"]), Index(value = ["isFavorite"])],
)
data class TemplateEntity(
    @PrimaryKey val id: String,
    val title: String,
    val category: String,
    val tags: String,
    val assetPath: String,
    val isBundled: Boolean,
    val isFavorite: Boolean,
    val aspectRatio: Float,
    val license: String,
    val createdAtEpochMs: Long,
)
