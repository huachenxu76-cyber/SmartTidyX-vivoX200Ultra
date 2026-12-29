package com.vivox.smarttidy.engine

import android.os.Environment
import com.vivox.smarttidy.data.CachedFileEntity
import com.vivox.smarttidy.data.SmartTidyDao
import com.vivox.smarttidy.data.toCachedEntity
import com.vivox.smarttidy.data.toScannedItem
import com.vivox.smarttidy.model.ScanPhase
import com.vivox.smarttidy.model.ScanProgress
import com.vivox.smarttidy.model.ScannedItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class StorageScanner(
    private val dao: SmartTidyDao,
    private val aiClassifier: OfflineAiClassifier
) {

    companion object {
        private val SKIPPED_TOP_DIRS = setOf(
            "alarms",
            "notifications",
            "ringtones",
            "podcasts",
            "audiobooks"
        )

        private val TEMP_JUNK_EXTENSIONS = setOf(
            "tmp", "temp", "crdownload", "part", "bak", "log"
        )
    }

    data class FullScanOutput(
        val items: List<ScannedItem>,
        val tempJunkFiles: List<File>
    )

    suspend fun scanFullStorage(
        rootDir: File = Environment.getExternalStorageDirectory(),
        onProgress: (ScanProgress) -> Unit
    ): FullScanOutput = withContext(Dispatchers.IO) {
        onProgress(
            ScanProgress(
                phase = ScanPhase.ENUMERATING_FILES,
                message = "正在高速索引 vivo 存储目录与微信/下载杂项…"
            )
        )

        val discoveredFiles = mutableListOf<File>()
        val tempJunkFiles = mutableListOf<File>()
        collectUserFiles(rootDir, rootDir.absolutePath, discoveredFiles, tempJunkFiles)

        // Prioritize chaotic utility folders first (WeiXin, Screenshots, Download, Documents, Pictures) before large Camera archive
        val prioritizedFiles = discoveredFiles.sortedBy { priorityBucket(it.absolutePath) }
        val total = prioritizedFiles.size

        // Load existing Room SQLite cache for ultra-fast incremental skip
        val existingCache = dao.getAllCachedFiles().associateBy { it.path }
        val activePaths = prioritizedFiles.mapTo(HashSet(total * 2)) { it.absolutePath }
        val stalePaths = existingCache.keys.filter { it !in activePaths }
        if (stalePaths.isNotEmpty()) {
            stalePaths.chunked(400).forEach { dao.deleteCachedByPaths(it) }
        }

        // Pre-identify file sizes shared by 2+ files so only size-colliding files pay full SHA-256 cost!
        val sizeFrequency = HashMap<Long, Int>(total)
        for (f in prioritizedFiles) {
            val len = f.length()
            if (len > 0L) {
                sizeFrequency[len] = (sizeFrequency[len] ?: 0) + 1
            }
        }

        // For same-size candidates, compute fast 32KB head+tail fingerprint first
        onProgress(
            ScanProgress(
                phase = ScanPhase.HASHING_AND_DEDUP,
                totalCount = total,
                message = "正在进行双阶极速指纹比对，定位重复文件…"
            )
        )

        val fastFingerprintFreq = HashMap<String, Int>()
        val fileFastFp = HashMap<String, String>()
        for (f in prioritizedFiles) {
            currentCoroutineContext().ensureActive()
            val len = f.length()
            if ((sizeFrequency[len] ?: 0) >= 2) {
                val fp = runCatching { "${len}_${HashAndSimilarityEngine.computeFastFingerprint(f)}" }
                    .getOrDefault("")
                if (fp.isNotEmpty()) {
                    fileFastFp[f.absolutePath] = fp
                    fastFingerprintFreq[fp] = (fastFingerprintFreq[fp] ?: 0) + 1
                }
            }
        }

        val results = ArrayList<ScannedItem>(total)
        val pendingDbBatch = ArrayList<CachedFileEntity>(48)
        val seenExactHashes = HashSet<String>()
        var foundIdCardsCount = 0
        var foundDupBytes = 0L

        for ((index, file) in prioritizedFiles.withIndex()) {
            currentCoroutineContext().ensureActive()
            val path = file.absolutePath
            val len = file.length()
            val lastMod = file.lastModified()
            val ext = file.extension.lowercase(Locale.ROOT)
            val isImg = FileClassifier.isImageExtension(ext)

            val fastFp = fileFastFp[path]
            val needsFullSha = fastFp != null && (fastFingerprintFreq[fastFp] ?: 0) >= 2

            val cached = existingCache[path]
            val item: ScannedItem = if (
                cached != null &&
                cached.sizeBytes == len &&
                cached.lastModified == lastMod
            ) {
                val upgradedSha = if (needsFullSha && !cached.sha256.startsWith("SHA256:")) {
                    runCatching { "SHA256:${HashAndSimilarityEngine.computeFullSha256(file)}" }
                        .getOrDefault(cached.sha256)
                } else {
                    cached.sha256
                }
                val entity = if (upgradedSha != cached.sha256) {
                    cached.copy(sha256 = upgradedSha).also { pendingDbBatch.add(it) }
                } else {
                    cached
                }
                entity.toScannedItem()
            } else {
                val sha = if (needsFullSha) {
                    runCatching { "SHA256:${HashAndSimilarityEngine.computeFullSha256(file)}" }
                        .getOrDefault("")
                } else {
                    fastFp?.let { "FAST:$it" }.orEmpty()
                }

                val sourceHint = FileClassifier.detectSourceHint(path, file.name)

                val built = if (isImg) {
                    val (hasDHash, dHash) = HashAndSimilarityEngine.computeImageDHash(file)
                    val (w, h, aiRes) = aiClassifier.classifyPhoto(file)
                    ScannedItem(
                        path = path,
                        name = file.name,
                        extension = ext,
                        sizeBytes = len,
                        lastModified = lastMod,
                        isImage = true,
                        width = w,
                        height = h,
                        category = aiRes.category,
                        subTag = aiRes.subTag,
                        confidence = aiRes.confidence,
                        ocrSnippet = aiRes.cleanOcrSnippet,
                        sha256 = sha,
                        dHash = dHash,
                        hasDHash = hasDHash,
                        sourceHint = sourceHint
                    )
                } else {
                    val fileRes = FileClassifier.classifyNonImageFile(file.name, ext, path)
                    ScannedItem(
                        path = path,
                        name = file.name,
                        extension = ext,
                        sizeBytes = len,
                        lastModified = lastMod,
                        isImage = false,
                        width = 0,
                        height = 0,
                        category = fileRes.category,
                        subTag = fileRes.subTag,
                        confidence = fileRes.confidence,
                        ocrSnippet = "",
                        sha256 = sha,
                        dHash = 0L,
                        hasDHash = false,
                        sourceHint = sourceHint
                    )
                }
                pendingDbBatch.add(built.toCachedEntity())
                built
            }

            if (item.category.name == "PHOTO_ID_CERT" || item.category.name == "FILE_CERT_CONTRACT") {
                foundIdCardsCount++
            }
            if (item.sha256.startsWith("SHA256:")) {
                val key = "${item.sizeBytes}_${item.sha256}"
                if (!seenExactHashes.add(key)) {
                    foundDupBytes += item.sizeBytes
                }
            }

            results.add(item)

            if (pendingDbBatch.size >= 40) {
                dao.upsertCachedFiles(pendingDbBatch.toList())
                pendingDbBatch.clear()
            }

            if (index % 8 == 0 || index == total - 1) {
                onProgress(
                    ScanProgress(
                        phase = ScanPhase.OFFLINE_AI_CLASSIFYING,
                        processedCount = index + 1,
                        totalCount = total,
                        currentFileName = file.name,
                        foundIdCards = foundIdCardsCount,
                        foundExactDupBytes = foundDupBytes,
                        message = "离线 AI 识别归类中 (${index + 1}/$total) · ${file.name}"
                    )
                )
            }
        }

        if (pendingDbBatch.isNotEmpty()) {
            dao.upsertCachedFiles(pendingDbBatch)
        }

        onProgress(
            ScanProgress(
                phase = ScanPhase.COMPLETED,
                processedCount = total,
                totalCount = total,
                foundIdCards = foundIdCardsCount,
                foundExactDupBytes = foundDupBytes,
                message = "扫描完成 · 共索引 $total 个文件"
            )
        )

        FullScanOutput(items = results, tempJunkFiles = tempJunkFiles)
    }

    private fun collectUserFiles(
        dir: File,
        rootPath: String,
        outFiles: MutableList<File>,
        outTempJunk: MutableList<File>
    ) {
        val children = dir.listFiles() ?: return
        val now = System.currentTimeMillis()

        for (child in children) {
            val name = child.name
            // Skip hidden system/recycle/thumbnail directories (protects OriginOS .globalTrash / .thumbnails)
            if (name.startsWith(".")) continue

            if (child.isDirectory) {
                val rel = child.absolutePath.removePrefix(rootPath).trimStart('/').lowercase(Locale.ROOT)
                if (rel == "android/data" || rel == "android/obb") continue
                if (rel.startsWith("android/") && !rel.startsWith("android/media/com.tencent")) continue
                val topSeg = rel.substringBefore('/')
                if (topSeg in SKIPPED_TOP_DIRS) continue

                collectUserFiles(child, rootPath, outFiles, outTempJunk)
            } else if (child.isFile) {
                val ext = child.extension.lowercase(Locale.ROOT)
                val len = child.length()
                if (name == ".nomedia") continue

                val isStaleTemp = (len == 0L && (now - child.lastModified()) > 12 * 3600_000L) ||
                    (ext in TEMP_JUNK_EXTENSIONS && (now - child.lastModified()) > 12 * 3600_000L)
                if (isStaleTemp) {
                    outTempJunk.add(child)
                } else if (len > 0L) {
                    outFiles.add(child)
                }
            }
        }
    }

    private fun priorityBucket(path: String): Int {
        val p = path.lowercase(Locale.ROOT)
        return when {
            p.contains("/00_智理") -> 5
            p.contains("screenshots") || p.contains("截屏") -> 1
            p.contains("weixin") || p.contains("micromsg") || p.contains("qqfile_recv") -> 1
            p.contains("/download") || p.contains("/documents") -> 2
            p.contains("/pictures") -> 2
            p.contains("/dcim/camera") -> 4
            else -> 3
        }
    }
}
