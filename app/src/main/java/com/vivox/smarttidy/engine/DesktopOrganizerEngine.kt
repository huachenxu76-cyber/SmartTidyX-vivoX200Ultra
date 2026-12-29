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
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.UserHandle
import com.vivox.smarttidy.CleanLauncherActivity
import com.vivox.smarttidy.DesktopFolderPopupActivity
import com.vivox.smarttidy.R
import com.vivox.smarttidy.widget.SmartDesktopWidgetProvider
import kotlinx.coroutines.Dispatchers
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
        description = "微信(含分身)、QQ(含分身)、钉钉、企业微信、飞书、小红书、微博",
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
        description = "WPS、腾讯会议、邮箱、网盘、浏览器与各类 AI 助手",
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

    companion object {
        fun fromNameOrDefault(name: String?): DesktopFolderCategory {
            return entries.firstOrNull { it.name == name } ?: OTHER_LOW_FREQ
        }
    }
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

    /**
     * Scans all launchable apps on vivo X200 Ultra across both primary profile (User 0)
     * and OriginOS App Clone profile (User 999 / Android 15 Clone Profile), automatically
     * classifying every app into 9 clean functional desktop folders!
     */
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

        // Fallback if LauncherApps returned empty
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
     * Launches either a primary app (User 0) or an OriginOS cloned app (User 999 / Clone Profile) seamlessly!
     */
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

    /**
     * Pins a Smart Categorized Folder shortcut directly onto vivo OriginOS native home screen!
     * Tapping the pinned icon opens DesktopFolderPopupActivity as a crisp floating folder sheet.
     */
    fun pinSmartFolderToOriginOsDesktop(category: DesktopFolderCategory): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!sm.isRequestPinShortcutSupported) return false

        val folderIntent = Intent(context, DesktopFolderPopupActivity::class.java).apply {
            action = "com.vivox.smarttidy.OPEN_SMART_FOLDER"
            putExtra(DesktopFolderPopupActivity.EXTRA_CATEGORY_NAME, category.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val shortcut = ShortcutInfo.Builder(context, "smart_folder_${category.name.lowercase(Locale.ROOT)}")
            .setShortLabel("${category.emoji}${category.shortName}")
            .setLongLabel("${category.emoji} ${category.title}")
            .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(folderIntent)
            .build()

        // Also update dynamic shortcuts so long-pressing app icon on desktop shows top folders!
        runCatching {
            val existing = sm.dynamicShortcuts.filter { it.id != shortcut.id }.take(3)
            sm.dynamicShortcuts = existing + shortcut
        }

        return sm.requestPinShortcut(shortcut, null)
    }

    /**
     * Requests OriginOS Launcher to pin the 4x2 "智理桌面聚合舱" Widget directly onto the desktop!
     */
    fun requestPinDesktopOrganizerWidget(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val provider = ComponentName(context, SmartDesktopWidgetProvider::class.java)
        if (!appWidgetManager.isRequestPinAppWidgetSupported) return false
        val callback = PendingIntent.getBroadcast(
            context,
            200,
            Intent(context, SmartDesktopWidgetProvider::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return appWidgetManager.requestPinAppWidget(provider, null, callback)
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
            "org.telegram.messenger", "com.whatsapp", "com.discord", "com.immomo.momo",
            "cn.soulapp.android", "com.tieba.baidu"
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
            "com.kugou.android", "com.ximalaya.ting.android", "io.iftech.android.podcast"
        )

        private val WORK_AI_PACKAGES = setOf(
            "cn.wps.moffice_eng", "com.tencent.wemeet.app", "com.tencent.docs",
            "com.netease.mobimail", "com.tencent.androidqqmail", "com.baidu.netdisk",
            "com.alicloud.databox", "com.quark.browser", "com.android.chrome",
            "com.microsoft.emmx", "com.vivo.browser", "com.larus.nova",
            "com.moonshot.kimichat", "com.deepseek.chat", "com.openai.chatgpt",
            "com.tencent.hunyuan.app.chat", "notion.id"
        )

        private val TRAVEL_MAP_PACKAGES = setOf(
            "com.autonavi.minimap", "com.baidu.BaiduMap", "com.sdu.didi.psnger",
            "com.MobileTicket", "ctrip.android.view", "com.Qunar", "com.taobao.trip",
            "com.umetrip.android.msky.app", "com.jingyao.easybike", "com.tmri.app.main"
        )

        fun classifyAppPackage(
            packageName: String,
            label: String,
            appInfo: ApplicationInfo? = null
        ): DesktopFolderCategory {
            val lowerPkg = packageName.lowercase(Locale.ROOT)
            val lowerLabel = label.lowercase(Locale.ROOT)

            // 1. Exact flagship app table
            if (packageName in SOCIAL_PACKAGES) return DesktopFolderCategory.SOCIAL_IM
            if (packageName in FINANCE_PACKAGES) return DesktopFolderCategory.FINANCE_PAY
            if (packageName in SHOPPING_LIFE_PACKAGES) return DesktopFolderCategory.SHOPPING_LIFE
            if (packageName in VIDEO_MUSIC_PACKAGES) return DesktopFolderCategory.VIDEO_MUSIC
            if (packageName in WORK_AI_PACKAGES) return DesktopFolderCategory.WORK_AI_DOCS
            if (packageName in TRAVEL_MAP_PACKAGES) return DesktopFolderCategory.TRAVEL_MAP

            // 2. Android ApplicationInfo.category hint (Android 8+)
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

            // 3. Game engines / publisher package patterns
            if (lowerPkg.startsWith("com.tencent.tmgp.") ||
                lowerPkg.startsWith("com.mihoyo.") ||
                lowerPkg.startsWith("com.hypergryph.") ||
                lowerPkg.startsWith("com.kurogame.") ||
                lowerPkg.contains(".game") ||
                lowerLabel.contains("游戏") || lowerLabel.contains("王者") || lowerLabel.contains("原神")
            ) {
                return DesktopFolderCategory.GAMES
            }

            // 4. Semantic Chinese & English keyword matching
            if (listOf("银行", "证券", "支付", "钱包", "理财", "信用卡", "bank", "pay", "finance").any {
                    lowerLabel.contains(it) || lowerPkg.contains(it)
                }
            ) {
                return DesktopFolderCategory.FINANCE_PAY
            }

            if (listOf("聊天", "社交", "微信", "通讯", "社区", "论坛", "chat", "messenger").any {
                    lowerLabel.contains(it) || lowerPkg.contains(it)
                }
            ) {
                return DesktopFolderCategory.SOCIAL_IM
            }

            if (listOf("办公", "文档", "会议", "邮箱", "网盘", "笔记", "翻译", "浏览器", "扫描", "office", "mail", "note", "cloud", "ai").any {
                    lowerLabel.contains(it) || lowerPkg.contains(it)
                }
            ) {
                return DesktopFolderCategory.WORK_AI_DOCS
            }

            if (listOf("商城", "购物", "外卖", "买菜", "快递", "优选", "超市", "团购", "shop", "mall").any {
                    lowerLabel.contains(it) || lowerPkg.contains(it)
                }
            ) {
                return DesktopFolderCategory.SHOPPING_LIFE
            }

            if (listOf("视频", "音乐", "影视", "直播", "听书", "电台", "阅读", "小说", "动漫", "video", "music", "player").any {
                    lowerLabel.contains(it) || lowerPkg.contains(it)
                }
            ) {
                return DesktopFolderCategory.VIDEO_MUSIC
            }

            if (listOf("地图", "导航", "出行", "打车", "航空", "酒店", "旅行", "公交", "地铁", "铁路", "汽车", "map", "travel").any {
                    lowerLabel.contains(it) || lowerPkg.contains(it)
                }
            ) {
                return DesktopFolderCategory.TRAVEL_MAP
            }

            // 5. Vivo / OriginOS / Android system tools
            if (lowerPkg.startsWith("com.vivo.") ||
                lowerPkg.startsWith("com.bbk.") ||
                lowerPkg.startsWith("com.iqoo.") ||
                lowerPkg.startsWith("com.android.") ||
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
            // Parse UserHandle{999} or UserHandle{10} string representation safely without hidden reflection
            val str = handle.toString()
            val digits = Regex("""\d+""").find(str)?.value?.toIntOrNull()
            return digits ?: 999
        }
    }
}
