package org.doubao.files

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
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
    const val ROW_SEL = "#2A3A55"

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

    fun button(ctx: Context, text: String, primary: Boolean = false): Button {
        val b = Button(ctx)
        b.text = text
        b.isAllCaps = false
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        b.setTextColor(Color.WHITE)
        b.background = rounded(if (primary) "#2A6FDB" else CARD2, 10f, ctx)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.rightMargin = dp(ctx, 8f)
        lp.topMargin = dp(ctx, 6f)
        b.layoutParams = lp
        b.setPadding(dp(ctx, 14f), dp(ctx, 6f), dp(ctx, 14f), dp(ctx, 6f))
        b.minHeight = 0
        b.minimumHeight = 0
        return b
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
        v.setBackgroundColor(Color.parseColor("#2A2F3A"))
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
