package com.vivox.smarttidy.engine

import com.vivox.smarttidy.model.SmartCategory
import java.util.Locale

data class FileClassificationResult(
    val category: SmartCategory,
    val subTag: String,
    val confidence: Float
)

object FileClassifier {

    val IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "gif", "dng"
    )

    private val IMPORTANT_CERT_CONTRACT_KEYWORDS = listOf(
        "身份证", "户口", "护照", "驾照", "驾驶证", "行驶证", "社保", "医保",
        "简历", "resume", "cv", "合同", "协议", "租房", "劳动合同", "保密",
        "发票", "电子发票", "报销", "税", "完税", "回单", "行程单", "账单",
        "营业执照", "房产", "不动产", "保单", "保险", "证书", "证明", "资格证",
        "毕业", "学位", "录取", "成绩单", "offer", "公证", "授权书", "委托书"
    )

    private val PDF_EBOOK_EXTS = setOf("pdf", "epub", "mobi", "azw3", "txt", "chm", "djvu")
    private val SHEET_EXTS = setOf("xlsx", "xls", "csv", "ods", "numbers", "tsv")
    private val WORD_SLIDE_EXTS = setOf("docx", "doc", "pptx", "ppt", "wps", "rtf", "md", "odt", "odp", "key")
    private val ARCHIVE_EXTS = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz")
    private val APK_EXTS = setOf("apk", "apks", "xapk")
    private val MEDIA_EXTS = setOf(
        "mp4", "mkv", "mov", "avi", "flv", "webm", "3gp",
        "mp3", "m4a", "flac", "wav", "aac", "ogg", "amr", "opus"
    )

    private val MESSY_FILENAME_REGEX = Regex(
        """^(mmexport\d+|wx_camera_\d+|micro_msg_\d+|qq_pic_merged_\d+|img_\d{8}_\d{6}|dsc_\d+|screenshot_\d{4}[-_]\d{2}.*|[0-9a-f]{16,}|\d{10,}|temp_\d+|image\d+)$""",
        RegexOption.IGNORE_CASE
    )

    fun isImageExtension(ext: String): Boolean {
        return ext.lowercase(Locale.ROOT) in IMAGE_EXTENSIONS
    }

    fun classifyNonImageFile(fileName: String, extension: String, fullPath: String): FileClassificationResult {
        val ext = extension.lowercase(Locale.ROOT)
        val lowerName = fileName.lowercase(Locale.ROOT)

        // 1. High-priority semantic check: contracts, resumes, certificates, PDF invoices!
        val matchedKeyword = IMPORTANT_CERT_CONTRACT_KEYWORDS.firstOrNull { kw ->
            lowerName.contains(kw)
        }
        if (matchedKeyword != null && ext !in APK_EXTS) {
            val tag = when {
                lowerName.contains("简历") || lowerName.contains("resume") || lowerName.contains("cv") -> "个人简历"
                lowerName.contains("合同") || lowerName.contains("协议") -> "合同协议"
                lowerName.contains("发票") || lowerName.contains("报销") || lowerName.contains("行程单") -> "电子发票/报销单"
                lowerName.contains("身份证") || lowerName.contains("护照") || lowerName.contains("户口") -> "身份户籍资料"
                lowerName.contains("证书") || lowerName.contains("证明") || lowerName.contains("毕业") -> "证书与证明"
                else -> "重要证件资料"
            }
            return FileClassificationResult(SmartCategory.FILE_CERT_CONTRACT, tag, 0.96f)
        }

        // 2. Extension-based structured routing
        return when (ext) {
            in APK_EXTS -> FileClassificationResult(SmartCategory.FILE_APK, "Android安装包", 0.99f)
            in SHEET_EXTS -> FileClassificationResult(
                SmartCategory.FILE_SHEET_DATA,
                if (ext == "csv") "CSV数据表" else "Excel表格",
                0.95f
            )
            in WORD_SLIDE_EXTS -> {
                val tag = when (ext) {
                    "pptx", "ppt", "odp", "key" -> "PPT演示文稿"
                    "md" -> "Markdown笔记"
                    else -> "Word办公文档"
                }
                FileClassificationResult(SmartCategory.FILE_WORD_SLIDE, tag, 0.95f)
            }
            in PDF_EBOOK_EXTS -> {
                val tag = when (ext) {
                    "pdf" -> "PDF文档"
                    "txt" -> "TXT文本"
                    else -> "电子书资料"
                }
                FileClassificationResult(SmartCategory.FILE_PDF_EBOOK, tag, 0.93f)
            }
            in ARCHIVE_EXTS -> FileClassificationResult(
                SmartCategory.FILE_ARCHIVE,
                "${ext.uppercase(Locale.ROOT)}压缩包",
                0.98f
            )
            in MEDIA_EXTS -> {
                val isAudio = ext in setOf("mp3", "m4a", "flac", "wav", "aac", "ogg", "amr", "opus")
                val src = detectSourceHint(fullPath, fileName)
                FileClassificationResult(
                    SmartCategory.FILE_MEDIA_LOOSE,
                    if (isAudio) "${src}音频" else "${src}视频",
                    0.90f
                )
            }
            else -> FileClassificationResult(SmartCategory.FILE_OTHER_MISC, "杂项文件", 0.75f)
        }
    }

    fun detectSourceHint(path: String, name: String): String {
        val p = path.lowercase(Locale.ROOT)
        val n = name.lowercase(Locale.ROOT)
        return when {
            p.contains("weixin") || p.contains("micromsg") || n.startsWith("mmexport") || n.startsWith("wx_camera") -> "微信"
            p.contains("qqfile_recv") || p.contains("tencent/qq") || n.startsWith("qq_") -> "QQ"
            p.contains("screenshots") || p.contains("截屏") || n.startsWith("screenshot") -> "系统截屏"
            p.contains("/dcim/camera") -> "vivo相机"
            p.contains("bluetooth") -> "蓝牙传输"
            p.contains("/download") -> "下载目录"
            else -> "本机存储"
        }
    }

    /**
     * Checks whether a filename is an unreadable machine-generated hash/timestamp name
     * (like mmexport1735412891.jpg) so we can prepend its detected purpose (e.g. 居民身份证_mmexport1735412891.jpg)
     * making it effortless to spot in any browser/app upload file picker!
     */
    fun isMessyGeneratedFilename(fileName: String): Boolean {
        val base = fileName.substringBeforeLast('.')
        if (base.isBlank()) return false
        // Already prefixed with Chinese semantic tag
        if (base.take(6).any { it.code in 0x4E00..0x9FFF } && base.contains("_")) {
            return false
        }
        return MESSY_FILENAME_REGEX.matches(base)
    }

    fun buildReadableTargetName(
        originalName: String,
        category: SmartCategory,
        subTag: String,
        enableSmartPrefix: Boolean
    ): String {
        if (!enableSmartPrefix || !isMessyGeneratedFilename(originalName)) {
            return originalName
        }
        // Only add semantic prefixes to high-value utility categories so everyday IMG_ camera shots keep classic names
        val shouldPrefix = category in setOf(
            SmartCategory.PHOTO_ID_CERT,
            SmartCategory.PHOTO_INVOICE_BILL,
            SmartCategory.PHOTO_QR_TICKET,
            SmartCategory.PHOTO_DOC_NOTE,
            SmartCategory.FILE_CERT_CONTRACT
        )
        if (!shouldPrefix) return originalName

        val cleanTag = subTag
            .replace("/", "-")
            .replace(" ", "")
            .take(8)
            .ifBlank { category.readablePrefix }

        return if (originalName.startsWith("${cleanTag}_")) {
            originalName
        } else {
            "${cleanTag}_$originalName"
        }
    }
}
