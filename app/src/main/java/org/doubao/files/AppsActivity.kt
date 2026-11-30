package org.doubao.files

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Locale

/**
 * 已安装应用列表：可以分享它自己的安装包（把 sourceDir 里的基 apk 复制到缓存再 ACTION_SEND），
 * 也能直接打开、复制包名、跳系统应用信息页。
 */
class AppsActivity : Activity() {

    private data class AppEntry(
        val label: String,
        val pkg: String,
        val apkPath: String,
        val system: Boolean,
        var icon: android.graphics.drawable.Drawable?
    )

    private val all = ArrayList<AppEntry>()
    private var filtered: List<AppEntry> = emptyList()
    private lateinit var adapter: BaseAdapter
    private lateinit var listView: ListView
    private lateinit var countText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#141821")
        window.navigationBarColor = Color.parseColor(Ui.BG)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor(Ui.BG))

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(Ui.dp(this, 10f), Ui.dp(this, 14f), Ui.dp(this, 10f), Ui.dp(this, 6f))
        top.background = Ui.rounded("#141821", 0f, this)
        val back = Ui.circle(this, "←", 36f, Ui.SURFACE2, Ui.TEXT, 15f)
        back.setOnClickListener { finish() }
        top.addView(back)

        val titleBox = LinearLayout(this)
        titleBox.orientation = LinearLayout.VERTICAL
        titleBox.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        val titleLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        titleLp.leftMargin = Ui.dp(this, 12f)
        titleBox.layoutParams = titleLp
        val title = Ui.label(this, "已安装应用", 19f, Ui.TEXT, true)
        titleBox.addView(title)
        countText = Ui.muted(this, "加载中…", 11.5f)
        countText.setPadding(0, Ui.dp(this, 1f), 0, 0)
        titleBox.addView(countText)
        top.addView(titleBox)
        root.addView(top)

        val search = EditText(this)
        search.hint = "搜索应用名或包名"
        search.setSingleLine(true)
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        search.setTextColor(Color.parseColor(Ui.TEXT))
        search.setHintTextColor(Color.parseColor(Ui.MUTED))
        search.background = Ui.rounded(Ui.SURFACE2, 20f, this)
        search.setPadding(Ui.dp(this, 16f), Ui.dp(this, 10f), Ui.dp(this, 16f), Ui.dp(this, 10f))
        val sLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        sLp.setMargins(Ui.dp(this, 14f), Ui.dp(this, 6f), Ui.dp(this, 14f), Ui.dp(this, 8f))
        search.layoutParams = sLp
        root.addView(search)

        adapter = object : BaseAdapter() {
            override fun getCount(): Int = filtered.size
            override fun getItem(position: Int): Any = filtered[position]
            override fun getItemId(position: Int): Long = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val row = (convertView as? LinearLayout) ?: buildRow()
                bind(row, filtered[position])
                return row
            }
        }

        listView = ListView(this)
        listView.divider = null
        listView.dividerHeight = 0
        listView.setBackgroundColor(Color.parseColor(Ui.BG))
        listView.adapter = adapter
        listView.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        )
        root.addView(listView)

        setContentView(root)
        Ui.onSystemBarInsets(root) { t, b ->
            root.setPadding(0, t, 0, b)
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim()?.lowercase(Locale.US) ?: ""
                filtered = if (q.isEmpty()) all else all.filter {
                    it.label.lowercase(Locale.US).contains(q) || it.pkg.lowercase(Locale.US).contains(q)
                }
                countText.text = "共 ${filtered.size} 个应用"
                adapter.notifyDataSetChanged()
            }

            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        load()
    }

    private class Holder(val icon: ImageView, val label: TextView, val sub: TextView)

    private fun buildRow(): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(Ui.dp(this, 14f), Ui.dp(this, 9f), Ui.dp(this, 14f), Ui.dp(this, 9f))
        row.layoutParams = android.widget.AbsListView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 60f)
        )

        val icon = ImageView(this)
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        icon.layoutParams = LinearLayout.LayoutParams(Ui.dp(this, 40f), Ui.dp(this, 40f))
        row.addView(icon)

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.leftMargin = Ui.dp(this, 12f)
        box.layoutParams = lp

        val label = TextView(this)
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        label.setTextColor(Color.parseColor(Ui.TEXT))
        label.maxLines = 1
        label.ellipsize = TextUtils.TruncateAt.END

        val sub = TextView(this)
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        sub.setTextColor(Color.parseColor(Ui.MUTED))
        sub.maxLines = 1
        sub.ellipsize = TextUtils.TruncateAt.END

        box.addView(label)
        val subLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        subLp.topMargin = Ui.dp(this, 2f)
        sub.layoutParams = subLp
        box.addView(sub)
        row.addView(box)
        row.tag = Holder(icon, label, sub)
        return row
    }

    private fun bind(row: LinearLayout, e: AppEntry) {
        val h = row.tag as Holder
        h.label.text = e.label
        val size = try {
            File(e.apkPath).length()
        } catch (ex: Exception) {
            0L
        }
        h.sub.text = e.pkg + "  ·  " + Fs.humanSize(size) + if (e.system) "  ·  系统" else ""
        if (e.icon != null) {
            h.icon.setImageDrawable(e.icon)
        } else {
            h.icon.setImageDrawable(Ui.rounded("#3A6646", 8f, this))
        }
        row.setOnClickListener { showActions(e) }
    }

    private fun load() {
        Thread {
            val pm = packageManager
            val list = ArrayList<AppEntry>()
            try {
                val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                apps.forEach { ai ->
                    val label = try {
                        pm.getApplicationLabel(ai).toString()
                    } catch (e: Exception) {
                        ai.packageName
                    }
                    val src = ai.sourceDir ?: return@forEach
                    val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    list.add(AppEntry(label, ai.packageName, src, system, null))
                }
            } catch (e: Exception) {
                // 权限不足（没有 QUERY_ALL_PACKAGES）时只能看到少量
            }
            list.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })

            // 图标分两批在主线程加载：先把列表铺出来，再补图标
            runOnUiThread {
                all.clear()
                all.addAll(list)
                filtered = all
                countText.text = "共 ${all.size} 个应用"
                adapter.notifyDataSetChanged()
                if (all.isEmpty()) {
                    countText.text = "没有读到应用列表（可能缺少应用可见性权限）"
                }
                loadIcons()
            }
        }.start()
    }

    private fun loadIcons() {
        val pm = packageManager
        Thread {
            all.forEach { e ->
                val icon = try {
                    pm.getApplicationIcon(e.pkg)
                } catch (ex: Exception) {
                    null
                }
                e.icon = icon
            }
            runOnUiThread { adapter.notifyDataSetChanged() }
        }.start()
    }

    private fun showActions(e: AppEntry) {
        val actions = ArrayList<Pair<String, () -> Unit>>()
        if (Link.connected()) {
            actions.add("推送到已连接设备" to { pushApp(e) })
        }
        actions.add("分享安装包（APK）" to { shareApk(e) })
        actions.add("打开应用" to { openApp(e) })
        actions.add("复制包名" to {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("pkg", e.pkg))
            toast("已复制 ${e.pkg}")
        })
        actions.add("分享应用信息（文本）" to { shareText(e) })
        actions.add("应用详情设置" to { openAppInfo(e) })

        AlertDialog.Builder(this)
            .setTitle(e.label)
            .setItems(actions.map { it.first }.toTypedArray()) { _, which ->
                actions[which].second.invoke()
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    /** 把安装包推到已连接的那台手机 */
    private fun pushApp(e: AppEntry) {
        val src = File(e.apkPath)
        if (!src.exists() || !src.canRead()) {
            toast("读不到这个应用的安装包")
            return
        }
        val dlg = android.app.ProgressDialog(this)
        dlg.setMessage("正在导出并推送…")
        dlg.setCancelable(false)
        try {
            dlg.show()
        } catch (ex: Exception) {
        }
        Task.run({
            val dir = File(cacheDir, "apks")
            if (!dir.exists()) dir.mkdirs()
            val safe = e.label.filter { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }.ifEmpty { e.pkg } + ".apk"
            val dst = Fs.unique(dir, safe)
            src.inputStream().use { ins -> dst.outputStream().use { out -> ins.copyTo(out, 8192) } }
            Link.push(dst)
        }) { r ->
            try {
                dlg.dismiss()
            } catch (ex: Exception) {
            }
            r.onSuccess { (ok, msg) -> toast(msg) }
            r.onFailure { ex -> toast(ex.message ?: "推送失败") }
        }
    }

    private fun shareApk(e: AppEntry) {
        val src = File(e.apkPath)
        if (!src.exists() || !src.canRead()) {
            toast("读不到这个应用的安装包（系统应用可能禁止导出）")
            return
        }
        val dlg = android.app.ProgressDialog(this)
        dlg.setMessage("正在准备安装包…")
        dlg.setCancelable(false)
        try {
            dlg.show()
        } catch (ex: Exception) {
        }

        Task.run({
            val dir = File(cacheDir, "apks")
            if (!dir.exists()) dir.mkdirs()
            val safeName = e.label.replace(Regex("[\\\\/:*?\"<>|]"), "_") + ".apk"
            val dst = Fs.unique(dir, safeName)
            try {
                src.inputStream().use { ins ->
                    dst.outputStream().use { out -> ins.copyTo(out, 8192) }
                }
                dst
            } catch (ex: Exception) {
                throw IllegalStateException("导出安装包失败：" + (ex.message ?: ""))
            }
        }) { r ->
            try {
                dlg.dismiss()
            } catch (ex: Exception) {
            }
            r.onSuccess { apk ->
                val uri: Uri = LocalFilesProvider.uriFor(apk)
                val intent = Intent(Intent.ACTION_SEND)
                    .setType("application/vnd.android.package-archive")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {
                    startActivity(Intent.createChooser(intent, "分享安装包"))
                } catch (ex: Exception) {
                    toast("没有可用的分享应用")
                }
            }
            r.onFailure { ex -> toast(ex.message ?: "准备失败") }
        }
    }

    private fun openApp(e: AppEntry) {
        val intent = packageManager.getLaunchIntentForPackage(e.pkg)
        if (intent == null) {
            toast("该应用没有可启动的入口（系统组件）")
            return
        }
        try {
            startActivity(intent)
        } catch (ex: Exception) {
            toast("启动失败")
        }
    }

    private fun shareText(e: AppEntry) {
        val text = "${e.label}\n包名：${e.pkg}\n安装包：${Fs.humanSize(File(e.apkPath).length())}"
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        try {
            startActivity(Intent.createChooser(intent, "分享应用信息"))
        } catch (ex: Exception) {
            toast("没有可用的分享应用")
        }
    }

    private fun openAppInfo(e: AppEntry) {
        val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${e.pkg}"))
        try {
            startActivity(intent)
        } catch (ex: Exception) {
            toast("打不开应用详情页")
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
