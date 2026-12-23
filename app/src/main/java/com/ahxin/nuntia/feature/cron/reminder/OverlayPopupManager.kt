package com.ahxin.nuntia.feature.cron.reminder

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

sealed interface OverlayShowResult {
    data object Shown : OverlayShowResult
    data object DegradedLockscreen : OverlayShowResult
    data object DegradedNoPermission : OverlayShowResult
    data class DegradedWindowError(val errorType: String) : OverlayShowResult
}

/**
 * 模式 B 极简低功耗纯原生 View 悬浮轻弹窗管理器。
 *
 * @description 彻底移除后台 ComposeView 与持续重绘的进度条动画，改用纯原生轻量 Android View 渲染圆角提示卡片并仅执行一次性 200ms 淡入与 180ms 淡出动画，大幅降低功耗并显著提升跨 Android 8–17 及国产魔改 ROM 后台弹出稳定性。
 * @author Ahxin
 * @date 2026-11-24
 */
class OverlayPopupManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var currentView: View? = null

    suspend fun showOverlay(
        title: String,
        content: String,
        fadeInMs: Long = 200L,
        onTapDismiss: () -> Unit,
        onCompleteAction: (() -> Unit)? = null
    ): OverlayShowResult = withContext(Dispatchers.Main.immediate) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!pm.isInteractive || km.isKeyguardLocked) {
            return@withContext OverlayShowResult.DegradedLockscreen
        }
        if (!Settings.canDrawOverlays(context)) {
            return@withContext OverlayShowResult.DegradedNoPermission
        }

        removeViewImmediateInternal()

        val rootView = buildNativeCardView(title, content, onTapDismiss, onCompleteAction)
        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(44)
        }

        runCatching {
            windowManager.addView(rootView, params)
            currentView = rootView
            if (fadeInMs > 0L) {
                rootView.alpha = 0f
                rootView.translationY = -dp(16).toFloat()
                rootView.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(fadeInMs)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
            OverlayShowResult.Shown
        }.getOrElse { err ->
            OverlayShowResult.DegradedWindowError(
                errorType = err.javaClass.simpleName.ifBlank { "WindowException" }
            )
        }
    }

    /**
     * 平滑淡出并移除悬浮卡片。
     */
    fun dismiss(animate: Boolean = true) {
        val action = {
            val view = currentView
            if (view != null) {
                if (!animate) {
                    removeViewImmediateInternal()
                } else {
                    currentView = null
                    view.animate().cancel()
                    view.animate()
                        .alpha(0f)
                        .translationY(-dp(12).toFloat())
                        .setDuration(180L)
                        .withEndAction {
                            runCatching { windowManager.removeViewImmediate(view) }
                        }
                        .start()
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    private fun removeViewImmediateInternal() {
        currentView?.let { view ->
            view.animate().cancel()
            runCatching { windowManager.removeViewImmediate(view) }
        }
        currentView = null
    }

    private fun buildNativeCardView(
        title: String,
        content: String,
        onTapDismiss: () -> Unit,
        onCompleteAction: (() -> Unit)? = null
    ): View {
        val container = FrameLayout(context).apply {
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }

        val cardBackground = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20).toFloat()
            setColor(Color.parseColor("#ED191D2E"))
            setStroke(dp(1), Color.parseColor("#558396FF"))
        }

        val tapConsumed = AtomicBoolean(false)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBackground
            elevation = dp(10).toFloat()
            setPadding(dp(18), dp(14), dp(18), dp(14))
            // 待办提醒轻弹窗仅通过专属「✓ 已完成」按钮触发闭环；常规周期任务保持轻触整卡关闭
            if (onCompleteAction == null) {
                isClickable = true
                setOnClickListener {
                    if (tapConsumed.compareAndSet(false, true)) {
                        isClickable = false
                        dismiss(animate = true)
                        onTapDismiss()
                    }
                }
            } else {
                isClickable = false
            }
        }

        // 顶部标题行：指示圆点 + 标题 + （周期任务轻触关闭提示 / 待办单一「✓ 已完成」胶囊按钮）
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dotView = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#34D399"))
            }
        }
        headerRow.addView(
            dotView,
            LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) }
        )

        val titleView = TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        headerRow.addView(
            titleView,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        if (onCompleteAction != null) {
            val completePillBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor("#34D399"))
            }
            val completeBtn = TextView(context).apply {
                text = "✓ 已完成"
                setTextColor(Color.parseColor("#0C1647"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(null, Typeface.BOLD)
                background = completePillBg
                setPadding(dp(12), dp(6), dp(12), dp(6))
                isClickable = true
                setOnClickListener {
                    if (tapConsumed.compareAndSet(false, true)) {
                        isClickable = false
                        dismiss(animate = true)
                        onCompleteAction()
                    }
                }
            }
            headerRow.addView(
                completeBtn,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(10) }
            )
        } else {
            val hintView = TextView(context).apply {
                text = "轻触关闭"
                setTextColor(Color.parseColor("#B8C4FF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(dp(10), 0, 0, 0)
            }
            headerRow.addView(hintView)
        }

        card.addView(
            headerRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        if (content.isNotBlank()) {
            val contentView = TextView(context).apply {
                text = content
                setTextColor(Color.parseColor("#DCE1EE"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            card.addView(
                contentView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            )
        }

        container.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        return container
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
}
