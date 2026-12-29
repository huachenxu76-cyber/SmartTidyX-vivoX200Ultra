package com.vivox.smarttidy.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.vivox.smarttidy.model.ExactDuplicateGroup
import com.vivox.smarttidy.model.ScannedItem
import com.vivox.smarttidy.model.SimilarPhotoGroup
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.math.abs

object HashAndSimilarityEngine {

    private val COPY_SUFFIX_REGEX = Regex(""".*(\(\d+\)|_\d+|-\d+|_copy|副本)\.[A-Za-z0-9]+$""", RegexOption.IGNORE_CASE)
    private val GIBBERISH_NAME_REGEX = Regex(
        """^(mmexport\d+|wx_camera_\d+|img_\d+_\d+|pxl_\d+_\d+|mvimg_\d+|[0-9a-f]{24,}|\d{12,}).*""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Fast 32KB head+tail+size fingerprint used to pre-screen same-size files before full streaming SHA-256.
     */
    fun computeFastFingerprint(file: File): String {
        val len = file.length()
        if (len <= 0L) return "EMPTY_0"
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(len.toString().toByteArray())
        val chunkSize = 16 * 1024
        if (len <= chunkSize * 2) {
            FileInputStream(file).use { fis ->
                val buf = ByteArray(8192)
                var r: Int
                while (fis.read(buf).also { r = it } != -1) {
                    digest.update(buf, 0, r)
                }
            }
        } else {
            RandomAccessFile(file, "r").use { raf ->
                val buf = ByteArray(chunkSize)
                val headRead = raf.read(buf)
                if (headRead > 0) digest.update(buf, 0, headRead)
                raf.seek(len - chunkSize)
                val tailRead = raf.read(buf)
                if (tailRead > 0) digest.update(buf, 0, tailRead)
            }
        }
        return digest.digest().toHex()
    }

    /**
     * Full streaming SHA-256 digest guaranteeing 100% byte-for-byte certainty before auto-deleting exact duplicates.
     */
    fun computeFullSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buffer = ByteArray(64 * 1024)
            var read: Int
            while (fis.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    /**
     * Computes 64-bit Difference Perceptual Hash (dHash) from a 9x8 luminance matrix (row-major).
     * Pure calculation extracted so unit tests can verify perceptual hashing deterministically.
     */
    fun computeDHashFromLuminance9x8(luminance9x8: IntArray): Long {
        require(luminance9x8.size == 72) { "Expected 9x8 = 72 luminance pixels" }
        var hash = 0L
        var bitIndex = 0
        for (y in 0 until 8) {
            val rowOffset = y * 9
            for (x in 0 until 8) {
                if (luminance9x8[rowOffset + x] > luminance9x8[rowOffset + x + 1]) {
                    hash = hash or (1L shl bitIndex)
                }
                bitIndex++
            }
        }
        return hash
    }

    /**
     * Decodes a tiny downsampled bitmap for an image file and calculates its 64-bit dHash.
     */
    fun computeImageDHash(file: File): Pair<Boolean, Long> {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false to 0L

            var sample = 1
            val minSide = minOf(bounds.outWidth, bounds.outHeight)
            while (minSide / (sample * 2) >= 32) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return false to 0L
            val scaled = Bitmap.createScaledBitmap(decoded, 9, 8, true)
            if (scaled !== decoded) decoded.recycle()

            val pixels = IntArray(72)
            scaled.getPixels(pixels, 0, 9, 0, 0, 9, 8)
            scaled.recycle()

            val lum = IntArray(72) { idx ->
                val c = pixels[idx]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                (r * 299 + g * 587 + b * 114) / 1000
            }
            true to computeDHashFromLuminance9x8(lum)
        } catch (_: Throwable) {
            false to 0L
        }
    }

    fun hammingDistance(hashA: Long, hashB: Long): Int {
        return (hashA xor hashB).countOneBits()
    }

    /**
     * Groups 100% byte-identical files (same non-blank full SHA-256 and size > 0) and picks the best keeper.
     */
    fun findExactDuplicateGroups(items: List<ScannedItem>): List<ExactDuplicateGroup> {
        return items
            .filter { it.sizeBytes > 0L && it.sha256.startsWith("SHA256:") }
            .groupBy { "${it.sizeBytes}_${it.sha256}" }
            .values
            .filter { it.size > 1 }
            .map { group ->
                val sorted = group.sortedWith(
                    compareByDescending<ScannedItem> { scoreDuplicateKeeper(it) }
                        .thenBy { it.lastModified }
                        .thenBy { it.path.length }
                )
                ExactDuplicateGroup(
                    sha256 = sorted.first().sha256,
                    keeper = sorted.first(),
                    redundants = sorted.drop(1)
                )
            }
            .sortedByDescending { it.reclaimableBytes }
    }

    fun scoreDuplicateKeeper(item: ScannedItem): Int {
        var score = 0
        if (item.isAlreadyOrganized) score += 45
        if (item.isInsideSystemCamera) score += 35
        if (!COPY_SUFFIX_REGEX.matches(item.name)) score += 30
        if (!GIBBERISH_NAME_REGEX.matches(item.name)) score += 20
        if (!item.path.contains("/WeiXin/", ignoreCase = true) &&
            !item.path.contains("/cache/", ignoreCase = true)
        ) {
            score += 10
        }
        return score
    }

    /**
     * Clusters visually similar photos (burst shots, compressed resends, cropped duplicates)
     * excluding redundant copies already caught as exact byte duplicates.
     */
    fun findSimilarPhotoGroups(
        items: List<ScannedItem>,
        exactRedundantPaths: Set<String>,
        maxHammingDistance: Int = 6
    ): List<SimilarPhotoGroup> {
        val candidates = items.filter {
            it.isImage &&
                it.hasDHash &&
                it.width >= 200 &&
                it.height >= 200 &&
                it.path !in exactRedundantPaths
        }
        if (candidates.size < 2) return emptyList()

        val visited = BooleanArray(candidates.size)
        val groups = mutableListOf<SimilarPhotoGroup>()

        for (i in candidates.indices) {
            if (visited[i]) continue
            val seed = candidates[i]
            val cluster = mutableListOf(seed)
            visited[i] = true

            val seedRatio = seed.width.toFloat() / seed.height.toFloat().coerceAtLeast(1f)

            for (j in i + 1 until candidates.size) {
                if (visited[j]) continue
                val other = candidates[j]
                // Skip if exact same SHA-256 (handled by exact dedup)
                if (seed.sha256.isNotEmpty() && seed.sha256 == other.sha256 && seed.sizeBytes == other.sizeBytes) {
                    continue
                }
                val otherRatio = other.width.toFloat() / other.height.toFloat().coerceAtLeast(1f)
                val ratioDiff = abs(seedRatio - otherRatio) / maxOf(seedRatio, otherRatio)
                if (ratioDiff <= 0.12f && hammingDistance(seed.dHash, other.dHash) <= maxHammingDistance) {
                    visited[j] = true
                    cluster.add(other)
                }
            }

            if (cluster.size > 1) {
                // Keep highest resolution Zeiss original, then largest file size, then best keeper score
                val ordered = cluster.sortedWith(
                    compareByDescending<ScannedItem> { it.resolutionPixels }
                        .thenByDescending { it.sizeBytes }
                        .thenByDescending { scoreDuplicateKeeper(it) }
                )
                groups.add(
                    SimilarPhotoGroup(
                        groupId = "sim_${ordered.first().path.hashCode()}_${ordered.size}",
                        keeper = ordered.first(),
                        candidates = ordered.drop(1)
                    )
                )
            }
        }
        return groups.sortedByDescending { grp -> grp.candidates.sumOf { it.sizeBytes } }
    }

    private fun ByteArray.toHex(): String {
        val chars = CharArray(size * 2)
        val hexDigits = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            chars[i * 2] = hexDigits[v ushr 4]
            chars[i * 2 + 1] = hexDigits[v and 0x0F]
        }
        return String(chars)
    }
}
