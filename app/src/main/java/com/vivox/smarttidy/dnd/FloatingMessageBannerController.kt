package com.vivox.smarttidy.dnd

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.vivox.smarttidy.R

/**
 * Renders a sleek OriginOS 5 Atomic Island / Floating Top Message Popup Banner
 * EXCLUSIVELY for whitelisted {App + Main/Clone} notifications while Focus DND blocks everything else!
 */
object FloatingMessageBannerController {

    private const val BYPASS_CHANNEL_ID = "smart_tidy_vip_popup_channel"
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentBannerView: View? = null
    private var autoDismissRunnable: Runnable? = null

    fun showAllowedMessagePopup(
        context: Context,
        appLabel: String,
        isClone: Boolean,
        senderTitle: String,
        messageText: String,
        clickIntent: PendingIntent?,
        vibrate: Boolean
    ) {
        val appCtx = context.applicationContext

        if (vibrate) {
            triggerGentleHaptic(appCtx)
        }

        if (Settings.canDrawOverlays(appCtx)) {
            mainHandler.post {
                renderTopOverlayCard(
                    context = appCtx,
                    appLabel = appLabel,
                    isClone = isClone,
                    senderTitle = senderTitle,
                    messageText = messageText,
                    clickIntent = clickIntent
                )
            }
        } else {
            // Fallback: DND-bypassing high-importance heads-up notification channel
            postDndBypassHeadsUpFallback(
                context = appCtx,
                appLabel = appLabel,
                isClone = isClone,
                senderTitle = senderTitle,
                messageText = messageText,
                clickIntent = clickIntent
            )
        }
    }

    fun dismissCurrentBanner(context: Context) {
        mainHandler.post {
            autoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
            autoDismissRunnable = null
            val view = currentBannerView ?: return@post
            currentBannerView = null
            val wm = context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            runCatching { wm?.removeView(view) }
        }
    }

    private fun renderTopOverlayCard(
        context: Context,
        appLabel: String,
        isClone: Boolean,
        senderTitle: String,
        messageText: String,
        clickIntent: PendingIntent?
    ) {
        dismissCurrentBanner(context)
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return

        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(22).toFloat()
            setColor(Color.parseColor("#F2131926"))
            setStroke(dp(1), if (isClone) Color.parseColor("#8B5CF6") else Color.parseColor("#3B82F6"))
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            setPadding(dp(16), dp(13), dp(16), dp(13))
            elevation = dp(12).toFloat()
        }

        // Top Header Row: [App + Clone/Main Badge]  ........ [关闭 ✕]
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val badgeBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setColor(if (isClone) Color.parseColor("#7C3AED") else Color.parseColor("#2563EB"))
        }

        val badgeView = TextView(context).apply {
            text = if (isClone) "✨ $appLabel · 应用分身 Ⅱ" else "💬 $appLabel · 本应用"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            background = badgeBg
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }

        val spacer = TextView(context).apply {
            text = "  专属勿扰放行"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val closeBtn = TextView(context).apply {
            text = "收起 ✕"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(8), dp(2), dp(4), dp(2))
            setOnClickListener { dismissCurrentBanner(context) }
        }

        headerRow.addView(badgeView)
        headerRow.addView(spacer)
        headerRow.addView(closeBtn)

        val titleView = TextView(context).apply {
            text = senderTitle.ifBlank { appLabel }
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(7), 0, dp(2))
        }

        val bodyView = TextView(context).apply {
            text = messageText.ifBlank { "收到一条新消息，点击立即打开查看" }
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }

        root.addView(headerRow)
        root.addView(titleView)
        root.addView(bodyView)

        root.setOnClickListener {
            runCatching { clickIntent?.send() }
            dismissCurrentBanner(context)
        }

        val screenWidth = context.resources.displayMetrics.widthPixels
        val cardWidth = (screenWidth - dp(24)).coerceAtMost(dp(440))

        val params = WindowManager.LayoutParams(
            cardWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(42)
        }

        runCatching {
            wm.addView(root, params)
            currentBannerView = root
            val dismissTask = Runnable { dismissCurrentBanner(context) }
            autoDismissRunnable = dismissTask
            mainHandler.postDelayed(dismissTask, 5500L)
        }
    }

    private fun postDndBypassHeadsUpFallback(
        context: Context,
        appLabel: String,
        isClone: Boolean,
        senderTitle: String,
        messageText: String,
        clickIntent: PendingIntent?
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                BYPASS_CHANNEL_ID,
                "专属勿扰白名单弹窗通道",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "仅在开启高级专属勿扰时为放行的本应用或分身发送弹窗"
                setBypassDnd(true)
            }
            nm.createNotificationChannel(channel)
        }
        val tagBadge = if (isClone) "[$appLabel·分身Ⅱ]" else "[$appLabel·本应用]"
        val notif = NotificationCompat.Builder(context, BYPASS_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("$tagBadge $senderTitle")
            .setContentText(messageText.ifBlank { "新消息提醒" })
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setTimeoutAfter(5500L)
            .apply {
                if (clickIntent != null) setContentIntent(clickIntent)
            }
            .build()
        runCatching {
            nm.notify((System.currentTimeMillis() % 100000).toInt() + 8000, notif)
        }
    }

    private fun triggerGentleHaptic(context: Context) {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(55L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }
}
