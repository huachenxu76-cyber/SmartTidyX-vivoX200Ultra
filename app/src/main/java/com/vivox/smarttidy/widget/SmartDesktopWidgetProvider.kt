package com.vivox.smarttidy.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import com.vivox.smarttidy.DesktopFolderPopupActivity
import com.vivox.smarttidy.MainActivity
import com.vivox.smarttidy.R
import com.vivox.smarttidy.dnd.FocusDndManager
import com.vivox.smarttidy.engine.DesktopFolderCategory

class SmartDesktopWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE_DND_FROM_WIDGET) {
            FocusDndManager.ensureInitialized(context)
            val next = !FocusDndManager.state.value.isActive
            FocusDndManager.setFocusDndActive(context, next)
            refreshAllWidgets(context)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        FocusDndManager.ensureInitialized(context)
        for (id in appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, id)
        }
    }

    companion object {
        private const val ACTION_TOGGLE_DND_FROM_WIDGET =
            "com.vivox.smarttidy.ACTION_TOGGLE_DND_FROM_WIDGET"

        fun refreshAllWidgets(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, SmartDesktopWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                for (id in ids) {
                    updateSingleWidget(context, mgr, id)
                }
            }
        }

        private fun updateSingleWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_smart_desktop)
            val dndOn = FocusDndManager.state.value.isActive

            views.setTextViewText(
                R.id.widget_dnd_toggle,
                if (dndOn) "🌙 专属勿扰: 开启中" else "🌙 专属勿扰: 关"
            )
            views.setTextColor(
                R.id.widget_dnd_toggle,
                if (dndOn) Color.parseColor("#34D399") else Color.parseColor("#E2E8F0")
            )

            // Main app launch on title tap
            val mainPi = PendingIntent.getActivity(
                context,
                10,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_title, mainPi)

            // 1-Tap Focus DND Toggle right on vivo desktop
            val toggleIntent = Intent(context, SmartDesktopWidgetProvider::class.java).apply {
                action = ACTION_TOGGLE_DND_FROM_WIDGET
            }
            val togglePi = PendingIntent.getBroadcast(
                context,
                11,
                toggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_dnd_toggle, togglePi)

            // Bind 6 Smart Folder popup openers
            bindFolderButton(context, views, R.id.folder_social, DesktopFolderCategory.SOCIAL_IM, 101)
            bindFolderButton(context, views, R.id.folder_finance, DesktopFolderCategory.FINANCE_PAY, 102)
            bindFolderButton(context, views, R.id.folder_work, DesktopFolderCategory.WORK_AI_DOCS, 103)
            bindFolderButton(context, views, R.id.folder_shop, DesktopFolderCategory.SHOPPING_LIFE, 104)
            bindFolderButton(context, views, R.id.folder_video, DesktopFolderCategory.VIDEO_MUSIC, 105)
            bindFolderButton(context, views, R.id.folder_games, DesktopFolderCategory.GAMES, 106)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun bindFolderButton(
            context: Context,
            views: RemoteViews,
            viewId: Int,
            category: DesktopFolderCategory,
            reqCode: Int
        ) {
            val intent = Intent(context, DesktopFolderPopupActivity::class.java).apply {
                action = "com.vivox.smarttidy.OPEN_FOLDER_$reqCode"
                putExtra(DesktopFolderPopupActivity.EXTRA_CATEGORY_NAME, category.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pi = PendingIntent.getActivity(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(viewId, pi)
        }
    }
}
