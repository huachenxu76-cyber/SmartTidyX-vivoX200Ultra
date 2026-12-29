package com.vivox.smarttidy.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import com.vivox.smarttidy.model.ScannedItem
import com.vivox.smarttidy.model.SmartCategory
import java.io.File

@Composable
fun MainScreen(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var currentTab by rememberSaveable { mutableIntStateOf(0) }
    var showPhotosInLibrary by rememberSaveable { mutableIntStateOf(0) }

    // Auto-refresh permission status whenever returning from OriginOS Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissionState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (state.selectedCategoryDetail != null) {
        BackHandler { viewModel.selectCategoryDetail(null) }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (state.selectedCategoryDetail == null) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    NavigationBarItem(
                        selected = currentTab == 0,
                        onClick = { currentTab = 0 },
                        icon = { Icon(Icons.Filled.Bolt, contentDescription = null) },
                        label = { Text("极速整理") }
                    )
                    NavigationBarItem(
                        selected = currentTab == 1,
                        onClick = { currentTab = 1 },
                        icon = { Icon(Icons.Filled.PhotoLibrary, contentDescription = null) },
                        label = { Text("相册文件") }
                    )
                    NavigationBarItem(
                        selected = currentTab == 2,
                        onClick = { currentTab = 2 },
                        icon = { Icon(Icons.Filled.Apps, contentDescription = null) },
                        label = { Text("桌面整理") }
                    )
                    NavigationBarItem(
                        selected = currentTab == 3,
                        onClick = { currentTab = 3 },
                        icon = { Icon(Icons.Filled.DoNotDisturbOn, contentDescription = null) },
                        label = { Text("专属勿扰") }
                    )
                    NavigationBarItem(
                        selected = currentTab == 4,
                        onClick = { currentTab = 4 },
                        icon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        label = { Text("秒搜设置") }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            val detailCat = state.selectedCategoryDetail
            if (detailCat != null) {
                CategoryDetailView(
                    category = detailCat,
                    items = state.items.filter { it.category == detailCat },
                    onBack = { viewModel.selectCategoryDetail(null) },
                    onShare = { FormatUtils.shareFileNow(context, it.path) },
                    onOpen = { FormatUtils.openFileExternal(context, it.path) },
                    onCleanApks = if (detailCat == SmartCategory.FILE_APK) {
                        { viewModel.cleanAllApkInstallers() }
                    } else {
                        null
                    }
                )
            } else {
                when (currentTab) {
                    0 -> DashboardTab(
                        state = state,
                        onGrantPermission = { FormatUtils.openAllFilesAccessSettings(context) },
                        onOneClickOrganize = { viewModel.oneClickFullAutoOrganize() },
                        onScanOnly = { viewModel.scanAndDiagnoseOnly() },
                        onOpenSimilarSheet = { viewModel.setShowSimilarSheet(true) },
                        onOpenCategory = { viewModel.selectCategoryDetail(it) },
                        onJumpToTab = { currentTab = it },
                        onDismissBanner = { viewModel.dismissBanner() }
                    )
                    1 -> CategoryGridTab(
                        showingPhotos = showPhotosInLibrary == 0,
                        onToggleMode = { showPhotosInLibrary = if (it) 0 else 1 },
                        allItems = state.items,
                        onSelectCategory = { viewModel.selectCategoryDetail(it) }
                    )
                    2 -> DesktopOrganizerTab()
                    3 -> FocusDndTab()
                    4 -> SearchAndHistoryTab(
                        state = state,
                        onQueryChange = { viewModel.updateSearchQuery(it) },
                        onTogglePrefix = { viewModel.updateAutoPrefixPref(it) },
                        onToggleCleanEmpty = { viewModel.updateCleanEmptyPref(it) },
                        onUndoBatch = { viewModel.undoBatch(it) },
                        onShareItem = { FormatUtils.shareFileNow(context, it.path) },
                        onOpenItem = { FormatUtils.openFileExternal(context, it.path) }
                    )
                }
            }
        }

        if (state.showSimilarConfirmSheet && state.similarPhotoGroups.isNotEmpty()) {
            SimilarPhotosConfirmSheet(
                groups = state.similarPhotoGroups,
                selectedDeletePaths = state.selectedSimilarDeletePaths,
                onTogglePath = { viewModel.toggleSimilarCandidateSelection(it) },
                onConfirmDelete = { viewModel.confirmDeleteSelectedSimilarPhotos() },
                onDismiss = { viewModel.setShowSimilarSheet(false) }
            )
        }
    }
}

@Composable
private fun DashboardTab(
    state: SmartTidyUiState,
    onGrantPermission: () -> Unit,
    onOneClickOrganize: () -> Unit,
    onScanOnly: () -> Unit,
    onOpenSimilarSheet: () -> Unit,
    onOpenCategory: (SmartCategory) -> Unit,
    onJumpToTab: (Int) -> Unit,
    onDismissBanner: () -> Unit
) {
    val grouped = remember(state.items) { state.items.groupBy { it.category } }
    val idCertCount = (grouped[SmartCategory.PHOTO_ID_CERT]?.size ?: 0) +
        (grouped[SmartCategory.FILE_CERT_CONTRACT]?.size ?: 0)
    val invoiceCount = grouped[SmartCategory.PHOTO_INVOICE_BILL]?.size ?: 0
    val pendingMovesCount = remember(state.items) { state.items.count { it.needsMove } }
    val exactDupBytes = remember(state.exactDuplicates) { state.exactDuplicates.sumOf { it.reclaimableBytes } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Top Header with vivo X200 Ultra & Zero-Internet Privacy Pill
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "智理 X · SmartTidy",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "vivo X200 Ultra 专享版 · OriginOS 极速归类引擎",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = Color(0xFF059669).copy(alpha = 0.14f),
                    shape = RoundedCornerShape(50)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = Color(0xFF059669),
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "0联网权限·纯本地AI",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF059669),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Permission Gate Card if MANAGE_EXTERNAL_STORAGE is not granted yet
        if (!state.hasAllFilesPermission) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7)),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Security,
                                contentDescription = null,
                                tint = Color(0xFFB45309)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "开启「所有文件访问权限」以解锁一键全盘整理",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF78350F)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "本应用已在系统清单层彻底移除联网权限（0 网络访问），所有身份证件与文件仅在你的 vivo 手机本地离线识别与移动。",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF92400E)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = onGrantPermission,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFD97706),
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("前往 OriginOS 设置一键开启", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Main Hero Gradient Action Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF1D4ED8),
                                Color(0xFF4F46E5),
                                Color(0xFF0284C7)
                            )
                        )
                    )
                    .padding(20.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (state.isWorking) "正在为你全自动整理手机…" else "一键全自动极速整理",
                                color = Color.White,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "自动识别身份证件/发票/二维码/文稿 · 秒删完全重复文件 · 同步系统相册方便随时上传",
                                color = Color.White.copy(alpha = 0.86f),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Live 3-Column Metrics inside Hero Card
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.20f))
                            .padding(vertical = 10.dp, horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        HeroStatPill("已索引文件", "${state.items.size}")
                        HeroStatPill("识别证件/合同", "$idCertCount")
                        HeroStatPill(
                            "发现发票/待整理",
                            "$invoiceCount / $pendingMovesCount"
                        )
                    }

                    if (state.isWorking) {
                        Spacer(modifier = Modifier.height(16.dp))
                        LinearProgressIndicator(
                            progress = { state.progress.fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = Color(0xFF38BDF8),
                            trackColor = Color.White.copy(alpha = 0.22f)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = state.progress.message,
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onOneClickOrganize,
                                enabled = state.hasAllFilesPermission,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White,
                                    contentColor = Color(0xFF1E3A8A)
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1.75f)
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Filled.Bolt, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "⚡ 一键极速整理并去重",
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            OutlinedButton(
                                onClick = onScanOnly,
                                enabled = state.hasAllFilesPermission,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Radar,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("仅扫描")
                            }
                        }
                    }
                }
            }
        }

        // Status / Feedback Banner
        state.bannerTip?.let { tip ->
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = tip,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissBanner, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "关闭",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Similar Photos Pending Confirmation Alert Card
        if (state.similarPhotoGroups.isNotEmpty()) {
            item {
                val simBytes = state.similarPhotoGroups
                    .flatMap { it.candidates }
                    .sumOf { it.sizeBytes }
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenSimilarSheet() }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Compare,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "发现 ${state.similarPhotoGroups.size} 组相似连拍/重发照片待你确认",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "已自动勾选低清重复项并保留蔡司最高清原图，预计可再释放 ${FormatUtils.formatBytes(simBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        FilledTonalButton(onClick = onOpenSimilarSheet) {
                            Text("对比清理")
                        }
                    }
                }
            }
        }

        // Latest Organize Report Summary Card
        state.lastReport?.let { rep ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "📊 本次极速整理战报",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "• 自动归类入库：${rep.movedFilesCount} 个杂乱文件与照片\n" +
                                "• 智能加注用途前缀：${rep.prefixedMessyNamesCount} 个微信/乱码文件名\n" +
                                "• 自动秒删精确重复：${rep.deletedExactDuplicatesCount} 个（释放 ${FormatUtils.formatBytes(rep.freedStorageBytes)}）\n" +
                                "• 清理空目录与残余缓存：${rep.cleanedEmptyFoldersCount + rep.deletedTempJunkCount} 项",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Exact Duplicates Preview (when user ran "Scan Only" before Auto-Organize)
        if (exactDupBytes > 0L) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = null,
                            tint = Color(0xFFE11D48)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "检测到 ${state.exactDuplicates.sumOf { it.redundants.size }} 个 100% 完全重复文件",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "点击上方「一键极速整理并去重」将自动保留最佳原件并释放 ${FormatUtils.formatBytes(exactDupBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // New Flagship Capabilities Quick Entry Row (Desktop Auto-Organizer + Clone-Aware Focus DND)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onJumpToTab(2) }
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("📱 自动整理桌面", fontWeight = FontWeight.ExtraBold)
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "全机应用归入 9 大智能夹，一键推送 vivo 桌面组件",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onJumpToTab(3) }
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("🌙 专属分身勿扰", fontWeight = FontWeight.ExtraBold)
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "屏蔽一切杂音，仅放行你选的微信/QQ主号或分身弹窗",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Quick Upload / High-Frequency Categories Shortcut Section!
        item {
            Text(
                text = "🚀 高频秒找秒传专区（点击即可直接分享或上传给 AI）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        val quickCats = listOf(
            SmartCategory.PHOTO_ID_CERT,
            SmartCategory.PHOTO_INVOICE_BILL,
            SmartCategory.FILE_CERT_CONTRACT,
            SmartCategory.PHOTO_QR_TICKET,
            SmartCategory.PHOTO_DOC_NOTE,
            SmartCategory.PHOTO_SCREENSHOT
        )

        items(quickCats, key = { it.name }) { cat ->
            val catItems = grouped[cat].orEmpty()
            QuickCategoryRowCard(
                category = cat,
                count = catItems.size,
                totalBytes = catItems.sumOf { it.sizeBytes },
                onClick = { onOpenCategory(cat) }
            )
        }
    }
}

@Composable
private fun HeroStatPill(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.8f),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun QuickCategoryRowCard(
    category: SmartCategory,
    count: Int,
    totalBytes: Long,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(category.colorHex).copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Text(text = category.emoji, style = MaterialTheme.typography.titleLarge)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = category.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = category.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "$count 项",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(category.colorHex)
                )
                Text(
                    text = FormatUtils.formatBytes(totalBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CategoryGridTab(
    showingPhotos: Boolean,
    onToggleMode: (Boolean) -> Unit,
    allItems: List<ScannedItem>,
    onSelectCategory: (SmartCategory) -> Unit
) {
    val grouped = remember(allItems) { allItems.groupBy { it.category } }
    val categories = remember(showingPhotos) {
        SmartCategory.entries.filter { it.isPhotoCategory == showingPhotos }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = if (showingPhotos) "🖼️ AI 用途智能相册" else "📁 全盘净爽文件库",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (showingPhotos) {
                    "端侧离线中文 OCR + 二维码 + 视觉识别归类，并在系统相册生成 01_身份证件 等置顶相册"
                } else {
                    "自动收拢微信、QQ、浏览器下载与根目录散落杂项，上传附件一目了然"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = showingPhotos,
                    onClick = { onToggleMode(true) },
                    label = { Text("🖼️ 智能相册 (7类)") }
                )
                FilterChip(
                    selected = !showingPhotos,
                    onClick = { onToggleMode(false) },
                    label = { Text("📁 净爽文件 (8类)") }
                )
            }
        }

        items(categories, key = { it.name }) { cat ->
            val list = grouped[cat].orEmpty()
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectCategory(cat) }
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(cat.colorHex).copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = cat.emoji, style = MaterialTheme.typography.headlineSmall)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cat.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "系统归档目录: /${cat.relativeTargetDir}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "${list.size}",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(cat.colorHex)
                            )
                            Text(
                                text = FormatUtils.formatBytes(list.sumOf { it.sizeBytes }),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = cat.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // Preview top sub-tags inside this category
                    if (list.isNotEmpty()) {
                        val topTags = list.groupingBy { it.subTag }.eachCount()
                            .entries.sortedByDescending { it.value }.take(4)
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            topTags.forEach { (tag, cnt) ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "$tag ($cnt)",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryDetailView(
    category: SmartCategory,
    items: List<ScannedItem>,
    onBack: () -> Unit,
    onShare: (ScannedItem) -> Unit,
    onOpen: (ScannedItem) -> Unit,
    onCleanApks: (() -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${category.emoji} ${category.title} (${items.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "/storage/emulated/0/${category.relativeTargetDir}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onCleanApks != null && items.isNotEmpty()) {
                FilledTonalButton(
                    onClick = onCleanApks,
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    Text("一键全清APK")
                }
            }
        }

        HorizontalDivider()

        if (items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "该分类下暂无文件，点击首页「一键极速整理」即可自动检测归入",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(32.dp)
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items, key = { it.path }) { item ->
                    ScannedFileItemCard(
                        item = item,
                        onShare = { onShare(item) },
                        onOpen = { onOpen(item) }
                    )
                }
            }
        }
    }
}

@Composable
fun ScannedFileItemCard(
    item: ScannedItem,
    onShare: () -> Unit,
    onOpen: () -> Unit,
    actionLabel: String = "秒传/分享"
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (item.isImage) {
                AsyncImage(
                    model = File(item.path),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(item.category.colorHex).copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Filled.Description,
                            contentDescription = null,
                            tint = Color(item.category.colorHex)
                        )
                        Text(
                            text = item.extension.uppercase().take(4),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(item.category.colorHex)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = Color(item.category.colorHex).copy(alpha = 0.14f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = item.subTag,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(item.category.colorHex),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${item.sourceHint} · ${FormatUtils.formatBytes(item.sizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.ocrSnippet.isNotBlank()) {
                    Text(
                        text = "识别文字: ${item.ocrSnippet}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            FilledTonalButton(
                onClick = onShare,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(text = actionLabel, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun SearchAndHistoryTab(
    state: SmartTidyUiState,
    onQueryChange: (String) -> Unit,
    onTogglePrefix: (Boolean) -> Unit,
    onToggleCleanEmpty: (Boolean) -> Unit,
    onUndoBatch: (Long) -> Unit,
    onShareItem: (ScannedItem) -> Unit,
    onOpenItem: (ScannedItem) -> Unit
) {
    val query = state.searchQuery.trim()
    val filteredItems = remember(query, state.items) {
        if (query.isEmpty()) {
            emptyList()
        } else {
            state.items.filter { item ->
                item.name.contains(query, ignoreCase = true) ||
                    item.subTag.contains(query, ignoreCase = true) ||
                    item.category.title.contains(query, ignoreCase = true) ||
                    item.ocrSnippet.contains(query, ignoreCase = true)
            }.take(100)
        }
    }

    val quickChips = listOf("身份证", "发票", "护照", "驾驶证", "银行卡", "收款码", "简历", "合同")

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "🔍 离线 OCR 搜图内文字 & 秒传配置",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "哪怕文件名是 mmexport 乱码，输入图片里印着的字（如“身份证”、“公民身份号码”、“电子发票”、公司名）也能 0.01 秒定位！",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "清空")
                        }
                    }
                },
                placeholder = { Text("输入文件名或照片里的文字（如：身份证 / 发票 / 合同）") }
            )

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickChips.forEach { kw ->
                    AssistChip(
                        onClick = { onQueryChange(kw) },
                        label = { Text(kw) }
                    )
                }
            }
        }

        if (query.isNotEmpty()) {
            item {
                Text(
                    text = "搜索「$query」匹配到 ${filteredItems.size} 个结果：",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            items(filteredItems, key = { it.path }) { item ->
                ScannedFileItemCard(
                    item = item,
                    onShare = { onShareItem(item) },
                    onOpen = { onOpenItem(item) }
                )
            }
        } else {
            // How to Upload in Browser / AI Chat Card
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    ),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "💡 以后在网页或 AI 聊天点「上传」怎么秒找？",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "1. 直接在系统相册选：整理后系统相册顶部已生成「01_身份证件」「02_发票票据」「03_二维码与卡券」相册。\n" +
                                "2. 系统文件选择器直通：在任意 App 点击上传文件时，点左上角菜单选择「智理 X · 智能分类库」或「智理 X · 秒传选择」，即可按分类或搜图片文字秒选上传！",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // Automation Preferences Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "⚙️ 全自动整理偏好设置",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("为微信/乱码文件名自动加用途前缀", fontWeight = FontWeight.Medium)
                                Text(
                                    "如将 mmexport173...jpg 命名为 居民身份证_mmexport173...jpg，上传选图一眼认出",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = state.preferences.autoPrefixMessyFilenames,
                                onCheckedChange = onTogglePrefix
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("自动清扫空目录与损坏临时文件", fontWeight = FontWeight.Medium)
                                Text(
                                    "整理后顺带移除 Download/WeiXin 下的空文件夹与超过12小时的 0字节 .tmp 残余",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = state.preferences.cleanEmptyFoldersAndTempJunk,
                                onCheckedChange = onToggleCleanEmpty
                            )
                        }
                    }
                }
            }

            // Organize History & 1-Tap Undo
            if (state.recentBatches.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "整理记录与移动回滚",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                items(state.recentBatches, key = { it.batchId }) { batch ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = FormatUtils.formatTimestamp(batch.timestamp),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "归类移动 ${batch.movedCount} 项 · 清理重复 ${batch.deletedDupCount} 项 (${FormatUtils.formatBytes(batch.freedBytes)})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!batch.undone && batch.movedCount > 0) {
                                TextButton(onClick = { onUndoBatch(batch.batchId) }) {
                                    Icon(Icons.Filled.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("撤回移动")
                                }
                            } else if (batch.undone) {
                                Text(
                                    text = "已撤回",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
