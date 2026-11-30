package org.doubao.files

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class FileAdapter(
    private val ctx: Context,
    private val isSelected: (FileItem) -> Boolean
) : BaseAdapter() {

    var items: List<FileItem> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getCount(): Int = items.size

    override fun getItem(position: Int): Any = items[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val row: LinearLayout = if (convertView is LinearLayout && convertView.tag is Holder) {
            convertView
        } else {
            buildRow()
        }
        bind(row, items[position])
        return row
    }

    private class Holder(
        val leftBar: View,
        val iconBox: FrameLayout,
        val iconImg: ImageView,
        val iconText: TextView,
        val name: TextView,
        val info: TextView,
        val arrow: TextView
    )

    private fun isApk(item: FileItem): Boolean {
        if (item.isDir) return false
        val e = Fs.ext(item.name)
        return e == "apk" || e == "apks" || e == "xapk"
    }

    private fun buildRow(): LinearLayout {
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(Ui.dp(ctx, 13f), Ui.dp(ctx, 7f), Ui.dp(ctx, 14f), Ui.dp(ctx, 7f))
        row.layoutParams = android.widget.AbsListView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            Ui.dp(ctx, 60f)
        )

        val leftBar = View(ctx)
        leftBar.layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 3f), ViewGroup.LayoutParams.MATCH_PARENT)
        row.addView(leftBar)

        val iconBox = FrameLayout(ctx)
        iconBox.background = Ui.rounded(Ui.CARD2, 12f, ctx)
        val ibLp = LinearLayout.LayoutParams(Ui.dp(ctx, 40f), Ui.dp(ctx, 40f))
        ibLp.leftMargin = Ui.dp(ctx, 11f)
        iconBox.layoutParams = ibLp

        val iconText = TextView(ctx)
        iconText.gravity = Gravity.CENTER
        iconText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        iconBox.addView(iconText, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        val iconImg = ImageView(ctx)
        iconImg.scaleType = ImageView.ScaleType.FIT_CENTER
        iconImg.visibility = View.INVISIBLE
        val imgPad = Ui.dp(ctx, 3f)
        val imgLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        imgLp.setMargins(imgPad, imgPad, imgPad, imgPad)
        iconBox.addView(iconImg, imgLp)

        row.addView(iconBox)

        val textBox = LinearLayout(ctx)
        textBox.orientation = LinearLayout.VERTICAL
        val textLp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        textLp.leftMargin = Ui.dp(ctx, 12f)
        textBox.layoutParams = textLp

        val name = TextView(ctx)
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        name.setTextColor(Color.parseColor(Ui.TEXT))
        name.maxLines = 1
        name.ellipsize = TextUtils.TruncateAt.MIDDLE

        val info = TextView(ctx)
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        info.setTextColor(Color.parseColor(Ui.MUTED))
        info.maxLines = 1
        info.ellipsize = TextUtils.TruncateAt.END

        textBox.addView(name)
        val infoLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        infoLp.topMargin = Ui.dp(ctx, 2f)
        info.layoutParams = infoLp
        textBox.addView(info)
        row.addView(textBox)

        val arrow = TextView(ctx)
        arrow.text = "›"
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        arrow.setTextColor(Color.parseColor(Ui.MUTED))
        row.addView(arrow)

        row.tag = Holder(leftBar, iconBox, iconImg, iconText, name, info, arrow)
        return row
    }

    private fun bind(row: LinearLayout, item: FileItem) {
        val h = row.tag as Holder

        // 复用行必须先把上一条的图标状态清掉
        h.iconText.visibility = View.VISIBLE
        h.iconImg.visibility = View.INVISIBLE
        h.iconImg.setImageDrawable(null)
        h.iconImg.tag = null

        if (isApk(item)) {
            bindApk(h, item)
        } else {
            val (emoji, color) = Fs.icon(item.name, item.isDir)
            h.iconText.text = emoji
            h.iconBox.background = Ui.rounded(color, 12f, ctx)
            h.name.text = item.name
            h.info.text = baseInfo(item)
        }

        h.arrow.visibility = if (item.isDir) View.VISIBLE else View.INVISIBLE

        val sel = isSelected(item)
        row.setBackgroundColor(Color.parseColor(if (sel) Ui.ROW_SEL else Ui.BG))
        h.leftBar.setBackgroundColor(Color.parseColor(if (sel) Ui.ACCENT else "#00000000"))
    }

    private fun baseInfo(item: FileItem): String {
        val sizeText = if (item.isDir) "${item.childCount} 项" else Fs.humanSize(item.size)
        return sizeText + "  ·  " + Fs.date(item.lastModified)
    }

    private fun bindApk(h: Holder, item: FileItem) {
        val path = item.file.absolutePath
        h.iconBox.background = Ui.rounded("#333B49", 12f, ctx)
        h.iconText.text = "📱"
        h.name.text = item.name
        h.info.text = baseInfo(item)
        h.iconImg.tag = path

        val cached = ApkIcons.cached(item.file)
        if (cached != null) {
            applyApk(h, item, cached)
            return
        }

        // 未解析过：先占位，解析完仅当该行仍绑定同一文件才回填（防止滚动复用错位）
        ApkIcons.load(ctx, item.file) { entry ->
            if (h.iconImg.tag == path) applyApk(h, item, entry)
        }
    }

    private fun applyApk(h: Holder, item: FileItem, entry: ApkIcons.Entry) {
        val icon = entry.icon
        if (icon != null) {
            h.iconImg.setImageDrawable(icon)
            h.iconImg.visibility = View.VISIBLE
            h.iconText.visibility = View.GONE
            h.iconBox.background = null
        }
        h.name.text = item.name
        val label = entry.label
        h.info.text = if (label != null) "$label  ·  ${baseInfo(item)}" else baseInfo(item)
    }
}
