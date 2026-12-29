package com.vivox.smarttidy.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "cached_files",
    indices = [
        Index(value = ["categoryName"]),
        Index(value = ["sha256"])
    ]
)
data class CachedFileEntity(
    @PrimaryKey val path: String,
    val name: String,
    val extension: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val isImage: Boolean,
    val width: Int,
    val height: Int,
    val categoryName: String,
    val subTag: String,
    val confidence: Float,
    val ocrText: String,
    val sha256: String,
    val dHash: Long,
    val hasDHash: Boolean,
    val sourceHint: String
)

@Entity(tableName = "organize_batches")
data class OrganizeBatchEntity(
    @PrimaryKey(autoGenerate = true) val batchId: Long = 0,
    val timestamp: Long,
    val movedCount: Int,
    val deletedDupCount: Int,
    val freedBytes: Long,
    val undone: Boolean = false
)

@Entity(
    tableName = "move_actions",
    indices = [Index(value = ["batchId"])]
)
data class MoveActionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val batchId: Long,
    val fromPath: String,
    val toPath: String
)
