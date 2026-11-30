package org.doubao.files

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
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
        val icon: TextView,
        val name: TextView,
        val info: TextView,
        val arrow: TextView
    )

    private fun buildRow(): LinearLayout {
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(Ui.dp(ctx, 12f), Ui.dp(ctx, 8f), Ui.dp(ctx, 12f), Ui.dp(ctx, 8f))
        row.layoutParams = android.widget.AbsListView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            Ui.dp(ctx, 58f)
        )

        val icon = TextView(ctx)
        icon.gravity = Gravity.CENTER
        icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        icon.background = Ui.rounded(Ui.CARD2, 10f, ctx)
        icon.layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 38f), Ui.dp(ctx, 38f))
        row.addView(icon)

        val textBox = LinearLayout(ctx)
        textBox.orientation = LinearLayout.VERTICAL
        val textLp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        textLp.leftMargin = Ui.dp(ctx, 10f)
        textBox.layoutParams = textLp

        val name = TextView(ctx)
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        name.setTextColor(Color.parseColor(Ui.TEXT))
        name.maxLines = 1
        name.ellipsize = TextUtils.TruncateAt.MIDDLE

        val info = TextView(ctx)
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        info.setTextColor(Color.parseColor(Ui.MUTED))
        info.maxLines = 1

        textBox.addView(name)
        textBox.addView(info)
        row.addView(textBox)

        val arrow = TextView(ctx)
        arrow.text = "›"
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        arrow.setTextColor(Color.parseColor(Ui.MUTED))
        row.addView(arrow)

        row.tag = Holder(icon, name, info, arrow)
        return row
    }

    private fun bind(row: LinearLayout, item: FileItem) {
        val h = row.tag as Holder

        val (emoji, color) = Fs.icon(item.name, item.isDir)
        h.icon.text = emoji
        h.icon.background = Ui.rounded(color, 10f, ctx)

        h.name.text = item.name

        val sizeText = when {
            item.isDir -> "${item.childCount} 项"
            else -> Fs.humanSize(item.size)
        }
        h.info.text = sizeText + "  ·  " + Fs.date(item.lastModified)

        h.arrow.visibility = if (item.isDir) View.VISIBLE else View.INVISIBLE

        val sel = isSelected(item)
        row.setBackgroundColor(Color.parseColor(if (sel) Ui.ROW_SEL else Ui.BG))
    }
}
