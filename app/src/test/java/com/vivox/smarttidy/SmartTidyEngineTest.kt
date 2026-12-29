package com.vivox.smarttidy

import com.vivox.smarttidy.dnd.AppPopupRule
import com.vivox.smarttidy.dnd.FocusDndManager
import com.vivox.smarttidy.engine.DesktopFolderCategory
import com.vivox.smarttidy.engine.DesktopOrganizerEngine
import com.vivox.smarttidy.engine.FileClassifier
import com.vivox.smarttidy.engine.HashAndSimilarityEngine
import com.vivox.smarttidy.engine.OfflineAiClassifier
import com.vivox.smarttidy.engine.PhotoSignals
import com.vivox.smarttidy.model.ScannedItem
import com.vivox.smarttidy.model.SmartCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTidyEngineTest {

    @Test
    fun `detects Chinese Resident ID Card front and back accurately`() {
        val frontSignals = PhotoSignals(
            fileName = "mmexport1735412891234.jpg",
            fullPath = "/storage/emulated/0/DCIM/Camera/mmexport1735412891234.jpg",
            width = 4096,
            height = 3072,
            sizeBytes = 3_400_000L,
            extension = "jpg",
            hasCameraExif = true,
            ocrText = "姓名 张三 性别 男 民族 汉 出生 1995年08月16日 住址 广东省深圳市南山区科技园路88号 公民身份号码 44030519950816481X",
            ocrLineCount = 6,
            qrCodeCount = 0,
            maxQrAreaRatio = 0f,
            qrRawValues = emptyList(),
            imageLabels = mapOf("paper" to 0.8f)
        )
        val frontRes = OfflineAiClassifier.evaluatePhotoSignals(frontSignals)
        assertEquals(SmartCategory.PHOTO_ID_CERT, frontRes.category)
        assertEquals("居民身份证", frontRes.subTag)

        val backSignals = frontSignals.copy(
            ocrText = "中华人民共和国 居民身份证 签发机关 深圳市公安局南山分局 有效期限 2020.05.12-2030.05.12"
        )
        val backRes = OfflineAiClassifier.evaluatePhotoSignals(backSignals)
        assertEquals(SmartCategory.PHOTO_ID_CERT, backRes.category)
        assertTrue(backRes.subTag.contains("居民身份证"))
    }

    @Test
    fun `detects bank card and passport into ID certificate album`() {
        val bankSignals = PhotoSignals(
            fileName = "IMG_20261102_112033.jpg",
            fullPath = "/storage/emulated/0/DCIM/Camera/IMG_20261102_112033.jpg",
            width = 4000,
            height = 3000,
            sizeBytes = 2_800_000L,
            extension = "jpg",
            hasCameraExif = true,
            ocrText = "招商银行 CHINA MERCHANTS BANK 6214 8375 1234 8899 银联 UnionPay",
            ocrLineCount = 4,
            qrCodeCount = 0,
            maxQrAreaRatio = 0f,
            qrRawValues = emptyList(),
            imageLabels = emptyMap()
        )
        val bankRes = OfflineAiClassifier.evaluatePhotoSignals(bankSignals)
        assertEquals(SmartCategory.PHOTO_ID_CERT, bankRes.category)
        assertEquals("银行卡", bankRes.subTag)
    }

    @Test
    fun `prioritizes electronic invoice over embedded tiny tax QR code`() {
        val fapiaoSignals = PhotoSignals(
            fileName = "Screenshot_20261201.png",
            fullPath = "/storage/emulated/0/Pictures/Screenshots/Screenshot_20261201.png",
            width = 1440,
            height = 3168,
            sizeBytes = 950_000L,
            extension = "png",
            hasCameraExif = false,
            ocrText = "电子发票(普通发票) 发票号码: 26442000000123456789 开票日期: 2026年12月01日 购买方名称: 某某科技有限公司 价税合计(小写) ¥568.00",
            ocrLineCount = 12,
            qrCodeCount = 1,
            maxQrAreaRatio = 0.02f,
            qrRawValues = listOf("01,10,26442000,568.00"),
            imageLabels = emptyMap()
        )
        val res = OfflineAiClassifier.evaluatePhotoSignals(fapiaoSignals)
        assertEquals(SmartCategory.PHOTO_INVOICE_BILL, res.category)
        assertEquals("增值税电子发票", res.subTag)
    }

    @Test
    fun `detects payment QR code and OriginOS long screenshot`() {
        val qrSignals = PhotoSignals(
            fileName = "mmexport1735998877.png",
            fullPath = "/storage/emulated/0/Pictures/WeiXin/mmexport1735998877.png",
            width = 1080,
            height = 1480,
            sizeBytes = 420_000L,
            extension = "png",
            hasCameraExif = false,
            ocrText = "推荐使用微信支付 扫一扫向我付款",
            ocrLineCount = 2,
            qrCodeCount = 1,
            maxQrAreaRatio = 0.24f,
            qrRawValues = listOf("wxp://f2f0abc123"),
            imageLabels = emptyMap()
        )
        val qrRes = OfflineAiClassifier.evaluatePhotoSignals(qrSignals)
        assertEquals(SmartCategory.PHOTO_QR_TICKET, qrRes.category)

        val longScreenSignals = PhotoSignals(
            fileName = "img_scroll.jpg",
            fullPath = "/storage/emulated/0/Pictures/img_scroll.jpg",
            width = 1440,
            height = 6800,
            sizeBytes = 2_100_000L,
            extension = "jpg",
            hasCameraExif = false,
            ocrText = "商品订单物流详情 已签收 顺丰速运",
            ocrLineCount = 15,
            qrCodeCount = 0,
            maxQrAreaRatio = 0f,
            qrRawValues = emptyList(),
            imageLabels = emptyMap()
        )
        val screenRes = OfflineAiClassifier.evaluatePhotoSignals(longScreenSignals)
        assertEquals(SmartCategory.PHOTO_SCREENSHOT, screenRes.category)
        assertEquals("OriginOS长截屏", screenRes.subTag)
    }

    @Test
    fun `keeps Zeiss daily camera photos inside DCIM Camera while extracting ID cards`() {
        val dailyItem = makeDummyItem(
            path = "/storage/emulated/0/DCIM/Camera/IMG_20261220_183000.jpg",
            name = "IMG_20261220_183000.jpg",
            category = SmartCategory.PHOTO_CAMERA_LIFE,
            subTag = "自然风光"
        )
        assertFalse("Daily Zeiss camera shots should stay in DCIM/Camera", dailyItem.needsMove)

        val idInCamera = makeDummyItem(
            path = "/storage/emulated/0/DCIM/Camera/IMG_20261220_190000.jpg",
            name = "IMG_20261220_190000.jpg",
            category = SmartCategory.PHOTO_ID_CERT,
            subTag = "居民身份证"
        )
        assertTrue("ID cards snapped in DCIM/Camera must move to 01_身份证件 album", idInCamera.needsMove)
    }

    @Test
    fun `prepends readable purpose prefix to gibberish WeChat filenames only`() {
        val renamed = FileClassifier.buildReadableTargetName(
            originalName = "mmexport1735412891234.jpg",
            category = SmartCategory.PHOTO_ID_CERT,
            subTag = "居民身份证",
            enableSmartPrefix = true
        )
        assertEquals("居民身份证_mmexport1735412891234.jpg", renamed)

        val alreadyReadable = FileClassifier.buildReadableTargetName(
            originalName = "张三身份证正面.jpg",
            category = SmartCategory.PHOTO_ID_CERT,
            subTag = "居民身份证",
            enableSmartPrefix = true
        )
        assertEquals("张三身份证正面.jpg", alreadyReadable)
    }

    @Test
    fun `exact duplicate keeper prefers clean filename over copy suffix and similar cluster keeps highest res`() {
        val copyItem = makeDummyItem(
            path = "/storage/emulated/0/Download/WeiXin/租房合同(1).pdf",
            name = "租房合同(1).pdf",
            category = SmartCategory.FILE_CERT_CONTRACT,
            subTag = "合同协议",
            isImage = false,
            sizeBytes = 1_500_000L,
            sha256 = "SHA256:abcdef1234567890"
        )
        val cleanItem = copyItem.copy(
            path = "/storage/emulated/0/Documents/租房合同.pdf",
            name = "租房合同.pdf"
        )

        val exactGroups = HashAndSimilarityEngine.findExactDuplicateGroups(listOf(copyItem, cleanItem))
        assertEquals(1, exactGroups.size)
        assertEquals("租房合同.pdf", exactGroups.first().keeper.name)
        assertEquals(1_500_000L, exactGroups.first().reclaimableBytes)

        // Similar photo perceptual hash clustering: 50MP Zeiss original vs compressed WeChat resend (2 bits apart)
        val zeissHiRes = makeDummyItem(
            path = "/storage/emulated/0/DCIM/Camera/IMG_001.jpg",
            name = "IMG_001.jpg",
            category = SmartCategory.PHOTO_CAMERA_LIFE,
            subTag = "人物合影",
            width = 8192,
            height = 6144,
            sizeBytes = 14_200_000L,
            sha256 = "FAST:1",
            dHash = 0b10101010_11110000L,
            hasDHash = true
        )
        val compressedResend = zeissHiRes.copy(
            path = "/storage/emulated/0/Pictures/WeiXin/mmexport111.jpg",
            name = "mmexport111.jpg",
            width = 1280,
            height = 960,
            sizeBytes = 280_000L,
            sha256 = "FAST:2",
            dHash = 0b10101010_11110011L // Hamming distance = 2 <= 6
        )

        val simGroups = HashAndSimilarityEngine.findSimilarPhotoGroups(
            items = listOf(compressedResend, zeissHiRes),
            exactRedundantPaths = emptySet()
        )
        assertEquals(1, simGroups.size)
        assertEquals(8192, simGroups.first().keeper.width)
        assertEquals("mmexport111.jpg", simGroups.first().candidates.single().name)
    }

    @Test
    fun `auto classifies desktop apps into 9 smart folders accurately`() {
        assertEquals(
            DesktopFolderCategory.SOCIAL_IM,
            DesktopOrganizerEngine.classifyAppPackage("com.tencent.mm", "微信")
        )
        assertEquals(
            DesktopFolderCategory.SOCIAL_IM,
            DesktopOrganizerEngine.classifyAppPackage("com.tencent.mobileqq", "QQ")
        )
        assertEquals(
            DesktopFolderCategory.FINANCE_PAY,
            DesktopOrganizerEngine.classifyAppPackage("cmb.pb", "招商银行")
        )
        assertEquals(
            DesktopFolderCategory.SHOPPING_LIFE,
            DesktopOrganizerEngine.classifyAppPackage("com.taobao.taobao", "淘宝")
        )
        assertEquals(
            DesktopFolderCategory.GAMES,
            DesktopOrganizerEngine.classifyAppPackage("com.tencent.tmgp.sgame", "王者荣耀")
        )
        assertEquals(
            DesktopFolderCategory.VIVO_SYSTEM_TOOLS,
            DesktopOrganizerEngine.classifyAppPackage("com.vivo.gallery", "相册")
        )
        assertEquals(
            DesktopFolderCategory.WORK_AI_DOCS,
            DesktopOrganizerEngine.classifyAppPackage("com.kwai.kling", "KLINGAI")
        )
        assertEquals(
            DesktopFolderCategory.OTHER_LOW_FREQ,
            DesktopOrganizerEngine.classifyAppPackage("com.unknown.maintool", "普通杂项")
        )
    }

    @Test
    fun `distinguishes OriginOS App Clone from Main App and enforces independent DND popup rules`() {
        // User 0 => Main App (本应用)
        assertFalse(
            FocusDndManager.detectIsCloneFromSignals(
                uid = 10256,
                sbnKey = "0|com.tencent.mm|1001|null|10256",
                packageName = "com.tencent.mm"
            )
        )
        // Vivo OriginOS User 999 => App Clone (应用分身 Ⅱ)
        assertTrue(
            FocusDndManager.detectIsCloneFromSignals(
                uid = 99910256,
                sbnKey = "999|com.tencent.mm|1001|null|99910256",
                packageName = "com.tencent.mm"
            )
        )
        // Android 15 Clone Profile User 10 => App Clone (应用分身 Ⅱ)
        assertTrue(
            FocusDndManager.detectIsCloneFromSignals(
                uid = 1010258,
                sbnKey = "10|com.tencent.mobileqq|2001|null|1010258",
                packageName = "com.tencent.mobileqq"
            )
        )

        // Scenario: WeChat ONLY allows Clone popup (blocks Main WeChat); QQ ONLY allows Main popup (blocks Clone QQ)
        val rules = listOf(
            AppPopupRule("com.tencent.mm", "微信", allowMainApp = false, allowCloneApp = true),
            AppPopupRule("com.tencent.mobileqq", "QQ", allowMainApp = true, allowCloneApp = false)
        )

        assertFalse(FocusDndManager.shouldAllowPopup(rules, "com.tencent.mm", isClone = false))
        assertTrue(FocusDndManager.shouldAllowPopup(rules, "com.tencent.mm", isClone = true))
        assertTrue(FocusDndManager.shouldAllowPopup(rules, "com.tencent.mobileqq", isClone = false))
        assertFalse(FocusDndManager.shouldAllowPopup(rules, "com.tencent.mobileqq", isClone = true))
        // All other apps (e.g. Taobao, Douyin) strictly blocked!
        assertFalse(FocusDndManager.shouldAllowPopup(rules, "com.taobao.taobao", isClone = false))
        assertFalse(FocusDndManager.shouldAllowPopup(rules, "com.ss.android.ugc.aweme", isClone = false))
    }

    private fun makeDummyItem(
        path: String,
        name: String,
        category: SmartCategory,
        subTag: String,
        isImage: Boolean = true,
        width: Int = 4000,
        height: Int = 3000,
        sizeBytes: Long = 2_000_000L,
        sha256: String = "",
        dHash: Long = 0L,
        hasDHash: Boolean = false
    ) = ScannedItem(
        path = path,
        name = name,
        extension = name.substringAfterLast('.', "jpg"),
        sizeBytes = sizeBytes,
        lastModified = 1_735_000_000_000L,
        isImage = isImage,
        width = width,
        height = height,
        category = category,
        subTag = subTag,
        confidence = 0.95f,
        ocrSnippet = "",
        sha256 = sha256,
        dHash = dHash,
        hasDHash = hasDHash,
        sourceHint = "测试"
    )
}
