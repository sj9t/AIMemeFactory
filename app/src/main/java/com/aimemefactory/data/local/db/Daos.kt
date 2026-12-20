package com.aimemefactory.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects ORDER BY updatedAtEpochMs DESC")
    suspend fun getAllOnce(): List<ProjectEntity>

    @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(project: ProjectEntity)

    @Query("UPDATE projects SET title = :title, updatedAtEpochMs = :updatedAtEpochMs WHERE id = :id")
    suspend fun updateTitle(id: String, title: String, updatedAtEpochMs: Long)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface EditHistoryDao {
    @Query("SELECT * FROM edit_history WHERE projectId = :projectId ORDER BY createdAtEpochMs DESC, id DESC")
    fun observeForProject(projectId: String): Flow<List<EditHistoryEntity>>

    @Query("SELECT * FROM edit_history WHERE projectId = :projectId ORDER BY createdAtEpochMs DESC, id DESC")
    suspend fun getForProjectOnce(projectId: String): List<EditHistoryEntity>

    @Query("SELECT * FROM edit_history WHERE id = :historyId LIMIT 1")
    suspend fun getById(historyId: Long): EditHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: EditHistoryEntity): Long

    @Query(
        """
        DELETE FROM edit_history
        WHERE projectId = :projectId AND id NOT IN (
            SELECT id FROM edit_history
            WHERE projectId = :projectId
            ORDER BY createdAtEpochMs DESC, id DESC
            LIMIT :keepCount
        )
        """
    )
    suspend fun pruneOldEntries(projectId: String, keepCount: Int = 100)
}

@Dao
interface TemplateDao {
    @Query(
        """
        SELECT * FROM templates
        WHERE (:favoritesOnly = 0 OR isFavorite = 1)
          AND (:category IS NULL OR category = :category)
          AND (
            :query = ''
            OR title LIKE '%' || :query || '%'
            OR tags LIKE '%' || :query || '%'
            OR category LIKE '%' || :query || '%'
          )
        ORDER BY isFavorite DESC, isBundled ASC, createdAtEpochMs DESC
        """
    )
    fun observeFiltered(
        query: String,
        category: String?,
        favoritesOnly: Boolean,
    ): Flow<List<TemplateEntity>>

    @Query("SELECT DISTINCT category FROM templates ORDER BY category ASC")
    fun observeCategories(): Flow<List<String>>

    @Query("SELECT * FROM templates WHERE isBundled = 0")
    suspend fun getCustomTemplatesOnce(): List<TemplateEntity>

    @Query("SELECT * FROM templates WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TemplateEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(templates: List<TemplateEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(template: TemplateEntity)

    @Query("UPDATE templates SET isFavorite = NOT isFavorite WHERE id = :id")
    suspend fun toggleFavorite(id: String)

    @Query("DELETE FROM templates WHERE id = :id AND isBundled = 0")
    suspend fun deleteCustomById(id: String)
}
