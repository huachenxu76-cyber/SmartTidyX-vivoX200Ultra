package com.vivox.smarttidy.desktop

import com.vivox.smarttidy.engine.DesktopFolderCategory
import com.vivox.smarttidy.engine.DesktopOrganizerEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.abs

data class ScreenPt(
    val x: Float,
    val y: Float
)

data class ScreenBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    fun width(): Int = right - left
    fun height(): Int = bottom - top
    fun exactCenterX(): Float = (left + right) * 0.5f
    fun exactCenterY(): Float = (top + bottom) * 0.5f
}

enum class DesktopArrangeMode(
    val title: String,
    val subtitle: String
) {
    FULL_CROSS_PAGE_CONSOLIDATE(
        title = "全盘跨屏自动归类建夹 + 往前屏紧凑摆齐（推荐）",
        subtitle = "自动将分散在 10+ 屏的同类应用合并进 vivo 原生文件夹，并把后屏零散图标往前屏集中补齐空洞"
    ),
    IN_PAGE_GROUP_AND_COMPACT(
        title = "各屏原位同类合并建夹 + 当屏左对齐填平空缺",
        subtitle = "不跨屏搬运，仅在每一屏内部将同类应用归入 vivo 原生文件夹，并从左上角起整齐排满"
    ),
    COMPACT_GAPS_ONLY(
        title = "仅自动填平桌面空洞摆整齐（不新建文件夹）",
        subtitle = "保持现有图标与文件夹结构，自动将每一屏中间的空位按行列顺序紧凑对齐"
    )
}

data class DesktopArrangeConfig(
    val mode: DesktopArrangeMode = DesktopArrangeMode.FULL_CROSS_PAGE_CONSOLIDATE,
    val protectFirstPage: Boolean = true,
    val autoNameFolders: Boolean = true,
    val removeLegacyShortcutBoxes: Boolean = true
)

data class DesktopArrangeStatus(
    val isRunning: Boolean = false,
    val currentPage: Int = 0,
    val totalPages: Int = 0,
    val foldersMergedCount: Int = 0,
    val iconsMovedCount: Int = 0,
    val crossPagePulledCount: Int = 0,
    val shortcutsCleanedCount: Int = 0,
    val stepHeadline: String = "待命：授权无障碍后点击按钮，直接自动把 vivo 原生桌面归纳摆齐",
    val finishedSummary: String? = null,
    val warningMessage: String? = null
)

object DesktopArrangeCoordinator {
    private val _config = MutableStateFlow(DesktopArrangeConfig())
    val config: StateFlow<DesktopArrangeConfig> = _config.asStateFlow()

    private val _status = MutableStateFlow(DesktopArrangeStatus())
    val status: StateFlow<DesktopArrangeStatus> = _status.asStateFlow()

    fun updateConfig(transform: (DesktopArrangeConfig) -> DesktopArrangeConfig) {
        _config.value = transform(_config.value)
    }

    fun updateStatus(transform: (DesktopArrangeStatus) -> DesktopArrangeStatus) {
        _status.value = transform(_status.value)
    }
}

enum class LauncherItemKind {
    APP_ICON,
    NATIVE_FOLDER,
    LEGACY_SMARTTIDY_SHORTCUT,
    FIXED_WIDGET_OR_LARGE_FOLDER
}

data class GridSlot(
    val col: Int,
    val row: Int
) : Comparable<GridSlot> {
    override fun compareTo(other: GridSlot): Int {
        return if (row != other.row) row.compareTo(other.row) else col.compareTo(other.col)
    }
}

data class ScannedDesktopItem(
    val idKey: String,
    val rawLabel: String,
    val cleanLabel: String,
    val kind: LauncherItemKind,
    val category: DesktopFolderCategory?,
    val bounds: ScreenBox,
    val visualCenterX: Float,
    val visualCenterY: Float,
    val slot: GridSlot,
    val occupiedSlots: Set<GridSlot> = setOf(slot)
)

data class CalibratedLauncherGrid(
    val cols: Int,
    val rows: Int,
    val colCentersPx: FloatArray,
    val rowCentersPx: FloatArray,
    val cellWidthPx: Float,
    val cellHeightPx: Float
) {
    fun centerOf(slot: GridSlot): ScreenPt {
        val cx = colCentersPx[slot.col.coerceIn(0, cols - 1)]
        val cy = rowCentersPx[slot.row.coerceIn(0, rows - 1)]
        return ScreenPt(cx, cy)
    }

    fun snapToSlot(x: Float, y: Float): GridSlot {
        var bestCol = 0
        var bestDx = Float.MAX_VALUE
        for (c in 0 until cols) {
            val d = abs(x - colCentersPx[c])
            if (d < bestDx) {
                bestDx = d
                bestCol = c
            }
        }
        var bestRow = 0
        var bestDy = Float.MAX_VALUE
        for (r in 0 until rows) {
            val d = abs(y - rowCentersPx[r])
            if (d < bestDy) {
                bestDy = d
                bestRow = r
            }
        }
        return GridSlot(bestCol, bestRow)
    }

    fun slotsOverlappedBy(rect: ScreenBox): Set<GridSlot> {
        val hit = LinkedHashSet<GridSlot>()
        val padX = cellWidthPx * 0.18f
        val padY = cellHeightPx * 0.18f
        for (r in 0 until rows) {
            val ry = rowCentersPx[r]
            if (ry < rect.top - padY || ry > rect.bottom + padY) continue
            for (c in 0 until cols) {
                val cx = colCentersPx[c]
                if (cx >= rect.left - padX && cx <= rect.right + padX) {
                    hit.add(GridSlot(c, r))
                }
            }
        }
        if (hit.isEmpty()) {
            hit.add(snapToSlot(rect.exactCenterX(), rect.exactCenterY()))
        }
        return hit
    }

    fun allSlotsInReadingOrder(): List<GridSlot> {
        val list = ArrayList<GridSlot>(cols * rows)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                list.add(GridSlot(c, r))
            }
        }
        return list
    }
}

data class PlannedFolderMerge(
    val sourceItem: ScannedDesktopItem,
    val targetAnchor: ScannedDesktopItem,
    val category: DesktopFolderCategory,
    val createsNewFolder: Boolean
)

data class PlannedEmptySlotMove(
    val item: ScannedDesktopItem,
    val fromSlot: GridSlot,
    val toEmptySlot: GridSlot,
    val reason: String
)

object DesktopGridPlanner {

    // Exact measured vivo X200 Ultra OriginOS 5 (4x7 workspace grid) normalized slot centers
    val VIVO_X200_ULTRA_4COL_RATIOS = floatArrayOf(0.1570f, 0.3857f, 0.6143f, 0.8430f)
    val VIVO_X200_ULTRA_5COL_RATIOS = floatArrayOf(0.132f, 0.316f, 0.500f, 0.684f, 0.868f)
    val VIVO_X200_ULTRA_6ROW_RATIOS = floatArrayOf(0.122f, 0.245f, 0.368f, 0.491f, 0.614f, 0.737f)
    val VIVO_X200_ULTRA_7ROW_RATIOS = floatArrayOf(
        0.1140f, 0.2227f, 0.3314f, 0.4401f, 0.5488f, 0.6575f, 0.7662f
    )

    val LEGACY_SHORTCUT_LABELS = setOf(
        "社交高频", "支付金融", "办公与AI", "购物生活",
        "影音娱乐", "出行导航", "游戏空间", "系统工具", "低频收纳"
    )

    private val BADGE_SUFFIX_REGEX = Regex(
        """[,，、\s:：·\-]+(\d+\+?\s*(条|个)?(未读|新?通知|新?消息|提醒)|有新?(通知|消息|版本)|未读消息).*$"""
    )

    private val PAGE_SLICE_REGEX = Regex("""(?<!\d)(\d{1,2})\s*/\s*(\d{1,2})(?!\d)""")
    private val PAGE_CN_REGEX = Regex("""第\s*(\d{1,2})\s*[页屏].*?共?\s*(\d{1,2})\s*[页屏]""")

    fun cleanDesktopNodeLabel(raw: String): String {
        val singleLine = raw.replace('\n', ' ').replace('\r', ' ').trim()
        if (singleLine.isEmpty()) return ""
        val withoutFolderPrefix = singleLine
            .removePrefix("文件夹：")
            .removePrefix("文件夹:")
            .trim()
        val stripped = BADGE_SUFFIX_REGEX.replace(withoutFolderPrefix, "").trim()
        return stripped.ifEmpty { singleLine }
    }

    fun parsePageIndicatorText(raw: String): Pair<Int, Int>? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        PAGE_CN_REGEX.find(text)?.let { m ->
            val cur = m.groupValues[1].toIntOrNull() ?: return@let
            val total = m.groupValues[2].toIntOrNull() ?: return@let
            if (cur in 1..30 && total in 1..30 && cur <= total) return cur to total
        }
        PAGE_SLICE_REGEX.find(text)?.let { m ->
            val cur = m.groupValues[1].toIntOrNull() ?: return@let
            val total = m.groupValues[2].toIntOrNull() ?: return@let
            if (cur in 1..30 && total in 1..30 && cur <= total) return cur to total
        }
        return null
    }

    fun computeIconVisualCenter(bounds: ScreenBox): ScreenPt {
        val cx = bounds.exactCenterX()
        // When icon labels are visible underneath the squircle, BubbleTextView height > 1.18 * width;
        // aim squarely at the upper icon squircle center so Vivo's FolderRing triggers reliably!
        val cy = if (bounds.height() > bounds.width() * 1.18f) {
            bounds.top + bounds.height() * 0.42f
        } else {
            bounds.exactCenterY()
        }
        return ScreenPt(cx, cy)
    }

    /**
     * Dynamically calibrates the launcher workspace grid (4x7 default on vivo X200 Ultra,
     * also auto-detecting 5x6 / 4x6 if user customized OriginOS desktop grid size).
     */
    fun calibrateVivoGrid(
        screenWidth: Int,
        screenHeight: Int,
        observed1x1Centers: List<ScreenPt>
    ): CalibratedLauncherGrid {
        val w = screenWidth.coerceAtLeast(720).toFloat()
        val h = screenHeight.coerceAtLeast(1400).toFloat()

        // Detect whether user runs 5 columns or Vivo's standard 4 columns
        val distinctXClusters = clusterCoordinates(
            values = observed1x1Centers.map { it.x },
            mergeThreshold = w * 0.09f
        )
        val cols = if (distinctXClusters.size >= 5) 5 else 4
        val defaultColRatios = if (cols == 5) VIVO_X200_ULTRA_5COL_RATIOS else VIVO_X200_ULTRA_4COL_RATIOS

        // Detect 6 rows vs Vivo X200 Ultra standard 7 rows
        val distinctYClusters = clusterCoordinates(
            values = observed1x1Centers.map { it.y },
            mergeThreshold = h * 0.048f
        )
        val minPitchY = if (distinctYClusters.size >= 2) {
            distinctYClusters.zipWithNext { a, b -> b - a }.minOrNull() ?: (h * 0.1087f)
        } else {
            h * 0.1087f
        }
        val rows = if (distinctYClusters.size <= 6 && minPitchY > h * 0.117f) 6 else 7
        val defaultRowRatios = if (rows == 6) VIVO_X200_ULTRA_6ROW_RATIOS else VIVO_X200_ULTRA_7ROW_RATIOS

        val colCenters = FloatArray(cols) { idx ->
            val fallback = defaultColRatios[idx] * w
            distinctXClusters.minByOrNull { abs(it - fallback) }
                ?.takeIf { abs(it - fallback) < w * 0.065f }
                ?: fallback
        }

        val rowCenters = FloatArray(rows) { idx ->
            val fallback = defaultRowRatios[idx] * h
            distinctYClusters.minByOrNull { abs(it - fallback) }
                ?.takeIf { abs(it - fallback) < h * 0.038f }
                ?: fallback
        }

        val cellW = if (cols >= 2) (colCenters.last() - colCenters.first()) / (cols - 1) else w * 0.2287f
        val cellH = if (rows >= 2) (rowCenters.last() - rowCenters.first()) / (rows - 1) else h * 0.1087f

        return CalibratedLauncherGrid(
            cols = cols,
            rows = rows,
            colCentersPx = colCenters,
            rowCentersPx = rowCenters,
            cellWidthPx = cellW,
            cellHeightPx = cellH
        )
    }

    private fun clusterCoordinates(values: List<Float>, mergeThreshold: Float): List<Float> {
        if (values.isEmpty()) return emptyList()
        val sorted = values.sorted()
        val clusters = ArrayList<MutableList<Float>>()
        for (v in sorted) {
            val last = clusters.lastOrNull()
            if (last == null || abs(v - last.average().toFloat()) > mergeThreshold) {
                clusters.add(mutableListOf(v))
            } else {
                last.add(v)
            }
        }
        return clusters.map { it.average().toFloat() }
    }

    fun inferExistingFolderCategory(cleanLabel: String): DesktopFolderCategory? {
        val lower = cleanLabel.lowercase(Locale.ROOT)
        if (lower.isBlank() || lower == "文件夹" || lower == "未命名文件夹" || lower == "folder") {
            return null
        }
        DesktopFolderCategory.entries.firstOrNull {
            cleanLabel.contains(it.shortName) || cleanLabel.contains(it.title)
        }?.let { return it }

        return when {
            listOf("社交", "聊天", "通讯", "微信").any { lower.contains(it) } -> DesktopFolderCategory.SOCIAL_IM
            listOf("金融", "支付", "银行", "理财", "钱包").any { lower.contains(it) } -> DesktopFolderCategory.FINANCE_PAY
            listOf("办公", "效率", "文档", "工作", "ai").any { lower.contains(it) } -> DesktopFolderCategory.WORK_AI_DOCS
            listOf("购物", "生活", "外卖", "快递", "买菜").any { lower.contains(it) } -> DesktopFolderCategory.SHOPPING_LIFE
            listOf("影音", "娱乐", "视频", "音乐", "直播").any { lower.contains(it) } -> DesktopFolderCategory.VIDEO_MUSIC
            listOf("出行", "导航", "旅游", "地图", "差旅").any { lower.contains(it) } -> DesktopFolderCategory.TRAVEL_MAP
            listOf("游戏", "手游", "竞技").any { lower.contains(it) } -> DesktopFolderCategory.GAMES
            listOf("系统", "工具", "vivo", "设置").any { lower.contains(it) } -> DesktopFolderCategory.VIVO_SYSTEM_TOOLS
            listOf("其他", "收纳", "低频", "杂项").any { lower.contains(it) } -> DesktopFolderCategory.OTHER_LOW_FREQ
            else -> null
        }
    }

    fun resolveAppCategoryByLabel(
        cleanLabel: String,
        installedLabelMap: Map<String, DesktopFolderCategory>
    ): DesktopFolderCategory {
        val normalized = normalizeLookupKey(cleanLabel)
        installedLabelMap[normalized]?.let { return it }
        // Strip clone markers like "Ⅱ" or "分身" and check again
        val baseKey = normalized
            .removePrefix("ⅱ")
            .removePrefix("ii")
            .removeSuffix("分身")
            .removeSuffix("ⅱ")
            .trim()
        installedLabelMap[baseKey]?.let { return it }

        return DesktopOrganizerEngine.classifyAppPackage(
            packageName = "",
            label = cleanLabel,
            appInfo = null
        )
    }

    fun normalizeLookupKey(label: String): String {
        return label.lowercase(Locale.ROOT)
            .replace(" ", "")
            .replace("·", "")
            .replace("(", "")
            .replace(")", "")
    }

    /**
     * Plans the next single in-page native folder merge action:
     * - Never touches our own "智理 X" main app icon or widgets.
     * - If a category already has a NATIVE_FOLDER on this page (by folder title or session memory),
     *   merges any loose APP_ICON of that category into that NATIVE_FOLDER.
     * - Otherwise, if >= 2 loose APP_ICONs share the same category on this page,
     *   picks the earliest reading-order icon as the anchor and merges the second icon onto it!
     */
    fun planNextInPageFolderMerge(
        items: List<ScannedDesktopItem>,
        knownFolderCategoriesBySlot: Map<GridSlot, DesktopFolderCategory>,
        attemptedPairs: Set<String>
    ): PlannedFolderMerge? {
        val existingFoldersByCat = LinkedHashMap<DesktopFolderCategory, ScannedDesktopItem>()
        for (item in items.sortedBy { it.slot }) {
            if (item.kind == LauncherItemKind.NATIVE_FOLDER) {
                val cat = knownFolderCategoriesBySlot[item.slot]
                    ?: item.category
                    ?: inferExistingFolderCategory(item.cleanLabel)
                if (cat != null && !existingFoldersByCat.containsKey(cat)) {
                    existingFoldersByCat[cat] = item
                }
            }
        }

        val looseApps = items
            .filter {
                it.kind == LauncherItemKind.APP_ICON &&
                    it.category != null &&
                    !isSelfSmartTidyApp(it.cleanLabel)
            }
            .sortedBy { it.slot }

        // 1. Merge loose app into existing native category folder on the same page
        for (app in looseApps) {
            val cat = app.category ?: continue
            val targetFolder = existingFoldersByCat[cat] ?: continue
            if (targetFolder.slot == app.slot) continue
            val key = "intoFolder:${app.cleanLabel}@${app.slot}->${targetFolder.slot}"
            if (key !in attemptedPairs) {
                return PlannedFolderMerge(
                    sourceItem = app,
                    targetAnchor = targetFolder,
                    category = cat,
                    createsNewFolder = false
                )
            }
        }

        // 2. Group >= 2 loose apps of the same category into a brand-new Vivo native folder
        val byCat = looseApps.groupBy { it.category!! }
        for (cat in DesktopFolderCategory.entries.sortedBy { it.sortOrder }) {
            val group = byCat[cat].orEmpty()
            if (group.size >= 2) {
                val anchor = group.first()
                for (idx in 1 until group.size) {
                    val candidate = group[idx]
                    val key = "newFolder:${candidate.cleanLabel}@${candidate.slot}->${anchor.cleanLabel}@${anchor.slot}"
                    if (key !in attemptedPairs) {
                        return PlannedFolderMerge(
                            sourceItem = candidate,
                            targetAnchor = anchor,
                            category = cat,
                            createsNewFolder = true
                        )
                    }
                }
            }
        }
        return null
    }

    /**
     * Plans the next zero-collision empty-slot compaction move:
     * - Packs all NATIVE_FOLDERs into the top-left available slots first, followed immediately
     *   by standalone APP_ICONs, skipping FIXED_WIDGET_OR_LARGE_FOLDER obstacles.
     * - EVERY returned move targets a strictly EMPTY slot so accidental folder creation during
     *   grid alignment is mathematically impossible!
     */
    fun planNextEmptySlotCompactionMove(
        grid: CalibratedLauncherGrid,
        items: List<ScannedDesktopItem>,
        attemptedSlotMoves: Set<String>
    ): PlannedEmptySlotMove? {
        val fixedObstacleSlots = HashSet<GridSlot>()
        val movableBySlot = LinkedHashMap<GridSlot, ScannedDesktopItem>()

        for (item in items) {
            if (item.kind == LauncherItemKind.FIXED_WIDGET_OR_LARGE_FOLDER) {
                fixedObstacleSlots.addAll(item.occupiedSlots)
            } else if (item.kind == LauncherItemKind.NATIVE_FOLDER ||
                item.kind == LauncherItemKind.APP_ICON ||
                item.kind == LauncherItemKind.LEGACY_SMARTTIDY_SHORTCUT
            ) {
                movableBySlot[item.slot] = item
            }
        }

        val availableSlots = grid.allSlotsInReadingOrder()
            .filter { it !in fixedObstacleSlots }

        val movableItems = movableBySlot.values.toList()
        if (movableItems.isEmpty() || movableItems.size > availableSlots.size) return null

        val folderCount = movableItems.count { it.kind == LauncherItemKind.NATIVE_FOLDER }
        val desiredSlotCount = movableItems.size

        for (targetIdx in 0 until desiredSlotCount) {
            val targetSlot = availableSlots[targetIdx]
            val wantFolderHere = targetIdx < folderCount
            val currentOccupant = movableBySlot[targetSlot]

            if (currentOccupant == null) {
                // Target slot is EMPTY! Pick best unsettled item from slots AFTER targetIdx
                val settledPrefix = availableSlots.subList(0, targetIdx).toSet()
                val candidates = movableItems.filter { it.slot !in settledPrefix }
                val chosen = if (wantFolderHere) {
                    candidates
                        .filter { it.kind == LauncherItemKind.NATIVE_FOLDER }
                        .minWithOrNull(
                            compareBy<ScannedDesktopItem> { it.category?.sortOrder ?: 50 }
                                .thenBy { it.slot }
                        )
                        ?: candidates.minByOrNull { it.slot }
                } else {
                    candidates
                        .filter { it.kind != LauncherItemKind.NATIVE_FOLDER }
                        .minWithOrNull(
                            compareBy<ScannedDesktopItem> { it.category?.sortOrder ?: 50 }
                                .thenBy { it.slot }
                        )
                        ?: candidates.minByOrNull { it.slot }
                } ?: continue

                val key = "${chosen.cleanLabel}:${chosen.slot}->$targetSlot"
                if (key !in attemptedSlotMoves) {
                    return PlannedEmptySlotMove(
                        item = chosen,
                        fromSlot = chosen.slot,
                        toEmptySlot = targetSlot,
                        reason = "补齐空位 (${targetSlot.row + 1}行${targetSlot.col + 1}列)"
                    )
                }
            } else if (wantFolderHere && currentOccupant.kind != LauncherItemKind.NATIVE_FOLDER) {
                // We want a NATIVE_FOLDER in the top prefix, but an APP_ICON currently sits at targetSlot.
                // Park that APP_ICON into an empty slot outside the settled prefix first!
                val settledPrefix = availableSlots.subList(0, targetIdx + 1).toSet()
                val hasUnsettledFolder = movableItems.any {
                    it.kind == LauncherItemKind.NATIVE_FOLDER && it.slot !in settledPrefix
                }
                if (!hasUnsettledFolder) continue

                // Prefer parking into an empty slot inside the app region (targetIdx+1 .. desiredSlotCount-1)
                // or any empty slot after targetIdx
                val emptyParkingSlot = availableSlots
                    .drop(folderCount)
                    .firstOrNull { it !in movableBySlot }
                    ?: availableSlots.drop(targetIdx + 1).firstOrNull { it !in movableBySlot }

                if (emptyParkingSlot != null) {
                    val key = "park:${currentOccupant.cleanLabel}:${currentOccupant.slot}->$emptyParkingSlot"
                    if (key !in attemptedSlotMoves) {
                        return PlannedEmptySlotMove(
                            item = currentOccupant,
                            fromSlot = currentOccupant.slot,
                            toEmptySlot = emptyParkingSlot,
                            reason = "腾出前排文件夹位 (${targetSlot.row + 1}行${targetSlot.col + 1}列)"
                        )
                    }
                }
            }
        }
        return null
    }

    fun isSelfSmartTidyApp(cleanLabel: String): Boolean {
        return cleanLabel == "智理 X" || cleanLabel == "智理X" || cleanLabel == "SmartTidy X"
    }
}
