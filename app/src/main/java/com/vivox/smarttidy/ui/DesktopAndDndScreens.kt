package com.vivox.smarttidy.ui

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.vivox.smarttidy.AppGridIconTile
import com.vivox.smarttidy.dnd.AppPopupRule
import com.vivox.smarttidy.dnd.FloatingMessageBannerController
import com.vivox.smarttidy.dnd.FocusDndManager
import com.vivox.smarttidy.engine.DesktopFolderCategory
import com.vivox.smarttidy.engine.DesktopOrganizerEngine
import com.vivox.smarttidy.engine.InstalledAppItem
import com.vivox.smarttidy.engine.PinFolderOutcome
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ============================================================================
// 1. PHONE DESKTOP AUTO-ORGANIZER TAB (自动整理手机桌面 · 深度适配 vivo OriginOS 5)
// ============================================================================
@Composable
fun DesktopOrganizerTab() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val engine = remember(context) { DesktopOrganizerEngine(context) }

    var allApps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
    var isScanning by remember { mutableStateOf(true) }
    var isPinning by remember { mutableStateOf(false) }
    var pinnedIds by remember { mutableStateOf(engine.getCurrentlyPinnedShortcutIds()) }
    var expandedFolder by remember { mutableStateOf<DesktopFolderCategory?>(DesktopFolderCategory.SOCIAL_IM) }
    var showDeclutterMode by remember { mutableStateOf(false) }
    var cleanLauncherEnabled by remember { mutableStateOf(engine.isCleanLauncherModeEnabled()) }
    var edgeDockEnabled by remember { mutableStateOf(DesktopEdgeDockController.isEnabled(context)) }
    var appToReassign by remember { mutableStateOf<InstalledAppItem?>(null) }
    var showVivoShortcutPermDialog by remember { mutableStateOf(false) }
    var showVivoWidgetGuideDialog by remember { mutableStateOf(false) }

    fun reloadDesktopApps() {
        scope.launch {
            isScanning = true
            allApps = engine.scanAndClassifyDesktopApps()
            pinnedIds = engine.getCurrentlyPinnedShortcutIds()
            isScanning = false
        }
    }

    LaunchedEffect(Unit) {
        reloadDesktopApps()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                pinnedIds = engine.getCurrentlyPinnedShortcutIds()
                if (DesktopEdgeDockController.isEnabled(context) && Settings.canDrawOverlays(context)) {
                    DesktopEdgeDockController.restoreIfEnabled(context)
                    edgeDockEnabled = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val grouped = remember(allApps) { allApps.groupBy { it.category } }
    val cloneCount = remember(allApps) { allApps.count { it.isClone } }
    val thirdPartyApps = remember(allApps) {
        allApps.filter { !it.isSystemApp && !it.isClone }.sortedByDescending { it.apkSizeBytes }
    }

    fun handlePinSingleFolder(cat: DesktopFolderCategory) {
        if (isPinning) return
        scope.launch {
            isPinning = true
            val outcome = engine.pinSmartFolderAndVerify(cat, grouped[cat].orEmpty())
            pinnedIds = engine.getCurrentlyPinnedShortcutIds()
            isPinning = false
            when (outcome) {
                PinFolderOutcome.PINNED_SUCCESS -> {
                    Toast.makeText(
                        context,
                        "✓ 已成功将「${cat.shortName}」2×2 文件夹添加到 vivo 桌面！",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                PinFolderOutcome.UPDATED_EXISTING -> {
                    Toast.makeText(
                        context,
                        "✓「${cat.shortName}」已在你的 vivo 桌面上，已为你刷新最新图标！",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                PinFolderOutcome.BLOCKED_BY_VIVO_SHORTCUT_PERMISSION,
                PinFolderOutcome.UNSUPPORTED -> {
                    showVivoShortcutPermDialog = true
                }
            }
        }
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
                text = "📱 自动整理手机桌面",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "已智能识别全机 ${allApps.size} 个应用（含 $cloneCount 个分身）归入 9 大文件夹，点开任意文件夹均可自由切换全部 9 类！",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Vivo OriginOS Desktop Shortcut Permission Notice Card (Eliminates "添加失败"!)
        if (pinnedIds.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7)),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "🔑 为什么 vivo 桌面会弹「添加失败」？一键解锁即可！",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF78350F)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "vivo OriginOS 默认关闭新安装应用的「桌面快捷方式」权限，不开启直接发桌面会被系统拦截提示“添加失败”。点下方按钮将该权限设为「允许」，即可一键把 2×2 真实图标大文件夹放到桌面！",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF92400E)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = { engine.openVivoDesktopShortcutPermissionSettings() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFD97706),
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("一键跳转开启 vivo「桌面快捷方式」权限", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Hero Card: Batch Send 2x2 Folders + 4x2 Widget Guide
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF0F766E), Color(0xFF2563EB), Color(0xFF4F46E5))
                        )
                    )
                    .padding(18.dp)
            ) {
                Column {
                    Text(
                        text = if (isScanning) "正在扫描并智能归类全机桌面图标…"
                        else "✨ 全机应用 9 大分类已就绪（已在桌面 ${pinnedIds.size} 个）",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "生成的桌面文件夹采用真实 2×2 应用缩略图标，点开任意一个即可滑动切换全部 9 大分类、秒搜分身与一键开关勿扰！",
                        color = Color.White.copy(alpha = 0.88f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (isPinning) return@Button
                                scope.launch {
                                    isPinning = true
                                    val top4 = listOf(
                                        DesktopFolderCategory.SOCIAL_IM,
                                        DesktopFolderCategory.FINANCE_PAY,
                                        DesktopFolderCategory.WORK_AI_DOCS,
                                        DesktopFolderCategory.SHOPPING_LIFE
                                    )
                                    var okCount = 0
                                    var blocked = false
                                    for (cat in top4) {
                                        val res = engine.pinSmartFolderAndVerify(cat, grouped[cat].orEmpty())
                                        if (res == PinFolderOutcome.BLOCKED_BY_VIVO_SHORTCUT_PERMISSION ||
                                            res == PinFolderOutcome.UNSUPPORTED
                                        ) {
                                            blocked = true
                                            break
                                        }
                                        okCount++
                                        delay(350L)
                                    }
                                    pinnedIds = engine.getCurrentlyPinnedShortcutIds()
                                    isPinning = false
                                    if (blocked) {
                                        showVivoShortcutPermDialog = true
                                    } else {
                                        Toast.makeText(
                                            context,
                                            "✓ 已成功将 $okCount 个高频 2×2 智能大文件夹放到 vivo 桌面！",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color(0xFF1E3A8A)
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1.25f)
                        ) {
                            Icon(Icons.Filled.PushPin, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(if (isPinning) "正在放上桌面…" else "一键推送4大高频夹", fontWeight = FontWeight.ExtraBold)
                        }

                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val added = engine.tryPinWidgetAndVerify()
                                    if (added) {
                                        Toast.makeText(context, "✓ 已成功添加 4×2 智理桌面小组件！", Toast.LENGTH_SHORT).show()
                                    } else {
                                        showVivoWidgetGuideDialog = true
                                    }
                                }
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Widgets, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("4×2桌面组件")
                        }
                    }
                }
            }
        }

        // Zero-Launcher-Restriction Floating Edge Capsule + Optional Clean Home Switch
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "⚡ 开启「桌面灵动侧边收纳舱」（免桌面快捷权限）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "在屏幕右侧边缘悬浮半透明小胶囊（可上下拖动），在任意桌面页点一下即弹出 9 大分类夹！",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = edgeDockEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled && !Settings.canDrawOverlays(context)) {
                                    DesktopEdgeDockController.setEnabled(context, true)
                                    Toast.makeText(context, "请授权悬浮窗权限，返回即自动显示右侧灵动收纳胶囊", Toast.LENGTH_LONG).show()
                                    FocusDndManager.openOverlayPermissionSettings(context)
                                } else {
                                    edgeDockEnabled = enabled
                                    DesktopEdgeDockController.setEnabled(context, enabled)
                                }
                            }
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "🏠 可选：启用「智理极简分类桌面」模式",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "按 Home 键直接进入零杂项 9 宫格极简桌面，随时可切回 OriginOS 系统桌面",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = cleanLauncherEnabled,
                            onCheckedChange = { enabled ->
                                cleanLauncherEnabled = enabled
                                engine.setCleanLauncherModeEnabled(enabled)
                                if (enabled) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_HOME_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                }
                            }
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !showDeclutterMode,
                            onClick = { showDeclutterMode = false },
                            label = { Text("📂 9大智能文件夹 (${allApps.size})", maxLines = 1) }
                        )
                        FilterChip(
                            selected = showDeclutterMode,
                            onClick = { showDeclutterMode = true },
                            label = { Text("🧹 应用瘦身卸载 (${thirdPartyApps.size})", maxLines = 1) }
                        )
                    }
                }
            }
        }

        if (showDeclutterMode) {
            items(thirdPartyApps, key = { it.uniqueKey }) { app ->
                val iconBmp = remember(app.packageName) {
                    engine.loadAppIconBitmap(app.packageName, 96)?.asImageBitmap()
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (iconBmp != null) {
                            Image(
                                bitmap = iconBmp,
                                contentDescription = app.label,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(11.dp))
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.label, fontWeight = FontWeight.Bold)
                            Text(
                                text = "${app.category.emoji} ${app.category.shortName} · 安装包占用 ${FormatUtils.formatBytes(app.apkSizeBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(
                            onClick = { engine.requestUninstallApp(app.packageName) },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("卸载")
                        }
                    }
                }
            }
        } else {
            items(DesktopFolderCategory.entries, key = { it.name }) { cat ->
                val appsInCat = grouped[cat].orEmpty()
                val isExpanded = expandedFolder == cat
                val alreadyOnDesktop = cat.shortcutId in pinnedIds
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expandedFolder = if (isExpanded) null else cat }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(cat.colorHex).copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = cat.emoji, style = MaterialTheme.typography.titleLarge)
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${cat.title} (${appsInCat.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = cat.description,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = { handlePinSingleFolder(cat) }) {
                                Icon(
                                    imageVector = if (alreadyOnDesktop) Icons.Filled.CheckCircle else Icons.Filled.PushPin,
                                    contentDescription = null,
                                    tint = if (alreadyOnDesktop) Color(0xFF059669) else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = if (alreadyOnDesktop) "已在桌面" else "发到桌面",
                                    color = if (alreadyOnDesktop) Color(0xFF059669) else MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        if (isExpanded && appsInCat.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                            val rows = appsInCat.chunked(4)
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                rows.forEach { rowApps ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        rowApps.forEach { app ->
                                            Box(modifier = Modifier.weight(1f)) {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    AppGridIconTile(
                                                        app = app,
                                                        engine = engine,
                                                        onClick = { engine.launchApp(app) }
                                                    )
                                                    Text(
                                                        text = "换分类",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.clickable { appToReassign = app }
                                                    )
                                                }
                                            }
                                        }
                                        repeat(4 - rowApps.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Vivo OriginOS Desktop Shortcut Permission Dialog (Solves "添加失败" directly!)
    if (showVivoShortcutPermDialog) {
        AlertDialog(
            onDismissRequest = { showVivoShortcutPermDialog = false },
            title = { Text("需要开启 vivo「桌面快捷方式」权限") },
            text = {
                Text(
                    "刚刚 vivo 系统桌面弹出「添加失败」，是因为 OriginOS 默认禁止新安装的应用向桌面放置图标。\n\n" +
                        "解决方法（仅需开 1 次）：\n" +
                        "点击下方「立即去开启」→ 找到「智理 X」（或点 权限 → 桌面快捷方式）→ 设为【允许】，返回再点「发到桌面」即可 100% 成功生成 2×2 大文件夹！\n\n" +
                        "（或者你也可以直接打开页面上的「⚡ 桌面灵动侧边收纳舱」，无需桌面快捷权限！）"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showVivoShortcutPermDialog = false
                        engine.openVivoDesktopShortcutPermissionSettings()
                    }
                ) {
                    Text("立即去开启「桌面快捷方式」")
                }
            },
            dismissButton = {
                TextButton(onClick = { showVivoShortcutPermDialog = false }) {
                    Text("我知道了")
                }
            }
        )
    }

    // Vivo OriginOS 4x2 Widget Manual Pinch Add Guide Dialog
    if (showVivoWidgetGuideDialog) {
        AlertDialog(
            onDismissRequest = { showVivoWidgetGuideDialog = false },
            title = { Text("vivo OriginOS 添加 4×2 桌面聚合组件方法") },
            text = {
                Text(
                    "vivo OriginOS 系统桌面限制了非官方商店组件通过代码自动塞入桌面，请用 OriginOS 原生手势 3 秒添加：\n\n" +
                        "1️⃣ 回到 vivo 手机桌面，在空白处【双指往内捏合】（或长按空白处）；\n" +
                        "2️⃣ 点击底部的【原子组件】；\n" +
                        "3️⃣ 往下滑找到【智理 X · 桌面分类聚合舱 (4×2)】，点一下即可放到桌面！"
                )
            },
            confirmButton = {
                Button(onClick = { showVivoWidgetGuideDialog = false }) {
                    Text("明白了")
                }
            }
        )
    }

    // Reassign App Folder Dialog
    appToReassign?.let { targetApp ->
        AlertDialog(
            onDismissRequest = { appToReassign = null },
            title = { Text("将「${targetApp.displayLabel}」移入哪个智能文件夹？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DesktopFolderCategory.entries.forEach { cat ->
                        Surface(
                            color = if (cat == targetApp.category) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    engine.moveAppToCategory(targetApp.packageName, cat)
                                    appToReassign = null
                                    reloadDesktopApps()
                                }
                        ) {
                            Text(
                                text = "${cat.emoji} ${cat.title}",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { appToReassign = null }) { Text("取消") }
            }
        )
    }
}

// ============================================================================
// 2. CLONE-AWARE ADVANCED FOCUS DND TAB (高级专属勿扰：精确控制本应用 vs 应用分身弹窗)
// ============================================================================
@Composable
fun FocusDndTab() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(Unit) {
        FocusDndManager.ensureInitialized(context)
    }

    val dndState by FocusDndManager.state.collectAsState()

    var hasListenerPerm by remember { mutableStateOf(FocusDndManager.hasNotificationListenerAccess(context)) }
    var hasPolicyPerm by remember { mutableStateOf(FocusDndManager.hasDndPolicyAccess(context)) }
    var hasOverlayPerm by remember { mutableStateOf(FocusDndManager.hasOverlayPopupAccess(context)) }
    var showAddAppDialog by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasListenerPerm = FocusDndManager.hasNotificationListenerAccess(context)
                hasPolicyPerm = FocusDndManager.hasDndPolicyAccess(context)
                hasOverlayPerm = FocusDndManager.hasOverlayPopupAccess(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val allPermsReady = hasListenerPerm && hasPolicyPerm

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        item {
            Text(
                text = "🌙 高级专属勿扰 · 分身精准弹窗",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "一旦开启此模式：全机其他消息全部静默拦截屏蔽！仅对你指定的微信、QQ 等应用（可精确单选「本应用」或「应用分身 Ⅱ」）触发顶层消息弹窗。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Master Activation Hero Card
        item {
            val activeGradient = if (dndState.isActive) {
                listOf(Color(0xFF4C1D95), Color(0xFF7C3AED), Color(0xFF2563EB))
            } else {
                listOf(Color(0xFF1E293B), Color(0xFF334155))
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(activeGradient))
                    .padding(20.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (dndState.isActive) "🟢 高级专属勿扰已开启 · 严密守护中" else "当前未开启专属勿扰",
                                color = Color.White,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (dndState.isActive) {
                                    "本次已静默屏蔽 ${dndState.blockedCountThisSession} 条杂音消息 · 已放行 ${dndState.allowedPopupCountThisSession} 次专属弹窗"
                                } else {
                                    "开启后自动接管系统勿扰并屏蔽一切非白名单通知（支持下拉控制中心磁贴与桌面组件一键开关）"
                                },
                                color = Color.White.copy(alpha = 0.85f),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DoNotDisturbOn,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = {
                            if (!hasListenerPerm) {
                                Toast.makeText(context, "请先开启下方第 1 项「通知读取与拦截权限」", Toast.LENGTH_LONG).show()
                                FocusDndManager.openNotificationListenerSettings(context)
                            } else {
                                FocusDndManager.setFocusDndActive(context, !dndState.isActive)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (dndState.isActive) Color(0xFFFB7185) else Color.White,
                            contentColor = if (dndState.isActive) Color.White else Color(0xFF1E293B)
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text(
                            text = if (dndState.isActive) "⏹ 结束专属勿扰（恢复常规通知）" else "🌙 立即开启高级专属勿扰模式",
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Instant Popup Preview Test Buttons (Main vs Clone)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                FloatingMessageBannerController.showAllowedMessagePopup(
                                    context = context,
                                    appLabel = "微信",
                                    isClone = false,
                                    senderTitle = "测试联系人 (主号)",
                                    messageText = "这是「微信 · 本应用」放行后的顶层消息弹窗预览效果！",
                                    clickIntent = null,
                                    vibrate = dndState.vibrateOnAllowedPopup
                                )
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("测试主号弹窗", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = {
                                FloatingMessageBannerController.showAllowedMessagePopup(
                                    context = context,
                                    appLabel = "微信",
                                    isClone = true,
                                    senderTitle = "重要客户 (微信分身Ⅱ)",
                                    messageText = "这是「微信 · 应用分身 Ⅱ」放行后的紫色标识专属弹窗效果！",
                                    clickIntent = null,
                                    vibrate = dndState.vibrateOnAllowedPopup
                                )
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("测试分身Ⅱ弹窗", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        // 3-Permission Status Checklist Card (OriginOS One-Tap Setup)
        if (!allPermsReady || !hasOverlayPerm) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7)),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(15.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "🛡️ 首次使用请授权以下本地系统权限（本应用 0 联网权限，消息绝不出本机）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF78350F)
                        )
                        PermissionRowItem(
                            title = "1. 通知读取与精准拦截权限（必选 · 区分主号与分身）",
                            granted = hasListenerPerm,
                            onClick = { FocusDndManager.openNotificationListenerSettings(context) }
                        )
                        PermissionRowItem(
                            title = "2. 系统勿扰控制权限（推荐 · 0延迟压制其他应用声音与横幅）",
                            granted = hasPolicyPerm,
                            onClick = { FocusDndManager.openDndPolicySettings(context) }
                        )
                        PermissionRowItem(
                            title = "3. 悬浮窗权限（推荐 · 为放行的本应用/分身展示灵动顶部弹窗）",
                            granted = hasOverlayPerm,
                            onClick = { FocusDndManager.openOverlayPermissionSettings(context) }
                        )
                    }
                }
            }
        }

        // Per-App Main vs Clone Whitelist Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "✅ 消息弹窗白名单（未勾选的一律屏蔽）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "自由单选「本应用(主号)」或「应用分身(Ⅱ)」弹窗",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = { showAddAppDialog = true },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("添加应用")
                }
            }
        }

        items(dndState.rules, key = { it.packageName }) { rule ->
            CloneAwareRuleCard(
                rule = rule,
                isBuiltInCore = rule.packageName in setOf("com.tencent.mm", "com.tencent.mobileqq"),
                onUpdate = { allowMain, allowClone ->
                    FocusDndManager.updateAppRule(
                        context = context,
                        packageName = rule.packageName,
                        appLabel = rule.appLabel,
                        allowMainApp = allowMain,
                        allowCloneApp = allowClone
                    )
                },
                onRemove = {
                    FocusDndManager.removeCustomAppRule(context, rule.packageName)
                }
            )
        }

        // Extra DND Preferences Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "⚙️ 勿扰细节控制",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("白名单应用弹窗时伴随轻震动", fontWeight = FontWeight.Medium)
                            Text(
                                "仅在你放行的微信/QQ本应用或分身来消息时轻震一下",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = dndState.vibrateOnAllowedPopup,
                            onCheckedChange = { FocusDndManager.setVibrateOnPopup(context, it) }
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("勿扰期间保留系统闹钟与电话来电", fontWeight = FontWeight.Medium)
                            Text(
                                "屏蔽所有应用消息推送，但不耽误早上闹钟与紧急语音电话",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = dndState.allowPhoneCallsAndAlarms,
                            onCheckedChange = { FocusDndManager.setAllowPhoneCallsAndAlarms(context, it) }
                        )
                    }
                }
            }
        }

        // Local Intercepted Messages Archive Box
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "📥 已静默屏蔽的消息记录 (${dndState.recentBlockedMessages.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                if (dndState.recentBlockedMessages.isNotEmpty()) {
                    TextButton(onClick = { FocusDndManager.clearBlockedHistory() }) {
                        Text("清空记录")
                    }
                }
            }
        }

        if (dndState.recentBlockedMessages.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = "开启勿扰后，被屏蔽的其他应用（或未勾选的主号/分身）通知会静默收纳在此，方便你退出勿扰后随时查阅不漏事。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(dndState.recentBlockedMessages) { rec ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (rec.isClone) "🚫 [${rec.appLabel} · 分身Ⅱ] ${rec.title}"
                                else "🚫 [${rec.appLabel} · 本应用] ${rec.title}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = FormatUtils.formatTimestamp(rec.timestamp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (rec.previewText.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = rec.previewText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddAppDialog) {
        AddCustomWhitelistAppDialog(
            existingPackages = dndState.rules.map { it.packageName }.toSet(),
            onPickApp = { pkg, label ->
                FocusDndManager.updateAppRule(
                    context = context,
                    packageName = pkg,
                    appLabel = label,
                    allowMainApp = true,
                    allowCloneApp = false
                )
                showAddAppDialog = false
            },
            onDismiss = { showAddAppDialog = false }
        )
    }
}

@Composable
private fun PermissionRowItem(
    title: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.NotificationsActive,
            contentDescription = null,
            tint = if (granted) Color(0xFF059669) else Color(0xFFD97706),
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF78350F),
            modifier = Modifier.weight(1f)
        )
        if (granted) {
            Text(
                text = "已就绪",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF059669),
                fontWeight = FontWeight.Bold
            )
        } else {
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFD97706),
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("去开启", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun CloneAwareRuleCard(
    rule: AppPopupRule,
    isBuiltInCore: Boolean,
    onUpdate: (allowMain: Boolean, allowClone: Boolean) -> Unit,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val engine = remember(context) { DesktopOrganizerEngine(context) }
    val iconBmp = remember(rule.packageName) {
        engine.loadAppIconBitmap(rule.packageName, 96)?.asImageBitmap()
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (iconBmp != null) {
                    Image(
                        bitmap = iconBmp,
                        contentDescription = rule.appLabel,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(11.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Apps,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rule.appLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = rule.summaryText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (rule.allowMainApp || rule.allowCloneApp) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (!isBuiltInCore) {
                    IconButton(onClick = onRemove) {
                        Icon(
                            Icons.Filled.DeleteOutline,
                            contentDescription = "移除",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Quick Mode Preset Chips + Independent Main vs Clone Toggles!
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = rule.allowMainApp,
                    onClick = { onUpdate(!rule.allowMainApp, rule.allowCloneApp) },
                    label = {
                        Text(
                            text = if (rule.allowMainApp) "✓ 本应用(主号)弹窗" else "本应用(主号)屏蔽",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFF2563EB),
                        selectedLabelColor = Color.White
                    ),
                    modifier = Modifier.weight(1f)
                )

                FilterChip(
                    selected = rule.allowCloneApp,
                    onClick = { onUpdate(rule.allowMainApp, !rule.allowCloneApp) },
                    label = {
                        Text(
                            text = if (rule.allowCloneApp) "✓ 应用分身(Ⅱ)弹窗" else "应用分身(Ⅱ)屏蔽",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFF7C3AED),
                        selectedLabelColor = Color.White
                    ),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun AddCustomWhitelistAppDialog(
    existingPackages: Set<String>,
    onPickApp: (pkg: String, label: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val engine = remember(context) { DesktopOrganizerEngine(context) }
    var apps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
    var search by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val scanned = engine.scanAndClassifyDesktopApps()
        apps = scanned
            .filter { !it.isClone && it.packageName !in existingPackages }
            .distinctBy { it.packageName }
    }

    val filtered = remember(apps, search) {
        val q = search.trim()
        if (q.isEmpty()) apps else apps.filter {
            it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加允许勿扰弹窗的应用") },
        text = {
            Column(modifier = Modifier.height(360.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    singleLine = true,
                    placeholder = { Text("搜索应用名称…") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filtered, key = { it.packageName }) { app ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPickApp(app.packageName, app.label) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${app.category.emoji} ${app.label}",
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "添加",
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}
