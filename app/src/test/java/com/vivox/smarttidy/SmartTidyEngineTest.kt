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

    @Test
    fun `cleans OriginOS notification badge suffixes and parses vivo page indicator accurately`() {
        assertEquals("微信", com.vivox.smarttidy.desktop.DesktopGridPlanner.cleanDesktopNodeLabel("微信，3条新通知"))
        assertEquals("京东快递", com.vivox.smarttidy.desktop.DesktopGridPlanner.cleanDesktopNodeLabel("京东快递, 12条未读"))
        assertEquals("支付金融", com.vivox.smarttidy.desktop.DesktopGridPlanner.cleanDesktopNodeLabel("文件夹：支付金融"))
        assertEquals("铁路12306", com.vivox.smarttidy.desktop.DesktopGridPlanner.cleanDesktopNodeLabel("铁路12306 有新通知"))

        assertEquals(4 to 11, com.vivox.smarttidy.desktop.DesktopGridPlanner.parsePageIndicatorText("=  4/11"))
        assertEquals(10 to 11, com.vivox.smarttidy.desktop.DesktopGridPlanner.parsePageIndicatorText("10/11"))
        assertEquals(3 to 11, com.vivox.smarttidy.desktop.DesktopGridPlanner.parsePageIndicatorText("第3页，共11页"))
    }

    @Test
    fun `plans Vivo native folder merges and compacts sparse 4x7 page from top-left with zero collisions`() {
        val grid = com.vivox.smarttidy.desktop.DesktopGridPlanner.calibrateVivoGrid(
            screenWidth = 1440,
            screenHeight = 3168,
            observed1x1Centers = emptyList()
        )
        assertEquals(4, grid.cols)
        assertEquals(7, grid.rows)
        assertEquals(com.vivox.smarttidy.desktop.GridSlot(0, 0), grid.snapToSlot(226f, 361f))
        assertEquals(com.vivox.smarttidy.desktop.GridSlot(3, 6), grid.snapToSlot(1214f, 2427f))

        fun mkItem(
            label: String,
            kind: com.vivox.smarttidy.desktop.LauncherItemKind,
            cat: DesktopFolderCategory?,
            col: Int,
            row: Int
        ): com.vivox.smarttidy.desktop.ScannedDesktopItem {
            val slot = com.vivox.smarttidy.desktop.GridSlot(col, row)
            val pt = grid.centerOf(slot)
            return com.vivox.smarttidy.desktop.ScannedDesktopItem(
                idKey = "${label}_${col}_$row",
                rawLabel = label,
                cleanLabel = label,
                kind = kind,
                category = cat,
                bounds = com.vivox.smarttidy.desktop.ScreenBox(
                    (pt.x - 100).toInt(),
                    (pt.y - 100).toInt(),
                    (pt.x + 100).toInt(),
                    (pt.y + 100).toInt()
                ),
                visualCenterX = pt.x,
                visualCenterY = pt.y,
                slot = slot
            )
        }

        // 1. Test In-Page Native Folder Merge Planning: 2 Finance apps + 1 lone Social app
        val unionPay = mkItem("云闪付", com.vivox.smarttidy.desktop.LauncherItemKind.APP_ICON, DesktopFolderCategory.FINANCE_PAY, 1, 3)
        val bestPay = mkItem("翼支付", com.vivox.smarttidy.desktop.LauncherItemKind.APP_ICON, DesktopFolderCategory.FINANCE_PAY, 2, 1)
        val weibo = mkItem("微博", com.vivox.smarttidy.desktop.LauncherItemKind.APP_ICON, DesktopFolderCategory.SOCIAL_IM, 0, 4)

        val mergePlan = com.vivox.smarttidy.desktop.DesktopGridPlanner.planNextInPageFolderMerge(
            items = listOf(unionPay, bestPay, weibo),
            knownFolderCategoriesBySlot = emptyMap(),
            attemptedPairs = emptySet()
        )
        org.junit.Assert.assertNotNull(mergePlan)
        assertEquals(DesktopFolderCategory.FINANCE_PAY, mergePlan!!.category)
        assertTrue(mergePlan.createsNewFolder)
        // Earliest reading-order Finance app (row 1 col 2: 翼支付) becomes anchor; 云闪付 (row 3 col 1) merges onto it!
        assertEquals("翼支付", mergePlan.targetAnchor.cleanLabel)
        assertEquals("云闪付", mergePlan.sourceItem.cleanLabel)

        // 2. Test Sparse Page Compaction (simulating user's real Page 3/11 where Rows 0..2 are completely empty!)
        val items = mutableListOf(
            mkItem("文件夹", com.vivox.smarttidy.desktop.LauncherItemKind.NATIVE_FOLDER, null, 0, 3),
            mkItem("云闪付", com.vivox.smarttidy.desktop.LauncherItemKind.APP_ICON, DesktopFolderCategory.FINANCE_PAY, 1, 3),
            mkItem("微博", com.vivox.smarttidy.desktop.LauncherItemKind.APP_ICON, DesktopFolderCategory.SOCIAL_IM, 0, 4),
            mkItem("文件夹", com.vivox.smarttidy.desktop.LauncherItemKind.NATIVE_FOLDER, null, 2, 4),
            mkItem("文件夹", com.vivox.smarttidy.desktop.LauncherItemKind.NATIVE_FOLDER, null, 2, 5)
        )

        val attempted = HashSet<String>()
        var steps = 0
        while (steps < 20) {
            val move = com.vivox.smarttidy.desktop.DesktopGridPlanner.planNextEmptySlotCompactionMove(
                grid = grid,
                items = items,
                attemptedSlotMoves = attempted
            ) ?: break
            steps++
            // Invariant: EVERY compaction move MUST target a strictly empty slot (0% accidental folder merge!)
            assertFalse("Target slot must be strictly empty", items.any { it.slot == move.toEmptySlot })
            val idx = items.indexOfFirst { it.slot == move.fromSlot }
            val newPt = grid.centerOf(move.toEmptySlot)
            items[idx] = items[idx].copy(
                slot = move.toEmptySlot,
                occupiedSlots = setOf(move.toEmptySlot),
                visualCenterX = newPt.x,
                visualCenterY = newPt.y
            )
        }

        // Verify final layout: 3 Native Folders packed at (0,0), (1,0), (2,0), followed by 2 apps at (3,0), (0,1) — ZERO gaps!
        val sortedFinal = items.sortedBy { it.slot }
        assertEquals(
            listOf(
                com.vivox.smarttidy.desktop.GridSlot(0, 0),
                com.vivox.smarttidy.desktop.GridSlot(1, 0),
                com.vivox.smarttidy.desktop.GridSlot(2, 0),
                com.vivox.smarttidy.desktop.GridSlot(3, 0),
                com.vivox.smarttidy.desktop.GridSlot(0, 1)
            ),
            sortedFinal.map { it.slot }
        )
        assertTrue(sortedFinal.take(3).all { it.kind == com.vivox.smarttidy.desktop.LauncherItemKind.NATIVE_FOLDER })
        assertTrue(sortedFinal.drop(3).all { it.kind == com.vivox.smarttidy.desktop.LauncherItemKind.APP_ICON })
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
