package org.doubao.files

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import java.io.File

/**
 * 文件快传：局域网（同一 WiFi）/ 热点（手机开热点，别人连上）。
 * 两种模式其实是同一个 HTTP 服务，区别只是对方该输哪个 IP。
 */
class ShareActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var addrBox: LinearLayout
    private lateinit var dirText: TextView
    private lateinit var startBtn: TextView
    private lateinit var modeText: TextView
    private lateinit var hintText: TextView

    private var shareRoot: File = Fs.EXTERNAL_ROOT
    private var currentDirOnly = false

    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#141821")
        window.navigationBarColor = Color.parseColor(Ui.BG)

        val p = intent.getStringExtra("path")
        if (!p.isNullOrEmpty()) {
            val f = File(p)
            shareRoot = if (f.isDirectory) f else (f.parentFile ?: Fs.EXTERNAL_ROOT)
            currentDirOnly = true
        }

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.parseColor(Ui.BG))
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(Ui.dp(this, 14f), Ui.dp(this, 14f), Ui.dp(this, 14f), Ui.dp(this, 24f))
        scroll.addView(root)

        // 顶栏
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        val back = Ui.circle(this, "←", 36f, Ui.SURFACE2, Ui.TEXT, 15f)
        back.setOnClickListener { finish() }
        top.addView(back)
        val title = Ui.label(this, "文件快传", 19f, Ui.TEXT, true)
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        top.addView(title)
        root.addView(top)

        // 状态卡
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(Ui.dp(this, 14f), Ui.dp(this, 14f), Ui.dp(this, 14f), Ui.dp(this, 14f))
        card.background = Ui.rounded(Ui.CARD, 14f, this)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = Ui.dp(this, 10f)
        card.layoutParams = lp

        statusText = Ui.label(this, "未启动", 14f, Ui.MUTED, true)
        card.addView(statusText)

        modeText = Ui.label(this, "", 12f, Ui.ACCENT, false)
        modeText.setPadding(0, Ui.dp(this, 6f), 0, 0)
        card.addView(modeText)

        dirText = Ui.muted(this, "", 11.5f)
        dirText.setPadding(0, Ui.dp(this, 6f), 0, 0)
        card.addView(dirText)

        addrBox = LinearLayout(this)
        addrBox.orientation = LinearLayout.VERTICAL
        addrBox.setPadding(0, Ui.dp(this, 10f), 0, 0)
        card.addView(addrBox)

        val btns = LinearLayout(this)
        btns.orientation = LinearLayout.HORIZONTAL
        btns.setPadding(0, Ui.dp(this, 10f), 0, 0)
        startBtn = Ui.button(this, "开始共享", true)
        startBtn.setOnClickListener { toggle() }
        btns.addView(startBtn)
        val sendBtn = Ui.button(this, "发送地址")
        sendBtn.setOnClickListener { sendAddress() }
        btns.addView(sendBtn)
        val switchBtn = Ui.button(this, "范围")
        switchBtn.setOnClickListener { switchScope() }
        btns.addView(switchBtn)
        card.addView(btns)
        root.addView(card)

        // 说明
        val help = Ui.muted(
            this,
            "怎么用：\n" +
                "1）局域网：手机和电脑连同一个 WiFi。\n" +
                "2）热点：手机开「个人热点」，电脑/平板连上这个热点。\n" +
                "3）在对方设备浏览器里输入上面的地址，即可浏览和下载共享目录里的文件。\n\n" +
                "只读共享：对方只能看和下载，不能上传、删除、改名。\n" +
                "共享期间别关掉 App（切后台可以，杀进程会断开）。",
            12f
        )
        help.setPadding(0, Ui.dp(this, 14f), 0, 0)
        help.setLineSpacing(0f, 1.25f)
        root.addView(help)

        hintText = Ui.label(this, "", 11f, Ui.WARN, false)
        hintText.setPadding(0, Ui.dp(this, 12f), 0, 0)
        root.addView(hintText)

        setContentView(scroll)
        val baseTop = Ui.dp(this, 14f)
        val baseBottom = Ui.dp(this, 24f)
        Ui.onSystemBarInsets(scroll) { t, b ->
            root.setPadding(Ui.dp(this, 14f), baseTop + t, Ui.dp(this, 14f), baseBottom + b)
        }

        toggle()
        handler.postDelayed(ticker, 3000)
    }

    private fun toggle() {
        if (HttpShare.running) {
            HttpShare.stop()
            toast("已停止共享")
            refresh()
        } else {
            val ok = HttpShare.start(shareRoot)
            if (ok) toast("共享已启动") else toast("启动失败：" + (HttpShare.lastError ?: "未知原因"))
            refresh()
        }
    }

    private fun switchScope() {
        val wasRunning = HttpShare.running
        if (wasRunning) HttpShare.stop()

        if (currentDirOnly) {
            currentDirOnly = false
            shareRoot = Fs.EXTERNAL_ROOT
        } else {
            currentDirOnly = true
            shareRoot = intent.getStringExtra("path")?.let { File(it).takeIf { f -> f.isDirectory } }
                ?: Fs.EXTERNAL_ROOT
        }
        if (wasRunning) HttpShare.start(shareRoot)
        refresh()
    }

    private fun refresh() {
        val running = HttpShare.running
        startBtn.text = if (running) "停止共享" else "开始共享"

        if (!running) {
            statusText.text = "未启动"
            statusText.setTextColor(Color.parseColor(Ui.MUTED))
            modeText.text = ""
            dirText.text = "共享范围：未选择"
            addrBox.removeAllViews()
            hintText.text = ""
            return
        }

        statusText.text = "● 正在共享"
        statusText.setTextColor(Color.parseColor(Ui.OK))
        dirText.text = "共享范围：" + shareRoot.absolutePath

        val ips = HttpShare.ips()
        val wifiIps = ips.filter { !HttpShare.isHotspotIp(it) }
        val hotIps = ips.filter { HttpShare.isHotspotIp(it) }

        modeText.text = when {
            wifiIps.isNotEmpty() && hotIps.isEmpty() -> "局域网模式（同一 WiFi）"
            hotIps.isNotEmpty() && wifiIps.isEmpty() -> "热点模式（对方连你的热点）"
            ips.isEmpty() -> "没检测到网络地址：请先连 WiFi 或打开热点"
            else -> "局域网 / 热点都可用"
        }

        addrBox.removeAllViews()
        ips.forEach { ip ->
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, Ui.dp(this, 4f), 0, Ui.dp(this, 4f))

            val url = HttpShare.urlFor(ip)
            val t = Ui.label(this, url, 14f, Ui.ACCENT, true)
            t.setTextIsSelectable(true)
            t.maxLines = 1
            t.ellipsize = TextUtils.TruncateAt.MIDDLE
            t.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            row.addView(t)

            val tag = Ui.muted(this, if (HttpShare.isHotspotIp(ip)) "热点" else "WiFi", 10.5f)
            tag.setPadding(Ui.dp(this, 6f), 0, Ui.dp(this, 8f), 0)
            row.addView(tag)

            val copy = Ui.button(this, "复制")
            copy.setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("url", url))
                toast("已复制 $url")
            }
            row.addView(copy)

            addrBox.addView(row)
        }

        hintText.text = if (ips.isEmpty()) {
            "⚠ 没有可用的局域网 IP：请连接 WiFi，或打开「个人热点」后再试。"
        } else {
            "提示：手机浏览器可访问 http://127.0.0.1:${HttpShare.port} 自测；电脑打不开多半是防火墙或不在同一网络。"
        }

    }

    private fun sendAddress() {
        if (!HttpShare.running) {
            toast("先开始共享")
            return
        }
        val ips = HttpShare.ips()
        if (ips.isEmpty()) {
            toast("没有网络地址可发送")
            return
        }
        val text = "「文件管家」共享：\n" + ips.joinToString("\n") { HttpShare.urlFor(it) }
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, text)
        try {
            startActivity(Intent.createChooser(intent, "发送共享地址"))
        } catch (e: Exception) {
            toast("没有可用的发送应用")
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (isFinishing) return
            refresh()
            if (HttpShare.running) handler.postDelayed(this, 3000)
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
    }
}
