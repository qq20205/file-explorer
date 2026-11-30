package org.doubao.files

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Locale

class MainActivity : Activity() {

    private var currentDir: File = Fs.EXTERNAL_ROOT
    private var searchKey: String? = null
    private var filterExt: String? = null
    private var rootMode = false
    private var mediaKind: String? = null

    private lateinit var titleText: TextView
    private lateinit var crumbBox: LinearLayout
    private lateinit var crumbScroll: HorizontalScrollView
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView
    private lateinit var storageBox: LinearLayout
    private lateinit var listView: ListView
    private lateinit var emptyText: TextView
    private lateinit var toolbar: HorizontalScrollView
    private lateinit var tabsHost: LinearLayout

    private lateinit var adapter: FileAdapter

    private val selected = LinkedHashSet<File>()
    private var selectionMode = false

    private var clipboardMode = CLIP_NONE
    private val clipboard = ArrayList<File>()

    private var showHidden = false
    private var sortKey = SortKey.NAME
    private var sortAsc = true

    private var lastGranted = false
    private var rootGranted: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try {
            window.statusBarColor = Color.parseColor("#141821")
            window.navigationBarColor = Color.parseColor(Ui.BG)
        } catch (e: Exception) {
        }

        loadPrefs()

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor(Ui.BG))

        root.addView(buildTopBar())
        root.addView(buildBanner())
        root.addView(buildStorageCard())
        tabsHost = LinearLayout(this)
        tabsHost.orientation = LinearLayout.VERTICAL
        tabsHost.addView(buildTabs())
        root.addView(tabsHost)

        val content = FrameLayout(this)
        content.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        )

        adapter = FileAdapter(this) { item -> selected.contains(item.file) }

        listView = ListView(this)
        listView.divider = null
        listView.dividerHeight = 0
        listView.adapter = adapter
        listView.setBackgroundColor(Color.parseColor(Ui.BG))
        content.addView(listView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        emptyText = Ui.muted(this, "", 13f)
        emptyText.gravity = Gravity.CENTER
        emptyText.visibility = View.GONE
        content.addView(emptyText, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
        ))

        root.addView(content)

        toolbar = HorizontalScrollView(this)
        toolbar.setBackgroundColor(Color.parseColor("#141821"))
        toolbar.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        root.addView(toolbar)

        setContentView(root)

        listView.setOnItemClickListener { _, _, position, _ ->
            val item = adapter.items[position]
            if (selectionMode) toggleSelect(item.file) else openItem(item)
        }
        listView.setOnItemLongClickListener { _, _, position, _ ->
            val item = adapter.items[position]
            if (!selectionMode) {
                selectionMode = true
                selected.add(item.file)
            } else {
                toggleSelect(item.file)
            }
            updateChrome()
            true
        }

        lastGranted = hasStorage()
        openDir(Fs.EXTERNAL_ROOT)
    }

    // ---------------- 顶部 ----------------

    private fun buildTopBar(): LinearLayout {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.VERTICAL
        bar.setPadding(Ui.dp(this, 12f), Ui.dp(this, 14f), Ui.dp(this, 12f), Ui.dp(this, 8f))
        bar.background = Ui.rounded("#141821", 0f, this)

        val row1 = LinearLayout(this)
        row1.orientation = LinearLayout.HORIZONTAL
        row1.gravity = Gravity.CENTER_VERTICAL

        val up = Ui.button(this, "↑ 上一级")
        up.setOnClickListener { goUp() }
        row1.addView(up)

        titleText = TextView(this)
        titleText.text = "文件管家"
        titleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        titleText.setTextColor(Color.parseColor(Ui.TEXT))
        titleText.setTypeface(Typeface.DEFAULT_BOLD)
        titleText.maxLines = 1
        titleText.ellipsize = TextUtils.TruncateAt.MIDDLE
        titleText.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        row1.addView(titleText)

        bar.addView(row1)

        crumbScroll = HorizontalScrollView(this)
        crumbScroll.isHorizontalScrollBarEnabled = false
        crumbScroll.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        crumbBox = LinearLayout(this)
        crumbBox.orientation = LinearLayout.HORIZONTAL
        crumbBox.gravity = Gravity.CENTER_VERTICAL
        crumbScroll.addView(crumbBox)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = Ui.dp(this, 4f)
        crumbScroll.layoutParams = lp
        bar.addView(crumbScroll)

        return bar
    }

    private fun buildBanner(): LinearLayout {
        banner = LinearLayout(this)
        banner.orientation = LinearLayout.VERTICAL
        banner.setPadding(Ui.dp(this, 14f), Ui.dp(this, 12f), Ui.dp(this, 14f), Ui.dp(this, 12f))
        banner.background = Ui.rounded("#1E2530", 12f, this)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(Ui.dp(this, 12f), Ui.dp(this, 8f), Ui.dp(this, 12f), 0)
        banner.layoutParams = lp
        banner.visibility = View.GONE

        bannerText = Ui.label(this, "", 12.5f, Ui.WARN, true)
        banner.addView(bannerText)

        val detail = Ui.muted(
            this,
            "Android 11 起需手动授予「所有文件访问」才能读写整个存储；也可以只浏览，部分目录仍可读。",
            10.5f
        )
        detail.setPadding(0, Ui.dp(this, 4f), 0, 0)
        banner.addView(detail)

        val b = Ui.button(this, "去授权", true)
        b.setOnClickListener { requestStorage() }
        banner.addView(b)

        return banner
    }

    private fun buildStorageCard(): LinearLayout {
        storageBox = LinearLayout(this)
        storageBox.orientation = LinearLayout.VERTICAL
        storageBox.setPadding(Ui.dp(this, 14f), Ui.dp(this, 12f), Ui.dp(this, 14f), Ui.dp(this, 12f))
        storageBox.background = Ui.rounded(Ui.CARD, 14f, this)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(Ui.dp(this, 12f), Ui.dp(this, 8f), Ui.dp(this, 12f), 0)
        storageBox.layoutParams = lp
        return storageBox
    }

    private lateinit var tabsScroll: HorizontalScrollView

    private fun buildTabs(): HorizontalScrollView {
        val scroll = HorizontalScrollView(this)
        scroll.isHorizontalScrollBarEnabled = false
        tabsScroll = scroll

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(Ui.dp(this, 12f), Ui.dp(this, 8f), Ui.dp(this, 12f), Ui.dp(this, 4f))

        val tabs = ArrayList<Pair<String, () -> Unit>>()
        tabs.add("内部存储" to { openDir(Fs.EXTERNAL_ROOT) })
        tabs.add("图片" to { openMedia(MediaIndex.IMAGE) })
        tabs.add("视频" to { openMedia(MediaIndex.VIDEO) })
        tabs.add("音频" to { openMedia(MediaIndex.AUDIO) })
        tabs.add("文档" to { openFirstExisting("Documents", "Download") })
        tabs.add("下载" to { openFirstExisting("Download", "Downloads") })
        tabs.add("安装包" to { filterByExt("apk") })
        tabs.add("压缩包" to { filterByExt("zip") })
        tabs.add("应用目录" to { openDir(appPrivateDir()) })
        tabs.add("已装应用" to {
            startActivity(Intent(this, AppsActivity::class.java))
        })

        // root 拿到之后才出现：真正能进 /data 这类普通 App 拿不到的目录
        if (rootGranted == true) {
            tabs.add("🔓 /data" to { openDir(java.io.File("/data")) })
            tabs.add("🔓 /system" to { openDir(java.io.File("/system")) })
            tabs.add("🔓 /data/app" to { openDir(java.io.File("/data/app")) })
        } else {
            tabs.add("解锁 root 目录 →" to { rootDialog() })
        }

        tabs.forEach { (label, action) ->
            val chip = Ui.chip(this, label)
            chip.setOnClickListener { action() }
            row.addView(chip)
        }

        scroll.addView(row)
        return scroll
    }

    private fun rebuildTabs() {
        val idx = tabsHost.indexOfChild(tabsScroll)
        if (idx >= 0) tabsHost.removeView(tabsScroll)
        val fresh = buildTabs()
        if (idx >= 0) tabsHost.addView(fresh, idx) else tabsHost.addView(fresh)
    }

    // ---------------- 状态刷新 ----------------

    private fun updateChrome() {
        buildCrumbs()
        updateTitle()
        updateToolbar()
        updateBanner()
        updateStorage()
    }

    private fun updateTitle() {
        titleText.text = when {
            selectionMode -> "已选择 ${selected.size} 项"
            filterExt != null -> filterLabel() + " · 共 ${adapter.items.size} 项"
            searchKey != null -> "搜索：${searchKey}"
            mediaKind != null -> MediaIndex.label(mediaKind!!) +
                " · 共 ${adapter.items.size} 项 · " +
                Fs.humanSize(adapter.items.sumOf { it.size })
            rootMode -> currentDir.absolutePath
            else -> "文件管家"
        }
    }

    private fun buildCrumbs() {
        crumbBox.removeAllViews()
        val parts = ArrayList<Pair<String, File>>()

        val rootPath = Fs.canonical(Fs.EXTERNAL_ROOT)
        val cur = Fs.canonical(currentDir)

        if (rootMode) {
            // root 目录：从 / 开始逐段列
            parts.add("/" to File("/"))
            var acc = File("/")
            cur.trim('/').split('/').filter { it.isNotEmpty() }.forEach { seg ->
                acc = File(acc, seg)
                parts.add(seg to acc)
            }
        } else if (cur == rootPath) {
            parts.add("内部存储" to Fs.EXTERNAL_ROOT)
        } else if (cur.startsWith(rootPath)) {
            parts.add("内部存储" to Fs.EXTERNAL_ROOT)
            var acc = Fs.EXTERNAL_ROOT
            cur.substring(rootPath.length).trim('/').split('/').filter { it.isNotEmpty() }.forEach { seg ->
                acc = File(acc, seg)
                parts.add(seg to acc)
            }
        } else {
            parts.add(currentDir.name.ifEmpty { currentDir.absolutePath } to currentDir)
        }

        parts.forEachIndexed { index, pair ->
            if (index > 0) {
                val sep = Ui.muted(this, "›", 12f)
                sep.setPadding(Ui.dp(this, 4f), 0, Ui.dp(this, 4f), 0)
                crumbBox.addView(sep)
            }
            val isLast = index == parts.size - 1
            val tv = Ui.label(
                this,
                pair.first,
                12.5f,
                if (isLast) Ui.ACCENT else Ui.MUTED,
                isLast
            )
            tv.setPadding(Ui.dp(this, 6f), Ui.dp(this, 4f), Ui.dp(this, 6f), Ui.dp(this, 4f))
            tv.setOnClickListener { openDir(pair.second) }
            crumbBox.addView(tv)
        }

        crumbScroll.post { crumbScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun updateBanner() {
        val ok = hasStorage()
        banner.visibility = if (ok) View.GONE else View.VISIBLE
        if (!ok) {
            bannerText.text = if (Build.VERSION.SDK_INT >= 30) {
                "尚未授予「所有文件访问权限」"
            } else {
                "尚未授予存储读写权限"
            }
        }
    }

    private fun updateStorage() {
        storageBox.removeAllViews()

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val title = Ui.label(this, "存储空间", 12f, Ui.TEXT, true)
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        head.addView(title)

        val rootChip = Ui.label(
            this,
            when (rootGranted) {
                true -> "root 已获取"
                false -> "root 未获取"
                null -> "root 未检测"
            },
            10.5f,
            when (rootGranted) {
                true -> Ui.OK
                false -> Ui.WARN
                null -> Ui.MUTED
            },
            false
        )
        rootChip.setPadding(Ui.dp(this, 8f), Ui.dp(this, 3f), Ui.dp(this, 8f), Ui.dp(this, 3f))
        rootChip.background = Ui.rounded(Ui.CARD2, 7f, this)
        rootChip.setOnClickListener { rootDialog() }
        head.addView(rootChip)
        storageBox.addView(head)

        addStorageRow("内部存储", Environment.getDataDirectory())
        addStorageRow("外置存储", Fs.EXTERNAL_ROOT)
    }

    private fun addStorageRow(label: String, dir: File) {
        val total: Long
        val free: Long
        try {
            val st = StatFs(dir.absolutePath)
            total = st.blockCountLong * st.blockSizeLong
            free = st.availableBlocksLong * st.blockSizeLong
        } catch (e: Exception) {
            return
        }
        if (total <= 0) return
        val used = total - free

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        val name = Ui.label(this, label, 12f, Ui.TEXT, true)
        name.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        head.addView(name)
        head.addView(Ui.muted(this, "可用 ${Fs.humanSize(free)} / 共 ${Fs.humanSize(total)}", 11f))
        storageBox.addView(head)

        val bar = Ui.bar(this)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 8f))
        lp.topMargin = Ui.dp(this, 5f)
        lp.bottomMargin = Ui.dp(this, 8f)
        bar.layoutParams = lp
        bar.fraction = used.toFloat() / total.toFloat()
        storageBox.addView(bar)
    }

    private fun updateToolbar() {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(Ui.dp(this, 10f), Ui.dp(this, 4f), Ui.dp(this, 10f), Ui.dp(this, 10f))

        fun addButton(text: String, primary: Boolean = false, action: () -> Unit) {
            val b = Ui.button(this, text, primary)
            b.setOnClickListener { action() }
            row.addView(b)
        }

        if (selectionMode) {
            addButton("全选") {
                adapter.items.forEach { selected.add(it.file) }
                updateChrome()
                adapter.notifyDataSetChanged()
            }
            addButton("复制", true) { setClipboard(CLIP_COPY) }
            addButton("剪切") { setClipboard(CLIP_CUT) }
            addButton("删除") { confirmDelete() }
            if (selected.size == 1) addButton("重命名") { renameSelected() }
            addButton("更多") { showMoreMenu() }
            addButton("取消") { exitSelection() }
        } else {
            addButton("新建文件夹", true) { createFolder() }
            addButton("排序") { sortDialog() }
            addButton("搜索") { searchDialog() }
            addButton(rootLabel()) { rootDialog() }
            addButton("打开方式") { openWithSettings() }
            addButton("快传") {
                val i = Intent(this, ShareActivity::class.java)
                    .putExtra("path", currentDir.absolutePath)
                startActivity(i)
            }
            addButton("已装应用") { startActivity(Intent(this, AppsActivity::class.java)) }
            addButton("互联") { startActivity(Intent(this, LinkActivity::class.java)) }
            addButton("隐藏文件: " + if (showHidden) "显示" else "隐藏") {
                showHidden = !showHidden
                savePrefs()
                refresh()
                updateChrome()
            }
            addButton("全选") {
                selectionMode = true
                adapter.items.forEach { selected.add(it.file) }
                updateChrome()
                adapter.notifyDataSetChanged()
            }
            if (clipboard.isNotEmpty()) {
                addButton("粘贴 ${clipboard.size} 项", true) { paste() }
                addButton("清空剪贴板") {
                    clipboard.clear()
                    clipboardMode = CLIP_NONE
                    updateToolbar()
                }
            }
        }

        toolbar.removeAllViews()
        toolbar.addView(row)
    }

    // ---------------- 导航 ----------------

    private fun openDir(dir: File) {
        val isRootPath = !Fs.isInside(Fs.EXTERNAL_ROOT, dir)
        if (isRootPath) {
            // 系统目录只能靠 root shell 读
            if (rootGranted != true) {
                rootDialog()
                return
            }
            rootMode = true
        } else {
            rootMode = false
            if (!dir.exists() || !dir.isDirectory) {
                toast("目录不存在或不可访问")
                return
            }
            if (!dir.canRead()) {
                toast("没有读取该目录的权限，可能需要在系统设置里授予全部文件访问")
            }
        }
        currentDir = dir
        searchKey = null
        filterExt = null
        mediaKind = null
        exitSelection()
        refresh()
        updateChrome()
        listView.setSelection(0)
    }

    private fun goUp() {
        if (mediaKind != null) {
            mediaKind = null
            openDir(Fs.EXTERNAL_ROOT)
            return
        }
        if (filterExt != null) {
            filterExt = null
            openDir(Fs.EXTERNAL_ROOT)
            return
        }
        if (searchKey != null) {
            searchKey = null
            refresh()
            updateChrome()
            return
        }
        if (selectionMode) {
            exitSelection()
            return
        }
        if (rootMode) {
            if (currentDir.absolutePath == "/") {
                rootMode = false
                openDir(Fs.EXTERNAL_ROOT)
            } else {
                openDir(currentDir.parentFile ?: java.io.File("/"))
            }
            return
        }
        if (Fs.isInside(Fs.EXTERNAL_ROOT, currentDir) && Fs.canonical(currentDir) != Fs.canonical(Fs.EXTERNAL_ROOT)) {
            openDir(currentDir.parentFile ?: Fs.EXTERNAL_ROOT)
        } else {
            finish()
        }
    }

    override fun onBackPressed() {
        if (mediaKind != null || rootMode || filterExt != null || searchKey != null || selectionMode ||
            (Fs.isInside(Fs.EXTERNAL_ROOT, currentDir) &&
                Fs.canonical(currentDir) != Fs.canonical(Fs.EXTERNAL_ROOT))
        ) {
            goUp()
        } else {
            super.onBackPressed()
        }
    }

    private fun refresh() {
        updateBanner()
        val dir = currentDir
        val key = searchKey
        val fext = filterExt
        val hidden = showHidden
        val sKey = sortKey
        val asc = sortAsc

        val inRoot = rootMode
        val mk = mediaKind
        val appCtx = applicationContext

        Task.run({
            when {
                mk != null -> {
                    val items = MediaIndex.load(appCtx, mk, 2000)
                    // 全盘扫描较慢，扫完再排序
                    Fs.applySort(items, sKey, asc)
                }
                inRoot && key != null -> {
                    val r = RootShell.search(dir.absolutePath, key, 300)
                        ?: throw IllegalStateException("root 不可用：请先点「Root 权限」申请授权")
                    Fs.applySort(r, sKey, asc)
                }
                inRoot -> {
                    val r = RootShell.ls(dir.absolutePath)
                        ?: throw IllegalStateException("读取失败：root 授权失效或该目录不可访问")
                    Fs.applySort(r, sKey, asc)
                }
                fext != null -> Fs.applySort(
                    Fs.findByExt(dir, listOf(fext), 800).map { Fs.item(it) },
                    sKey, asc
                )
                key != null -> Fs.applySort(
                    Fs.search(dir, key, 400).map { Fs.item(it) },
                    sKey, asc
                )
                else -> Fs.list(dir, hidden, sKey, asc)
            }
        }) { result ->
            result.onSuccess { items ->
                adapter.items = items
                emptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
                emptyText.text = when {
                    mk != null -> "没有索引到" + MediaIndex.label(mk) + "：确认已授予媒体读取权限"
                    fext != null -> "没有找到 ." + fext + " 文件"
                    key != null -> "没有找到匹配项"
                    else -> "空文件夹"
                }
                updateTitle()
            }
            result.onFailure { e ->
                adapter.items = emptyList()
                emptyText.visibility = View.VISIBLE
                emptyText.text = "读取失败：" + (e.message ?: "未知错误")
            }
        }
    }

    // ---------------- 选择 ----------------

    private fun toggleSelect(f: File) {
        if (!selected.remove(f)) selected.add(f)
        if (selected.isEmpty()) selectionMode = false
        adapter.notifyDataSetChanged()
        updateChrome()
    }

    private fun exitSelection() {
        selectionMode = false
        selected.clear()
        adapter.notifyDataSetChanged()
        updateChrome()
    }

    private fun setClipboard(mode: Int) {
        if (selected.isEmpty()) {
            toast("请先选择文件")
            return
        }
        clipboardMode = mode
        clipboard.clear()
        clipboard.addAll(selected)
        exitSelection()
        updateToolbar()
        toast(if (mode == CLIP_CUT) "已剪切 ${clipboard.size} 项，进入目标目录后粘贴" else "已复制 ${clipboard.size} 项，进入目标目录后粘贴")
    }

    // ---------------- 打开 ----------------

    private fun openItem(item: FileItem) {
        if (item.isDir) {
            openDir(item.file)
        } else if (rootMode) {
            stageAndOpen(item.file)
        } else {
            val (pl, idx) = mediaPlaylist(item.file)
            openFile(item.file, pl, idx)
        }
    }

    /**
     * /data 下的文件对普通进程不可读（连 File 都打不开），
     * 先用 root 复制到 App 缓存，再把缓存文件交给播放器/其他应用。
     */
    private fun stageAndOpen(f: File) {
        val dlg = ProgressDialog(this)
        dlg.setMessage("正在用 root 准备文件…")
        dlg.setCancelable(false)
        try {
            dlg.show()
        } catch (e: Exception) {
        }
        Task.run({
            RootShell.stage(f.absolutePath, File(cacheDir, "staged"), f.name)
                ?: throw IllegalStateException("复制失败：root 不可用或该文件不可读")
        }) { r ->
            try {
                dlg.dismiss()
            } catch (e: Exception) {
            }
            r.onSuccess { staged -> openFile(staged) }
            r.onFailure { e -> toast(e.message ?: "准备失败") }
        }
    }

    private fun openFile(f: File, playlist: List<File>? = null, index: Int = 0) {
        val ext = Fs.ext(f.name)

        // 有记忆就直接用，记住的应用被卸载会在 remembered 里自动失效
        val saved = AppPicker.remembered(this, ext)
        if (saved != null) {
            AppPicker.open(this, saved, f, playlist, index)
            return
        }

        val handlers = AppPicker.handlers(this, f)
        if (handlers.size <= 1) {
            toast("没有应用能打开 .$ext 文件（可先安装对应软件，或在系统设置里允许应用可见性）")
            return
        }

        AppPicker.showChooser(this, f, handlers) { h, remember ->
            if (remember) AppPicker.remember(this, ext, h)
            AppPicker.open(this, h, f, playlist, index)
        }
    }

    /** 为媒体文件准备同类型播放列表，供内置播放器/看图做「上一个 / 下一个」 */
    private fun mediaPlaylist(f: File): Pair<List<File>?, Int> {
        val mk = mediaKind ?: when {
            MediaIndex.match(MediaIndex.IMAGE, f.name) -> MediaIndex.IMAGE
            MediaIndex.match(MediaIndex.VIDEO, f.name) -> MediaIndex.VIDEO
            MediaIndex.match(MediaIndex.AUDIO, f.name) -> MediaIndex.AUDIO
            else -> null
        }
        if (mk == null) return null to 0
        val files = adapter.items.filter { !it.isDir && MediaIndex.match(mk, it.name) }.map { it.file }
        if (files.size <= 1) return null to 0
        val idx = files.indexOfFirst { Fs.canonical(it) == Fs.canonical(f) }
        return files to (if (idx >= 0) idx else 0)
    }

    private fun shareFile(f: File) {
        val uri = LocalFilesProvider.uriFor(f)
        val intent = Intent(Intent.ACTION_SEND)
            .setType(Fs.mime(f.name))
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(intent, "分享文件"))
        } catch (e: Exception) {
            toast("分享失败：" + (e.message ?: ""))
        }
    }

    // ---------------- 操作 ----------------

    private fun createFolder() {
        inputDialog("新建文件夹", "", "文件夹名称") { name ->
            if (name.isBlank()) return@inputDialog
            val f = File(currentDir, name.trim())
            if (rootMode) {
                if (RootShell.mkdir(f.absolutePath)) {
                    toast("已创建 ${f.name}")
                    refresh()
                } else {
                    toast("创建失败")
                }
                return@inputDialog
            }
            if (f.exists()) {
                toast("已存在同名文件或文件夹")
                return@inputDialog
            }
            if (f.mkdirs()) {
                toast("已创建 ${f.name}")
                refresh()
            } else {
                toast("创建失败，可能没有写权限")
            }
        }
    }

    private fun renameSelected() {
        val f = selected.firstOrNull() ?: return
        inputDialog("重命名", f.name, "新名称") { name ->
            if (name.isBlank() || name.trim() == f.name) return@inputDialog
            val target = File(f.parentFile, name.trim())
            if (rootMode) {
                if (RootShell.rename(f.absolutePath, target.absolutePath)) {
                    toast("已重命名")
                    exitSelection()
                    refresh()
                } else {
                    toast("重命名失败")
                }
                return@inputDialog
            }
            if (target.exists()) {
                toast("目标名称已存在")
                return@inputDialog
            }
            if (f.renameTo(target)) {
                toast("已重命名")
                exitSelection()
                refresh()
            } else {
                toast("重命名失败")
            }
        }
    }

    private fun confirmDelete() {
        if (selected.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle("删除 ${selected.size} 项")
            .setMessage("此操作不可撤销，确定删除？")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ ->
                val targets = selected.toList()
                runTask("正在删除…") {
                    var ok = 0
                    var fail = 0
                    targets.forEach {
                        val done = if (rootMode) RootShell.delete(it.absolutePath) else Fs.deleteRecursive(it)
                        if (done) ok++ else fail++
                    }
                    if (fail == 0) "已删除 $ok 项" else "删除完成 $ok 项，失败 $fail 项"
                }
                exitSelection()
            }
            .show()
    }

    private fun paste() {
        if (clipboard.isEmpty()) return
        val dest = currentDir
        val mode = clipboardMode
        val srcs = clipboard.toList()

        val inRoot = rootMode

        runTask(if (mode == CLIP_CUT) "正在移动…" else "正在复制…") {
            var ok = 0
            var fail = 0
            srcs.forEach { src ->
                if (Fs.isInside(src, dest)) {
                    fail++
                    return@forEach
                }
                if (inRoot) {
                    // 目标是 root 目录：统一走 su 的 cp/mv
                    val targetPath = dest.absolutePath.trimEnd('/') + "/" + src.name
                    val done = if (mode == CLIP_CUT) {
                        RootShell.rename(src.absolutePath, targetPath)
                    } else {
                        RootShell.copyTo(src.absolutePath, targetPath)
                    }
                    if (done) ok++ else fail++
                    return@forEach
                }
                if (mode == CLIP_CUT) {
                    val target = Fs.unique(dest, src.name)
                    var moved = false
                    try {
                        moved = src.renameTo(target)
                    } catch (e: Exception) {
                        moved = false
                    }
                    if (moved) {
                        ok++
                    } else if (Fs.copyInto(src, dest) != null) {
                        Fs.deleteRecursive(src)
                        ok++
                    } else {
                        fail++
                    }
                } else {
                    if (Fs.copyInto(src, dest) != null) ok++ else fail++
                }
            }
            if (fail == 0) "完成，共 $ok 项" else "完成 $ok 项，失败 $fail 项"
        }

        if (mode == CLIP_CUT) {
            clipboard.clear()
            clipboardMode = CLIP_NONE
        }
        updateToolbar()
    }

    private fun showMoreMenu() {
        val items = if (Link.connected()) {
            arrayOf("推送到已连接设备", "压缩为 ZIP", "解压 ZIP", "分享", "属性")
        } else {
            arrayOf("压缩为 ZIP", "解压 ZIP", "分享", "属性")
        }
        AlertDialog.Builder(this)
            .setTitle("更多操作")
            .setItems(items) { _, which ->
                if (Link.connected()) {
                    when (which) {
                        0 -> pushSelected()
                        1 -> compressSelected()
                        2 -> extractSelected()
                        3 -> selected.firstOrNull()?.let { shareFile(it) }
                        4 -> showDetail()
                    }
                } else {
                    when (which) {
                        0 -> compressSelected()
                        1 -> extractSelected()
                        2 -> selected.firstOrNull()?.let { shareFile(it) }
                        3 -> showDetail()
                    }
                }
            }
            .show()
    }

    private fun pushSelected() {
        val targets = selected.toList()
        if (targets.isEmpty()) return
        runTask("正在推送到已连接设备…") {
            var ok = 0
            var fail = 0
            val errs = ArrayList<String>()
            targets.forEach { f ->
                val (success, msg) = Link.push(f)
                if (success) ok++ else {
                    fail++
                    errs.add(msg)
                }
            }
            "${if (fail == 0) "推送完成" else "部分失败"}：成功 $ok，失败 $fail" +
                (if (errs.isNotEmpty()) "\n" + errs.first() else "")
        }
        exitSelection()
    }

    private fun compressSelected() {
        if (selected.isEmpty()) return
        if (rootMode) {
            toast("系统目录暂不支持压缩，先复制到内部存储再操作")
            return
        }
        val srcs = selected.toList()
        val out = Fs.unique(currentDir, (srcs.firstOrNull()?.name ?: "archive") + ".zip")
        runTask("正在压缩…") {
            val n = Zips.compress(srcs, out)
            if (n >= 0) "压缩完成：${out.name}" else "压缩失败"
        }
        exitSelection()
    }

    private fun extractSelected() {
        val zip = selected.firstOrNull() ?: return
        if (rootMode) {
            toast("系统目录暂不支持解压，先复制到内部存储再操作")
            return
        }
        if (Fs.ext(zip.name) != "zip") {
            toast("请选择一个 .zip 文件")
            return
        }
        val base = zip.name.removeSuffix(".zip").ifBlank { "unzipped" }
        val outDir = Fs.unique(currentDir, base)
        runTask("正在解压…") {
            val n = Zips.extract(zip, outDir)
            if (n > 0) "解压完成 $n 个条目 → ${outDir.name}" else "解压失败"
        }
        exitSelection()
    }

    private fun showDetail() {
        val f = selected.firstOrNull() ?: return
        val sb = StringBuilder()
        sb.append("路径：").append(f.absolutePath).append("\n")
        sb.append("类型：").append(if (f.isDirectory) "文件夹" else Fs.mime(f.name)).append("\n")
        sb.append("修改时间：").append(Fs.date(f.lastModified())).append("\n")
        if (f.isDirectory) {
            sb.append("子项：").append(f.list()?.size ?: 0).append(" 个\n")
        } else {
            sb.append("大小：").append(Fs.humanSize(f.length()))
                .append(" (").append(f.length()).append(" 字节)\n")
        }
        sb.append("可读：").append(if (f.canRead()) "是" else "否")
        sb.append("  可写：").append(if (f.canWrite()) "是" else "否")

        AlertDialog.Builder(this)
            .setTitle(f.name)
            .setMessage(sb.toString())
            .setPositiveButton("关闭", null)
            .setNeutralButton("分享") { _, _ -> shareFile(f) }
            .show()
    }

    private fun sortDialog() {
        val names = arrayOf("名称", "大小", "修改时间", "类型")
        val checked = sortKey
        AlertDialog.Builder(this)
            .setTitle("排序方式")
            .setSingleChoiceItems(names, checked) { dialog, which ->
                sortKey = which
                savePrefs()
                dialog.dismiss()
                refresh()
                updateToolbar()
            }
            .setNeutralButton(if (sortAsc) "当前：升序" else "当前：降序") { _, _ ->
                sortAsc = !sortAsc
                savePrefs()
                refresh()
                updateToolbar()
            }
            .show()
    }

    private fun searchDialog() {
        inputDialog("搜索文件", searchKey ?: "", "文件名关键词") { key ->
            if (key.isBlank()) return@inputDialog
            searchKey = key.trim()
            refresh()
            updateChrome()
        }
    }

    private fun rootLabel(): String = when (rootGranted) {
        true -> "Root: 已获取"
        false -> "Root: 未获取"
        null -> "Root 权限"
    }

    private fun rootDialog() {
        AlertDialog.Builder(this)
            .setTitle("Root 权限")
            .setMessage(
                "会执行 su -c id 向系统申请 root。\n\n" +
                    "注意：Shizuku 给的是 shell 权限，不是 root，用它申请不到 root（检测会告诉你原因）。\n\n" +
                    "手机已 root（Magisk / KernelSU / SuperSU / APatch）时，系统会弹授权框，请在框里允许「文件管家」。\n" +
                    "没 root 的机器装不出 root，检测会直接说明原因（没有 su 程序 / 被拒绝 / 超时）。\n\n" +
                    "拿到之后顶部会多出 /data、/system、/data/app 三个目录入口，可以直接浏览系统目录；文件会先复制到缓存再交给播放器或其他应用打开。"
            )
            .setNegativeButton("取消", null)
            .setPositiveButton("申请") { _, _ -> doRoot() }
            .show()
    }

    private fun doRoot() {
        val dlg = ProgressDialog(this)
        dlg.setMessage("正在申请 root…（如果弹出授权框请允许）")
        dlg.setCancelable(false)
        try {
            dlg.show()
        } catch (e: Exception) {
        }

        Task.run({ Root.request(this.applicationContext) }) { r ->
            try {
                dlg.dismiss()
            } catch (e: Exception) {
            }
            r.onSuccess { res ->
                rootGranted = res.granted
                RootShell.granted = res.granted
                saveRootPref(res.granted)
                rebuildTabs()
                val body = buildString {
                    append(res.message)
                    append("\n\nsu：").append(res.brand)
                    if (res.raw.isNotBlank()) {
                        append("\n\n命令输出：\n").append(res.raw.take(400))
                    }
                }
                AlertDialog.Builder(this)
                    .setTitle(if (res.granted) "✅ 已获得 root" else "❌ 未获得 root")
                    .setMessage(body)
                    .setNegativeButton("关闭", null)
                    .setPositiveButton("再试一次") { _, _ -> doRoot() }
                    .show()
                updateChrome()
            }
            r.onFailure { e ->
                rootGranted = false
                AlertDialog.Builder(this)
                    .setTitle("申请失败")
                    .setMessage(e.message ?: "未知错误")
                    .setPositiveButton("知道了", null)
                    .show()
                updateChrome()
            }
        }
    }

    private fun openWithSettings() {
        val map = AppPicker.rememberedExts(this)
        if (map.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("打开方式记忆")
                .setMessage(
                    "还没有记住任何打开方式。\n\n" +
                        "点开任意文件时会先弹窗让你挑应用；弹窗底部勾上「记住」，以后该类型的文件就直接用它打开。"
                )
                .setPositiveButton("知道了", null)
                .show()
            return
        }
        val exts = map.keys.sorted()
        val items = exts.map { ext ->
            val v = map[ext] ?: ""
            ".$ext  →  " + v.substringBefore("/")
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("打开方式记忆（点一项可清除）")
            .setItems(items) { _, which ->
                val ext = exts[which]
                AppPicker.forget(this, ext)
                toast("已清除 .$ext 的打开方式记忆")
            }
            .setNeutralButton("全部清除") { _, _ ->
                AppPicker.forgetAll(this)
                toast("已清空全部打开方式记忆")
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    // ---------------- 工具 ----------------

    private fun runTask(message: String, work: () -> String) {
        val dlg = ProgressDialog(this)
        dlg.setMessage(message)
        dlg.setCancelable(false)
        try {
            dlg.show()
        } catch (e: Exception) {
        }
        Task.run(work) { result ->
            try {
                dlg.dismiss()
            } catch (e: Exception) {
            }
            result.onSuccess { msg -> toast(msg) }
            result.onFailure { e -> toast("操作失败：" + (e.message ?: "未知错误")) }
            refresh()
        }
    }

    private fun inputDialog(
        title: String,
        initial: String,
        hint: String,
        onOk: (String) -> Unit
    ) {
        val input = EditText(this)
        input.hint = hint
        input.setText(initial)
        input.inputType = InputType.TYPE_CLASS_TEXT
        input.setSingleLine(true)
        val box = LinearLayout(this)
        box.setPadding(Ui.dp(this, 18f), Ui.dp(this, 6f), Ui.dp(this, 18f), 0)
        box.addView(input)
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        input.layoutParams = lp

        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("取消", null)
            .setPositiveButton("确定") { _, _ -> onOk(input.text.toString()) }
            .show()
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    // ---------------- 权限 ----------------

    private fun hasStorage(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    private fun requestStorage() {
        if (Build.VERSION.SDK_INT >= 30) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            intent.data = Uri.parse("package:$packageName")
            try {
                startActivity(intent)
            } catch (e: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (e2: Exception) {
                    toast("无法打开权限设置页")
                }
            }
        } else {
            val perms = arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
            requestPermissions(perms, REQ_STORAGE)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_STORAGE) {
            lastGranted = hasStorage()
            updateBanner()
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        val now = hasStorage()
        if (now != lastGranted) {
            lastGranted = now
            refresh()
            updateChrome()
        }
    }

    // ---------------- 目录快捷入口 ----------------

    private fun openFirstExisting(vararg names: String) {
        for (n in names) {
            val f = File(Fs.EXTERNAL_ROOT, n)
            if (f.exists() && f.isDirectory) {
                openDir(f)
                return
            }
        }
        toast("本机没有 " + names.joinToString("/") + " 目录")
        openDir(Fs.EXTERNAL_ROOT)
    }

    private fun filterLabel(): String = when (filterExt) {
        "apk" -> "安装包"
        "zip" -> "压缩包"
        else -> "筛选 ." + filterExt
    }

    /** 按扩展名筛选整个外部存储，结果同样走排序 */
    /** 媒体分类：走 MediaStore 索引（全盘所有图片/视频/音频，不只是 Pictures/Movies/Music） */
    private fun openMedia(kind: String) {
        rootMode = false
        mediaKind = kind
        currentDir = Fs.EXTERNAL_ROOT
        searchKey = null
        filterExt = null
        exitSelection()
        refresh()
        updateChrome()
        listView.setSelection(0)
    }

    private fun filterByExt(ext: String) {
        rootMode = false
        mediaKind = null
        currentDir = Fs.EXTERNAL_ROOT
        searchKey = null
        filterExt = ext
        exitSelection()
        refresh()
        updateChrome()
    }

    private fun appPrivateDir(): File =
        getExternalFilesDir(null) ?: File(filesDir.absolutePath)

    // ---------------- 偏好 ----------------

    private fun loadPrefs() {
        val sp = getSharedPreferences("file_explorer", Context.MODE_PRIVATE)
        // root 只记「上次拿到过」，真正用之前每条命令都会再走 su，失效会报错
        rootGranted = if (sp.getBoolean("root", false)) true else null
        RootShell.granted = rootGranted == true
        showHidden = sp.getBoolean("hidden", false)
        sortKey = sp.getInt("sort", SortKey.NAME)
        sortAsc = sp.getBoolean("asc", true)
    }

    private fun saveRootPref(granted: Boolean) {
        getSharedPreferences("file_explorer", Context.MODE_PRIVATE).edit()
            .putBoolean("root", granted)
            .apply()
    }

    private fun savePrefs() {
        getSharedPreferences("file_explorer", Context.MODE_PRIVATE).edit()
            .putBoolean("hidden", showHidden)
            .putInt("sort", sortKey)
            .putBoolean("asc", sortAsc)
            .apply()
    }

    companion object {
        const val CLIP_NONE = 0
        const val CLIP_COPY = 1
        const val CLIP_CUT = 2
        const val REQ_STORAGE = 1001
    }
}
