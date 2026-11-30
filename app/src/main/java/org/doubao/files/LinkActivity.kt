package org.doubao.files

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * 双向互联：一台开「被连接」，另一台输入地址+连接码，连上后两边都能互相推。
 */
class LinkActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var detailText: TextView
    private lateinit var receivedBox: LinearLayout

    private val handler = Handler(Looper.getMainLooper())
    private val received = ArrayList<File>()
    private val found = ArrayList<Link.Found>()
    private lateinit var foundBox: LinearLayout
    private lateinit var transferBox: LinearLayout
    private var scanning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Link.init(this)
        window.statusBarColor = Color.parseColor("#141821")
        window.navigationBarColor = Color.parseColor(Ui.BG)

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.parseColor(Ui.BG))
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(Ui.dp(this, 14f), Ui.dp(this, 14f), Ui.dp(this, 14f), Ui.dp(this, 24f))
        scroll.addView(root)

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        val back = Ui.circle(this, "←", 36f, Ui.SURFACE2, Ui.TEXT, 15f)
        back.setOnClickListener { finish() }
        top.addView(back)
        val title = Ui.label(this, "双向互联", 19f, Ui.TEXT, true)
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        top.addView(title)
        root.addView(top)

        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(Ui.dp(this, 14f), Ui.dp(this, 14f), Ui.dp(this, 14f), Ui.dp(this, 14f))
        card.background = Ui.rounded(Ui.CARD, 14f, this)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = Ui.dp(this, 10f)
        card.layoutParams = lp

        statusText = Ui.label(this, "未连接", 14f, Ui.MUTED, true)
        card.addView(statusText)

        detailText = Ui.muted(this, "", 11.5f)
        detailText.setPadding(0, Ui.dp(this, 8f), 0, 0)
        card.addView(detailText)

        val row1 = LinearLayout(this)
        row1.orientation = LinearLayout.HORIZONTAL
        row1.setPadding(0, Ui.dp(this, 10f), 0, 0)
        val host = Ui.button(this, "我当主机", true)
        host.setOnClickListener { startHost() }
        row1.addView(host)
        val scan = Ui.button(this, "发现附近设备")
        scan.setOnClickListener { scan() }
        row1.addView(scan)
        val disc = Ui.button(this, "断开")
        disc.setOnClickListener {
            Link.disconnect()
            toast("已断开")
            refresh()
        }
        row1.addView(disc)
        card.addView(row1)

        val row2 = LinearLayout(this)
        row2.orientation = LinearLayout.HORIZONTAL
        row2.setPadding(0, Ui.dp(this, 4f), 0, 0)
        val send = Ui.button(this, "发送文件", true)
        send.setOnClickListener { pickFiles() }
        row2.addView(send)
        val apps = Ui.button(this, "发送已装应用")
        apps.setOnClickListener {
            startActivity(Intent(this, AppsActivity::class.java).putExtra("link", true))
        }
        row2.addView(apps)
        card.addView(row2)

        val row3 = LinearLayout(this)
        row3.orientation = LinearLayout.HORIZONTAL
        row3.setPadding(0, Ui.dp(this, 4f), 0, 0)
        val manual = Ui.button(this, "手动输入地址")
        manual.setOnClickListener { joinDialog() }
        row3.addView(manual)
        val recv = Ui.button(this, "接收目录")
        recv.setOnClickListener { receiveDirDialog() }
        row3.addView(recv)
        card.addView(row3)

        root.addView(card)

        val foundTitle = Ui.label(this, "附近设备", 13f, Ui.TEXT, true)
        foundTitle.setPadding(0, Ui.dp(this, 16f), 0, Ui.dp(this, 4f))
        root.addView(foundTitle)
        foundBox = LinearLayout(this)
        foundBox.orientation = LinearLayout.VERTICAL
        root.addView(foundBox)

        val help = Ui.muted(
            this,
            "用法：\n" +
                "1）A 点「我当主机」，会生成连接码，并开始广播自己。\n" +
                "2）B 点「发现附近设备」，列表里会出现 A，点一下就连上，不用手输。\n" +
                "3）连上后两边都能推文件、图片、视频和已装应用，收到的存在 /sdcard/FileLink/。\n\n" +
                "同一个 WiFi 或一方开热点都能用。若发现不到：确认两台在同一网络、路由器没开「AP 隔离」，必要时用「手动输入地址」。",
            12f
        )
        help.setPadding(0, Ui.dp(this, 14f), 0, 0)
        help.setLineSpacing(0f, 1.25f)
        root.addView(help)

        val transTitle = Ui.label(this, "传输记录", 13f, Ui.TEXT, true)
        transTitle.setPadding(0, Ui.dp(this, 18f), 0, Ui.dp(this, 4f))
        val clearBtn = Ui.label(this, "清空", 11.5f, Ui.MUTED)
        clearBtn.setOnClickListener {
            Link.clearTransfers()
            renderTransfers()
        }
        val transHead = LinearLayout(this)
        transHead.orientation = LinearLayout.HORIZONTAL
        transHead.gravity = Gravity.CENTER_VERTICAL
        transHead.setPadding(0, Ui.dp(this, 18f), 0, Ui.dp(this, 4f))
        transTitle.setPadding(0, 0, 0, 0)
        transTitle.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        transHead.addView(transTitle)
        transHead.addView(clearBtn)
        root.addView(transHead)

        transferBox = LinearLayout(this)
        transferBox.orientation = LinearLayout.VERTICAL
        root.addView(transferBox)

        val recvTitle = Ui.label(this, "已接收", 13f, Ui.TEXT, true)
        recvTitle.setPadding(0, Ui.dp(this, 18f), 0, Ui.dp(this, 6f))
        root.addView(recvTitle)

        receivedBox = LinearLayout(this)
        receivedBox.orientation = LinearLayout.VERTICAL
        root.addView(receivedBox)

        setContentView(scroll)
        val baseTop = Ui.dp(this, 14f)
        val baseBottom = Ui.dp(this, 24f)
        Ui.onSystemBarInsets(scroll) { t, b ->
            root.setPadding(Ui.dp(this, 14f), baseTop + t, Ui.dp(this, 14f), baseBottom + b)
        }

        Link.onQueueChange = { refresh() }
        Link.onTransferChange = { scheduleTransferRender() }
        Link.onQueueIdle = { ok, fail ->
            if (fail == 0 && ok > 0) toast("队列发送完成：$ok 个文件")
            else if (fail > 0) toast("队列发送结束：成功 $ok，失败 $fail")
        }

        Link.onReceive = { f ->
            received.add(0, f)
            renderReceived()
            toast("收到文件：${f.name}")
        }
        Link.onPeerChange = { refresh() }

        renderReceived()
        renderFound()
        renderTransfers()
        refresh()
    }

    private fun startHost() {
        val port = Link.startServer()
        if (port == 0) {
            toast("本机服务启动失败：9633-9643 端口都被占用")
            return
        }
        val code = Link.newToken()
        val ips = Link.localIps()
        refresh()
        if (ips.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("等待对方连接")
                .setMessage(
                    "对方点「发现附近设备」应该能直接看到你。\n\n" +
                        "手动连接时用：\nIP：" + ips.joinToString(" 或 ") +
                        "\n端口：$port\n连接码：$code\n\n" +
                        "开热点给对方连时，对方看到的通常是你热点的地址。"
                )
                .setPositiveButton("知道了", null)
                .show()
        } else {
            toast("没有检测到局域网地址，请先连 WiFi 或开热点")
        }
    }

    private fun joinDialog() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(Ui.dp(this, 18f), Ui.dp(this, 6f), Ui.dp(this, 18f), 0)

        val ipInput = EditText(this)
        ipInput.hint = "对方 IP，如 192.168.43.1"
        ipInput.inputType = InputType.TYPE_CLASS_TEXT
        box.addView(ipInput)

        val portInput = EditText(this)
        portInput.hint = "端口，默认 9633"
        portInput.inputType = InputType.TYPE_CLASS_NUMBER
        portInput.setText("9633")
        box.addView(portInput)

        val codeInput = EditText(this)
        codeInput.hint = "4 位连接码"
        codeInput.inputType = InputType.TYPE_CLASS_NUMBER
        box.addView(codeInput)

        AlertDialog.Builder(this)
            .setTitle("加入对方")
            .setView(box)
            .setNegativeButton("取消", null)
            .setPositiveButton("连接") { _, _ ->
                val ip = ipInput.text.toString().trim()
                val port = portInput.text.toString().trim().toIntOrNull() ?: 9633
                val code = codeInput.text.toString().trim()
                if (ip.isEmpty() || code.isEmpty()) {
                    toast("IP 和连接码都要填")
                    return@setPositiveButton
                }
                toast("正在连接 $ip:$port …")
                Task.run({ Link.join(ip, port, code) }) { r ->
                    r.onSuccess { (ok, msg) ->
                        toast(msg)
                        refresh()
                    }
                    r.onFailure { e -> toast(e.message ?: "连接失败") }
                }
            }
            .show()
    }

    private fun refresh() {
        handler.post {
            if (Link.connected()) {
                statusText.text = "● 已连接：${Link.peerIp}:${Link.peerPort}"
                statusText.setTextColor(Color.parseColor(Ui.OK))
                detailText.text = "本机 ${Link.localIps().joinToString(" / ").ifEmpty { "-" }}:${Link.localPort}\n连接码 ${Link.token ?: "-"} · 双向可推文件、图片、视频、已装应用"
            } else if (Link.listening) {
                statusText.text = "● 等待对方连接"
                statusText.setTextColor(Color.parseColor(Ui.WARN))
                detailText.text = "本机 ${Link.localIps().joinToString(" / ").ifEmpty { "未连网络" }}:${Link.localPort}\n连接码 ${Link.token ?: "-"} · 对方点「发现附近设备」可直接找到你"
            } else {
                statusText.text = "未连接"
                statusText.setTextColor(Color.parseColor(Ui.MUTED))
                detailText.text = "点「我当主机」生成连接码，或点「发现附近设备」自动找对方"
            }

            val dirLine = "\n接收目录：${Link.receiveDirPath()}"
            val q = when {
                Link.queueCurrent != null ->
                    "\n发送中：${Link.queueCurrent} · 队列还剩 ${Link.queueRemaining}"
                Link.queueRemaining > 0 -> "\n队列中还有 ${Link.queueRemaining} 个待发送"
                Link.queueDone > 0 || Link.queueFailed > 0 ->
                    "\n本次已发送 ${Link.queueDone} 个" + if (Link.queueFailed > 0) "，失败 ${Link.queueFailed} 个" else ""
                else -> ""
            }
            detailText.text = detailText.text.toString() + dirLine + q
        }
    }

    private fun receiveDirDialog() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(Ui.dp(this, 18f), Ui.dp(this, 8f), Ui.dp(this, 18f), 0)

        val tip = Ui.muted(this, "收到的文件会保存到这里（目录需可写）", 11.5f)
        box.addView(tip)

        val input = EditText(this)
        input.setText(Link.receiveDirPath())
        input.setSingleLine(true)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = Ui.dp(this, 10f)
        input.layoutParams = lp
        box.addView(input)

        AlertDialog.Builder(this)
            .setTitle("互联接收目录")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                val path = input.text.toString().trim()
                if (!Link.canUseDir(path)) {
                    toast("这个目录不存在或不可写")
                    return@setPositiveButton
                }
                Link.setReceiveDir(this, path)
                toast("接收目录已设为 $path")
            }
            .setNeutralButton("恢复默认") { _, _ ->
                Link.setReceiveDir(this, null)
                toast("已恢复默认目录：${Link.receiveDirPath()}")
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun scan() {
        if (scanning) return
        if (!Link.listening) {
            toast("先点「我当主机」或直接扫描，等待同网络设备")
        }
        scanning = true
        found.clear()
        renderFound()
        foundBox.addView(Ui.muted(this, "正在搜索同网络的设备…", 11.5f))
        Task.run({ Link.discover(5000) }) { r ->
            scanning = false
            r.onSuccess { list ->
                found.clear()
                found.addAll(list)
                renderFound()
                if (found.isEmpty()) toast("没找到设备：确认对方也点了「我当主机」，且在同一 WiFi")
            }
            r.onFailure { e ->
                renderFound()
                toast("搜索失败：" + (e.message ?: ""))
            }
        }
    }

    private fun renderFound() {
        foundBox.removeAllViews()
        if (scanning) return
        if (found.isEmpty()) {
            foundBox.addView(Ui.muted(this, "还没扫描。两台手机在同一 WiFi 或热点下，点上面的「发现附近设备」。", 11.5f))
            return
        }
        found.forEach { f ->
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(Ui.dp(this, 12f), Ui.dp(this, 11f), Ui.dp(this, 12f), Ui.dp(this, 11f))
            row.background = Ui.rounded(Ui.CARD, 12f, this)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = Ui.dp(this, 6f)
            row.layoutParams = lp

            val box = LinearLayout(this)
            box.orientation = LinearLayout.VERTICAL
            box.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            box.addView(Ui.label(this, "📱 ${f.name}", 13.5f, Ui.TEXT, true))
            val sub = Ui.muted(this, "${f.ip}:${f.port}", 11f)
            sub.setPadding(0, Ui.dp(this, 2f), 0, 0)
            box.addView(sub)
            row.addView(box)

            row.addView(Ui.label(this, "连接 ›", 12.5f, Ui.ACCENT, true))

            row.setOnClickListener { connectTo(f) }
            foundBox.addView(row)
        }
    }

    private fun connectTo(f: Link.Found) {
        toast("正在连接 ${f.name} …")
        Task.run({ Link.join(f.ip, f.port, f.token) }) { r ->
            r.onSuccess { (ok, msg) ->
                toast(msg)
                refresh()
                if (ok) {
                    found.clear()
                    renderFound()
                }
            }
            r.onFailure { e -> toast(e.message ?: "连接失败") }
        }
    }

    private val transferRender = Runnable { renderTransfers() }

    private fun scheduleTransferRender() {
        handler.removeCallbacks(transferRender)
        handler.postDelayed(transferRender, 250)
    }

    private fun renderTransfers() {
        transferBox.removeAllViews()
        val list = Link.transferList()
        if (list.isEmpty()) {
            transferBox.addView(Ui.muted(this, "还没有传输记录，推送或接收后这里会显示进度", 11.5f))
            return
        }

        list.take(15).forEach { t ->
            val row = LinearLayout(this)
            row.orientation = LinearLayout.VERTICAL
            row.setPadding(Ui.dp(this, 12f), Ui.dp(this, 9f), Ui.dp(this, 12f), Ui.dp(this, 9f))
            row.background = Ui.rounded(Ui.CARD, 10f, this)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = Ui.dp(this, 6f)
            row.layoutParams = lp

            val line1 = LinearLayout(this)
            line1.orientation = LinearLayout.HORIZONTAL
            line1.gravity = Gravity.CENTER_VERTICAL

            val isSend = t.dir == Link.Dir.SEND
            val iconColor = when (t.state) {
                Link.State.DONE -> Ui.OK
                Link.State.FAILED -> Ui.BAD
                Link.State.RUNNING -> Ui.ACCENT
                else -> Ui.MUTED
            }
            val icon = Ui.label(this, if (isSend) "↑" else "↓", 13f, iconColor, true)
            icon.setPadding(0, 0, Ui.dp(this, 6f), 0)
            line1.addView(icon)

            val name = Ui.label(this, t.name, 12.5f, Ui.TEXT, false)
            name.maxLines = 1
            name.ellipsize = TextUtils.TruncateAt.MIDDLE
            name.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            line1.addView(name)

            val (statusText, statusColor) = when (t.state) {
                Link.State.QUEUED -> "排队中" to Ui.MUTED
                Link.State.RUNNING -> {
                    val pct = if (t.size > 0) (t.progress * 100 / t.size).toInt() else 0
                    "传输中 $pct%" to Ui.ACCENT
                }
                Link.State.DONE -> "完成" to Ui.OK
                Link.State.FAILED -> "失败" to Ui.BAD
            }
            line1.addView(Ui.label(this, statusText, 11.5f, statusColor, true))
            row.addView(line1)

            val meta = buildString {
                append(if (isSend) "发送" else "接收")
                append(" · ")
                if (t.size > 0) {
                    append(Fs.humanSize(t.progress.coerceAtMost(t.size)))
                    append(" / ")
                    append(Fs.humanSize(t.size))
                } else {
                    append(Fs.humanSize(t.progress))
                }
                append("  ·  ")
                append(Fs.date(t.startedAt))
                val err = t.error
                if (err != null && err.isNotEmpty()) {
                    append("\n")
                    append(err.take(80))
                }
            }
            val metaTv = Ui.muted(this, meta, 10.5f)
            metaTv.setPadding(0, Ui.dp(this, 3f), 0, 0)
            metaTv.maxLines = 2
            metaTv.ellipsize = TextUtils.TruncateAt.END
            row.addView(metaTv)

            if (t.state == Link.State.RUNNING || t.state == Link.State.QUEUED) {
                val bar = Ui.bar(this)
                val blp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 3f)
                )
                blp.topMargin = Ui.dp(this, 6f)
                bar.layoutParams = blp
                bar.fraction = if (t.size > 0) t.progress.toFloat() / t.size.toFloat() else 0f
                row.addView(bar)
            }

            transferBox.addView(row)
        }

        if (list.size > 15) {
            val more = Ui.muted(this, "只显示最近 15 条", 10.5f)
            more.setPadding(0, Ui.dp(this, 6f), 0, 0)
            transferBox.addView(more)
        }
    }

    private fun renderReceived() {
        receivedBox.removeAllViews()
        if (received.isEmpty()) {
            receivedBox.addView(Ui.muted(this, "还没有收到文件（收到后会显示在这里）", 11.5f))
            return
        }
        received.take(8).forEach { f ->
            val tv = Ui.label(this, "📥 ${f.name}  ·  ${Fs.humanSize(f.length())}", 12f, Ui.TEXT, false)
            tv.setPadding(0, Ui.dp(this, 6f), 0, Ui.dp(this, 6f))
            tv.ellipsize = TextUtils.TruncateAt.MIDDLE
            tv.maxLines = 1
            tv.setOnClickListener {
                AppPicker.showChooser(
                    this,
                    f,
                    AppPicker.handlers(this, f)
                ) { h, remember ->
                    if (remember) AppPicker.remember(this, Fs.ext(f.name), h)
                    AppPicker.open(this, h, f)
                }
            }
            receivedBox.addView(tv)
        }
    }

    private fun pickFiles() {
        if (!Link.connected()) {
            toast("先连上对方")
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try {
            startActivityForResult(intent, REQ_PICK)
        } catch (e: Exception) {
            toast("没有可用的文件选择器")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null) return

        val uris = ArrayList<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
        } else {
            data.data?.let { uris.add(it) }
        }
        if (uris.isEmpty()) return

        toast("正在发送 ${uris.size} 个文件…")
        val resolver = contentResolver
        Task.run({
            var ok = 0
            var fail = 0
            val errors = ArrayList<String>()
            uris.forEach { u ->
                var local: File? = null
                try {
                    val name = queryName(u) ?: "shared_${System.currentTimeMillis()}"
                    val dir = File(cacheDir, "outbox")
                    if (!dir.exists()) dir.mkdirs()
                    val dst = Fs.unique(dir, name)
                    resolver.openInputStream(u)?.use { ins ->
                        dst.outputStream().use { out -> ins.copyTo(out, 8192) }
                    }
                    local = dst
                } catch (e: Exception) {
                    errors.add(e.message ?: "读取失败")
                }
                val f = local
                if (f == null) {
                    fail++
                } else {
                    val (success, msg) = Link.push(f)
                    if (success) ok++ else {
                        fail++
                        errors.add(msg)
                    }
                }
            }
            "${if (fail == 0) "发送完成" else "部分失败"}：成功 $ok，失败 $fail" +
                (if (errors.isNotEmpty()) "\n" + errors.take(2).joinToString("\n") else "")
        }) { r ->
            r.onSuccess { msg -> toast(msg) }
            r.onFailure { e -> toast(e.message ?: "发送失败") }
        }
    }

    private fun queryName(u: Uri): String? {
        try {
            contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) return c.getString(0)
                }
        } catch (e: Exception) {
        }
        return u.lastPathSegment
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        Link.onReceive = null
        Link.onPeerChange = null
        Link.onTransferChange = null
        Link.onQueueChange = null
        Link.onQueueIdle = null
        handler.removeCallbacksAndMessages(null)
    }

    companion object {
        const val REQ_PICK = 4001
    }
}
