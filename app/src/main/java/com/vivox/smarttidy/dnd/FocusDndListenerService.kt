package com.vivox.smarttidy.dnd

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Core real-time Notification Gatekeeper for vivo X200 Ultra:
 *  - When Focus DND Mode is OFF: completely passive (0 CPU overhead).
 *  - When Focus DND Mode is ON:
 *     * Evaluates every incoming notification's {packageName, isClone (User 0 vs User 999/Clone)}.
 *     * Non-whitelisted apps (and unselected Main or Clone instance of WeChat/QQ!) are immediately
 *       intercepted & dismissed via cancelNotification(sbn.key) and logged locally.
 *     * Explicitly whitelisted {Main or Clone} instances trigger a crisp OriginOS-style top floating popup!
 */
class FocusDndListenerService : NotificationListenerService() {

    private var lastPopupSignature: String = ""
    private var lastPopupTimestamp: Long = 0L

    private val sweepReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == FocusDndManager.ACTION_SWEEP_NOW) {
                sweepExistingActiveNotifications()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        FocusDndManager.ensureInitialized(this)
        val filter = IntentFilter(FocusDndManager.ACTION_SWEEP_NOW)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(sweepReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(sweepReceiver, filter)
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(sweepReceiver) }
        super.onDestroy()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        FocusDndManager.ensureInitialized(this)
        if (FocusDndManager.state.value.isActive) {
            sweepExistingActiveNotifications()
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        FocusDndManager.ensureInitialized(this)
        val dndState = FocusDndManager.state.value
        if (!dndState.isActive) return

        handleNotificationUnderFocusDnd(item, dndState, triggerPopupIfAllowed = true)
    }

    private fun sweepExistingActiveNotifications() {
        val dndState = FocusDndManager.state.value
        if (!dndState.isActive) return
        val currentList = runCatching { activeNotifications }.getOrNull() ?: return
        for (sbn in currentList) {
            handleNotificationUnderFocusDnd(sbn, dndState, triggerPopupIfAllowed = false)
        }
    }

    private fun handleNotificationUnderFocusDnd(
        sbn: StatusBarNotification,
        dndState: FocusDndState,
        triggerPopupIfAllowed: Boolean
    ) {
        val pkg = sbn.packageName ?: return
        // Never block our own app or critical system UI / phone call / alarm
        if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return

        val notif = sbn.notification ?: return
        val category = notif.category.orEmpty()
        if (dndState.allowPhoneCallsAndAlarms &&
            (category == Notification.CATEGORY_CALL || category == Notification.CATEGORY_ALARM)
        ) {
            return
        }

        val isClone = FocusDndManager.isCloneNotification(sbn)
        val allowed = FocusDndManager.shouldAllowPopup(
            rules = dndState.rules,
            rawPackageName = pkg,
            isClone = isClone
        )

        val extras = notif.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras?.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras?.getCharSequence(Notification.EXTRA_BIG_TEXT))
            ?.toString()?.trim().orEmpty()
        val appLabel = resolveReadableAppLabel(pkg, dndState)

        if (!allowed) {
            // Do not forcefully cancel non-clearable foreground services (e.g. music player / step counter),
            // as System DND already silences them; cancel all standard message/push notifications immediately!
            if (sbn.isClearable) {
                runCatching { cancelNotification(sbn.key) }
                if (title.isNotEmpty() || text.isNotEmpty()) {
                    FocusDndManager.recordBlockedNotification(
                        BlockedMessageRecord(
                            timestamp = System.currentTimeMillis(),
                            packageName = pkg,
                            appLabel = appLabel,
                            isClone = isClone,
                            title = title.ifBlank { appLabel },
                            previewText = text
                        )
                    )
                }
            }
            return
        }

        // Allowed! Skip duplicate summary notifications posted by WeChat/QQ alongside actual message notifications
        val isGroupSummary = (notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        if (!triggerPopupIfAllowed || isGroupSummary) return
        if (title.isBlank() && text.isBlank()) return

        val now = System.currentTimeMillis()
        val sig = "${pkg}_${isClone}_${title}_$text"
        if (sig == lastPopupSignature && (now - lastPopupTimestamp) < 1200L) {
            return
        }
        lastPopupSignature = sig
        lastPopupTimestamp = now

        FocusDndManager.recordAllowedPopup()
        FloatingMessageBannerController.showAllowedMessagePopup(
            context = this,
            appLabel = appLabel,
            isClone = isClone,
            senderTitle = title.ifBlank { appLabel },
            messageText = text,
            clickIntent = notif.contentIntent,
            vibrate = dndState.vibrateOnAllowedPopup
        )
    }

    private fun resolveReadableAppLabel(pkg: String, state: FocusDndState): String {
        val base = FocusDndManager.normalizeBasePackage(pkg)
        state.rules.firstOrNull { it.packageName == base }?.let { return it.appLabel }
        return try {
            val ai = packageManager.getApplicationInfo(base, 0)
            packageManager.getApplicationLabel(ai).toString()
        } catch (_: Throwable) {
            base.substringAfterLast('.')
        }
    }
}
