package com.vivox.smarttidy.dnd

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.notification.StatusBarNotification
import com.vivox.smarttidy.widget.SmartDesktopWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class AppPopupRule(
    val packageName: String,
    val appLabel: String,
    val allowMainApp: Boolean,
    val allowCloneApp: Boolean
) {
    val summaryText: String
        get() = when {
            allowMainApp && allowCloneApp -> "本应用 + 分身 均允许弹窗"
            allowMainApp && !allowCloneApp -> "仅「本应用(主号)」弹窗 · 屏蔽分身"
            !allowMainApp && allowCloneApp -> "仅「应用分身(Ⅱ)」弹窗 · 屏蔽主号"
            else -> "本应用与分身全部屏蔽"
        }
}

data class BlockedMessageRecord(
    val timestamp: Long,
    val packageName: String,
    val appLabel: String,
    val isClone: Boolean,
    val title: String,
    val previewText: String
)

data class FocusDndState(
    val isActive: Boolean = false,
    val rules: List<AppPopupRule> = emptyList(),
    val vibrateOnAllowedPopup: Boolean = true,
    val allowPhoneCallsAndAlarms: Boolean = true,
    val blockedCountThisSession: Int = 0,
    val allowedPopupCountThisSession: Int = 0,
    val recentBlockedMessages: List<BlockedMessageRecord> = emptyList()
)

object FocusDndManager {

    private const val PREFS_NAME = "smart_tidy_focus_dnd"
    private const val KEY_ACTIVE = "dnd_active"
    private const val KEY_RULES_JSON = "dnd_rules_json"
    private const val KEY_VIBRATE = "dnd_vibrate"
    private const val KEY_ALLOW_CALLS = "dnd_allow_calls"
    private const val KEY_PREV_FILTER = "dnd_prev_interruption_filter"

    const val ACTION_SWEEP_NOW = "com.vivox.smarttidy.ACTION_DND_SWEEP_NOW"

    private val _state = MutableStateFlow(FocusDndState())
    val state: StateFlow<FocusDndState> = _state.asStateFlow()

    @Volatile
    private var initialized = false

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val active = prefs.getBoolean(KEY_ACTIVE, false)
            val vibrate = prefs.getBoolean(KEY_VIBRATE, true)
            val allowCalls = prefs.getBoolean(KEY_ALLOW_CALLS, true)
            val rules = loadRulesFromPrefs(prefs)
            _state.value = FocusDndState(
                isActive = active,
                rules = rules,
                vibrateOnAllowedPopup = vibrate,
                allowPhoneCallsAndAlarms = allowCalls
            )
            initialized = true
        }
    }

    fun hasNotificationListenerAccess(context: Context): Boolean {
        val enabledListeners = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        val myComponent = ComponentName(context, FocusDndListenerService::class.java).flattenToString()
        return enabledListeners.contains(myComponent) || enabledListeners.contains(context.packageName)
    }

    fun hasDndPolicyAccess(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        return nm?.isNotificationPolicyAccessGranted == true
    }

    fun hasOverlayPopupAccess(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openDndPolicySettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openOverlayPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /**
     * Toggles the Advanced Clone-Aware Focus DND Mode immediately!
     * When turned ON:
     *  1. Activates Android System Priority DND suppressing all other apps' heads-up PEEK popups & sounds.
     *  2. Instructs FocusDndListenerService to sweep existing clutter notifications and intercept incoming ones.
     * When turned OFF:
     *  1. Restores the user's previous interruption filter cleanly.
     */
    fun setFocusDndActive(context: Context, active: Boolean) {
        ensureInitialized(context)
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_ACTIVE, active).apply()

        val cur = _state.value
        _state.value = cur.copy(
            isActive = active,
            blockedCountThisSession = if (active) 0 else cur.blockedCountThisSession,
            allowedPopupCountThisSession = if (active) 0 else cur.allowedPopupCountThisSession
        )

        applySystemInterruptionShield(appCtx, prefs, active, cur.allowPhoneCallsAndAlarms)

        if (active) {
            appCtx.sendBroadcast(Intent(ACTION_SWEEP_NOW).setPackage(appCtx.packageName))
        } else {
            FloatingMessageBannerController.dismissCurrentBanner(appCtx)
        }

        // Refresh OriginOS Desktop Widget DND indicator immediately
        SmartDesktopWidgetProvider.refreshAllWidgets(appCtx)
    }

    fun updateAppRule(
        context: Context,
        packageName: String,
        appLabel: String,
        allowMainApp: Boolean,
        allowCloneApp: Boolean
    ) {
        ensureInitialized(context)
        val cur = _state.value
        val updated = cur.rules.toMutableList()
        val idx = updated.indexOfFirst { it.packageName == packageName }
        val rule = AppPopupRule(packageName, appLabel, allowMainApp, allowCloneApp)
        if (idx >= 0) {
            updated[idx] = rule
        } else {
            updated.add(0, rule)
        }
        saveRulesToPrefs(context, updated)
        _state.value = cur.copy(rules = updated)
    }

    fun removeCustomAppRule(context: Context, packageName: String) {
        ensureInitialized(context)
        val updated = _state.value.rules.filterNot { it.packageName == packageName }
        saveRulesToPrefs(context, updated)
        _state.value = _state.value.copy(rules = updated)
    }

    fun setVibrateOnPopup(context: Context, enabled: Boolean) {
        ensureInitialized(context)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_VIBRATE, enabled).apply()
        _state.value = _state.value.copy(vibrateOnAllowedPopup = enabled)
    }

    fun setAllowPhoneCallsAndAlarms(context: Context, enabled: Boolean) {
        ensureInitialized(context)
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_ALLOW_CALLS, enabled).apply()
        _state.value = _state.value.copy(allowPhoneCallsAndAlarms = enabled)
        if (_state.value.isActive) {
            applySystemInterruptionShield(appCtx, prefs, active = true, allowCallsAndAlarms = enabled)
        }
    }

    fun clearBlockedHistory() {
        _state.value = _state.value.copy(
            recentBlockedMessages = emptyList(),
            blockedCountThisSession = 0
        )
    }

    fun recordBlockedNotification(record: BlockedMessageRecord) {
        val cur = _state.value
        val list = (listOf(record) + cur.recentBlockedMessages).take(80)
        _state.value = cur.copy(
            blockedCountThisSession = cur.blockedCountThisSession + 1,
            recentBlockedMessages = list
        )
    }

    fun recordAllowedPopup() {
        val cur = _state.value
        _state.value = cur.copy(
            allowedPopupCountThisSession = cur.allowedPopupCountThisSession + 1
        )
    }

    /**
     * Pure deterministic rule evaluation used by both FocusDndListenerService and JUnit unit tests!
     */
    fun shouldAllowPopup(
        rules: List<AppPopupRule>,
        rawPackageName: String,
        isClone: Boolean
    ): Boolean {
        val basePkg = normalizeBasePackage(rawPackageName)
        val matched = rules.firstOrNull { it.packageName.equals(basePkg, ignoreCase = true) }
            ?: return false
        return if (isClone) matched.allowCloneApp else matched.allowMainApp
    }

    /**
     * Pure deterministic OriginOS 5 / Android 15 App Clone detector:
     *  - User 0 (uid < 100,000, key "0|...") => Main App (本应用)
     *  - User 999 (vivo OriginOS 应用分身, uid 999xxxxx, key "999|...") or Android 14/15 Clone Profile (userId 10/11) => Clone App (分身)
     *  - Also detects Vivo clone extras and third-party clone package suffixes.
     */
    fun detectIsCloneFromSignals(
        uid: Int,
        sbnKey: String,
        packageName: String,
        subText: String = "",
        vivoCloneFlag: Int = 0
    ): Boolean {
        // 1. AOSP UserHandle.PER_USER_RANGE = 100,000 check (catches Vivo User 999 & Android 15 Clone Profile)
        val userIdFromUid = uid / 100_000
        if (userIdFromUid != 0) return true

        // 2. StatusBarNotification key prefix "<userId>|pkg|..."
        val pipeIdx = sbnKey.indexOf('|')
        if (pipeIdx > 0) {
            val keyUserPrefix = sbnKey.substring(0, pipeIdx)
            val keyUserId = keyUserPrefix.toIntOrNull()
            if (keyUserId != null && keyUserId != 0) return true
        }

        // 3. Vivo OriginOS notification extras or subText markers
        if (vivoCloneFlag == 1) return true
        if (subText.contains("分身") || subText.contains("双开")) return true

        // 4. Third-party clone wrapper package conventions
        val lowerPkg = packageName.lowercase(Locale.ROOT)
        if (lowerPkg.endsWith(".clone") || lowerPkg.endsWith(".dual") || lowerPkg.contains(".clone.")) {
            return true
        }

        return false
    }

    fun isCloneNotification(sbn: StatusBarNotification): Boolean {
        val extras = sbn.notification?.extras
        val subText = extras?.getCharSequence("android.subText")?.toString().orEmpty()
        val vivoFlag = extras?.getInt("vivo.clone_flag", 0) ?: 0
        return detectIsCloneFromSignals(
            uid = sbn.uid,
            sbnKey = sbn.key.orEmpty(),
            packageName = sbn.packageName.orEmpty(),
            subText = subText,
            vivoCloneFlag = vivoFlag
        )
    }

    fun normalizeBasePackage(rawPkg: String): String {
        return rawPkg
            .removeSuffix(".clone")
            .removeSuffix(".dual")
    }

    private fun applySystemInterruptionShield(
        context: Context,
        prefs: android.content.SharedPreferences,
        active: Boolean,
        allowCallsAndAlarms: Boolean
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (!nm.isNotificationPolicyAccessGranted) return

        runCatching {
            if (active) {
                val currentFilter = nm.currentInterruptionFilter
                if (currentFilter != NotificationManager.INTERRUPTION_FILTER_PRIORITY) {
                    prefs.edit().putInt(KEY_PREV_FILTER, currentFilter).apply()
                }

                var priorityCategories = 0
                if (allowCallsAndAlarms) {
                    priorityCategories = NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS or
                        NotificationManager.Policy.PRIORITY_CATEGORY_CALLS or
                        NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS
                }

                var suppressedVisuals = NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK or
                    NotificationManager.Policy.SUPPRESSED_EFFECT_LIGHTS
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    suppressedVisuals = suppressedVisuals or
                        NotificationManager.Policy.SUPPRESSED_EFFECT_AMBIENT or
                        NotificationManager.Policy.SUPPRESSED_EFFECT_FULL_SCREEN_INTENT
                }

                nm.notificationPolicy = NotificationManager.Policy(
                    priorityCategories,
                    NotificationManager.Policy.PRIORITY_SENDERS_ANY,
                    NotificationManager.Policy.PRIORITY_SENDERS_STARRED,
                    suppressedVisuals
                )
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            } else {
                val prev = prefs.getInt(KEY_PREV_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL)
                nm.setInterruptionFilter(
                    if (prev == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) {
                        NotificationManager.INTERRUPTION_FILTER_ALL
                    } else {
                        prev
                    }
                )
            }
        }
    }

    private fun defaultPresetRules(): List<AppPopupRule> = listOf(
        AppPopupRule(
            packageName = "com.tencent.mm",
            appLabel = "微信",
            allowMainApp = true,
            allowCloneApp = true
        ),
        AppPopupRule(
            packageName = "com.tencent.mobileqq",
            appLabel = "QQ",
            allowMainApp = true,
            allowCloneApp = true
        ),
        AppPopupRule(
            packageName = "com.tencent.wework",
            appLabel = "企业微信",
            allowMainApp = false,
            allowCloneApp = false
        ),
        AppPopupRule(
            packageName = "com.alibaba.android.rimet",
            appLabel = "钉钉",
            allowMainApp = false,
            allowCloneApp = false
        ),
        AppPopupRule(
            packageName = "com.ss.android.lark",
            appLabel = "飞书",
            allowMainApp = false,
            allowCloneApp = false
        )
    )

    private fun loadRulesFromPrefs(prefs: android.content.SharedPreferences): List<AppPopupRule> {
        val raw = prefs.getString(KEY_RULES_JSON, null) ?: return defaultPresetRules()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<AppPopupRule>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    AppPopupRule(
                        packageName = obj.getString("pkg"),
                        appLabel = obj.getString("label"),
                        allowMainApp = obj.getBoolean("allowMain"),
                        allowCloneApp = obj.getBoolean("allowClone")
                    )
                )
            }
            list.ifEmpty { defaultPresetRules() }
        } catch (_: Throwable) {
            defaultPresetRules()
        }
    }

    private fun saveRulesToPrefs(context: Context, rules: List<AppPopupRule>) {
        val arr = JSONArray()
        for (r in rules) {
            arr.put(
                JSONObject().apply {
                    put("pkg", r.packageName)
                    put("label", r.appLabel)
                    put("allowMain", r.allowMainApp)
                    put("allowClone", r.allowCloneApp)
                }
            )
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_RULES_JSON, arr.toString()).apply()
    }
}
