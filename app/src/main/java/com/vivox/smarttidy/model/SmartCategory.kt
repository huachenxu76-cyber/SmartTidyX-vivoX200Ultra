package com.vivox.smarttidy.model

enum class SmartCategory(
    val title: String,
    val shortLabel: String,
    val emoji: String,
    val isPhotoCategory: Boolean,
    val relativeTargetDir: String,
    val readablePrefix: String,
    val description: String,
    val colorHex: Long,
    val moveOutOfCamera: Boolean,
    val quickUploadPriority: Int
) {
    // ================= PHOTO PURPOSE CATEGORIES =================
    PHOTO_ID_CERT(
        title = "身份证件与卡证",
        shortLabel = "身份证件",
        emoji = "🪪",
        isPhotoCategory = true,
        relativeTargetDir = "Pictures/00_智理相册/01_身份证件",
        readablePrefix = "证件",
        description = "身份证、护照、驾照、行驶证、户口本、社保卡、银行卡、营业执照、毕业证书",
        colorHex = 0xFF4F46E5,
        moveOutOfCamera = true,
        quickUploadPriority = 1
    ),
    PHOTO_INVOICE_BILL(
        title = "发票票据与回单",
        shortLabel = "发票票据",
        emoji = "🧾",
        isPhotoCategory = true,
        relativeTargetDir = "Pictures/00_智理相册/02_发票票据",
        readablePrefix = "票据",
        description = "增值税电子发票、消费小票、转账支付凭证、银行电子回单、高铁机票行程单",
        colorHex = 0xFF0284C7,
        moveOutOfCamera = true,
        quickUploadPriority = 2
    ),
    PHOTO_QR_TICKET(
        title = "二维码与收款卡券",
        shortLabel = "二维码卡券",
        emoji = "🔳",
        isPhotoCategory = true,
        relativeTargetDir = "Pictures/00_智理相册/03_二维码与卡券",
        readablePrefix = "二维码",
        description = "微信/支付宝收款码、取件码、核销码、乘车码、电子门票与群二维码",
        colorHex = 0xFF059669,
        moveOutOfCamera = true,
        quickUploadPriority = 4
    ),
    PHOTO_DOC_NOTE(
        title = "纸质文稿与白板笔记",
        shortLabel = "文稿笔记",
        emoji = "📝",
        isPhotoCategory = true,
        relativeTargetDir = "Pictures/00_智理相册/04_文档与笔记",
        readablePrefix = "文稿",
        description = "拍摄的纸质合同、会议白板、PPT屏幕拍图、书页资料、体检报告与申请表",
        colorHex = 0xFFD97706,
        moveOutOfCamera = true,
        quickUploadPriority = 5
    ),
    PHOTO_SCREENSHOT(
        title = "精选截图与长截屏",
        shortLabel = "精选截图",
        emoji = "📱",
        isPhotoCategory = true,
        relativeTargetDir = "Pictures/00_智理相册/05_精选截图",
        readablePrefix = "截图",
        description = "系统截屏、OriginOS长截屏、聊天记录截图、订单与网页信息留存",
        colorHex = 0xFF7C3AED,
        moveOutOfCamera = true,
        quickUploadPriority = 6
    ),
    PHOTO_MEME_MISC(
        title = "表情包与网络杂图",
        shortLabel = "表情杂图",
        emoji = "😀",
        isPhotoCategory = true,
        relativeTargetDir = "Pictures/00_智理相册/06_表情与杂图",
        readablePrefix = "网图",
        description = "微信/QQ保存的表情包、小尺寸贴纸、头像与零散缓存网图",
        colorHex = 0xFFDB2777,
        moveOutOfCamera = false,
        quickUploadPriority = 12
    ),
    PHOTO_CAMERA_LIFE(
        title = "蔡司相机日常原片",
        shortLabel = "日常原片",
        emoji = "📸",
        isPhotoCategory = true,
        relativeTargetDir = "Pictures/00_智理相册/07_日常影像归档",
        readablePrefix = "影像",
        description = "人物、风景、美食、萌宠等生活照片（原机DCIM/Camera内自动原位保留，不破坏系统相机相册）",
        colorHex = 0xFF2563EB,
        moveOutOfCamera = false,
        quickUploadPriority = 8
    ),

    // ================= DOCUMENT & FILE PURPOSE CATEGORIES =================
    FILE_CERT_CONTRACT(
        title = "重要证件简历与合同",
        shortLabel = "合同简历PDF",
        emoji = "📑",
        isPhotoCategory = false,
        relativeTargetDir = "Documents/00_智理文件/01_证件简历与合同",
        readablePrefix = "重要文档",
        description = "个人简历、劳动/租房合同、协议书、电子发票PDF、证书扫描件、保单与证明",
        colorHex = 0xFF4338CA,
        moveOutOfCamera = false,
        quickUploadPriority = 3
    ),
    FILE_PDF_EBOOK(
        title = "PDF资料与电子书",
        shortLabel = "PDF资料",
        emoji = "📕",
        isPhotoCategory = false,
        relativeTargetDir = "Documents/00_智理文件/02_PDF与阅读资料",
        readablePrefix = "PDF",
        description = "行业报告、说明书、学术论文PDF、EPUB电子书与TXT文本资料",
        colorHex = 0xFFDC2626,
        moveOutOfCamera = false,
        quickUploadPriority = 7
    ),
    FILE_SHEET_DATA(
        title = "表格与财务数据",
        shortLabel = "Excel表格",
        emoji = "📊",
        isPhotoCategory = false,
        relativeTargetDir = "Documents/00_智理文件/03_表格与财务报表",
        readablePrefix = "表格",
        description = "Excel工作表 (.xlsx/.xls)、CSV对账单、统计报表与清单",
        colorHex = 0xFF16A34A,
        moveOutOfCamera = false,
        quickUploadPriority = 9
    ),
    FILE_WORD_SLIDE(
        title = "办公文档与演示PPT",
        shortLabel = "Word/PPT",
        emoji = "📘",
        isPhotoCategory = false,
        relativeTargetDir = "Documents/00_智理文件/04_办公文档与PPT",
        readablePrefix = "办公",
        description = "Word文稿 (.docx/.doc)、PPT汇报演示 (.pptx/.ppt)、Markdown与WPS文档",
        colorHex = 0xFF0284C7,
        moveOutOfCamera = false,
        quickUploadPriority = 10
    ),
    FILE_ARCHIVE(
        title = "压缩包归档",
        shortLabel = "压缩包",
        emoji = "🗜️",
        isPhotoCategory = false,
        relativeTargetDir = "Documents/00_智理文件/05_压缩包归档",
        readablePrefix = "压缩包",
        description = "ZIP、RAR、7Z、TAR打包文件统一归档",
        colorHex = 0xFFD97706,
        moveOutOfCamera = false,
        quickUploadPriority = 11
    ),
    FILE_APK(
        title = "应用安装包 APK",
        shortLabel = "安装包",
        emoji = "📦",
        isPhotoCategory = false,
        relativeTargetDir = "Documents/00_智理文件/06_安装包APK",
        readablePrefix = "安装包",
        description = "下载残留的 .apk/.xapk 安装包，可一键清理释放空间",
        colorHex = 0xFF65A30D,
        moveOutOfCamera = false,
        quickUploadPriority = 14
    ),
    FILE_MEDIA_LOOSE(
        title = "零散下载音视频",
        shortLabel = "零散影音",
        emoji = "🎬",
        isPhotoCategory = false,
        relativeTargetDir = "Documents/00_智理文件/07_微信与下载音视频",
        readablePrefix = "影音",
        description = "散落在微信/浏览器下载目录中的录音、音频与短视频文件",
        colorHex = 0xFF9333EA,
        moveOutOfCamera = false,
        quickUploadPriority = 13
    ),
    FILE_OTHER_MISC(
        title = "其他杂项附件",
        shortLabel = "其他杂项",
        emoji = "🗂️",
        isPhotoCategory = false,
        relativeTargetDir = "Documents/00_智理文件/08_其他杂项归档",
        readablePrefix = "附件",
        description = "未归入常规办公格式的各类零散下载文件，彻底告别根目录杂乱",
        colorHex = 0xFF64748B,
        moveOutOfCamera = false,
        quickUploadPriority = 15
    );

    companion object {
        fun fromNameOrDefault(name: String, isImage: Boolean): SmartCategory {
            return entries.firstOrNull { it.name == name }
                ?: if (isImage) PHOTO_CAMERA_LIFE else FILE_OTHER_MISC
        }

        val quickUploadOrdered: List<SmartCategory>
            get() = entries.sortedBy { it.quickUploadPriority }
    }
}
