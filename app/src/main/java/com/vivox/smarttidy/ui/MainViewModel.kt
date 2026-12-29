package com.vivox.smarttidy.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vivox.smarttidy.data.OrganizeBatchEntity
import com.vivox.smarttidy.data.SmartTidyDatabase
import com.vivox.smarttidy.data.toScannedItem
import com.vivox.smarttidy.engine.AutoOrganizerEngine
import com.vivox.smarttidy.engine.HashAndSimilarityEngine
import com.vivox.smarttidy.engine.OfflineAiClassifier
import com.vivox.smarttidy.engine.StorageScanner
import com.vivox.smarttidy.model.AutoOrganizeReport
import com.vivox.smarttidy.model.ExactDuplicateGroup
import com.vivox.smarttidy.model.OrganizerPreferences
import com.vivox.smarttidy.model.ScanPhase
import com.vivox.smarttidy.model.ScanProgress
import com.vivox.smarttidy.model.ScannedItem
import com.vivox.smarttidy.model.SimilarPhotoGroup
import com.vivox.smarttidy.model.SmartCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class SmartTidyUiState(
    val hasAllFilesPermission: Boolean = FormatUtils.hasAllFilesAccess(),
    val isWorking: Boolean = false,
    val progress: ScanProgress = ScanProgress(),
    val items: List<ScannedItem> = emptyList(),
    val exactDuplicates: List<ExactDuplicateGroup> = emptyList(),
    val similarPhotoGroups: List<SimilarPhotoGroup> = emptyList(),
    val selectedSimilarDeletePaths: Set<String> = emptySet(),
    val showSimilarConfirmSheet: Boolean = false,
    val lastReport: AutoOrganizeReport? = null,
    val recentBatches: List<OrganizeBatchEntity> = emptyList(),
    val preferences: OrganizerPreferences = OrganizerPreferences(),
    val searchQuery: String = "",
    val selectedCategoryDetail: SmartCategory? = null,
    val bannerTip: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = SmartTidyDatabase.getInstance(application)
    private val dao = db.dao()
    private val aiClassifier = OfflineAiClassifier()
    private val scanner = StorageScanner(dao, aiClassifier)
    private val organizer = AutoOrganizerEngine(application, dao)
    private val prefsStore = application.getSharedPreferences("smart_tidy_prefs", Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        SmartTidyUiState(
            preferences = OrganizerPreferences(
                autoPrefixMessyFilenames = prefsStore.getBoolean("auto_prefix", true),
                cleanEmptyFoldersAndTempJunk = prefsStore.getBoolean("clean_empty", true)
            )
        )
    )
    val uiState: StateFlow<SmartTidyUiState> = _uiState.asStateFlow()

    private var latestTempJunkFiles: List<File> = emptyList()

    init {
        loadCachedIndex()
    }

    fun refreshPermissionState() {
        _uiState.update { it.copy(hasAllFilesPermission = FormatUtils.hasAllFilesAccess()) }
    }

    private fun loadCachedIndex() {
        viewModelScope.launch(Dispatchers.IO) {
            val cached = dao.getAllCachedFiles()
                .filter { File(it.path).exists() }
                .map { it.toScannedItem() }
            val batches = dao.getRecentBatches()
            applyItemsState(cached, batches = batches)
        }
    }

    /**
     * Hero Action: 1-Click Full-Auto Scan + Auto-Categorize + Auto-Clean Exact Duplicates!
     * Visually similar photos are surfaced in a confirmation sheet right afterwards.
     */
    fun oneClickFullAutoOrganize() {
        if (_uiState.value.isWorking) return
        refreshPermissionState()
        if (!_uiState.value.hasAllFilesPermission) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isWorking = true,
                    bannerTip = null,
                    progress = ScanProgress(
                        phase = ScanPhase.ENUMERATING_FILES,
                        message = "正在启动全盘极速扫描与离线 AI 识别…"
                    )
                )
            }
            try {
                val scanOut = scanner.scanFullStorage { prog ->
                    _uiState.update { it.copy(progress = prog) }
                }
                latestTempJunkFiles = scanOut.tempJunkFiles

                val (report, organizedItems) = organizer.executeFullAutoOrganize(
                    scannedItems = scanOut.items,
                    tempJunkFiles = scanOut.tempJunkFiles,
                    preferences = _uiState.value.preferences,
                    onProgress = { prog ->
                        _uiState.update { it.copy(progress = prog) }
                    }
                )
                latestTempJunkFiles = emptyList()
                val batches = dao.getRecentBatches()

                val exactGroups = HashAndSimilarityEngine.findExactDuplicateGroups(organizedItems)
                val exactRedundants = exactGroups.flatMapTo(HashSet()) { g -> g.redundants.map { it.path } }
                val similarGroups = HashAndSimilarityEngine.findSimilarPhotoGroups(
                    items = organizedItems,
                    exactRedundantPaths = exactRedundants
                )
                val defaultSelectedSimilar = similarGroups
                    .flatMap { grp -> grp.candidates.map { it.path } }
                    .toSet()

                _uiState.update {
                    it.copy(
                        isWorking = false,
                        items = organizedItems,
                        exactDuplicates = exactGroups,
                        similarPhotoGroups = similarGroups,
                        selectedSimilarDeletePaths = defaultSelectedSimilar,
                        showSimilarConfirmSheet = similarGroups.isNotEmpty(),
                        lastReport = report,
                        recentBatches = batches,
                        progress = ScanProgress(
                            phase = ScanPhase.COMPLETED,
                            processedCount = organizedItems.size,
                            totalCount = organizedItems.size,
                            message = "极速整理完成！已归类 ${report.movedFilesCount} 项，清理重复释放 ${FormatUtils.formatBytes(report.freedStorageBytes)}"
                        ),
                        bannerTip = "已完成全自动归类与精确去重！系统相册与文件选择器现已同步「身份证件 / 发票票据 / 合同PDF」等清晰目录。"
                    )
                }
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        isWorking = false,
                        bannerTip = "整理过程中遇到异常: ${e.localizedMessage ?: "未知错误"}"
                    )
                }
            }
        }
    }

    /**
     * Secondary Action: Scan & Diagnose Only (without moving or deleting yet).
     */
    fun scanAndDiagnoseOnly() {
        if (_uiState.value.isWorking) return
        refreshPermissionState()
        if (!_uiState.value.hasAllFilesPermission) return

        viewModelScope.launch {
            _uiState.update { it.copy(isWorking = true, bannerTip = null) }
            try {
                val scanOut = scanner.scanFullStorage { prog ->
                    _uiState.update { it.copy(progress = prog) }
                }
                latestTempJunkFiles = scanOut.tempJunkFiles
                val batches = dao.getRecentBatches()
                applyItemsState(scanOut.items, batches = batches)
                _uiState.update {
                    it.copy(
                        isWorking = false,
                        bannerTip = "全盘诊断完成：共发现 ${it.exactDuplicates.sumOf { g -> g.redundants.size }} 个完全重复文件，${it.items.count { i -> i.needsMove }} 个待归类杂项。"
                    )
                }
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        isWorking = false,
                        bannerTip = "扫描遇到异常: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    fun toggleSimilarCandidateSelection(path: String) {
        _uiState.update { state ->
            val next = state.selectedSimilarDeletePaths.toMutableSet()
            if (!next.add(path)) next.remove(path)
            state.copy(selectedSimilarDeletePaths = next)
        }
    }

    fun setShowSimilarSheet(visible: Boolean) {
        _uiState.update { it.copy(showSimilarConfirmSheet = visible) }
    }

    fun confirmDeleteSelectedSimilarPhotos() {
        val targets = _uiState.value.selectedSimilarDeletePaths
        if (targets.isEmpty()) {
            setShowSimilarSheet(false)
            return
        }
        viewModelScope.launch {
            val (deletedCount, freedBytes) = organizer.deleteConfirmedSimilarPhotos(targets)
            val remaining = _uiState.value.items.filter { it.path !in targets }
            val batches = dao.getRecentBatches()
            applyItemsState(remaining, batches = batches)
            _uiState.update {
                it.copy(
                    showSimilarConfirmSheet = false,
                    bannerTip = "已清理 $deletedCount 张相似连拍/重复压缩图，额外释放 ${FormatUtils.formatBytes(freedBytes)}！"
                )
            }
        }
    }

    fun cleanAllApkInstallers() {
        val apkPaths = _uiState.value.items
            .filter { it.category == SmartCategory.FILE_APK }
            .map { it.path }
            .toSet()
        if (apkPaths.isEmpty()) return
        viewModelScope.launch {
            val (count, freed) = organizer.deleteConfirmedSimilarPhotos(apkPaths)
            val remaining = _uiState.value.items.filter { it.path !in apkPaths }
            applyItemsState(remaining, batches = dao.getRecentBatches())
            _uiState.update {
                it.copy(bannerTip = "已一键清理 $count 个残留 APK 安装包，释放 ${FormatUtils.formatBytes(freed)}！")
            }
        }
    }

    fun undoBatch(batchId: Long) {
        if (_uiState.value.isWorking) return
        viewModelScope.launch {
            _uiState.update { it.copy(isWorking = true) }
            val restored = organizer.undoBatchMoves(batchId)
            val batches = dao.getRecentBatches()
            _uiState.update {
                it.copy(
                    isWorking = false,
                    recentBatches = batches,
                    bannerTip = "已成功将 $restored 个文件撤回至整理前原目录（点击重新扫描即可刷新索引）。"
                )
            }
            scanAndDiagnoseOnly()
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun selectCategoryDetail(category: SmartCategory?) {
        _uiState.update { it.copy(selectedCategoryDetail = category) }
    }

    fun updateAutoPrefixPref(enabled: Boolean) {
        prefsStore.edit().putBoolean("auto_prefix", enabled).apply()
        _uiState.update {
            it.copy(preferences = it.preferences.copy(autoPrefixMessyFilenames = enabled))
        }
    }

    fun updateCleanEmptyPref(enabled: Boolean) {
        prefsStore.edit().putBoolean("clean_empty", enabled).apply()
        _uiState.update {
            it.copy(preferences = it.preferences.copy(cleanEmptyFoldersAndTempJunk = enabled))
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(bannerTip = null) }
    }

    private fun applyItemsState(
        items: List<ScannedItem>,
        batches: List<OrganizeBatchEntity>
    ) {
        val exactGroups = HashAndSimilarityEngine.findExactDuplicateGroups(items)
        val exactRedundants = exactGroups.flatMapTo(HashSet()) { g -> g.redundants.map { it.path } }
        val similarGroups = HashAndSimilarityEngine.findSimilarPhotoGroups(
            items = items,
            exactRedundantPaths = exactRedundants
        )
        val defaultSimilarPaths = similarGroups
            .flatMap { g -> g.candidates.map { it.path } }
            .toSet()

        _uiState.update {
            it.copy(
                items = items,
                exactDuplicates = exactGroups,
                similarPhotoGroups = similarGroups,
                selectedSimilarDeletePaths = defaultSimilarPaths,
                recentBatches = batches
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        aiClassifier.close()
    }
}
