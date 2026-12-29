package com.vivox.smarttidy.engine

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.vivox.smarttidy.CleanLauncherActivity
import com.vivox.smarttidy.DesktopFolderPopupActivity
import com.vivox.smarttidy.widget.SmartDesktopWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class DesktopFolderCategory(
    val title: String,
    val shortName: String,
    val emoji: String,
    val colorHex: Long,
    val description: String,
    val sortOrder: Int
) {
    SOCIAL_IM(
        title = "社交与即时通讯",
        shortName = "社交高频",
        emoji = "💬",
        colorHex = 0xFF10B981,
        description = "微信(含分身)、QQ(含分身)、企业微信、Telegram、小红书、微博",
        sortOrder = 1
    ),
    FINANCE_PAY(
        title = "金融支付与银行",
        shortName = "支付金融",
        emoji = "💳",
        colorHex = 0xFF2563EB,
        description = "支付宝、云闪付、各大手机银行、证券理财与数字人民币",
        sortOrder = 2
    ),
    WORK_AI_DOCS(
        title = "办公效率与 AI",
        shortName = "办公与AI",
        emoji = "💼",
        colorHex = 0xFF4F46E5,
        description = "WPS、腾讯会议、邮箱、网盘、浏览器与 DeepSeek/豆包/可灵等 AI",
        sortOrder = 3
    ),
    SHOPPING_LIFE(
        title = "购物外卖与生活",
        shortName = "购物生活",
        emoji = "🛍️",
        colorHex = 0xFFF59E0B,
        description = "淘宝、京东、拼多多、美团、饿了么、闲鱼、快递服务",
        sortOrder = 4
    ),
    VIDEO_MUSIC(
        title = "影音娱乐与直播",
        shortName = "影音娱乐",
        emoji = "🎬",
        colorHex = 0xFFEC4899,
        description = "抖音、B站、快手、腾讯视频、爱奇艺、网易云与QQ音乐",
        sortOrder = 5
    ),
    TRAVEL_MAP(
        title = "出行导航与差旅",
        shortName = "出行导航",
        emoji = "🚄",
        colorHex = 0xFF06B6D4,
        description = "高德/百度地图、滴滴打车、12306、携程飞猪、交管12123",
        sortOrder = 6
    ),
    GAMES(
        title = "游戏竞技空间",
        shortName = "游戏空间",
        emoji = "🎮",
        colorHex = 0xFF8B5CF6,
        description = "王者荣耀、和平精英、原神、星穹铁道及各类手游自动归拢",
        sortOrder = 7
    ),
    VIVO_SYSTEM_TOOLS(
        title = "vivo 系统与工具",
        shortName = "系统工具",
        emoji = "🛠️",
        colorHex = 0xFF0284C7,
        description = "相机、相册、设置、i管家、互传、应用商店与日常实用工具",
        sortOrder = 8
    ),
    OTHER_LOW_FREQ(
        title = "低频与长尾收纳",
        shortName = "低频收纳",
        emoji = "📦",
        colorHex = 0xFF64748B,
        description = "不常用杂项应用集中收纳，彻底告别手机桌面翻 10 页找图标",
        sortOrder = 9
    );

    val shortcutId: String
        get() = "smart_folder_${name.lowercase(Locale.ROOT)}"

    companion object {
        fun fromNameOrDefault(name: String?): DesktopFolderCategory {
            return entries.firstOrNull { it.name == name } ?: SOCIAL_IM
        }
    }
}

enum class PinFolderOutcome {
    PINNED_SUCCESS,
    UPDATED_EXISTING,
    BLOCKED_BY_VIVO_SHORTCUT_PERMISSION,
    UNSUPPORTED
}

data class InstalledAppItem(
    val packageName: String,
    val activityName: String,
    val label: String,
    val isClone: Boolean,
    val userSerialNumber: Long,
    val userId: Int,
    val isSystemApp: Boolean,
    val apkSizeBytes: Long,
    val category: DesktopFolderCategory
) {
    val uniqueKey: String
        get() = "${packageName}_u${userId}_c${if (isClone) 1 else 0}"

    val cleanGridLabel: String
        get() = label.removeSuffix(" · 分身Ⅱ").trim()

    val displayLabel: String
        get() = if (isClone && !label.contains("分身") && !label.contains("Ⅱ")) {
            "$label · 分身Ⅱ"
        } else {
            label
        }
}

class DesktopOrganizerEngine(private val context: Context) {

    private val overridePrefs =
        context.getSharedPreferences("desktop_folder_overrides", Context.MODE_PRIVATE)

    suspend fun scanAndClassifyDesktopApps(): List<InstalledAppItem> = withContext(Dispatchers.IO) {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        val userManager = context.getSystemService(Context.USER_SERVICE) as? android.os.UserManager
        val pm = context.packageManager
        val myUser = Process.myUserHandle()
        val result = ArrayList<InstalledAppItem>()
        val seenKeys = HashSet<String>()

        if (launcherApps != null && userManager != null) {
            val profiles: List<UserHandle> = runCatching { launcherApps.profiles }
                .getOrDefault(listOf(myUser))

            for (profile in profiles) {
                val serial = runCatching { userManager.getSerialNumberForUser(profile) }.getOrDefault(0L)
                val userId = extractUserIdFromHandle(profile, myUser)
                val isCloneProfile = profile != myUser || userId != 0

                val activities: List<LauncherActivityInfo> = runCatching {
                    launcherApps.getActivityList(null, profile)
                }.getOrDefault(emptyList())

                for (info in activities) {
                    val pkg = info.applicationInfo.packageName
                    if (pkg == context.packageName) continue
                    val actName = info.componentName.className
                    val label = info.label?.toString()?.trim().orEmpty().ifBlank { pkg }
                    val appInfo = info.applicationInfo
                    val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                        (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                    val apkSize = runCatching { File(appInfo.sourceDir).length() }.getOrDefault(0L)

                    val overrideCat = overridePrefs.getString(pkg, null)
                    val category = if (overrideCat != null) {
                        DesktopFolderCategory.fromNameOrDefault(overrideCat)
                    } else {
                        classifyAppPackage(pkg, label, appInfo)
                    }

                    val item = InstalledAppItem(
                        packageName = pkg,
                        activityName = actName,
                        label = label,
                        isClone = isCloneProfile,
                        userSerialNumber = serial,
                        userId = userId,
                        isSystemApp = isSys,
                        apkSizeBytes = apkSize,
                        category = category
                    )
                    if (seenKeys.add(item.uniqueKey)) {
                        result.add(item)
                    }
                }
            }
        }

        if (result.isEmpty()) {
            val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolves = pm.queryIntentActivities(mainIntent, 0)
            for (ri in resolves) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName
                if (pkg == context.packageName) continue
                val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
                val appInfo = ai.applicationInfo
                val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val apkSize = runCatching { File(appInfo.sourceDir).length() }.getOrDefault(0L)
                val overrideCat = overridePrefs.getString(pkg, null)
                val category = if (overrideCat != null) {
                    DesktopFolderCategory.fromNameOrDefault(overrideCat)
                } else {
                    classifyAppPackage(pkg, label, appInfo)
                }
                val item = InstalledAppItem(
                    packageName = pkg,
                    activityName = ai.name,
                    label = label,
                    isClone = false,
                    userSerialNumber = 0L,
                    userId = 0,
                    isSystemApp = isSys,
                    apkSizeBytes = apkSize,
                    category = category
                )
                if (seenKeys.add(item.uniqueKey)) {
                    result.add(item)
                }
            }
        }

        result.sortedWith(
            compareBy<InstalledAppItem> { it.category.sortOrder }
                .thenBy { it.isClone }
                .thenBy { priorityRank(it.packageName) }
                .thenBy { it.label }
        )
    }

    fun moveAppToCategory(packageName: String, newCategory: DesktopFolderCategory) {
        overridePrefs.edit().putString(packageName, newCategory.name).apply()
    }

    fun loadAppIconBitmap(packageName: String, sizePx: Int = 128): Bitmap? {
        return try {
            val drawable: Drawable = context.packageManager.getApplicationIcon(packageName)
            if (drawable is BitmapDrawable && drawable.bitmap != null) {
                return drawable.bitmap
            }
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Renders a crisp OriginOS-style 2x2 Mini-App-Icon Folder Bitmap (192x192 ARGB_8888)
     * so pinned desktop folders look like real OriginOS folders AND pass BBKLauncher2's bitmap icon validation!
     */
    fun renderSmartFolderIconBitmap(
        category: DesktopFolderCategory,
        appsInFolder: List<InstalledAppItem>
    ): Bitmap {
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Outer OriginOS squircle background tinted with category accent
        val bgRect = RectF(8f, 8f, size - 8f, size - 8f)
        paint.color = Color.parseColor("#F21E293B")
        canvas.drawRoundRect(bgRect, 46f, 46f, paint)

        // Subtle colored border ring
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = (category.colorHex.toInt() and 0x00FFFFFF) or (0xCC shl 24)
        canvas.drawRoundRect(bgRect, 46f, 46f, paint)
        paint.style = Paint.Style.FILL

        val previewApps = appsInFolder.distinctBy { it.packageName }.take(4)
        val cellSlots = listOf(
            Rect(28, 28, 90, 90),
            Rect(102, 28, 164, 90),
            Rect(28, 102, 90, 164),
            Rect(102, 102, 164, 164)
        )

        for (i in 0 until 4) {
            val slot = cellSlots[i]
            val slotF = RectF(slot)
            val appBmp = previewApps.getOrNull(i)?.let { loadAppIconBitmap(it.packageName, 96) }
            if (appBmp != null) {
                canvas.save()
                val clipPath = android.graphics.Path().apply {
                    addRoundRect(slotF, 16f, 16f, android.graphics.Path.Direction.CW)
                }
                canvas.clipPath(clipPath)
                canvas.drawBitmap(appBmp, null, slot, Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.restore()
            } else {
                paint.color = Color.parseColor("#2AFFFFFF")
                canvas.drawRoundRect(slotF, 16f, 16f, paint)
            }
        }
        return bmp
    }

    fun getCurrentlyPinnedShortcutIds(): Set<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptySet()
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return emptySet()
        return runCatching { sm.pinnedShortcuts.map { it.id }.toSet() }.getOrDefault(emptySet())
    }

    /**
     * Disables any legacy v2.x pinned folder shortcut boxes and hides the floating right-edge capsule
     * so SmartTidy X v3.0+ strictly arranges Vivo's own native desktop icons without adding extra boxes!
     */
    fun cleanupLegacyShortcutsAndEdgeDock(): Int {
        com.vivox.smarttidy.ui.DesktopEdgeDockController.setEnabled(context, false)
        runCatching { ShortcutManagerCompat.removeAllDynamicShortcuts(context) }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return 0
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return 0
        val legacyPinned = runCatching {
            sm.pinnedShortcuts
                .map { it.id }
                .filter { it.startsWith("smart_folder_") }
        }.getOrDefault(emptyList())

        if (legacyPinned.isNotEmpty()) {
            runCatching {
                sm.disableShortcuts(
                    legacyPinned,
                    "已升级为 vivo 原生桌面自动归纳模式，旧版快捷框已停用"
                )
            }
        }
        return legacyPinned.size
    }

    /**
     * Pins a Smart Categorized Folder shortcut to vivo OriginOS desktop AND verifies via
     * ShortcutManager.pinnedShortcuts whether BBKLauncher2 actually placed it or blocked it
     * due to Vivo's "桌面快捷方式" permission defaulting to Deny!
     */
    suspend fun pinSmartFolderAndVerify(
        category: DesktopFolderCategory,
        appsInFolder: List<InstalledAppItem>
    ): PinFolderOutcome = withContext(Dispatchers.IO) {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            return@withContext PinFolderOutcome.UNSUPPORTED
        }

        val folderBmp = renderSmartFolderIconBitmap(category, appsInFolder)
        val folderIntent = Intent(context, DesktopFolderPopupActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra(DesktopFolderPopupActivity.EXTRA_CATEGORY_NAME, category.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val shortcut = ShortcutInfoCompat.Builder(context, category.shortcutId)
            .setShortLabel(category.shortName)
            .setLongLabel("${category.emoji} ${category.title}")
            .setIcon(IconCompat.createWithBitmap(folderBmp))
            .setIntent(folderIntent)
            .build()

        // If already pinned on OriginOS desktop, update its 2x2 icon & intent cleanly instead of duplicate-pinning (which triggers vivo "添加失败")!
        val beforePinned = getCurrentlyPinnedShortcutIds()
        if (category.shortcutId in beforePinned) {
            runCatching { ShortcutManagerCompat.updateShortcuts(context, listOf(shortcut)) }
            return@withContext PinFolderOutcome.UPDATED_EXISTING
        }

        val requested = runCatching {
            ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
        }.getOrDefault(false)

        if (!requested) {
            return@withContext PinFolderOutcome.BLOCKED_BY_VIVO_SHORTCUT_PERMISSION
        }

        // Wait 750ms for Vivo BBKLauncher2 to process the pin request and check real OS pinnedShortcuts state!
        delay(750L)
        val afterPinned = getCurrentlyPinnedShortcutIds()
        if (category.shortcutId in afterPinned) {
            PinFolderOutcome.PINNED_SUCCESS
        } else {
            PinFolderOutcome.BLOCKED_BY_VIVO_SHORTCUT_PERMISSION
        }
    }

    /**
     * Directly opens Vivo OriginOS's "桌面快捷方式 (Desktop Shortcut)" permission toggle screen!
     * Tries BBKLauncher2 PurviewActivity -> Vivo iManager single-app permission -> App Details Settings.
     */
    fun openVivoDesktopShortcutPermissionSettings() {
        val candidates = listOf(
            // 1. Vivo BBKLauncher2 exact Desktop Shortcut permission list activity
            Intent().apply {
                component = ComponentName(
                    "com.bbk.launcher2",
                    "com.bbk.launcher2.installshortcut.PurviewActivity"
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            // 2. Vivo iManager single-app permission page
            Intent("permission.intent.action.softPermissionDetail").apply {
                putExtra("packagename", context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            // 3. Vivo PermissionManager main tab activity
            Intent().apply {
                component = ComponentName(
                    "com.vivo.permissionmanager",
                    "com.vivo.permissionmanager.activity.PurviewTabActivity"
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            // 4. Standard Android App Info page (应用详情 -> 权限 -> 桌面快捷方式 -> 允许)
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )

        for (intent in candidates) {
            val started = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (started) return
        }
    }

    /**
     * Attempts programmatic AppWidget pin and checks if OriginOS actually added an instance.
     * (Vivo OriginOS blocks code-driven requestPinAppWidget for non-Vivo-Store apps, requiring manual 2-finger pinch add).
     */
    suspend fun tryPinWidgetAndVerify(): Boolean = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return@withContext false
        val mgr = AppWidgetManager.getInstance(context)
        val provider = ComponentName(context, SmartDesktopWidgetProvider::class.java)
        val beforeCount = mgr.getAppWidgetIds(provider).size

        if (mgr.isRequestPinAppWidgetSupported) {
            val callback = PendingIntent.getBroadcast(
                context,
                200,
                Intent(context, SmartDesktopWidgetProvider::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            runCatching { mgr.requestPinAppWidget(provider, null, callback) }
            delay(750L)
        }
        val afterCount = mgr.getAppWidgetIds(provider).size
        afterCount > beforeCount
    }

    fun launchApp(item: InstalledAppItem): Boolean {
        return try {
            val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
            val userManager = context.getSystemService(Context.USER_SERVICE) as? android.os.UserManager
            if (launcherApps != null && userManager != null) {
                val handle = userManager.getUserForSerialNumber(item.userSerialNumber)
                    ?: Process.myUserHandle()
                launcherApps.startMainActivity(
                    ComponentName(item.packageName, item.activityName),
                    handle,
                    null,
                    null
                )
                return true
            }
            val launchIntent = context.packageManager.getLaunchIntentForPackage(item.packageName)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                true
            } else {
                false
            }
        } catch (_: Throwable) {
            val fallback = context.packageManager.getLaunchIntentForPackage(item.packageName)
            if (fallback != null) {
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(fallback) }.isSuccess
            } else {
                false
            }
        }
    }

    fun requestUninstallApp(packageName: String) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun isCleanLauncherModeEnabled(): Boolean {
        val comp = ComponentName(context, CleanLauncherActivity::class.java)
        return context.packageManager.getComponentEnabledSetting(comp) ==
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }

    fun setCleanLauncherModeEnabled(enabled: Boolean) {
        val comp = ComponentName(context, CleanLauncherActivity::class.java)
        context.packageManager.setComponentEnabledSetting(
            comp,
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
    }

    companion object {
        private val SOCIAL_PACKAGES = setOf(
            "com.tencent.mm", "com.tencent.mobileqq", "com.tencent.tim",
            "com.tencent.wework", "com.alibaba.android.rimet", "com.ss.android.lark",
            "com.xingin.xhs", "com.sina.weibo", "com.zhihu.android", "com.douban.frodo",
            "org.telegram.messenger", "org.thunderdog.challegram", "com.whatsapp",
            "com.discord", "com.instagram.android", "com.twitter.android",
            "com.facebook.katana", "com.facebook.orca", "com.snapchat.android",
            "com.immomo.momo", "cn.soulapp.android", "com.tieba.baidu"
        )

        private val FINANCE_PACKAGES = setOf(
            "com.eg.android.AlipayGphone", "com.unionpay", "cmb.pb", "com.icbc",
            "com.chinamworld.main", "com.android.bankabc", "com.chinamworld.bocmbci",
            "com.bankcomm.Bankcomm", "com.yitong.mbank.psbc", "com.pingan.paces.ccms",
            "cn.gov.pbc.dcep", "com.hexin.plat.android", "com.eastmoney.android.berlin",
            "com.tencent.portfolio", "com.jd.jrapp"
        )

        private val SHOPPING_LIFE_PACKAGES = setOf(
            "com.taobao.taobao", "com.jingdong.app.mall", "com.xunmeng.pinduoduo",
            "com.taobao.idlefish", "com.shizhuang.duapp", "com.achievo.vipshop",
            "com.sankuai.meituan", "com.sankuai.meituan.takeoutnew", "me.ele",
            "com.dianping.v1", "com.wudaokou.hippo", "com.cainiao.wireless",
            "com.sf.activity", "com.samsclub.app", "com.pupumall.customer"
        )

        private val VIDEO_MUSIC_PACKAGES = setOf(
            "com.ss.android.ugc.aweme", "com.smile.gifmaker", "tv.danmaku.bili",
            "com.tencent.qqlive", "com.qiyi.video", "com.youku.phone",
            "com.hunantv.imgo.activity", "com.netease.cloudmusic", "com.tencent.qqmusic",
            "com.kugou.android", "com.ximalaya.ting.android", "io.iftech.android.podcast",
            "com.google.android.youtube", "com.spotify.music", "com.netflix.mediaclient"
        )

        private val WORK_AI_PACKAGES = setOf(
            "cn.wps.moffice_eng", "com.tencent.wemeet.app", "com.tencent.docs",
            "com.netease.mobimail", "com.tencent.androidqqmail", "com.baidu.netdisk",
            "com.alicloud.databox", "com.quark.browser", "com.android.chrome",
            "com.microsoft.emmx", "com.vivo.browser", "com.larus.nova",
            "com.moonshot.kimichat", "com.deepseek.chat", "com.openai.chatgpt",
            "com.tencent.hunyuan.app.chat", "com.anthropic.claude",
            "com.google.android.apps.bard", "ai.perplexity.app.android", "notion.id"
        )

        private val TRAVEL_MAP_PACKAGES = setOf(
            "com.autonavi.minimap", "com.baidu.BaiduMap", "com.sdu.didi.psnger",
            "com.MobileTicket", "ctrip.android.view", "com.Qunar", "com.taobao.trip",
            "com.umetrip.android.msky.app", "com.jingyao.easybike", "com.tmri.app.main",
            "com.google.android.apps.maps"
        )

        // Strict AI app identifiers (avoids substring "ai" matching "main", "baidu", "cainiao", etc.!)
        private val AI_EXACT_KEYWORDS = listOf(
            "deepseek", "chatgpt", "openai", "kimichat", "moonshot", "doubao",
            "klingai", "kling", "hunyuan", "claude", "gemini", "perplexity",
            "tongyi", "qianwen", "zhipu", "chatglm", "豆包", "可灵", "即梦", "元宝", "通义", "文心一言"
        )

        fun classifyAppPackage(
            packageName: String,
            label: String,
            appInfo: ApplicationInfo? = null
        ): DesktopFolderCategory {
            val lowerPkg = packageName.lowercase(Locale.ROOT)
            val lowerLabel = label.lowercase(Locale.ROOT)

            // 1. Exact flagship tables & AI tools first (so KlingAI etc. land in WORK_AI_DOCS accurately)
            if (packageName in SOCIAL_PACKAGES) return DesktopFolderCategory.SOCIAL_IM
            if (packageName in FINANCE_PACKAGES) return DesktopFolderCategory.FINANCE_PAY
            if (packageName in SHOPPING_LIFE_PACKAGES) return DesktopFolderCategory.SHOPPING_LIFE
            if (packageName in VIDEO_MUSIC_PACKAGES) return DesktopFolderCategory.VIDEO_MUSIC
            if (packageName in WORK_AI_PACKAGES) return DesktopFolderCategory.WORK_AI_DOCS
            if (packageName in TRAVEL_MAP_PACKAGES) return DesktopFolderCategory.TRAVEL_MAP

            if (AI_EXACT_KEYWORDS.any { lowerLabel.contains(it) || lowerPkg.contains(it) }) {
                return DesktopFolderCategory.WORK_AI_DOCS
            }

            // 2. Android ApplicationInfo.category hint
            if (appInfo != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                when (appInfo.category) {
                    ApplicationInfo.CATEGORY_GAME -> return DesktopFolderCategory.GAMES
                    ApplicationInfo.CATEGORY_SOCIAL -> return DesktopFolderCategory.SOCIAL_IM
                    ApplicationInfo.CATEGORY_VIDEO,
                    ApplicationInfo.CATEGORY_AUDIO -> return DesktopFolderCategory.VIDEO_MUSIC
                    ApplicationInfo.CATEGORY_MAPS -> return DesktopFolderCategory.TRAVEL_MAP
                    ApplicationInfo.CATEGORY_PRODUCTIVITY -> return DesktopFolderCategory.WORK_AI_DOCS
                }
            }

            // 3. Game publishers
            if (lowerPkg.startsWith("com.tencent.tmgp.") ||
                lowerPkg.startsWith("com.mihoyo.") ||
                lowerPkg.startsWith("com.hypergryph.") ||
                lowerPkg.startsWith("com.kurogame.") ||
                lowerPkg == "com.tencent.kihan" ||
                lowerPkg.contains(".game") ||
                listOf("游戏", "王者", "原神", "火影", "星穹", "吃鸡", "和平精英", "手游").any { lowerLabel.contains(it) }
            ) {
                return DesktopFolderCategory.GAMES
            }

            // 4. Semantic Chinese & safe English keywords (NO bare 2-letter "ai"!)
            if (listOf(
                    "银行", "证券", "支付", "钱包", "理财", "信用卡", "期货", "基金", "闪付",
                    "币安", "欧易", "bank", "wallet", "finance", "binance", "okx", "bitget", "crypto"
                ).any { lowerLabel.contains(it) || lowerPkg.contains(it) }
            ) {
                return DesktopFolderCategory.FINANCE_PAY
            }

            if (listOf("聊天", "社交", "微信", "通讯", "社区", "论坛", "微博", "小红书", "messenger", "telegram").any {
                    lowerLabel.contains(it) || lowerPkg.contains(it)
                }
            ) {
                return DesktopFolderCategory.SOCIAL_IM
            }

            if (listOf("办公", "文档", "会议", "邮箱", "网盘", "云盘", "笔记", "翻译", "浏览器", "扫描", "wps", "office", "netdisk", "browser").any {
                    lowerLabel.contains(it) || lowerPkg.contains(it)
                }
            ) {
                return DesktopFolderCategory.WORK_AI_DOCS
            }

            if (listOf(
                    "商城", "购物", "外卖", "买菜", "快递", "优选", "超市", "团购", "回收",
                    "国网", "电网", "快办", "政务", "社保", "公积金", "米家", "smarthome", "shop", "mall"
                ).any { lowerLabel.contains(it) || lowerPkg.contains(it) }
            ) {
                return DesktopFolderCategory.SHOPPING_LIFE
            }

            if (listOf(
                    "视频", "音乐", "影视", "直播", "短剧", "读书", "听书", "电台", "阅读", "小说", "动漫",
                    "weread", "video", "music", "player"
                ).any { lowerLabel.contains(it) || lowerPkg.contains(it) }
            ) {
                return DesktopFolderCategory.VIDEO_MUSIC
            }

            if (listOf("地图", "导航", "出行", "打车", "航空", "酒店", "旅行", "公交", "地铁", "铁路", "12306", "12123", "汽车", "travel").any {
                    lowerLabel.contains(it) || lowerPkg.contains(it)
                }
            ) {
                return DesktopFolderCategory.TRAVEL_MAP
            }

            if (lowerPkg.startsWith("com.vivo.") ||
                lowerPkg.startsWith("com.bbk.") ||
                lowerPkg.startsWith("com.iqoo.") ||
                lowerPkg.startsWith("com.android.") ||
                listOf("相机", "相册", "设置", "文件管理", "蓝牙", "遥控", "互传", "应用商店", "i管家", "photos").any {
                    lowerLabel.contains(it)
                } ||
                (appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0)
            ) {
                return DesktopFolderCategory.VIVO_SYSTEM_TOOLS
            }

            return DesktopFolderCategory.OTHER_LOW_FREQ
        }

        private fun priorityRank(pkg: String): Int = when (pkg) {
            "com.tencent.mm" -> 1
            "com.tencent.mobileqq" -> 2
            "com.eg.android.AlipayGphone" -> 3
            "com.taobao.taobao" -> 4
            "com.ss.android.ugc.aweme" -> 5
            else -> 50
        }

        fun extractUserIdFromHandle(handle: UserHandle, primaryUser: UserHandle): Int {
            if (handle == primaryUser) return 0
            val str = handle.toString()
            val digits = Regex("""\d+""").find(str)?.value?.toIntOrNull()
            return digits ?: 999
        }
    }
}
