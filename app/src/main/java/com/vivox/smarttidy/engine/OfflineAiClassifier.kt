package com.vivox.smarttidy.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.vivox.smarttidy.model.SmartCategory
import kotlinx.coroutines.tasks.await
import java.io.File
import java.util.Locale

data class PhotoSignals(
    val fileName: String,
    val fullPath: String,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val extension: String,
    val hasCameraExif: Boolean,
    val ocrText: String,
    val ocrLineCount: Int,
    val qrCodeCount: Int,
    val maxQrAreaRatio: Float,
    val qrRawValues: List<String>,
    val imageLabels: Map<String, Float>
)

data class PhotoAiClassification(
    val category: SmartCategory,
    val subTag: String,
    val confidence: Float,
    val cleanOcrSnippet: String
)

/**
 * 100% On-Device Offline Multi-Modal AI Classifier tailored for vivo X200 Ultra (OriginOS 5).
 * Combines 3 bundled neural/vision engines (zero Google Play Services or Internet required):
 *  1. Bundled Chinese + Latin OCR (com.google.mlkit:text-recognition-chinese)
 *  2. Bundled QR / Barcode Detector (com.google.mlkit:barcode-scanning)
 *  3. Bundled 400-class Visual Scene Classifier (com.google.mlkit:image-labeling)
 *  4. EXIF + Resolution + Domain Regex Fusion Engine
 */
class OfflineAiClassifier {

    private val chineseTextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    private val barcodeScanner by lazy {
        val opts = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_QR_CODE,
                Barcode.FORMAT_AZTEC,
                Barcode.FORMAT_DATA_MATRIX,
                Barcode.FORMAT_PDF417,
                Barcode.FORMAT_CODE_128
            )
            .build()
        BarcodeScanning.getClient(opts)
    }

    private val imageLabeler by lazy {
        ImageLabeling.getClient(
            ImageLabelerOptions.Builder()
                .setConfidenceThreshold(0.55f)
                .build()
        )
    }

    suspend fun classifyPhoto(file: File): Triple<Int, Int, PhotoAiClassification> {
        val path = file.absolutePath
        val ext = file.extension.lowercase(Locale.ROOT)

        // Read EXIF & image bounds without allocating full 50MP/200MP Zeiss bitmap in RAM
        var hasCameraExif = false
        var exifRotationDegrees = 0
        try {
            val exif = ExifInterface(path)
            val make = exif.getAttribute(ExifInterface.TAG_MAKE)
            val model = exif.getAttribute(ExifInterface.TAG_MODEL)
            hasCameraExif = !make.isNullOrBlank() || !model.isNullOrBlank()
            exifRotationDegrees = when (
                exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            ) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (_: Throwable) {
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val rawW = bounds.outWidth.coerceAtLeast(0)
        val rawH = bounds.outHeight.coerceAtLeast(0)
        val orientedW = if (exifRotationDegrees == 90 || exifRotationDegrees == 270) rawH else rawW
        val orientedH = if (exifRotationDegrees == 90 || exifRotationDegrees == 270) rawW else rawH

        if (rawW <= 0 || rawH <= 0) {
            return Triple(
                0,
                0,
                PhotoAiClassification(SmartCategory.PHOTO_MEME_MISC, "损坏或未知图片", 0.5f, "")
            )
        }

        // Fast short-circuit for tiny GIF/sticker emojis (< 320x320 & < 120KB)
        if (ext == "gif" || (orientedW <= 320 && orientedH <= 320 && file.length() < 120_000L)) {
            return Triple(
                orientedW,
                orientedH,
                PhotoAiClassification(SmartCategory.PHOTO_MEME_MISC, "表情贴纸", 0.94f, "")
            )
        }

        // Downsample to max 1280px longest edge and apply EXIF rotation so sideways ID cards OCR cleanly!
        val bitmap = decodeDownsampledUprightBitmap(path, rawW, rawH, exifRotationDegrees, maxEdge = 1280)
            ?: return Triple(
                orientedW,
                orientedH,
                PhotoAiClassification(SmartCategory.PHOTO_CAMERA_LIFE, "图片", 0.5f, "")
            )

        return try {
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val bmpArea = (bitmap.width * bitmap.height).toFloat().coerceAtLeast(1f)

            val ocrResult = runCatching { chineseTextRecognizer.process(inputImage).await() }.getOrNull()
            val barcodes = runCatching { barcodeScanner.process(inputImage).await() }.getOrDefault(emptyList())
            val labels = runCatching { imageLabeler.process(inputImage).await() }.getOrDefault(emptyList())

            val ocrText = ocrResult?.text?.trim().orEmpty()
            val lineCount = ocrResult?.textBlocks?.sumOf { it.lines.size } ?: 0

            val qrBarcodes = barcodes.filter {
                it.format == Barcode.FORMAT_QR_CODE ||
                    it.format == Barcode.FORMAT_AZTEC ||
                    it.format == Barcode.FORMAT_DATA_MATRIX
            }
            val maxQrAreaRatio = barcodes.maxOfOrNull { bc ->
                val box = bc.boundingBox
                if (box != null) (box.width() * box.height()).toFloat() / bmpArea else 0.05f
            } ?: 0f

            val signals = PhotoSignals(
                fileName = file.name,
                fullPath = path,
                width = orientedW,
                height = orientedH,
                sizeBytes = file.length(),
                extension = ext,
                hasCameraExif = hasCameraExif,
                ocrText = ocrText,
                ocrLineCount = lineCount,
                qrCodeCount = qrBarcodes.size.coerceAtLeast(if (barcodes.isNotEmpty()) 1 else 0),
                maxQrAreaRatio = maxQrAreaRatio,
                qrRawValues = barcodes.mapNotNull { it.rawValue },
                imageLabels = labels.associate { it.text.lowercase(Locale.ROOT) to it.confidence }
            )

            Triple(orientedW, orientedH, evaluatePhotoSignals(signals))
        } finally {
            bitmap.recycle()
        }
    }

    fun close() {
        runCatching { chineseTextRecognizer.close() }
        runCatching { barcodeScanner.close() }
        runCatching { imageLabeler.close() }
    }

    private fun decodeDownsampledUprightBitmap(
        path: String,
        rawW: Int,
        rawH: Int,
        rotationDegrees: Int,
        maxEdge: Int
    ): Bitmap? {
        return try {
            var sample = 1
            val longest = maxOf(rawW, rawH)
            while (longest / (sample * 2) >= maxEdge) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = BitmapFactory.decodeFile(path, opts) ?: return null
            if (rotationDegrees == 0) return raw
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (rotated !== raw) raw.recycle()
            rotated
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        // 18-digit Chinese Resident ID number pattern (century 19xx or 20xx, valid month/day + check char)
        private val CN_ID_18_REGEX = Regex(
            """(?<!\d)[1-9]\d{5}(19|20)\d{2}(0[1-9]|1[0-2])([0-2][1-9]|10|20|30|31)\d{3}[0-9Xx](?!\d)"""
        )

        // 16-19 digit Bank Card pattern (allowing spaces between 4-digit groups, starting with common BIN prefixes 62/4/5/3)
        private val BANK_CARD_REGEX = Regex(
            """(?<!\d)(62|4\d|5[1-5])\d{2}[\s-]?\d{4}[\s-]?\d{4}[\s-]?\d{4,7}(?!\d)"""
        )

        // Unified Social Credit Code (18 chars on business licenses)
        private val SOCIAL_CREDIT_REGEX = Regex("""(?<![A-Z0-9])9[1-3][0-9A-HJ-NPQRTUWXY]{16}(?![A-Z0-9])""")

        // Currency amount regex for receipts/invoices
        private val CURRENCY_AMOUNT_REGEX = Regex("""([¥￥]\s*\d+(\.\d{1,2})?|\d+\.\d{2}\s*元)""")

        /**
         * Pure deterministic multi-signal classifier so both live Android inference and JUnit tests
         * share the exact same classification logic.
         */
        fun evaluatePhotoSignals(s: PhotoSignals): PhotoAiClassification {
            val normalizedText = s.ocrText.replace("\r", " ")
            val compactText = normalizedText.replace(" ", "")
            val lowerText = compactText.lowercase(Locale.ROOT)
            val lowerName = s.fileName.lowercase(Locale.ROOT)
            val lowerPath = s.fullPath.lowercase(Locale.ROOT)
            val snippet = normalizedText.replace(Regex("\\s+"), " ").trim().take(600)

            // ==================== 1. ID CARDS, CERTIFICATES & BANK CARDS ====================
            val idEval = scoreIdAndCertificate(compactText, lowerText, lowerName)
            if (idEval != null) {
                return PhotoAiClassification(
                    category = SmartCategory.PHOTO_ID_CERT,
                    subTag = idEval.first,
                    confidence = idEval.second,
                    cleanOcrSnippet = snippet
                )
            }

            // ==================== 2. INVOICES, RECEIPTS & PAYMENT VOUCHERS ====================
            val invoiceEval = scoreInvoiceAndBill(compactText, lowerText, lowerName)
            if (invoiceEval != null) {
                return PhotoAiClassification(
                    category = SmartCategory.PHOTO_INVOICE_BILL,
                    subTag = invoiceEval.first,
                    confidence = invoiceEval.second,
                    cleanOcrSnippet = snippet
                )
            }

            // ==================== 3. QR CODES, PAYMENT CODES & VOUCHERS ====================
            val hasPaymentQrKeywords = listOf(
                "推荐使用微信支付", "微信收款", "支付宝", "扫一扫", "收款码", "付款码",
                "乘车码", "取件码", "核销码", "凭此码", "二维码", "群聊二维码", "该二维码7天内"
            ).any { compactText.contains(it) }

            if ((s.qrCodeCount > 0 && (s.maxQrAreaRatio >= 0.03f || hasPaymentQrKeywords)) ||
                (hasPaymentQrKeywords && compactText.length < 180)
            ) {
                val qrSubTag = when {
                    compactText.contains("收款") || compactText.contains("微信支付") || compactText.contains("支付宝") -> "收款支付码"
                    compactText.contains("取件") || compactText.contains("核销") || compactText.contains("乘车") -> "取件/核销码"
                    compactText.contains("群") -> "群二维码"
                    else -> "二维码卡券"
                }
                return PhotoAiClassification(
                    category = SmartCategory.PHOTO_QR_TICKET,
                    subTag = qrSubTag,
                    confidence = 0.94f,
                    cleanOcrSnippet = snippet.ifBlank { s.qrRawValues.firstOrNull().orEmpty().take(120) }
                )
            }

            // Detect screenshot geometry & metadata early so we distinguish paper document photos vs phone UI screenshots
            val isLikelyScreenshot = detectScreenshotCharacteristics(s, lowerPath, lowerName)

            // ==================== 4. PAPER DOCUMENTS, CONTRACTS & WHITEBOARD NOTES ====================
            val docKeywords = listOf(
                "合同", "协议书", "甲方", "乙方", "申请表", "通知书", "证明", "说明书",
                "体检报告", "诊断", "病历", "处方", "成绩单", "会议纪要"
            )
            val hasDocLabels = s.imageLabels.any { (k, conf) ->
                conf >= 0.62f && k in setOf("paper", "document", "handwriting", "whiteboard", "book", "newspaper", "menu")
            }
            val matchedDocKw = docKeywords.firstOrNull { compactText.contains(it) }

            if (!isLikelyScreenshot && (matchedDocKw != null || hasDocLabels || (compactText.length >= 75 && s.ocrLineCount >= 6))) {
                val docTag = when {
                    compactText.contains("合同") || compactText.contains("协议") || compactText.contains("甲方") -> "合同协议拍图"
                    compactText.contains("体检") || compactText.contains("病历") || compactText.contains("诊断") -> "医疗报告单"
                    s.imageLabels.containsKey("whiteboard") || s.imageLabels.containsKey("presentation") -> "白板/PPT拍屏"
                    s.imageLabels.containsKey("handwriting") -> "手写笔记"
                    else -> "纸质文稿资料"
                }
                return PhotoAiClassification(
                    category = SmartCategory.PHOTO_DOC_NOTE,
                    subTag = docTag,
                    confidence = 0.88f,
                    cleanOcrSnippet = snippet
                )
            }

            // ==================== 5. SCREENSHOTS & LONG SCROLL CAPTURES ====================
            if (isLikelyScreenshot) {
                val ratio = if (s.width > 0) s.height.toFloat() / s.width.toFloat() else 1f
                val screenTag = when {
                    ratio >= 2.45f -> "OriginOS长截屏"
                    compactText.contains("订单") || compactText.contains("快递") || compactText.contains("物流") -> "订单物流截图"
                    matchedDocKw != null || compactText.length >= 160 -> "文字资料截图"
                    else -> "应用截屏"
                }
                return PhotoAiClassification(
                    category = SmartCategory.PHOTO_SCREENSHOT,
                    subTag = screenTag,
                    confidence = 0.92f,
                    cleanOcrSnippet = snippet
                )
            }

            // ==================== 6. MEMES, STICKERS & SMALL WEB IMAGES ====================
            val maxSide = maxOf(s.width, s.height)
            val minSide = minOf(s.width, s.height)
            val isFromSocialSave = lowerPath.contains("weixin") || lowerPath.contains("qq") || lowerName.startsWith("mmexport")
            if (!s.hasCameraExif && (
                    (maxSide <= 680 && s.sizeBytes <= 220_000L) ||
                        (isFromSocialSave && minSide <= 540 && compactText.length in 1..16 && s.ocrLineCount <= 2)
                    )
            ) {
                return PhotoAiClassification(
                    category = SmartCategory.PHOTO_MEME_MISC,
                    subTag = if (compactText.isNotEmpty()) "文字表情包" else "网络杂图",
                    confidence = 0.85f,
                    cleanOcrSnippet = snippet
                )
            }

            // ==================== 7. ZEISS CAMERA DAILY LIFE PHOTOS (WITH SCENE SUB-TAGS!) ====================
            val sceneTag = inferLifeSceneTag(s.imageLabels)
            return PhotoAiClassification(
                category = SmartCategory.PHOTO_CAMERA_LIFE,
                subTag = sceneTag,
                confidence = 0.86f,
                cleanOcrSnippet = snippet
            )
        }

        private fun scoreIdAndCertificate(
            compactText: String,
            lowerText: String,
            lowerName: String
        ): Pair<String, Float>? {
            // 1) Resident ID Card (Front or Back)
            val hasCnId18 = CN_ID_18_REGEX.containsMatchIn(compactText)
            val idFrontFields = listOf("公民身份号码", "出生", "住址", "民族", "姓名", "性别").count { compactText.contains(it) }
            val idBackFields = listOf("居民身份证", "中华人民共和国", "签发机关", "有效期限").count { compactText.contains(it) }

            if ((compactText.contains("公民身份号码") && hasCnId18) ||
                (hasCnId18 && idFrontFields >= 2) ||
                (idFrontFields >= 4) ||
                (idBackFields >= 3) ||
                lowerName.contains("身份证")
            ) {
                val side = if (idBackFields >= 3 && !hasCnId18) "居民身份证(国徽面)" else "居民身份证"
                return side to 0.98f
            }

            // 2) Passport & Hong Kong / Macau / Taiwan Travel Permits
            if (compactText.contains("中华人民共和国护照") ||
                (lowerText.contains("passport") && (lowerText.contains("republicofchina") || compactText.contains("护照") || compactText.contains("签发"))) ||
                compactText.contains("往来港澳通行证") ||
                compactText.contains("往来台湾通行证")
            ) {
                return "护照/通行证" to 0.97f
            }

            // 3) Driver's License & Vehicle License
            if (compactText.contains("机动车驾驶证") ||
                (compactText.contains("准驾车型") && compactText.contains("初次领证日期"))
            ) {
                return "机动车驾驶证" to 0.97f
            }
            if (compactText.contains("机动车行驶证") ||
                (compactText.contains("车辆类型") && compactText.contains("品牌型号") && compactText.contains("发动机号码"))
            ) {
                return "机动车行驶证" to 0.97f
            }

            // 4) Household Register, Social Security, Marriage, Property, Business License, Diplomas
            if (compactText.contains("居民户口簿") || (compactText.contains("户主或与户主关系") && compactText.contains("籍贯"))) {
                return "居民户口簿" to 0.96f
            }
            if (compactText.contains("社会保障卡") || (compactText.contains("社会保障号码") && compactText.contains("社保"))) {
                return "社保医保卡" to 0.96f
            }
            if (compactText.contains("营业执照") || (compactText.contains("统一社会信用代码") && SOCIAL_CREDIT_REGEX.containsMatchIn(compactText))) {
                return "营业执照" to 0.97f
            }
            if (compactText.contains("不动产权证书") || compactText.contains("房屋所有权证")) {
                return "房产不动产证" to 0.96f
            }
            if (compactText.contains("毕业证书") || compactText.contains("学位证书") ||
                compactText.contains("学生证") || compactText.contains("职业资格证书") || compactText.contains("结婚证")
            ) {
                return "学历/资格证书" to 0.94f
            }

            // 5) Bank Cards
            val bankNames = listOf(
                "工商银行", "建设银行", "农业银行", "中国银行", "招商银行", "交通银行",
                "邮储银行", "邮政储蓄", "中信银行", "浦发银行", "兴业银行", "平安银行", "光大银行", "民生银行"
            )
            val hasBankBrand = bankNames.any { compactText.contains(it) } ||
                lowerText.contains("unionpay") || compactText.contains("银联") ||
                lowerText.contains("mastercard") || lowerText.contains("validdate") || lowerText.contains("validthru")
            if (BANK_CARD_REGEX.containsMatchIn(compactText) && hasBankBrand) {
                return "银行卡" to 0.95f
            }

            return null
        }

        private fun scoreInvoiceAndBill(
            compactText: String,
            lowerText: String,
            lowerName: String
        ): Pair<String, Float>? {
            // 1) Official Chinese Tax Invoices (Fapiao)
            val fapiaoTerms = listOf(
                "增值税专用发票", "增值税电子普通发票", "电子发票", "发票代码", "发票号码",
                "价税合计", "纳税人识别号", "全国统一发票监制章", "购买方", "销售方", "开票日期"
            ).count { compactText.contains(it) }
            if (fapiaoTerms >= 2 || lowerName.contains("发票")) {
                return "增值税电子发票" to 0.98f
            }

            // 2) Train / Flight Tickets & Itineraries
            if (compactText.contains("铁路电子客票") ||
                compactText.contains("航空运输电子客票行程单") ||
                (compactText.contains("检票口") && compactText.contains("二等座" )) ||
                (compactText.contains("登机口") && compactText.contains("航班"))
            ) {
                return "车票/机票行程单" to 0.95f
            }

            // 3) Bank Transfer & WeChat/Alipay Payment Vouchers
            val paymentTerms = listOf(
                "支付成功", "转账成功", "交易单号", "商户单号", "账单详情", "支付方式",
                "电子回单", "银行回单", "收款方", "付款方", "当前状态支付成功", "转账金额"
            ).count { compactText.contains(it) }
            val hasAmount = CURRENCY_AMOUNT_REGEX.containsMatchIn(compactText)
            if (paymentTerms >= 2 && (hasAmount || compactText.contains("单号") || compactText.contains("回单"))) {
                return "转账/支付凭证" to 0.94f
            }

            // 4) Retail Receipts / Shopping Slips
            val receiptTerms = listOf("收银员", "收据", "消费小票", "实收", "找零", "合计金额", "应收金额", "单价", "商品名称")
                .count { compactText.contains(it) }
            if (receiptTerms >= 3 && hasAmount) {
                return "消费收据小票" to 0.91f
            }

            return null
        }

        private fun detectScreenshotCharacteristics(
            s: PhotoSignals,
            lowerPath: String,
            lowerName: String
        ): Boolean {
            if (lowerPath.contains("screenshots") || lowerPath.contains("截屏") ||
                lowerName.startsWith("screenshot") || lowerName.contains("截屏")
            ) {
                return true
            }
            if (s.hasCameraExif) return false
            if (s.width <= 0 || s.height <= 0) return false

            val minDim = minOf(s.width, s.height)
            val maxDim = maxOf(s.width, s.height)
            val aspect = maxDim.toFloat() / minDim.toFloat()

            // Typical vivo X200 Ultra (1440x3168 / 1080x2376 / 1260x2800) & OriginOS scroll screenshots
            val isPhoneScreenWidth = minDim in listOf(720, 1080, 1220, 1260, 1440)
            if (isPhoneScreenWidth && aspect >= 2.02f) {
                return true
            }
            // Ultra-tall stitched long screenshot
            if (s.height > s.width && aspect >= 2.6f) {
                return true
            }
            return false
        }

        private fun inferLifeSceneTag(labels: Map<String, Float>): String {
            if (labels.isEmpty()) return "日常拍摄"
            fun hasAny(vararg keys: String): Boolean =
                keys.any { k -> (labels[k] ?: 0f) >= 0.60f }

            return when {
                hasAny("person", "selfie", "portrait", "smile", "crowd", "family") -> "人物合影"
                hasAny("food", "cuisine", "dish", "meal", "dessert", "fruit", "beverage") -> "美食餐饮"
                hasAny("cat", "dog", "pet", "bird", "animal") -> "萌宠动物"
                hasAny("sky", "mountain", "beach", "sea", "lake", "sunset", "landscape", "nature", "forest") -> "自然风光"
                hasAny("building", "architecture", "city", "skyscraper", "street", "bridge") -> "城市建筑"
                hasAny("flower", "plant", "tree", "garden") -> "花卉植物"
                else -> "日常拍摄"
            }
        }
    }
}
