package com.vivox.smarttidy.engine

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import com.vivox.smarttidy.data.MoveActionEntity
import com.vivox.smarttidy.data.OrganizeBatchEntity
import com.vivox.smarttidy.data.SmartTidyDao
import com.vivox.smarttidy.data.toCachedEntity
import com.vivox.smarttidy.model.AutoOrganizeReport
import com.vivox.smarttidy.model.OrganizerPreferences
import com.vivox.smarttidy.model.ScanPhase
import com.vivox.smarttidy.model.ScanProgress
import com.vivox.smarttidy.model.ScannedItem
import com.vivox.smarttidy.model.SmartCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.EnumMap

class AutoOrganizerEngine(
    private val context: Context,
    private val dao: SmartTidyDao
) {

    /**
     * Executes 1-Click Full-Auto Lightning Organize (全自动极速整理):
     *  1. Auto-deletes 100% SHA-256 verified byte-identical duplicate copies while keeping the highest-quality original.
     *  2. Cleans broken 0-byte / stale temporary download junk.
     *  3. Automatically moves photos (ID cards, invoices, QR codes, paper docs, screenshots, stickers) and all messy
     *     documents into top-pinned system albums/folders (Pictures/00_智理相册/ & Documents/00_智理文件/).
     *  4. Prepends readable semantic tags (e.g. 居民身份证_, 增值税电子发票_) to unreadable hash filenames (mmexport...).
     *  5. Preserves original shooting/saving timestamps and triggers MediaScannerConnection so vivo System Gallery
     *     and Browser Upload Pickers update immediately!
     *  6. Leaves visually similar photos untouched for user confirmation.
     */
    suspend fun executeFullAutoOrganize(
        scannedItems: List<ScannedItem>,
        tempJunkFiles: List<File>,
        preferences: OrganizerPreferences,
        rootDir: File = Environment.getExternalStorageDirectory(),
        onProgress: (ScanProgress) -> Unit
    ): Pair<AutoOrganizeReport, List<ScannedItem>> = withContext(Dispatchers.IO) {

        val affectedMediaPaths = LinkedHashSet<String>()
        val deletedPaths = HashSet<String>()
        var deletedDupCount = 0
        var deletedTempCount = 0
        var freedBytes = 0L

        // ==================== STEP 1: AUTO-CLEAN EXACT SHA-256 DUPLICATES ====================
        val exactGroups = HashAndSimilarityEngine.findExactDuplicateGroups(scannedItems)
        for (group in exactGroups) {
            val keeperFile = File(group.keeper.path)
            if (!keeperFile.exists() || keeperFile.length() != group.keeper.sizeBytes) continue

            for (dup in group.redundants) {
                val dupFile = File(dup.path)
                if (dupFile.exists() && dupFile.length() == keeperFile.length()) {
                    val len = dupFile.length()
                    if (dupFile.delete()) {
                        deletedPaths.add(dup.path)
                        affectedMediaPaths.add(dup.path)
                        deletedDupCount++
                        freedBytes += len
                    }
                }
            }
        }

        // ==================== STEP 2: AUTO-CLEAN STALE TEMP JUNK ====================
        if (preferences.cleanEmptyFoldersAndTempJunk) {
            for (junk in tempJunkFiles) {
                if (junk.exists() && junk.isFile) {
                    val len = junk.length()
                    if (junk.delete()) {
                        deletedTempCount++
                        freedBytes += len
                    }
                }
            }
        }

        if (deletedPaths.isNotEmpty()) {
            deletedPaths.chunked(400).forEach { dao.deleteCachedByPaths(it) }
        }

        // ==================== STEP 3: FULL-AUTO PURPOSE FOLDER ROUTING ====================
        val survivingItems = scannedItems.filter { it.path !in deletedPaths }
        val updatedItems = ArrayList<ScannedItem>(survivingItems.size)
        val moveRecords = ArrayList<Pair<String, String>>()
        val dbDeleteOldPaths = ArrayList<String>()
        val dbUpsertNewItems = ArrayList<ScannedItem>()
        val categoryMovedMap = EnumMap<SmartCategory, Int>(SmartCategory::class.java)
        var movedCount = 0
        var prefixedCount = 0

        for ((idx, item) in survivingItems.withIndex()) {
            if (!item.needsMove) {
                updatedItems.add(item)
                continue
            }

            val srcFile = File(item.path)
            if (!srcFile.exists()) continue

            val targetDir = File(rootDir, item.category.relativeTargetDir)
            if (!targetDir.exists()) {
                targetDir.mkdirs()
            }

            val desiredName = FileClassifier.buildReadableTargetName(
                originalName = item.name,
                category = item.category,
                subTag = item.subTag,
                enableSmartPrefix = preferences.autoPrefixMessyFilenames
            )

            val destination = resolveSafeDestination(srcFile, targetDir, desiredName)
            if (destination == null) {
                // Destination already holds an exact byte-for-byte identical file! Delete source redundant copy.
                val len = srcFile.length()
                if (srcFile.delete()) {
                    deletedPaths.add(item.path)
                    dbDeleteOldPaths.add(item.path)
                    affectedMediaPaths.add(item.path)
                    deletedDupCount++
                    freedBytes += len
                }
                continue
            }

            if (destination.absolutePath == srcFile.absolutePath) {
                updatedItems.add(item)
                continue
            }

            val originalTimestamp = srcFile.lastModified()
            val movedOk = moveFileSafely(srcFile, destination)
            if (movedOk) {
                runCatching { destination.setLastModified(originalTimestamp) }

                if (destination.name != item.name) {
                    prefixedCount++
                }
                movedCount++
                categoryMovedMap[item.category] = (categoryMovedMap[item.category] ?: 0) + 1

                moveRecords.add(item.path to destination.absolutePath)
                dbDeleteOldPaths.add(item.path)
                affectedMediaPaths.add(item.path)
                affectedMediaPaths.add(destination.absolutePath)

                val movedItem = item.copy(
                    path = destination.absolutePath,
                    name = destination.name,
                    lastModified = destination.lastModified()
                )
                updatedItems.add(movedItem)
                dbUpsertNewItems.add(movedItem)
            } else {
                updatedItems.add(item)
            }

            if (idx % 12 == 0) {
                onProgress(
                    ScanProgress(
                        phase = ScanPhase.AUTO_ORGANIZING,
                        processedCount = idx + 1,
                        totalCount = survivingItems.size,
                        currentFileName = item.name,
                        message = "极速归类移动中 ($movedCount 项已入库) · ${item.category.shortLabel}"
                    )
                )
            }
        }

        if (dbDeleteOldPaths.isNotEmpty()) {
            dbDeleteOldPaths.chunked(400).forEach { dao.deleteCachedByPaths(it) }
        }
        if (dbUpsertNewItems.isNotEmpty()) {
            dbUpsertNewItems.map { it.toCachedEntity() }.chunked(200).forEach { dao.upsertCachedFiles(it) }
        }

        // ==================== STEP 4: CLEAN EMPTY SUBDIRECTORIES ====================
        val cleanedDirs = if (preferences.cleanEmptyFoldersAndTempJunk) {
            sweepEmptySubfolders(rootDir)
        } else {
            0
        }

        // ==================== STEP 5: LOG BATCH FOR ONE-TAP UNDO & REFRESH MEDIASTORE ====================
        val batchId = if (moveRecords.isNotEmpty() || deletedDupCount > 0) {
            val id = dao.insertBatch(
                OrganizeBatchEntity(
                    timestamp = System.currentTimeMillis(),
                    movedCount = movedCount,
                    deletedDupCount = deletedDupCount,
                    freedBytes = freedBytes
                )
            )
            if (moveRecords.isNotEmpty()) {
                dao.insertMoveActions(
                    moveRecords.map { (from, to) ->
                        MoveActionEntity(batchId = id, fromPath = from, toPath = to)
                    }
                )
            }
            id
        } else {
            0L
        }

        refreshSystemMediaStore(affectedMediaPaths)

        val remainingSimilarGroups = HashAndSimilarityEngine.findSimilarPhotoGroups(
            items = updatedItems,
            exactRedundantPaths = emptySet()
        )

        val report = AutoOrganizeReport(
            batchId = batchId,
            timestamp = System.currentTimeMillis(),
            movedFilesCount = movedCount,
            prefixedMessyNamesCount = prefixedCount,
            deletedExactDuplicatesCount = deletedDupCount,
            deletedTempJunkCount = deletedTempCount,
            cleanedEmptyFoldersCount = cleanedDirs,
            freedStorageBytes = freedBytes,
            pendingSimilarGroupsCount = remainingSimilarGroups.size,
            categoryMovedCounts = categoryMovedMap
        )

        report to updatedItems
    }

    /**
     * Deletes user-confirmed visually similar / burst redundant photos and immediately updates MediaStore.
     */
    suspend fun deleteConfirmedSimilarPhotos(pathsToDelete: Set<String>): Pair<Int, Long> =
        withContext(Dispatchers.IO) {
            var count = 0
            var bytes = 0L
            val deleted = ArrayList<String>()
            for (path in pathsToDelete) {
                val f = File(path)
                if (f.exists() && f.isFile) {
                    val len = f.length()
                    if (f.delete()) {
                        count++
                        bytes += len
                        deleted.add(path)
                    }
                }
            }
            if (deleted.isNotEmpty()) {
                deleted.chunked(400).forEach { dao.deleteCachedByPaths(it) }
                refreshSystemMediaStore(deleted)
            }
            count to bytes
        }

    /**
     * Reverts file movements from a previous organize batch back to their original paths.
     */
    suspend fun undoBatchMoves(batchId: Long): Int = withContext(Dispatchers.IO) {
        val actions = dao.getMoveActionsForBatch(batchId)
        if (actions.isEmpty()) return@withContext 0
        var restored = 0
        val affected = LinkedHashSet<String>()
        val deletedFromNew = ArrayList<String>()

        for (action in actions) {
            val currentFile = File(action.toPath)
            if (!currentFile.exists()) continue
            val origFile = File(action.fromPath)
            origFile.parentFile?.mkdirs()
            if (origFile.exists()) continue

            val ts = currentFile.lastModified()
            if (moveFileSafely(currentFile, origFile)) {
                runCatching { origFile.setLastModified(ts) }
                restored++
                deletedFromNew.add(action.toPath)
                affected.add(action.toPath)
                affected.add(action.fromPath)
            }
        }
        if (deletedFromNew.isNotEmpty()) {
            deletedFromNew.chunked(400).forEach { dao.deleteCachedByPaths(it) }
        }
        dao.markBatchUndone(batchId)
        refreshSystemMediaStore(affected)
        restored
    }

    /**
     * Returns null if target directory already has an exact SHA-256 identical file (meaning source is duplicate),
     * or returns a collision-safe File path (appending _2, _3 if different content has same filename).
     */
    private fun resolveSafeDestination(srcFile: File, targetDir: File, desiredName: String): File? {
        val initial = File(targetDir, desiredName)
        if (!initial.exists()) return initial
        if (initial.absolutePath == srcFile.absolutePath) return initial

        val base = desiredName.substringBeforeLast('.', desiredName)
        val ext = desiredName.substringAfterLast('.', "")
        val dotExt = if (ext.isNotEmpty() && desiredName.contains('.')) ".$ext" else ""

        var srcSha: String? = null
        var candidate = initial
        var counter = 2

        while (candidate.exists()) {
            if (candidate.length() == srcFile.length()) {
                val sHash = srcSha ?: runCatching { HashAndSimilarityEngine.computeFullSha256(srcFile) }
                    .getOrNull()
                    .also { srcSha = it }
                val cHash = runCatching { HashAndSimilarityEngine.computeFullSha256(candidate) }.getOrNull()
                if (sHash != null && sHash == cHash) {
                    return null // Exact byte-identical copy already sits in target folder!
                }
            }
            candidate = File(targetDir, "${base}_$counter$dotExt")
            counter++
        }
        return candidate
    }

    private fun moveFileSafely(src: File, dst: File): Boolean {
        if (src.renameTo(dst)) return true
        return try {
            src.copyTo(dst, overwrite = false)
            if (dst.exists() && dst.length() == src.length()) {
                src.delete()
                true
            } else {
                dst.delete()
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun sweepEmptySubfolders(rootDir: File): Int {
        val targets = listOf(
            File(rootDir, "Download"),
            File(rootDir, "Pictures/WeiXin"),
            File(rootDir, "Tencent/QQfile_recv")
        )
        var removed = 0
        for (base in targets) {
            if (base.exists() && base.isDirectory) {
                removed += deleteEmptyChildrenOnly(base)
            }
        }
        return removed
    }

    private fun deleteEmptyChildrenOnly(parent: File): Int {
        val children = parent.listFiles() ?: return 0
        var count = 0
        for (c in children) {
            if (c.isDirectory && !c.name.startsWith(".")) {
                count += deleteEmptyChildrenOnly(c)
                val remaining = c.listFiles()
                if (remaining != null && remaining.isEmpty()) {
                    if (c.delete()) count++
                }
            }
        }
        return count
    }

    private fun refreshSystemMediaStore(paths: Collection<String>) {
        if (paths.isEmpty()) return
        runCatching {
            MediaScannerConnection.scanFile(
                context.applicationContext,
                paths.toTypedArray(),
                null,
                null
            )
        }
    }
}
