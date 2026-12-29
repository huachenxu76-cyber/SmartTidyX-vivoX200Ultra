package com.vivox.smarttidy.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.vivox.smarttidy.model.ScannedItem
import com.vivox.smarttidy.model.SmartCategory

@Database(
    entities = [
        CachedFileEntity::class,
        OrganizeBatchEntity::class,
        MoveActionEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SmartTidyDatabase : RoomDatabase() {
    abstract fun dao(): SmartTidyDao

    companion object {
        @Volatile
        private var INSTANCE: SmartTidyDatabase? = null

        fun getInstance(context: Context): SmartTidyDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SmartTidyDatabase::class.java,
                    "smart_tidy_x_local.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

fun CachedFileEntity.toScannedItem(): ScannedItem = ScannedItem(
    path = path,
    name = name,
    extension = extension,
    sizeBytes = sizeBytes,
    lastModified = lastModified,
    isImage = isImage,
    width = width,
    height = height,
    category = SmartCategory.fromNameOrDefault(categoryName, isImage),
    subTag = subTag,
    confidence = confidence,
    ocrSnippet = ocrText,
    sha256 = sha256,
    dHash = dHash,
    hasDHash = hasDHash,
    sourceHint = sourceHint
)

fun ScannedItem.toCachedEntity(): CachedFileEntity = CachedFileEntity(
    path = path,
    name = name,
    extension = extension,
    sizeBytes = sizeBytes,
    lastModified = lastModified,
    isImage = isImage,
    width = width,
    height = height,
    categoryName = category.name,
    subTag = subTag,
    confidence = confidence,
    ocrText = ocrSnippet.take(650),
    sha256 = sha256,
    dHash = dHash,
    hasDHash = hasDHash,
    sourceHint = sourceHint
)
