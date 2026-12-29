package com.vivox.smarttidy.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.vivox.smarttidy.DesktopFolderPopupActivity
import com.vivox.smarttidy.engine.DesktopFolderCategory
import kotlin.math.abs

/**
 * OriginOS Floating Edge Capsule ("⚡ 智理舱"):
 * Works 100% independently of BBKLauncher2 shortcut/widget restrictions!
 * Docks neatly on the right edge of vivo X200 Ultra screen (draggable vertically);
 * one tap from ANY screen opens the 9-folder floating launcher overlay!
 */
object DesktopEdgeDockController {

    private const val PREFS_NAME = "smart_tidy_edge_dock"
    private const val KEY_ENABLED = "edge_dock_enabled"
    private val mainHandler = Handler(Looper.getMainLooper())
    private var edgeView: View? = null

    fun isEnabled(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val appCtx = context.applicationContext
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled && Settings.canDrawOverlays(appCtx)) {
            showDock(appCtx)
        } else {
            hideDock(appCtx)
        }
    }

    fun restoreIfEnabled(context: Context) {
        val appCtx = context.applicationContext
        if (isEnabled(appCtx) && Settings.canDrawOverlays(appCtx) && edgeView == null) {
            showDock(appCtx)
        }
    }

    private fun showDock(context: Context) {
        mainHandler.post {
            if (edgeView != null || !Settings.canDrawOverlays(context)) return@post
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
            val density = context.resources.displayMetrics.density
            fun dp(v: Int): Int = (v * density).toInt()

            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    dp(18).toFloat(), dp(18).toFloat(),
                    0f, 0f,
                    0f, 0f,
                    dp(18).toFloat(), dp(18).toFloat()
                )
                setColor(Color.parseColor("#D91E293B"))
                setStroke(dp(1), Color.parseColor("#8060A5FA"))
            }

            val capsule = TextView(context).apply {
                text = "⚡\n智\n理"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = bg
                setPadding(dp(8), dp(10), dp(7), dp(10))
                elevation = dp(8).toFloat()
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = 0
                y = dp(280)
            }

            var downRawY = 0f
            var startParamY = 0
            var moved = false

            capsule.setOnTouchListener { _, ev ->
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawY = ev.rawY
                        startParamY = params.y
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dy = (ev.rawY - downRawY).toInt()
                        if (abs(dy) > dp(6)) moved = true
                        if (moved) {
                            params.y = (startParamY + dy).coerceAtLeast(dp(60))
                            runCatching { wm.updateViewLayout(capsule, params) }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            val openIntent = Intent(context, DesktopFolderPopupActivity::class.java).apply {
                                action = Intent.ACTION_VIEW
                                putExtra(
                                    DesktopFolderPopupActivity.EXTRA_CATEGORY_NAME,
                                    DesktopFolderCategory.SOCIAL_IM.name
                                )
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            }
                            runCatching { context.startActivity(openIntent) }
                        }
                        true
                    }
                    else -> false
                }
            }

            runCatching {
                wm.addView(capsule, params)
                edgeView = capsule
            }
        }
    }

    private fun hideDock(context: Context) {
        mainHandler.post {
            val view = edgeView ?: return@post
            edgeView = null
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            runCatching { wm?.removeView(view) }
        }
    }
}
