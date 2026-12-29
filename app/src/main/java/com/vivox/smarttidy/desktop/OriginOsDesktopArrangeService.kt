package com.vivox.smarttidy.desktop

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import com.vivox.smarttidy.engine.DesktopFolderCategory
import com.vivox.smarttidy.engine.DesktopOrganizerEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Real Native Phone Desktop Auto-Arranger Service for vivo X200 Ultra (OriginOS 5 / BBKLauncher2).
 *
 * Operates directly on Vivo's stock launcher (`com.bbk.launcher2`) WITHOUT adding extra shortcut boxes
 * or replacement launcher overlays:
 *  1. Scans real icon/folder/widget coordinates on each desktop screen (supporting OriginOS 无字模式).
 *  2. Physically long-presses, drags, and merges scattered same-category apps into REAL Vivo native folders.
 *  3. Optionally names newly created Vivo native folders.
 *  4. Pulls scattered icons/folders from sparse back pages (e.g. 3/11..11/11) forward onto earlier pages,
 *     and compacts every grid page neatly from top-left (Row 0, Col 0) with zero empty holes.
 */
class OriginOsDesktopArrangeService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var arrangeJob: Job? = null

    // Non-blocking mini top HUD overlay (TYPE_ACCESSIBILITY_OVERLAY — requires 0 extra overlay permission)
    private var hudContainer: View? = null
    private var hudTextView: TextView? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        DesktopArrangeCoordinator.updateStatus {
            it.copy(
                warningMessage = null,
                stepHeadline = "无障碍整理引擎已就绪：点击「立即自动归纳摆齐 vivo 桌面」即可开始"
            )
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Live inspection uses rootInActiveWindow / windows directly before each gesture step.
    }

    override fun onInterrupt() {
        stopArranging("系统中断了无障碍手势，已安全停止")
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        // Hardware emergency brake: pressing Volume Down while arranging stops immediately!
        if (arrangeJob?.isActive == true &&
            event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN &&
            event.action == KeyEvent.ACTION_DOWN
        ) {
            stopArranging("已响应音量下键，立即停止桌面整理")
            return true
        }
        return false
    }

    override fun onDestroy() {
        stopArranging(null)
        if (instance === this) {
            instance = null
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    fun startArranging(config: DesktopArrangeConfig) {
        if (arrangeJob?.isActive == true) return

        arrangeJob = serviceScope.launch {
            var foldersMerged = 0
            var iconsMoved = 0
            var crossPagePulled = 0
            var shortcutsCleaned = 0

            try {
                DesktopArrangeCoordinator.updateStatus {
                    DesktopArrangeStatus(
                        isRunning = true,
                        stepHeadline = "正在准备分类索引并退回 vivo 原生桌面…",
                        finishedSummary = null,
                        warningMessage = null
                    )
                }
                showOrUpdateHud("🤖 正在回到 vivo 桌面准备归纳…")

                val engine = DesktopOrganizerEngine(applicationContext)
                // Clean up legacy v2.x ShortcutManager pinned/dynamic shortcuts & hide floating edge tab
                if (config.removeLegacyShortcutBoxes) {
                    engine.cleanupLegacyShortcutsAndEdgeDock()
                }

                val installedApps = engine.scanAndClassifyDesktopApps()
                val installedLabelMap = LinkedHashMap<String, DesktopFolderCategory>()
                for (app in installedApps) {
                    installedLabelMap[DesktopGridPlanner.normalizeLookupKey(app.label)] = app.category
                    installedLabelMap[DesktopGridPlanner.normalizeLookupKey(app.cleanGridLabel)] = app.category
                    installedLabelMap[DesktopGridPlanner.normalizeLookupKey(app.displayLabel)] = app.category
                }

                val allowedLauncherPackages = resolveAllowedLauncherPackages()

                // Return to Vivo Stock Home Page 1 (press HOME twice: 1st exits SmartTidyX, 2nd rewinds BBKLauncher2 to Page 1)
                performGlobalAction(GLOBAL_ACTION_HOME)
                delay(620L)
                performGlobalAction(GLOBAL_ACTION_HOME)
                delay(720L)

                if (!ensureOnVivoLauncher(allowedLauncherPackages)) {
                    DesktopArrangeCoordinator.updateStatus {
                        it.copy(
                            isRunning = false,
                            warningMessage = "未检测到 vivo 系统桌面在前台，请将默认桌面保持为 OriginOS 系统桌面后重试。"
                        )
                    }
                    return@launch
                }

                val metrics = getRealScreenSize()
                val screenW = metrics.first
                val screenH = metrics.second

                // Rewind strictly to Page 1 if page indicator shows we're on > 1
                rewindToPageOne(screenW, screenH, allowedLauncherPackages)

                val initialSnap = scanCurrentLauncherPage(screenW, screenH, installedLabelMap, emptyMap())
                if (initialSnap.isLockedToastVisible) {
                    abortDueToLockedDesktop()
                    return@launch
                }

                val detectedTotalPages = (initialSnap.totalPages ?: 6).coerceIn(1, 18)
                val startPage = if (config.protectFirstPage && detectedTotalPages >= 2) 2 else 1

                DesktopArrangeCoordinator.updateStatus {
                    it.copy(
                        currentPage = initialSnap.currentPage ?: 1,
                        totalPages = detectedTotalPages,
                        stepHeadline = "检测到共 $detectedTotalPages 屏桌面，从第 $startPage 屏开始自动归纳…"
                    )
                }

                if (startPage > 1) {
                    navigateToPage(
                        targetPage = startPage,
                        screenW = screenW,
                        screenH = screenH,
                        installedLabelMap = installedLabelMap,
                        allowedLaunchers = allowedLauncherPackages
                    )
                }

                // Track known folder categories per page & slot across passes
                val knownFoldersByPage = HashMap<Int, MutableMap<GridSlot, DesktopFolderCategory>>()

                // =========================================================================
                // PHASE 1: Per-Page Legacy Shortcut Cleanup + Same-Page Native Folder Merge
                // =========================================================================
                var maxPageToVisit = detectedTotalPages
                var page = startPage
                var previousPageSignature = ""
                var unchangedMoveFailures = 0

                while (isActive && page <= maxPageToVisit) {
                    if (!ensureOnVivoLauncher(allowedLauncherPackages)) {
                        stopArranging("已离开 vivo 桌面，自动暂停整理以防误触其他应用")
                        return@launch
                    }

                    val navOk = navigateToPage(
                        targetPage = page,
                        screenW = screenW,
                        screenH = screenH,
                        installedLabelMap = installedLabelMap,
                        allowedLaunchers = allowedLauncherPackages
                    )
                    if (!navOk && page > startPage) break

                    val pageKnownFolders = knownFoldersByPage.getOrPut(page) { HashMap() }
                    var snap = scanCurrentLauncherPage(screenW, screenH, installedLabelMap, pageKnownFolders)
                    if (snap.isLockedToastVisible) {
                        abortDueToLockedDesktop()
                        return@launch
                    }
                    snap.totalPages?.let { liveTotal ->
                        maxPageToVisit = liveTotal.coerceIn(1, 18)
                    }
                    val actualPage = snap.currentPage ?: page
                    if (snap.currentPage == null && page > startPage && snap.signature == previousPageSignature) {
                        // Reached the final page when page indicator is hidden
                        break
                    }
                    previousPageSignature = snap.signature

                    updateLiveProgress(
                        page = actualPage,
                        total = maxPageToVisit,
                        foldersMerged = foldersMerged,
                        iconsMoved = iconsMoved,
                        crossPulled = crossPagePulled,
                        shortcutsCleaned = shortcutsCleaned,
                        headline = "正在扫描第 $actualPage/$maxPageToVisit 屏（共 ${snap.items.size} 项）…"
                    )

                    // 1A. Optionally remove old v2.1 SmartTidyX pinned shortcut boxes on this page
                    if (config.removeLegacyShortcutBoxes) {
                        val attemptedRemovals = HashSet<String>()
                        var cleanLoops = 0
                        while (isActive && cleanLoops < 12) {
                            cleanLoops++
                            snap = scanCurrentLauncherPage(screenW, screenH, installedLabelMap, pageKnownFolders)
                            val legacyBox = snap.items.firstOrNull {
                                it.kind == LauncherItemKind.LEGACY_SMARTTIDY_SHORTCUT &&
                                    "${it.cleanLabel}@${it.slot}" !in attemptedRemovals
                            } ?: break

                            attemptedRemovals.add("${legacyBox.cleanLabel}@${legacyBox.slot}")
                            updateLiveProgress(
                                page = actualPage,
                                total = maxPageToVisit,
                                foldersMerged = foldersMerged,
                                iconsMoved = iconsMoved,
                                crossPulled = crossPagePulled,
                                shortcutsCleaned = shortcutsCleaned,
                                headline = "正在移除旧版残留快捷框「${legacyBox.cleanLabel}」…"
                            )
                            val removed = tryRemoveLegacyShortcutFromDesktop(legacyBox)
                            if (removed) {
                                shortcutsCleaned++
                            }
                            delay(420L)
                        }
                    }

                    // 1B. Same-page Native Vivo Folder Merging
                    if (config.mode != DesktopArrangeMode.COMPACT_GAPS_ONLY) {
                        val attemptedMerges = HashSet<String>()
                        var mergeLoops = 0
                        while (isActive && mergeLoops < 26) {
                            mergeLoops++
                            if (!ensureOnVivoLauncher(allowedLauncherPackages)) break
                            snap = scanCurrentLauncherPage(screenW, screenH, installedLabelMap, pageKnownFolders)
                            if (snap.isLockedToastVisible) {
                                abortDueToLockedDesktop()
                                return@launch
                            }

                            val plan = DesktopGridPlanner.planNextInPageFolderMerge(
                                items = snap.items,
                                knownFolderCategoriesBySlot = pageKnownFolders,
                                attemptedPairs = attemptedMerges
                            ) ?: break

                            val attemptKey = if (plan.createsNewFolder) {
                                "newFolder:${plan.sourceItem.cleanLabel}@${plan.sourceItem.slot}->${plan.targetAnchor.cleanLabel}@${plan.targetAnchor.slot}"
                            } else {
                                "intoFolder:${plan.sourceItem.cleanLabel}@${plan.sourceItem.slot}->${plan.targetAnchor.slot}"
                            }
                            attemptedMerges.add(attemptKey)

                            val actionText = if (plan.createsNewFolder) {
                                "第 $actualPage 屏：合并「${plan.sourceItem.cleanLabel}」+「${plan.targetAnchor.cleanLabel}」→ 新建「${plan.category.shortName}」文件夹"
                            } else {
                                "第 $actualPage 屏：归入「${plan.sourceItem.cleanLabel}」→「${plan.category.shortName}」文件夹"
                            }
                            updateLiveProgress(
                                page = actualPage,
                                total = maxPageToVisit,
                                foldersMerged = foldersMerged,
                                iconsMoved = iconsMoved,
                                crossPulled = crossPagePulled,
                                shortcutsCleaned = shortcutsCleaned,
                                headline = actionText
                            )

                            val beforeCount = snap.items.size
                            val anchorSlot = plan.targetAnchor.slot
                            val anchorPt = PointF(plan.targetAnchor.visualCenterX, plan.targetAnchor.visualCenterY)

                            performFolderMergeGesture(
                                srcX = plan.sourceItem.visualCenterX,
                                srcY = plan.sourceItem.visualCenterY,
                                dstX = anchorPt.x,
                                dstY = anchorPt.y
                            )
                            delay(620L)

                            // If Vivo auto-opened the newly created folder, name it right away or close it back to workspace
                            if (isVivoFolderCurrentlyOpen()) {
                                if (config.autoNameFolders && plan.createsNewFolder) {
                                    trySetTitleInsideOpenFolder(plan.category.shortName)
                                }
                                closeOpenFolderBackToWorkspace()
                            }

                            val afterSnap = scanCurrentLauncherPage(screenW, screenH, installedLabelMap, pageKnownFolders)
                            if (afterSnap.isLockedToastVisible) {
                                abortDueToLockedDesktop()
                                return@launch
                            }

                            val mergedSucceeded = afterSnap.items.size < beforeCount ||
                                afterSnap.items.any { it.slot == anchorSlot && it.kind == LauncherItemKind.NATIVE_FOLDER }

                            if (mergedSucceeded) {
                                unchangedMoveFailures = 0
                                foldersMerged++
                                pageKnownFolders[anchorSlot] = plan.category
                                if (plan.createsNewFolder && config.autoNameFolders) {
                                    val folderNode = afterSnap.items.firstOrNull { it.slot == anchorSlot }
                                    if (folderNode != null &&
                                        DesktopGridPlanner.inferExistingFolderCategory(folderNode.cleanLabel) == null
                                    ) {
                                        tryOpenAndNameVivoFolder(
                                            folderX = folderNode.visualCenterX,
                                            folderY = folderNode.visualCenterY,
                                            folderTitle = plan.category.shortName
                                        )
                                    }
                                }
                            } else {
                                unchangedMoveFailures++
                                if (unchangedMoveFailures >= 3 && foldersMerged == 0 && iconsMoved == 0) {
                                    abortDueToLockedDesktop()
                                    return@launch
                                }
                            }
                        }
                    }

                    // 1C. For single-page modes, compact current page right now before moving to next page
                    if (config.mode != DesktopArrangeMode.FULL_CROSS_PAGE_CONSOLIDATE) {
                        val movedHere = compactCurrentPageZeroGaps(
                            pageNumber = actualPage,
                            totalPages = maxPageToVisit,
                            screenW = screenW,
                            screenH = screenH,
                            installedLabelMap = installedLabelMap,
                            pageKnownFolders = pageKnownFolders,
                            allowedLaunchers = allowedLauncherPackages,
                            onMoveCounted = {
                                iconsMoved++
                                updateLiveProgress(
                                    page = actualPage,
                                    total = maxPageToVisit,
                                    foldersMerged = foldersMerged,
                                    iconsMoved = iconsMoved,
                                    crossPulled = crossPagePulled,
                                    shortcutsCleaned = shortcutsCleaned,
                                    headline = "第 $actualPage 屏：正在左对齐填平空位（已排齐 $iconsMoved 处）…"
                                )
                            }
                        )
                        if (movedHere == -1) {
                            abortDueToLockedDesktop()
                            return@launch
                        }
                    }

                    page++
                }

                // =========================================================================
                // PHASE 2: Cross-Page Forward Consolidation + Final Zero-Gap Grid Packing
                // =========================================================================
                if (config.mode == DesktopArrangeMode.FULL_CROSS_PAGE_CONSOLIDATE && isActive) {
                    var frontPage = startPage
                    navigateToPage(frontPage, screenW, screenH, installedLabelMap, allowedLauncherPackages)

                    // First compact frontPage so its open slots and folder positions are crystal clean
                    val frontFolders = knownFoldersByPage.getOrPut(frontPage) { HashMap() }
                    compactCurrentPageZeroGaps(
                        pageNumber = frontPage,
                        totalPages = maxPageToVisit,
                        screenW = screenW,
                        screenH = screenH,
                        installedLabelMap = installedLabelMap,
                        pageKnownFolders = frontFolders,
                        allowedLaunchers = allowedLauncherPackages,
                        onMoveCounted = { iconsMoved++ }
                    )

                    var frontSnap = scanCurrentLauncherPage(screenW, screenH, installedLabelMap, frontFolders)
                    var liveTotalPages = (frontSnap.totalPages ?: maxPageToVisit).coerceAtLeast(frontPage)

                    var srcPage = frontPage + 1
                    var safetyCrossOps = 0

                    while (isActive && srcPage <= liveTotalPages && safetyCrossOps < 90) {
                        if (!ensureOnVivoLauncher(allowedLauncherPackages)) {
                            stopArranging("已离开 vivo 桌面，自动暂停整理")
                            return@launch
                        }

                        // Refresh frontPage capacity & available category targets before pulling from srcPage
                        navigateToPage(frontPage, screenW, screenH, installedLabelMap, allowedLauncherPackages)
                        val curFrontFolders = knownFoldersByPage.getOrPut(frontPage) { HashMap() }
                        frontSnap = scanCurrentLauncherPage(screenW, screenH, installedLabelMap, curFrontFolders)
                        frontSnap.totalPages?.let { liveTotalPages = it }

                        val frontOccupied = frontSnap.occupiedSlots()
                        val frontEmptySlots = frontSnap.grid.allSlotsInReadingOrder()
                            .filter { it !in frontOccupied }
                        val frontMergeableCategories = frontSnap.mergeableCategories(curFrontFolders)

                        if (frontEmptySlots.isEmpty() && frontMergeableCategories.isEmpty()) {
                            frontPage++
                            if (srcPage <= frontPage) srcPage = frontPage + 1
                            continue
                        }

                        if (srcPage > liveTotalPages) break
                        val reachedSrc = navigateToPage(
                            srcPage,
                            screenW,
                            screenH,
                            installedLabelMap,
                            allowedLauncherPackages
                        )
                        if (!reachedSrc) break

                        val srcFolders = knownFoldersByPage.getOrPut(srcPage) { HashMap() }
                        val srcSnap = scanCurrentLauncherPage(screenW, screenH, installedLabelMap, srcFolders)
                        srcSnap.totalPages?.let { liveTotalPages = it }
                        val actualSrcPage = srcSnap.currentPage ?: srcPage
                        if (actualSrcPage <= frontPage) break

                        // Pick best movable 1x1 item on srcPage that frontPage can either merge or place in an empty slot
                        val movableOnSrc = srcSnap.items
                            .filter {
                                it.kind == LauncherItemKind.NATIVE_FOLDER ||
                                    it.kind == LauncherItemKind.APP_ICON
                            }
                            .sortedBy { it.slot }

                        if (movableOnSrc.isEmpty()) {
                            srcPage++
                            continue
                        }

                        val candidate = movableOnSrc.firstOrNull { item ->
                            val canMergeOnFront = item.kind == LauncherItemKind.APP_ICON &&
                                item.category != null &&
                                !DesktopGridPlanner.isSelfSmartTidyApp(item.cleanLabel) &&
                                item.category in frontMergeableCategories
                            canMergeOnFront || frontEmptySlots.isNotEmpty()
                        }

                        if (candidate == null) {
                            // frontPage has 0 empty slots and none of srcPage's apps match frontPage's folders
                            frontPage++
                            if (srcPage <= frontPage) srcPage = frontPage + 1
                            continue
                        }

                        safetyCrossOps++
                        val totalHopsWanted = (actualSrcPage - frontPage).coerceAtLeast(1)
                        val hopsThisStroke = totalHopsWanted.coerceAtMost(5)
                        val expectedLandingPage = actualSrcPage - hopsThisStroke

                        updateLiveProgress(
                            page = actualSrcPage,
                            total = liveTotalPages,
                            foldersMerged = foldersMerged,
                            iconsMoved = iconsMoved,
                            crossPulled = crossPagePulled,
                            shortcutsCleaned = shortcutsCleaned,
                            headline = "跨屏前移：正将第 $actualSrcPage 屏「${candidate.cleanLabel.ifBlank { "文件夹" }}」移往第 $expectedLandingPage 屏…"
                        )

                        val pulledResult = pullItemLeftAcrossPagesAndPlace(
                            item = candidate,
                            hopsLeft = hopsThisStroke,
                            expectedLandingPage = expectedLandingPage,
                            allowCategoryMergeOnLanding = (expectedLandingPage == frontPage && config.mode != DesktopArrangeMode.COMPACT_GAPS_ONLY),
                            screenW = screenW,
                            screenH = screenH,
                            installedLabelMap = installedLabelMap,
                            landingKnownFolders = knownFoldersByPage.getOrPut(expectedLandingPage) { HashMap() }
                        )

                        delay(650L)
                        if (isVivoFolderCurrentlyOpen()) {
                            if (config.autoNameFolders && pulledResult.createdNewFolderCategory != null) {
                                trySetTitleInsideOpenFolder(pulledResult.createdNewFolderCategory.shortName)
                            }
                            closeOpenFolderBackToWorkspace()
                        }

                        if (pulledResult.succeeded) {
                            crossPagePulled++
                            if (pulledResult.mergedIntoFolder) {
                                foldersMerged++
                            } else {
                                iconsMoved++
                            }
                            // Re-read totalPages since emptying srcPage causes Vivo Launcher to delete trailing blank pages automatically!
                            val postSnap = scanCurrentLauncherPage(
                                screenW,
                                screenH,
                                installedLabelMap,
                                knownFoldersByPage.getOrPut(expectedLandingPage) { HashMap() }
                            )
                            postSnap.totalPages?.let { newTotal ->
                                liveTotalPages = newTotal
                            }
                            if (srcPage > liveTotalPages) {
                                break
                            }
                        } else {
                            // Avoid infinite retry on an immovable item; advance to next page if stuck
                            srcPage++
                        }
                    }

                    // Final tidy pass across consolidated front pages (startPage .. frontPage) so every single cell is 100% gap-free!
                    val lastConsolidatedPage = minOf(frontPage + 1, liveTotalPages)
                    for (p in startPage..lastConsolidatedPage) {
                        if (!isActive) break
                        if (!navigateToPage(p, screenW, screenH, installedLabelMap, allowedLauncherPackages)) break
                        val pFolders = knownFoldersByPage.getOrPut(p) { HashMap() }
                        compactCurrentPageZeroGaps(
                            pageNumber = p,
                            totalPages = liveTotalPages,
                            screenW = screenW,
                            screenH = screenH,
                            installedLabelMap = installedLabelMap,
                            pageKnownFolders = pFolders,
                            allowedLaunchers = allowedLauncherPackages,
                            onMoveCounted = {
                                iconsMoved++
                                updateLiveProgress(
                                    page = p,
                                    total = liveTotalPages,
                                    foldersMerged = foldersMerged,
                                    iconsMoved = iconsMoved,
                                    crossPulled = crossPagePulled,
                                    shortcutsCleaned = shortcutsCleaned,
                                    headline = "收尾对齐：正在将第 $p 屏从左上角起严丝合缝排齐…"
                                )
                            }
                        )
                    }
                }

                val summary = buildString {
                    append("✓ vivo 原生桌面自动归纳完成！")
                    append("共合并归类 $foldersMerged 次原生文件夹，")
                    if (crossPagePulled > 0) append("跨屏前移集中 $crossPagePulled 项，")
                    append("紧凑排齐补洞 $iconsMoved 处")
                    if (shortcutsCleaned > 0) append("，清理旧快捷框 $shortcutsCleaned 个")
                    append("。")
                }

                showOrUpdateHud(summary)
                DesktopArrangeCoordinator.updateStatus {
                    it.copy(
                        isRunning = false,
                        foldersMergedCount = foldersMerged,
                        iconsMovedCount = iconsMoved,
                        crossPagePulledCount = crossPagePulled,
                        shortcutsCleanedCount = shortcutsCleaned,
                        stepHeadline = summary,
                        finishedSummary = summary
                    )
                }
                delay(2800L)
                hideHud()
            } catch (_: CancellationException) {
                hideHud()
            } catch (t: Throwable) {
                hideHud()
                DesktopArrangeCoordinator.updateStatus {
                    it.copy(
                        isRunning = false,
                        warningMessage = "整理过程中遇到异常已安全停止：${t.message ?: "未知错误"}"
                    )
                }
            }
        }
    }

    fun stopArranging(reason: String?) {
        arrangeJob?.cancel()
        arrangeJob = null
        hideHud()
        if (reason != null) {
            DesktopArrangeCoordinator.updateStatus {
                it.copy(
                    isRunning = false,
                    stepHeadline = reason
                )
            }
        } else {
            DesktopArrangeCoordinator.updateStatus {
                it.copy(isRunning = false)
            }
        }
    }

    private suspend fun abortDueToLockedDesktop() {
        val msg = "检测到 vivo「锁定桌面布局」可能处于开启状态，图标无法拖动！请在 vivo 桌面双指捏合/长按空白处 → 桌面设置 → 关闭「锁定桌面布局」后再点一键整理。"
        showOrUpdateHud("🔒 请先在 vivo 桌面设置中关闭「锁定桌面布局」")
        DesktopArrangeCoordinator.updateStatus {
            it.copy(
                isRunning = false,
                warningMessage = msg,
                stepHeadline = msg
            )
        }
        delay(3200L)
        hideHud()
    }

    private fun updateLiveProgress(
        page: Int,
        total: Int,
        foldersMerged: Int,
        iconsMoved: Int,
        crossPulled: Int,
        shortcutsCleaned: Int,
        headline: String
    ) {
        showOrUpdateHud("🤖 $headline")
        DesktopArrangeCoordinator.updateStatus {
            it.copy(
                isRunning = true,
                currentPage = page,
                totalPages = total,
                foldersMergedCount = foldersMerged,
                iconsMovedCount = iconsMoved,
                crossPagePulledCount = crossPulled,
                shortcutsCleanedCount = shortcutsCleaned,
                stepHeadline = headline
            )
        }
    }

    // =========================================================================
    // Zero-Gap Empty-Slot Compaction Loop on Current Page
    // =========================================================================
    private suspend fun compactCurrentPageZeroGaps(
        pageNumber: Int,
        totalPages: Int,
        screenW: Int,
        screenH: Int,
        installedLabelMap: Map<String, DesktopFolderCategory>,
        pageKnownFolders: MutableMap<GridSlot, DesktopFolderCategory>,
        allowedLaunchers: Set<String>,
        onMoveCounted: () -> Unit
    ): Int {
        val attemptedMoves = HashSet<String>()
        var movedOnThisPage = 0
        var consecutiveNoOp = 0

        for (step in 0 until 32) {
            if (!ensureOnVivoLauncher(allowedLaunchers)) break
            val snap = scanCurrentLauncherPage(screenW, screenH, installedLabelMap, pageKnownFolders)
            if (snap.isLockedToastVisible) return -1

            val move = DesktopGridPlanner.planNextEmptySlotCompactionMove(
                grid = snap.grid,
                items = snap.items,
                attemptedSlotMoves = attemptedMoves
            ) ?: break

            val key = if (move.reason.startsWith("腾出")) {
                "park:${move.item.cleanLabel}:${move.fromSlot}->${move.toEmptySlot}"
            } else {
                "${move.item.cleanLabel}:${move.fromSlot}->${move.toEmptySlot}"
            }
            attemptedMoves.add(key)

            val targetCenter = snap.grid.centerOf(move.toEmptySlot)
            showOrUpdateHud("🤖 第 $pageNumber/$totalPages 屏：排齐「${move.item.cleanLabel.ifBlank { "文件夹" }}」→ ${move.toEmptySlot.row + 1}行${move.toEmptySlot.col + 1}列")

            performEmptySlotMoveGesture(
                srcX = move.item.visualCenterX,
                srcY = move.item.visualCenterY,
                dstX = targetCenter.x,
                dstY = targetCenter.y
            )
            delay(520L)

            val afterSnap = scanCurrentLauncherPage(screenW, screenH, installedLabelMap, pageKnownFolders)
            if (afterSnap.isLockedToastVisible) return -1

            val occupiedAfter = afterSnap.items.any { it.slot == move.toEmptySlot }
            if (occupiedAfter) {
                consecutiveNoOp = 0
                movedOnThisPage++
                pageKnownFolders.remove(move.fromSlot)?.let { cat ->
                    pageKnownFolders[move.toEmptySlot] = cat
                }
                onMoveCounted()
            } else {
                consecutiveNoOp++
                if (consecutiveNoOp >= 3 && movedOnThisPage == 0) {
                    return -1
                }
            }
        }
        return movedOnThisPage
    }

    // =========================================================================
    // Cross-Page Left-Edge Drag & Live Target Placement
    // =========================================================================
    private data class CrossPagePullOutcome(
        val succeeded: Boolean,
        val mergedIntoFolder: Boolean,
        val createdNewFolderCategory: DesktopFolderCategory?
    )

    private suspend fun pullItemLeftAcrossPagesAndPlace(
        item: ScannedDesktopItem,
        hopsLeft: Int,
        expectedLandingPage: Int,
        allowCategoryMergeOnLanding: Boolean,
        screenW: Int,
        screenH: Int,
        installedLabelMap: Map<String, DesktopFolderCategory>,
        landingKnownFolders: MutableMap<GridSlot, DesktopFolderCategory>
    ): CrossPagePullOutcome {
        val finger = ChainedTouchFinger()
        try {
            // 1. Stationary 900ms pickup on srcPage
            if (!finger.pressAndHold(item.visualCenterX, item.visualCenterY, 900L)) {
                return CrossPagePullOutcome(false, false, null)
            }

            // 2. Glide to Vivo BBKLauncher2 left-page scroll zone
            val leftScrollX = (screenW * 0.024f).coerceIn(22f, 46f)
            val scrollY = screenH * 0.45f
            val rearmX = (screenW * 0.12f).coerceAtLeast(110f)

            if (!finger.glideTo(leftScrollX, scrollY, 430L, keepHolding = true)) {
                return CrossPagePullOutcome(false, false, null)
            }

            for (hop in 0 until hopsLeft) {
                // Hold inside left scroll zone for 1060ms so SpringLoadedDragController turns 1 page left
                if (!finger.dwellWhileHolding(1060L)) {
                    return CrossPagePullOutcome(false, false, null)
                }
                if (hop < hopsLeft - 1) {
                    // Briefly step out & back into scroll zone to re-arm Vivo's next page-turn alarm
                    if (!finger.glideTo(rearmX, scrollY, 170L, keepHolding = true)) {
                        return CrossPagePullOutcome(false, false, null)
                    }
                    if (!finger.glideTo(leftScrollX, scrollY, 170L, keepHolding = true)) {
                        return CrossPagePullOutcome(false, false, null)
                    }
                }
            }

            // 3. Move to safe bottom-center workspace holding spot so page settles & icons aren't displaced
            val neutralX = screenW * 0.50f
            val neutralY = screenH * 0.79f
            if (!finger.glideTo(neutralX, neutralY, 280L, keepHolding = true)) {
                return CrossPagePullOutcome(false, false, null)
            }

            // 4. Live-scan arrived page WHILE finger is still holding the dragged item!
            val liveLanding = scanCurrentLauncherPage(
                screenW = screenW,
                screenH = screenH,
                installedLabelMap = installedLabelMap,
                knownFolders = landingKnownFolders
            )

            // Option A: Dragged item is a categorized APP_ICON and landing page already has a matching folder (or matching loose app!)
            if (allowCategoryMergeOnLanding &&
                item.kind == LauncherItemKind.APP_ICON &&
                item.category != null &&
                !DesktopGridPlanner.isSelfSmartTidyApp(item.cleanLabel)
            ) {
                val matchingFolder = liveLanding.items.firstOrNull { cand ->
                    cand.kind == LauncherItemKind.NATIVE_FOLDER &&
                        (landingKnownFolders[cand.slot] ?: cand.category) == item.category &&
                        hypot(cand.visualCenterX - neutralX, cand.visualCenterY - neutralY) > 45f
                }
                if (matchingFolder != null) {
                    finger.glideTo(matchingFolder.visualCenterX, matchingFolder.visualCenterY, 380L, keepHolding = true)
                    finger.holdAndRelease(400L)
                    landingKnownFolders[matchingFolder.slot] = item.category
                    return CrossPagePullOutcome(
                        succeeded = true,
                        mergedIntoFolder = true,
                        createdNewFolderCategory = null
                    )
                }

                val matchingAnchorApp = liveLanding.items.firstOrNull { cand ->
                    cand.kind == LauncherItemKind.APP_ICON &&
                        cand.category == item.category &&
                        cand.cleanLabel != item.cleanLabel &&
                        !DesktopGridPlanner.isSelfSmartTidyApp(cand.cleanLabel) &&
                        hypot(cand.visualCenterX - neutralX, cand.visualCenterY - neutralY) > 45f
                }
                if (matchingAnchorApp != null) {
                    finger.glideTo(matchingAnchorApp.visualCenterX, matchingAnchorApp.visualCenterY, 380L, keepHolding = true)
                    finger.holdAndRelease(420L)
                    landingKnownFolders[matchingAnchorApp.slot] = item.category
                    return CrossPagePullOutcome(
                        succeeded = true,
                        mergedIntoFolder = true,
                        createdNewFolderCategory = item.category
                    )
                }
            }

            // Option B: Drop into the earliest available empty grid slot on the landing page
            val occupied = liveLanding.occupiedSlots()
            val firstEmpty = liveLanding.grid.allSlotsInReadingOrder()
                .firstOrNull { it !in occupied }

            if (firstEmpty != null) {
                val pt = liveLanding.grid.centerOf(firstEmpty)
                finger.glideTo(pt.x, pt.y, 360L, keepHolding = true)
                finger.holdAndRelease(280L)
                if (item.kind == LauncherItemKind.NATIVE_FOLDER && item.category != null) {
                    landingKnownFolders[firstEmpty] = item.category
                }
                return CrossPagePullOutcome(
                    succeeded = true,
                    mergedIntoFolder = false,
                    createdNewFolderCategory = null
                )
            }

            // Fallback release if page unexpectedly had 0 slots
            finger.holdAndRelease(120L)
            return CrossPagePullOutcome(false, false, null)
        } finally {
            finger.ensureReleased()
        }
    }

    // =========================================================================
    // Multi-Phase Chained Touch Gestures (Stationary Pickup -> Glide -> Settle)
    // =========================================================================
    private suspend fun performFolderMergeGesture(
        srcX: Float,
        srcY: Float,
        dstX: Float,
        dstY: Float
    ): Boolean {
        val finger = ChainedTouchFinger()
        return try {
            // Phase 1: 900ms stationary long-press so BBKLauncher2 never misinterprets pickup as page swipe
            if (!finger.pressAndHold(srcX, srcY, 900L)) return false
            // Phase 2: Smooth 460ms glide to exact visual squircle center of anchor icon/folder
            val midX = (srcX + dstX) * 0.5f
            val midY = (srcY + dstY) * 0.5f
            if (!finger.glideViaWaypoint(midX, midY, dstX, dstY, 470L, keepHolding = true)) return false
            // Phase 3: Hold dead-center for 410ms so Vivo's native grey FolderRing opens & accepts merge
            finger.holdAndRelease(410L)
        } finally {
            finger.ensureReleased()
        }
    }

    private suspend fun performEmptySlotMoveGesture(
        srcX: Float,
        srcY: Float,
        dstX: Float,
        dstY: Float
    ): Boolean {
        val finger = ChainedTouchFinger()
        return try {
            if (!finger.pressAndHold(srcX, srcY, 880L)) return false
            val midX = (srcX + dstX) * 0.5f
            val midY = (srcY + dstY) * 0.5f
            if (!finger.glideViaWaypoint(midX, midY, dstX, dstY, 440L, keepHolding = true)) return false
            finger.holdAndRelease(280L)
        } finally {
            finger.ensureReleased()
        }
    }

    private inner class ChainedTouchFinger {
        private var curX = 0f
        private var curY = 0f
        private var activeStroke: StrokeDescription? = null

        suspend fun pressAndHold(x: Float, y: Float, holdMs: Long): Boolean {
            val endX = x + 0.4f
            val endY = y + 0.4f
            val path = Path().apply {
                moveTo(x, y)
                lineTo(endX, endY)
            }
            val stroke = StrokeDescription(path, 0L, holdMs, true)
            val ok = dispatchSingleStroke(stroke)
            if (ok) {
                curX = endX
                curY = endY
                activeStroke = stroke
            }
            return ok
        }

        suspend fun glideTo(targetX: Float, targetY: Float, durationMs: Long, keepHolding: Boolean): Boolean {
            val prev = activeStroke ?: return false
            val nx = if (abs(targetX - curX) < 0.2f) targetX + 0.3f else targetX
            val ny = if (abs(targetY - curY) < 0.2f) targetY + 0.3f else targetY
            val path = Path().apply {
                moveTo(curX, curY)
                lineTo(nx, ny)
            }
            val next = prev.continueStroke(path, 0L, durationMs, keepHolding)
            val ok = dispatchSingleStroke(next)
            if (ok) {
                curX = nx
                curY = ny
                activeStroke = if (keepHolding) next else null
            } else {
                activeStroke = null
            }
            return ok
        }

        suspend fun glideViaWaypoint(
            midX: Float,
            midY: Float,
            targetX: Float,
            targetY: Float,
            durationMs: Long,
            keepHolding: Boolean
        ): Boolean {
            val prev = activeStroke ?: return false
            val path = Path().apply {
                moveTo(curX, curY)
                lineTo(midX, midY)
                lineTo(targetX, targetY)
            }
            val next = prev.continueStroke(path, 0L, durationMs, keepHolding)
            val ok = dispatchSingleStroke(next)
            if (ok) {
                curX = targetX
                curY = targetY
                activeStroke = if (keepHolding) next else null
            } else {
                activeStroke = null
            }
            return ok
        }

        suspend fun dwellWhileHolding(dwellMs: Long): Boolean {
            return glideTo(curX + 0.4f, curY + 0.2f, dwellMs, keepHolding = true)
        }

        suspend fun holdAndRelease(dwellMs: Long): Boolean {
            val prev = activeStroke ?: return false
            val endX = curX + 0.3f
            val endY = curY + 0.3f
            val path = Path().apply {
                moveTo(curX, curY)
                lineTo(endX, endY)
            }
            val finalStroke = prev.continueStroke(path, 0L, dwellMs, false)
            activeStroke = null
            return dispatchSingleStroke(finalStroke)
        }

        fun ensureReleased() {
            val prev = activeStroke ?: return
            activeStroke = null
            runCatching {
                val path = Path().apply {
                    moveTo(curX, curY)
                    lineTo(curX + 0.2f, curY + 0.2f)
                }
                val release = prev.continueStroke(path, 0L, 25L, false)
                val gesture = GestureDescription.Builder().addStroke(release).build()
                dispatchGesture(gesture, null, null)
            }
        }
    }

    private suspend fun dispatchSingleStroke(stroke: StrokeDescription): Boolean =
        suspendCancellableCoroutine { cont ->
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val accepted = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                mainHandler
            )
            if (!accepted && cont.isActive) {
                cont.resume(false)
            }
        }

    private suspend fun dispatchSimpleTap(x: Float, y: Float): Boolean {
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 0.5f, y + 0.5f)
        }
        return dispatchSingleStroke(StrokeDescription(path, 0L, 85L, false))
    }

    private suspend fun dispatchHorizontalPageSwipe(
        fromX: Float,
        toX: Float,
        y: Float
    ): Boolean {
        val path = Path().apply {
            moveTo(fromX, y)
            lineTo(toX, y)
        }
        return dispatchSingleStroke(StrokeDescription(path, 0L, 240L, false))
    }

    // =========================================================================
    // Page Navigation & Rewind on Vivo BBKLauncher2
    // =========================================================================
    private suspend fun rewindToPageOne(
        screenW: Int,
        screenH: Int,
        allowedLaunchers: Set<String>
    ) {
        for (attempt in 0 until 15) {
            if (!ensureOnVivoLauncher(allowedLaunchers)) return
            val root = rootInActiveWindow ?: return
            val pagePair = findPageIndicatorInTree(root, screenH)
            val cur = pagePair?.first ?: return
            if (cur <= 1) return
            // Swipe finger left-to-right to go to earlier page (strictly only when cur > 1 so we NEVER enter Jovi -1 screen!)
            dispatchHorizontalPageSwipe(
                fromX = screenW * 0.18f,
                toX = screenW * 0.84f,
                y = screenH * 0.48f
            )
            delay(420L)
        }
    }

    private suspend fun navigateToPage(
        targetPage: Int,
        screenW: Int,
        screenH: Int,
        installedLabelMap: Map<String, DesktopFolderCategory>,
        allowedLaunchers: Set<String>
    ): Boolean {
        for (step in 0 until 16) {
            if (!ensureOnVivoLauncher(allowedLaunchers)) return false
            val snap = scanCurrentLauncherPage(screenW, screenH, installedLabelMap, emptyMap())
            val cur = snap.currentPage
            val total = snap.totalPages
            if (total != null && targetPage > total) return false

            if (cur != null) {
                if (cur == targetPage) return true
                if (cur < targetPage) {
                    dispatchHorizontalPageSwipe(
                        fromX = screenW * 0.84f,
                        toX = screenW * 0.16f,
                        y = screenH * 0.48f
                    )
                } else if (cur > 1) {
                    dispatchHorizontalPageSwipe(
                        fromX = screenW * 0.16f,
                        toX = screenW * 0.84f,
                        y = screenH * 0.48f
                    )
                }
                delay(460L)
            } else {
                // Fallback when page indicator is hidden: single forward step if step == 0 and targetPage > 1
                if (step == 0 && targetPage > 1) {
                    dispatchHorizontalPageSwipe(
                        fromX = screenW * 0.84f,
                        toX = screenW * 0.16f,
                        y = screenH * 0.48f
                    )
                    delay(480L)
                }
                return true
            }
        }
        return false
    }

    // =========================================================================
    // Native Vivo Folder Auto-Naming & Legacy Shortcut Removal Helpers
    // =========================================================================
    private fun isVivoFolderCurrentlyOpen(): Boolean {
        val root = rootInActiveWindow ?: return false
        return findFirstNode(root) { node ->
            val id = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            val cls = node.className?.toString()?.lowercase(Locale.ROOT).orEmpty()
            (node.isEditable && cls.contains("edittext")) ||
                id.contains("folder_name") ||
                id.contains("folder_content") ||
                id.contains("open_folder")
        } != null
    }

    private suspend fun tryOpenAndNameVivoFolder(
        folderX: Float,
        folderY: Float,
        folderTitle: String
    ) {
        dispatchSimpleTap(folderX, folderY)
        delay(520L)
        trySetTitleInsideOpenFolder(folderTitle)
        closeOpenFolderBackToWorkspace()
    }

    private suspend fun trySetTitleInsideOpenFolder(folderTitle: String): Boolean {
        val root = rootInActiveWindow ?: return false
        var editNode = findFirstNode(root) { node ->
            val id = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            val cls = node.className?.toString()?.lowercase(Locale.ROOT).orEmpty()
            node.isEditable || cls.contains("edittext") || id.contains("folder_name") || id.contains("folder_title")
        }

        if (editNode == null) {
            // In OriginOS open folder view, tapping the header title text ("文件夹") activates the EditText
            val headerTitleNode = findFirstNode(root) { node ->
                val txt = (node.text?.toString() ?: node.contentDescription?.toString()).orEmpty().trim()
                (txt == "文件夹" || txt == "未命名文件夹" || txt == "编辑名称") && node.isClickable
            }
            if (headerTitleNode != null) {
                headerTitleNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                delay(340L)
                val refreshedRoot = rootInActiveWindow
                if (refreshedRoot != null) {
                    editNode = findFirstNode(refreshedRoot) { n ->
                        n.isEditable || n.className?.toString()?.contains("EditText", ignoreCase = true) == true
                    }
                }
            }
        }

        if (editNode != null) {
            val args = Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    folderTitle
                )
            }
            val ok = editNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (!ok && editNode.isClickable) {
                editNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                delay(260L)
                rootInActiveWindow?.let { r2 ->
                    findFirstNode(r2) { it.isEditable }?.performAction(
                        AccessibilityNodeInfo.ACTION_SET_TEXT,
                        args
                    )
                }
            }
            delay(220L)
            return true
        }
        return false
    }

    private suspend fun closeOpenFolderBackToWorkspace() {
        performGlobalAction(GLOBAL_ACTION_BACK)
        delay(420L)
        if (isVivoFolderCurrentlyOpen()) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            delay(420L)
        }
    }

    private suspend fun tryRemoveLegacyShortcutFromDesktop(legacyItem: ScannedDesktopItem): Boolean {
        // Long-press stationary without moving (640ms, willContinue = false) to open Vivo's shortcut popup menu
        val path = Path().apply {
            moveTo(legacyItem.visualCenterX, legacyItem.visualCenterY)
            lineTo(legacyItem.visualCenterX + 0.4f, legacyItem.visualCenterY + 0.4f)
        }
        if (!dispatchSingleStroke(StrokeDescription(path, 0L, 640L, false))) return false
        delay(450L)

        val root = rootInActiveWindow ?: return false
        // Strictly match ONLY shortcut removal actions ("移除", "从桌面移除", "删除快捷方式", "删除"), NEVER "卸载"!
        val removeMenuNode = findFirstNode(root) { node ->
            val label = (node.text?.toString() ?: node.contentDescription?.toString()).orEmpty().trim()
            !label.contains("卸载") && (
                label == "移除" ||
                    label == "删除" ||
                    label == "从桌面移除" ||
                    label == "删除快捷方式"
                )
        }

        if (removeMenuNode != null) {
            val clicked = clickNodeOrParent(removeMenuNode)
            delay(380L)
            // Confirm dialog if Vivo prompts "确定从桌面移除..."
            rootInActiveWindow?.let { confirmRoot ->
                val confirmBtn = findFirstNode(confirmRoot) { n ->
                    val t = (n.text?.toString() ?: n.contentDescription?.toString()).orEmpty().trim()
                    !t.contains("卸载") && (t == "移除" || t == "删除" || t == "确定")
                }
                if (confirmBtn != null) {
                    clickNodeOrParent(confirmBtn)
                    delay(320L)
                }
            }
            return clicked
        } else {
            // Dismiss popup cleanly
            performGlobalAction(GLOBAL_ACTION_BACK)
            delay(280L)
            return false
        }
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 4) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            cur = cur.parent
            depth++
        }
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            // Fallback coordinate tap handled synchronously not needed when parent is clickable
        }
        return false
    }

    // =========================================================================
    // Live BBKLauncher2 Accessibility Tree Scanner
    // =========================================================================
    private data class LauncherPageSnapshot(
        val currentPage: Int?,
        val totalPages: Int?,
        val grid: CalibratedLauncherGrid,
        val items: List<ScannedDesktopItem>,
        val isLockedToastVisible: Boolean,
        val signature: String
    ) {
        fun occupiedSlots(): Set<GridSlot> {
            val set = HashSet<GridSlot>()
            for (item in items) {
                set.addAll(item.occupiedSlots)
            }
            return set
        }

        fun mergeableCategories(knownFolders: Map<GridSlot, DesktopFolderCategory>): Set<DesktopFolderCategory> {
            val cats = HashSet<DesktopFolderCategory>()
            for (item in items) {
                if (item.kind == LauncherItemKind.NATIVE_FOLDER) {
                    (knownFolders[item.slot] ?: item.category)?.let { cats.add(it) }
                } else if (item.kind == LauncherItemKind.APP_ICON &&
                    item.category != null &&
                    !DesktopGridPlanner.isSelfSmartTidyApp(item.cleanLabel)
                ) {
                    cats.add(item.category)
                }
            }
            return cats
        }
    }

    private data class RawCandidateNode(
        val bounds: ScreenBox,
        val visualCenter: ScreenPt,
        val rawText: String,
        val cleanLabel: String,
        val isFolderLike: Boolean,
        val isMultiCellObstacle: Boolean
    )

    private fun scanCurrentLauncherPage(
        screenW: Int,
        screenH: Int,
        installedLabelMap: Map<String, DesktopFolderCategory>,
        knownFolders: Map<GridSlot, DesktopFolderCategory>
    ): LauncherPageSnapshot {
        val root = rootInActiveWindow
        if (root == null) {
            val fallbackGrid = DesktopGridPlanner.calibrateVivoGrid(screenW, screenH, emptyList())
            return LauncherPageSnapshot(null, null, fallbackGrid, emptyList(), false, "empty")
        }

        var lockedDetected = false
        val pagePair = findPageIndicatorInTree(root, screenH)
        val candidates = ArrayList<RawCandidateNode>()

        val wsTop = screenH * 0.062f
        val wsBottom = screenH * 0.818f
        val wsLeft = screenW * 0.03f
        val wsRight = screenW * 0.97f

        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null || !node.isVisibleToUser) return

            val selfText = buildString {
                node.text?.let { append(it).append(' ') }
                node.contentDescription?.let { append(it) }
            }.trim()

            if (selfText.contains("桌面已锁定") || selfText.contains("桌面布局已锁定") || selfText.contains("当前布局已锁定")) {
                lockedDetected = true
            }

            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() <= 0 || rect.height() <= 0) return
            val sBox = ScreenBox(rect.left, rect.top, rect.right, rect.bottom)

            val cx = rect.exactCenterX()
            val cy = rect.exactCenterY()
            val wRatio = rect.width().toFloat() / screenW
            val hRatio = rect.height().toFloat() / screenH
            val cls = node.className?.toString()?.lowercase(Locale.ROOT).orEmpty()
            val viewId = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()

            // Full-screen / page containers: recurse into children
            if (wRatio > 0.86f && hRatio > 0.48f) {
                for (i in 0 until node.childCount) {
                    traverse(node.getChild(i))
                }
                return
            }

            val insideWorkspace = cy in wsTop..wsBottom && cx in wsLeft..wsRight &&
                rect.left >= -screenW * 0.06f && rect.right <= screenW * 1.06f

            if (insideWorkspace) {
                // Case 1: Multi-cell AppWidget or OriginOS 2x2 Large Folder (mark occupied cells as fixed obstacles!)
                val isAppWidgetHost = cls.contains("appwidget") || viewId.contains("widget")
                val isMultiCellSize = (wRatio > 0.33f || hRatio > 0.165f) && hRatio < 0.55f
                if (isAppWidgetHost || (isMultiCellSize && (node.isClickable || node.isLongClickable || cls.contains("folder") || cls.contains("widget")))) {
                    val label = collectNodeReadableLabel(node)
                    candidates.add(
                        RawCandidateNode(
                            bounds = sBox,
                            visualCenter = ScreenPt(cx, cy),
                            rawText = label,
                            cleanLabel = DesktopGridPlanner.cleanDesktopNodeLabel(label),
                            isFolderLike = false,
                            isMultiCellObstacle = true
                        )
                    )
                    // Do not recurse into widget's internal buttons/icons!
                    return
                }

                // Case 2: Standard 1x1 Desktop App Icon or 1x1 Vivo Native Folder
                val is1x1Size = wRatio in 0.095f..0.31f && hRatio in 0.045f..0.158f
                val interactiveOrNamed = node.isClickable || node.isLongClickable ||
                    cls.contains("folder") || cls.contains("bubble") || selfText.isNotEmpty()

                if (is1x1Size && interactiveOrNamed) {
                    val fullLabel = collectNodeReadableLabel(node)
                    val clean = DesktopGridPlanner.cleanDesktopNodeLabel(fullLabel)
                    val folderSignal = cls.contains("folder") ||
                        viewId.contains("folder") ||
                        fullLabel.startsWith("文件夹") ||
                        fullLabel.contains("未命名文件夹") ||
                        (clean.isEmpty() && countVisibleMiniChildren(node, screenW) >= 2)

                    if (clean.isNotEmpty() || folderSignal || (node.isClickable && node.isLongClickable)) {
                        candidates.add(
                            RawCandidateNode(
                                bounds = sBox,
                                visualCenter = DesktopGridPlanner.computeIconVisualCenter(sBox),
                                rawText = fullLabel,
                                cleanLabel = clean,
                                isFolderLike = folderSignal,
                                isMultiCellObstacle = false
                            )
                        )
                        // Stop recursing into this 1x1 item's mini preview icons or badge views!
                        return
                    }
                }
            }

            for (i in 0 until node.childCount) {
                traverse(node.getChild(i))
            }
        }

        traverse(root)

        val observed1x1Centers = candidates
            .filter { !it.isMultiCellObstacle }
            .map { it.visualCenter }

        val grid = DesktopGridPlanner.calibrateVivoGrid(
            screenWidth = screenW,
            screenHeight = screenH,
            observed1x1Centers = observed1x1Centers
        )

        val finalItems = ArrayList<ScannedDesktopItem>()
        val obstacleSlots = HashSet<GridSlot>()

        // 1. Register fixed multi-cell widgets / 2x2 large folders first
        for ((idx, obs) in candidates.filter { it.isMultiCellObstacle }.withIndex()) {
            val covered = grid.slotsOverlappedBy(obs.bounds)
            obstacleSlots.addAll(covered)
            val anchorSlot = covered.minOrNull() ?: grid.snapToSlot(obs.visualCenter.x, obs.visualCenter.y)
            finalItems.add(
                ScannedDesktopItem(
                    idKey = "widget_${idx}_$anchorSlot",
                    rawLabel = obs.rawText,
                    cleanLabel = obs.cleanLabel.ifBlank { "桌面组件" },
                    kind = LauncherItemKind.FIXED_WIDGET_OR_LARGE_FOLDER,
                    category = null,
                    bounds = obs.bounds,
                    visualCenterX = obs.visualCenter.x,
                    visualCenterY = obs.visualCenter.y,
                    slot = anchorSlot,
                    occupiedSlots = covered
                )
            )
        }

        // 2. Deduplicate 1x1 items per grid slot
        val best1x1BySlot = LinkedHashMap<GridSlot, RawCandidateNode>()
        for (cand in candidates.filter { !it.isMultiCellObstacle }) {
            val slot = grid.snapToSlot(cand.visualCenter.x, cand.visualCenter.y)
            if (slot in obstacleSlots) continue
            val prev = best1x1BySlot[slot]
            if (prev == null ||
                (cand.isFolderLike && !prev.isFolderLike) ||
                (cand.cleanLabel.isNotEmpty() && prev.cleanLabel.isEmpty())
            ) {
                best1x1BySlot[slot] = cand
            }
        }

        for ((slot, cand) in best1x1BySlot) {
            val isKnownSessionFolder = slot in knownFolders
            val isFolder = cand.isFolderLike || isKnownSessionFolder
            val kind = when {
                isFolder -> LauncherItemKind.NATIVE_FOLDER
                cand.cleanLabel in DesktopGridPlanner.LEGACY_SHORTCUT_LABELS ->
                    LauncherItemKind.LEGACY_SMARTTIDY_SHORTCUT
                else -> LauncherItemKind.APP_ICON
            }

            val category: DesktopFolderCategory? = when (kind) {
                LauncherItemKind.NATIVE_FOLDER -> {
                    knownFolders[slot] ?: DesktopGridPlanner.inferExistingFolderCategory(cand.cleanLabel)
                }
                LauncherItemKind.APP_ICON -> {
                    if (cand.cleanLabel.isNotEmpty() && !DesktopGridPlanner.isSelfSmartTidyApp(cand.cleanLabel)) {
                        DesktopGridPlanner.resolveAppCategoryByLabel(cand.cleanLabel, installedLabelMap)
                    } else {
                        null
                    }
                }
                else -> null
            }

            finalItems.add(
                ScannedDesktopItem(
                    idKey = "${kind.name}_${slot.col}_${slot.row}_${cand.cleanLabel}",
                    rawLabel = cand.rawText,
                    cleanLabel = cand.cleanLabel,
                    kind = kind,
                    category = category,
                    bounds = cand.bounds,
                    visualCenterX = cand.visualCenter.x,
                    visualCenterY = cand.visualCenter.y,
                    slot = slot,
                    occupiedSlots = setOf(slot)
                )
            )
        }

        val sortedItems = finalItems.sortedBy { it.slot }
        val sig = sortedItems.joinToString("|") { "${it.kind.ordinal}:${it.cleanLabel}@${it.slot.col},${it.slot.row}" }

        return LauncherPageSnapshot(
            currentPage = pagePair?.first,
            totalPages = pagePair?.second,
            grid = grid,
            items = sortedItems,
            isLockedToastVisible = lockedDetected,
            signature = sig
        )
    }

    /**
     * Extracts page indicator ("4/11" or "第4页，共11页") strictly from the bottom page-indicator band
     * (0.77*H .. 0.90*H) so top clock/calendar widgets ("12/29") are never mistaken for page numbers!
     */
    private fun findPageIndicatorInTree(root: AccessibilityNodeInfo, screenH: Int): Pair<Int, Int>? {
        val minY = screenH * 0.77f
        val maxY = screenH * 0.90f
        var found: Pair<Int, Int>? = null

        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null || found != null || !node.isVisibleToUser) return
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val cy = rect.exactCenterY()
            if (cy in minY..maxY) {
                val t1 = node.text?.toString().orEmpty()
                val t2 = node.contentDescription?.toString().orEmpty()
                DesktopGridPlanner.parsePageIndicatorText(t1)?.let {
                    found = it
                    return
                }
                DesktopGridPlanner.parsePageIndicatorText(t2)?.let {
                    found = it
                    return
                }
            }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i))
            }
        }
        walk(root)
        return found
    }

    private fun collectNodeReadableLabel(node: AccessibilityNodeInfo): String {
        val parts = ArrayList<String>(4)
        fun gather(cur: AccessibilityNodeInfo?, depth: Int) {
            if (cur == null || depth > 4) return
            cur.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }
            cur.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }
            for (i in 0 until cur.childCount) {
                gather(cur.getChild(i), depth + 1)
            }
        }
        gather(node, 0)
        if (parts.isEmpty()) return ""
        // Ignore pure 1-2 digit unread badge numbers ("3", "99+") when an actual app name is also present
        val pureBadgeRegex = Regex("""^\d{1,2}\+?$""")
        val nonBadge = parts.firstOrNull { !pureBadgeRegex.matches(it) }
        return nonBadge ?: parts.first()
    }

    private fun countVisibleMiniChildren(node: AccessibilityNodeInfo, screenW: Int): Int {
        var count = 0
        fun walk(cur: AccessibilityNodeInfo?, depth: Int) {
            if (cur == null || depth > 3) return
            if (depth > 0 && cur.isVisibleToUser) {
                val r = Rect()
                cur.getBoundsInScreen(r)
                if (r.width() in 8..(screenW * 0.085f).toInt()) {
                    count++
                }
            }
            for (i in 0 until cur.childCount) {
                walk(cur.getChild(i), depth + 1)
            }
        }
        walk(node, 0)
        return count
    }

    // =========================================================================
    // Launcher Foreground Detection & Top Non-Blocking HUD Pill
    // =========================================================================
    private fun resolveAllowedLauncherPackages(): Set<String> {
        val pkgs = HashSet<String>(
            listOf(
                "com.bbk.launcher2",
                "com.vivo.launcher",
                "com.android.launcher3",
                "com.vivo.hiboard"
            )
        )
        runCatching {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val ri = packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            ri?.activityInfo?.packageName?.let { pkgs.add(it) }
        }
        return pkgs
    }

    private suspend fun ensureOnVivoLauncher(allowedLaunchers: Set<String>): Boolean {
        for (wait in 0 until 6) {
            val pkg = rootInActiveWindow?.packageName?.toString().orEmpty()
            if (pkg in allowedLaunchers || pkg == "com.android.systemui" || pkg.contains("inputmethod")) {
                if (pkg == "com.vivo.hiboard") {
                    // Accidentally on Jovi -1 screen: press HOME once to snap straight back to Page 1!
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    delay(500L)
                    continue
                }
                return true
            }
            delay(250L)
        }
        return false
    }

    private fun getRealScreenSize(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun showOrUpdateHud(message: String) {
        mainHandler.post {
            val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
            val existingText = hudTextView
            if (hudContainer != null && existingText != null) {
                existingText.text = message
                return@post
            }

            val density = resources.displayMetrics.density
            fun dp(v: Int): Int = (v * density).toInt()
            val (_, screenH) = getRealScreenSize()

            val pillBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#EB0F172A"))
                setStroke(dp(1), Color.parseColor("#9938BDF8"))
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = pillBg
                setPadding(dp(12), dp(6), dp(8), dp(6))
                elevation = dp(10).toFloat()
            }

            val msgTv = TextView(this).apply {
                text = message
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                maxWidth = dp(245)
                ellipsize = android.text.TextUtils.TruncateAt.END
            }

            val stopBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#EF4444"))
            }

            val stopTv = TextView(this).apply {
                text = "⏹ 停止"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                background = stopBg
                setPadding(dp(8), dp(3), dp(8), dp(3))
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(8)
                }
                layoutParams = lp
                setOnClickListener {
                    stopArranging("已手动点击停止桌面整理")
                }
            }

            row.addView(msgTv)
            row.addView(stopTv)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                // Placed in the empty margin right below status bar & above Row 0 icons (0.078*H)
                y = (screenH * 0.036f).toInt().coerceAtLeast(dp(34))
            }

            runCatching {
                wm.addView(row, params)
                hudContainer = row
                hudTextView = msgTv
            }
        }
    }

    private fun hideHud() {
        mainHandler.post {
            val view = hudContainer ?: return@post
            hudContainer = null
            hudTextView = null
            val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            runCatching { wm?.removeView(view) }
        }
    }

    companion object {
        @Volatile
        private var instance: OriginOsDesktopArrangeService? = null

        fun isServiceEnabled(context: Context): Boolean {
            if (instance != null) return true
            val expected = ComponentName(context, OriginOsDesktopArrangeService::class.java)
            val enabledSetting = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            if (enabledSetting.split(':').any { ComponentName.unflattenFromString(it) == expected }) {
                return true
            }
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            return am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                ?.any { it.resolveInfo?.serviceInfo?.packageName == context.packageName } == true
        }

        fun openAccessibilitySettings(context: Context) {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }

        fun triggerStart(config: DesktopArrangeConfig): Boolean {
            val svc = instance ?: return false
            svc.startArranging(config)
            return true
        }

        fun triggerStop() {
            instance?.stopArranging("已手动停止桌面整理")
        }

        private fun findFirstNode(
            root: AccessibilityNodeInfo?,
            predicate: (AccessibilityNodeInfo) -> Boolean
        ): AccessibilityNodeInfo? {
            if (root == null) return null
            if (predicate(root)) return root
            for (i in 0 until root.childCount) {
                val found = findFirstNode(root.getChild(i), predicate)
                if (found != null) return found
            }
            return null
        }
    }
}
