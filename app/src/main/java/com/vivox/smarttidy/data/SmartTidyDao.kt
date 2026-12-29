package com.vivox.smarttidy.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SmartTidyDao {

    @Query("SELECT * FROM cached_files ORDER BY lastModified DESC")
    suspend fun getAllCachedFiles(): List<CachedFileEntity>

    @Query("SELECT * FROM cached_files WHERE categoryName = :categoryName ORDER BY lastModified DESC")
    suspend fun getFilesByCategory(categoryName: String): List<CachedFileEntity>

    @Query(
        """
        SELECT * FROM cached_files
        WHERE name LIKE '%' || :keyword || '%'
           OR subTag LIKE '%' || :keyword || '%'
           OR ocrText LIKE '%' || :keyword || '%'
        ORDER BY lastModified DESC
        LIMIT 200
        """
    )
    suspend fun searchByKeywordOrOcr(keyword: String): List<CachedFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedFiles(items: List<CachedFileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedFile(item: CachedFileEntity)

    @Query("DELETE FROM cached_files WHERE path IN (:paths)")
    suspend fun deleteCachedByPaths(paths: List<String>)

    @Query("DELETE FROM cached_files")
    suspend fun clearAllCache()

    @Insert
    suspend fun insertBatch(batch: OrganizeBatchEntity): Long

    @Insert
    suspend fun insertMoveActions(actions: List<MoveActionEntity>)

    @Query("SELECT * FROM organize_batches ORDER BY timestamp DESC LIMIT 20")
    suspend fun getRecentBatches(): List<OrganizeBatchEntity>

    @Query("SELECT * FROM move_actions WHERE batchId = :batchId ORDER BY id DESC")
    suspend fun getMoveActionsForBatch(batchId: Long): List<MoveActionEntity>

    @Query("UPDATE organize_batches SET undone = 1 WHERE batchId = :batchId")
    suspend fun markBatchUndone(batchId: Long)
}
