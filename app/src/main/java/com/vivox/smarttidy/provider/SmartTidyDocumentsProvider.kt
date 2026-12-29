package com.vivox.smarttidy.provider

import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Point
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import com.vivox.smarttidy.R
import com.vivox.smarttidy.data.SmartTidyDatabase
import com.vivox.smarttidy.model.SmartCategory
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale

/**
 * Integrates "智理 X · 智能分类库" directly into Android's native system File Picker (DocumentsUI)!
 * When uploading files/photos to any browser, AI chat, or app on vivo X200 Ultra, the user can
 * tap "智理 X · 智能分类库" in the sidebar to browse 01_身份证件, 02_发票票据, 01_证件简历与合同,
 * or even search text inside images via offline OCR!
 */
class SmartTidyDocumentsProvider : DocumentsProvider() {

    companion object {
        private const val ROOT_ID = "smart_tidy_x_root"
        private const val DOC_ID_ROOT = "root"
        private const val CAT_PREFIX = "category:"
        private const val FILE_PREFIX = "file:"

        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            Root.COLUMN_ROOT_ID,
            Root.COLUMN_FLAGS,
            Root.COLUMN_ICON,
            Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY,
            Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_MIME_TYPES
        )

        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
            Document.COLUMN_SIZE
        )
    }

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        val ctx = context ?: return result
        result.newRow().apply {
            add(Root.COLUMN_ROOT_ID, ROOT_ID)
            add(
                Root.COLUMN_FLAGS,
                Root.FLAG_LOCAL_ONLY or Root.FLAG_SUPPORTS_SEARCH or Root.FLAG_SUPPORTS_IS_CHILD
            )
            add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            add(Root.COLUMN_TITLE, ctx.getString(R.string.provider_root_title))
            add(Root.COLUMN_SUMMARY, ctx.getString(R.string.provider_root_summary))
            add(Root.COLUMN_DOCUMENT_ID, DOC_ID_ROOT)
            add(Root.COLUMN_MIME_TYPES, "*/*")
        }
        return result
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        when {
            documentId == DOC_ID_ROOT -> {
                result.newRow().apply {
                    add(Document.COLUMN_DOCUMENT_ID, DOC_ID_ROOT)
                    add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
                    add(Document.COLUMN_DISPLAY_NAME, "智理 X · 智能分类库")
                    add(Document.COLUMN_LAST_MODIFIED, System.currentTimeMillis())
                    add(Document.COLUMN_FLAGS, 0)
                    add(Document.COLUMN_SIZE, 0L)
                }
            }
            documentId.startsWith(CAT_PREFIX) -> {
                val catName = documentId.removePrefix(CAT_PREFIX)
                val cat = SmartCategory.entries.firstOrNull { it.name == catName }
                if (cat != null) {
                    includeCategoryFolder(result, cat)
                }
            }
            documentId.startsWith(FILE_PREFIX) -> {
                val file = File(documentId.removePrefix(FILE_PREFIX))
                if (file.exists()) {
                    includeRealFile(result, file, subtitlePrefix = null)
                }
            }
        }
        return result
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val ctx = context ?: return result
        val db = SmartTidyDatabase.getInstance(ctx).dao()

        if (parentDocumentId == DOC_ID_ROOT) {
            for (cat in SmartCategory.quickUploadOrdered) {
                includeCategoryFolder(result, cat)
            }
            return result
        }

        if (parentDocumentId.startsWith(CAT_PREFIX)) {
            val catName = parentDocumentId.removePrefix(CAT_PREFIX)
            val cat = SmartCategory.entries.firstOrNull { it.name == catName } ?: return result

            val addedPaths = HashSet<String>()

            // 1. Include all AI-indexed items from Room SQLite DB (even before moving!)
            val indexed = runBlocking { db.getFilesByCategory(cat.name) }
            for (entity in indexed) {
                val f = File(entity.path)
                if (f.exists() && f.isFile && addedPaths.add(f.absolutePath)) {
                    includeRealFile(result, f, subtitlePrefix = entity.subTag)
                }
            }

            // 2. Also include any files directly inside the physical organized directory
            val targetDir = File(Environment.getExternalStorageDirectory(), cat.relativeTargetDir)
            targetDir.listFiles()
                ?.filter { it.isFile && !it.name.startsWith(".") }
                ?.sortedByDescending { it.lastModified() }
                ?.forEach { f ->
                    if (addedPaths.add(f.absolutePath)) {
                        includeRealFile(result, f, subtitlePrefix = cat.shortLabel)
                    }
                }
        }
        return result
    }

    override fun querySearchDocuments(
        rootId: String,
        query: String,
        projection: Array<out String>?
    ): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val ctx = context ?: return result
        if (query.isBlank()) return result

        val matches = runBlocking {
            SmartTidyDatabase.getInstance(ctx).dao().searchByKeywordOrOcr(query.trim())
        }
        for (entity in matches) {
            val f = File(entity.path)
            if (f.exists() && f.isFile) {
                includeRealFile(result, f, subtitlePrefix = entity.subTag)
            }
        }
        return result
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        if (parentDocumentId == DOC_ID_ROOT) {
            return documentId.startsWith(CAT_PREFIX) || documentId.startsWith(FILE_PREFIX)
        }
        return documentId.startsWith(FILE_PREFIX)
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        if (!documentId.startsWith(FILE_PREFIX)) {
            throw FileNotFoundException("Invalid file documentId: $documentId")
        }
        val file = File(documentId.removePrefix(FILE_PREFIX))
        if (!file.exists()) throw FileNotFoundException("File not found: ${file.absolutePath}")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    override fun openDocumentThumbnail(
        documentId: String,
        sizeHint: Point?,
        signal: CancellationSignal?
    ): AssetFileDescriptor {
        val pfd = openDocument(documentId, "r", signal)
        return AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    private fun includeCategoryFolder(cursor: MatrixCursor, cat: SmartCategory) {
        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, "$CAT_PREFIX${cat.name}")
            add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
            add(Document.COLUMN_DISPLAY_NAME, "${cat.emoji} ${cat.title}")
            add(Document.COLUMN_LAST_MODIFIED, System.currentTimeMillis())
            add(Document.COLUMN_FLAGS, 0)
            add(Document.COLUMN_SIZE, 0L)
        }
    }

    private fun includeRealFile(cursor: MatrixCursor, file: File, subtitlePrefix: String?) {
        val mime = resolveMimeType(file)
        val isImg = mime.startsWith("image/")
        val displayName = if (!subtitlePrefix.isNullOrBlank() && !file.name.contains(subtitlePrefix)) {
            "[$subtitlePrefix] ${file.name}"
        } else {
            file.name
        }
        val flags = if (isImg) Document.FLAG_SUPPORTS_THUMBNAIL else 0
        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, "$FILE_PREFIX${file.absolutePath}")
            add(Document.COLUMN_MIME_TYPE, mime)
            add(Document.COLUMN_DISPLAY_NAME, displayName)
            add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
            add(Document.COLUMN_FLAGS, flags)
            add(Document.COLUMN_SIZE, file.length())
        }
    }

    private fun resolveMimeType(file: File): String {
        val ext = file.extension.lowercase(Locale.ROOT)
        if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
        }
        return "application/octet-stream"
    }
}
