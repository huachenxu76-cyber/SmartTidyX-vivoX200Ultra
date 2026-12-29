package com.vivox.smarttidy.model

data class ScannedItem(
    val path: String,
    val name: String,
    val extension: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val isImage: Boolean,
    val width: Int,
    val height: Int,
    val category: SmartCategory,
    val subTag: String,
    val confidence: Float,
    val ocrSnippet: String,
    val sha256: String,
    val dHash: Long,
    val hasDHash: Boolean,
    val sourceHint: String
) {
    val resolutionPixels: Long
        get() = width.toLong() * height.toLong()

    val isAlreadyOrganized: Boolean
        get() = path.contains("/00_智理相册/") || path.contains("/00_智理文件/")

    val isInsideSystemCamera: Boolean
        get() = path.contains("/DCIM/Camera/", ignoreCase = true)

    val needsMove: Boolean
        get() {
            if (isAlreadyOrganized) return false
            if (isInsideSystemCamera && !category.moveOutOfCamera) return false
            return true
        }
}

data class ExactDuplicateGroup(
    val sha256: String,
    val keeper: ScannedItem,
    val redundants: List<ScannedItem>
) {
    val reclaimableBytes: Long
        get() = redundants.sumOf { it.sizeBytes }
}

data class SimilarPhotoGroup(
    val groupId: String,
    val keeper: ScannedItem,
    val candidates: List<ScannedItem>
) {
    val allPhotos: List<ScannedItem>
        get() = listOf(keeper) + candidates
}

enum class ScanPhase {
    IDLE,
    ENUMERATING_FILES,
    HASHING_AND_DEDUP,
    OFFLINE_AI_CLASSIFYING,
    AUTO_ORGANIZING,
    COMPLETED
}

data class ScanProgress(
    val phase: ScanPhase = ScanPhase.IDLE,
    val processedCount: Int = 0,
    val totalCount: Int = 0,
    val currentFileName: String = "",
    val foundIdCards: Int = 0,
    val foundExactDupBytes: Long = 0L,
    val message: String = "准备就绪 · 100% 本地离线 AI 引擎"
) {
    val fraction: Float
        get() = if (totalCount <= 0) 0f else (processedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
}

data class AutoOrganizeReport(
    val batchId: Long,
    val timestamp: Long,
    val movedFilesCount: Int,
    val prefixedMessyNamesCount: Int,
    val deletedExactDuplicatesCount: Int,
    val deletedTempJunkCount: Int,
    val cleanedEmptyFoldersCount: Int,
    val freedStorageBytes: Long,
    val pendingSimilarGroupsCount: Int,
    val categoryMovedCounts: Map<SmartCategory, Int>
)

data class OrganizerPreferences(
    val autoPrefixMessyFilenames: Boolean = true,
    val cleanEmptyFoldersAndTempJunk: Boolean = true,
    val deleteObsoleteDuplicateApks: Boolean = true
)
