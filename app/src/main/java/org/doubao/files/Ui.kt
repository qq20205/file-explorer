package org.doubao.files

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

object Ui {
    const val BG = "#0E1014"
    const val CARD = "#181B22"
    const val CARD2 = "#232833"
    const val ACCENT = "#5AA9FF"
    const val TEXT = "#E9ECF1"
    const val MUTED = "#8B93A1"
    const val OK = "#3DDC84"
    const val BAD = "#FF6B6B"
    const val WARN = "#FFC65C"
    const val ROW_SEL = "#1B2637"
    const val SURFACE = "#161A22"
    const val SURFACE2 = "#1F2530"
    const val LINE = "#232936"

    /**
     * Android 15（targetSdk 35）起强制 edge-to-edge，内容会顶到状态栏/导航栏下面，
     * 这里把系统栏高度补到页面自己的 padding 上。
     */
    fun onSystemBarInsets(view: View, cb: (top: Int, bottom: Int) -> Unit) {
        view.setOnApplyWindowInsetsListener { _, insets ->
            val t: Int
            val b: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                t = bars.top
                b = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                t = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                b = insets.systemWindowInsetBottom
            }
            cb(t, b)
            insets
        }
        view.requestApplyInsets()
    }

    fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    fun rounded(color: String, radiusDp: Float, ctx: Context): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(Color.parseColor(color))
        d.cornerRadius = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, radiusDp, ctx.resources.displayMetrics
        )
        return d
    }

    fun label(
        ctx: Context,
        text: String,
        sizeSp: Float = 13f,
        color: String = TEXT,
        bold: Boolean = false
    ): TextView {
        val t = TextView(ctx)
        t.text = text
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        t.setTextColor(Color.parseColor(color))
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD)
        return t
    }

    fun muted(ctx: Context, text: String, sizeSp: Float = 12f): TextView =
        label(ctx, text, sizeSp, MUTED, false)

    fun button(ctx: Context, text: String, primary: Boolean = false): TextView {
        val b = TextView(ctx)
        b.text = text
        b.gravity = Gravity.CENTER
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        b.setTextColor(Color.parseColor(if (primary) "#FFFFFF" else TEXT))
        b.background = rounded(if (primary) "#2F6FDC" else SURFACE2, 18f, ctx)
        b.setPadding(dp(ctx, 16f), dp(ctx, 9f), dp(ctx, 16f), dp(ctx, 9f))
        b.isClickable = true
        b.isFocusable = true
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.rightMargin = dp(ctx, 8f)
        b.layoutParams = lp
        return b
    }

    /** 圆形图标按钮 */
    fun circle(
        ctx: Context,
        text: String,
        sizeDp: Float = 38f,
        bg: String = SURFACE2,
        fg: String = TEXT,
        sizeSp: Float = 15f
    ): TextView {
        val t = TextView(ctx)
        t.text = text
        t.gravity = Gravity.CENTER
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        t.setTextColor(Color.parseColor(fg))
        t.background = rounded(bg, sizeDp / 2f, ctx)
        t.layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        t.isClickable = true
        return t
    }

    /** 底部操作栏项：图标 + 小字 */
    fun navItem(
        ctx: Context,
        emoji: String,
        text: String,
        active: Boolean = false,
        danger: Boolean = false
    ): LinearLayout {
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.isClickable = true
        val color = when {
            danger -> BAD
            active -> ACCENT
            else -> MUTED
        }
        val ic = label(ctx, emoji, 15f, color)
        ic.gravity = Gravity.CENTER
        box.addView(ic)
        val tx = label(ctx, text, 10.5f, color)
        tx.gravity = Gravity.CENTER
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = dp(ctx, 1f)
        tx.layoutParams = lp
        box.addView(tx)
        return box
    }

    /** 顶部标签页：文字 + 下划线指示 */
    fun tab(ctx: Context, text: String, active: Boolean): LinearLayout {
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        val tx = label(ctx, text, 13f, if (active) ACCENT else MUTED, active)
        tx.gravity = Gravity.CENTER
        box.addView(tx)
        val ind = View(ctx)
        ind.setBackgroundColor(Color.parseColor(if (active) ACCENT else "#00000000"))
        val lp = LinearLayout.LayoutParams(dp(ctx, 18f), dp(ctx, 2.5f))
        lp.topMargin = dp(ctx, 5f)
        ind.layoutParams = lp
        box.addView(ind)
        box.setPadding(dp(ctx, 9f), dp(ctx, 8f), dp(ctx, 9f), 0)
        box.isClickable = true
        return box
    }

    fun iconBox(ctx: Context, emoji: String, color: String, sizeDp: Int = 38): TextView {
        val t = TextView(ctx)
        t.text = emoji
        t.gravity = Gravity.CENTER
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        t.background = rounded(color, 10f, ctx)
        val lp = LinearLayout.LayoutParams(dp(ctx, sizeDp.toFloat()), dp(ctx, sizeDp.toFloat()))
        lp.rightMargin = dp(ctx, 10f)
        t.layoutParams = lp
        return t
    }

    fun chip(ctx: Context, text: String): TextView {
        val t = label(ctx, text, 12f, TEXT, false)
        t.gravity = Gravity.CENTER
        t.background = rounded(CARD2, 9f, ctx)
        t.setPadding(dp(ctx, 12f), dp(ctx, 7f), dp(ctx, 12f), dp(ctx, 7f))
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.rightMargin = dp(ctx, 8f)
        t.layoutParams = lp
        return t
    }

    fun divider(ctx: Context): View {
        val v = View(ctx)
        v.setBackgroundColor(Color.parseColor(LINE))
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1f))
        return v
    }

    fun space(ctx: Context, h: Int): View {
        val v = View(ctx)
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, h.toFloat()))
        return v
    }

    /** 简易进度条（避免依赖 ProgressBar 主题样式差异） */
    fun bar(ctx: Context): ProgressBarLite = ProgressBarLite(ctx)

    class ProgressBarLite(ctx: Context) : View(ctx) {
        var fraction: Float = 0f
            set(value) {
                field = value.coerceIn(0f, 1f)
                invalidate()
            }

        private val bgPaint = android.graphics.Paint().apply {
            color = Color.parseColor("#262B36")
        }
        private val fgPaint = android.graphics.Paint().apply {
            color = Color.parseColor(ACCENT)
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            val h = height.toFloat()
            val r = h / 2f
            canvas.drawRoundRect(0f, 0f, width.toFloat(), h, r, r, bgPaint)
            if (fraction > 0f) {
                canvas.drawRoundRect(0f, 0f, width.toFloat() * fraction, h, r, r, fgPaint)
            }
        }
    }

    fun imageIcon(ctx: Context, emoji: String, sizeDp: Int = 38): ImageView {
        val iv = ImageView(ctx)
        iv.layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp.toFloat()), dp(ctx, sizeDp.toFloat()))
        return iv
    }
}
