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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        val join = Ui.button(this, "加入对方")
        join.setOnClickListener { joinDialog() }
        row1.addView(join)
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
        val recv = Ui.button(this, "接收目录")
        recv.setOnClickListener {
            toast("接收目录：" + Link.receiveDir().absolutePath)
        }
        row2.addView(recv)
        card.addView(row2)

        root.addView(card)

        val help = Ui.muted(
            this,
            "用法：\n" +
                "1）两台手机都装了这个 App。A 点「我当主机」，屏幕上会出现连接码。\n" +
                "2）B 点「加入对方」，输入 A 的 IP、端口和连接码。\n" +
                "3）连上后，两边都能「发送文件」或「发送已装应用」，对方手机会收到并存在 /sdcard/FileLink/。\n\n" +
                "局域网（同一 WiFi）和热点（一方开热点、另一方连上）都能用。",
            12f
        )
        help.setPadding(0, Ui.dp(this, 14f), 0, 0)
        help.setLineSpacing(0f, 1.25f)
        root.addView(help)

        val recvTitle = Ui.label(this, "已接收", 13f, Ui.TEXT, true)
        recvTitle.setPadding(0, Ui.dp(this, 18f), 0, Ui.dp(this, 6f))
        root.addView(recvTitle)

        receivedBox = LinearLayout(this)
        receivedBox.orientation = LinearLayout.VERTICAL
        root.addView(receivedBox)

        setContentView(scroll)

        Link.onReceive = { f ->
            received.add(0, f)
            renderReceived()
            toast("收到文件：${f.name}")
        }
        Link.onPeerChange = { refresh() }

        renderReceived()
        refresh()
    }

    private fun startHost() {
        val port = Link.startServer()
        if (port == 0) {
            toast("本机服务启动失败：9633-9643 端口都被占用")
            return
        }
        val code = Link.newToken()
        val ip = Link.localIp()
        refresh()
        if (ip != null) {
            AlertDialog.Builder(this)
                .setTitle("等待对方连接")
                .setMessage(
                    "把这几个信息给对方：\n\n" +
                        "IP：$ip\n端口：$port\n连接码：$code\n\n" +
                        "对方在「加入对方」里填完就能连上。手机开热点时，IP 一般是 192.168.43.x。"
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
                val ip = Link.localIp() ?: "-"
                detailText.text = "本机 $ip:${Link.localPort}   连接码 ${Link.token ?: "-"}\n双向可推：文件、图片、视频、已装应用 APK"
            } else if (Link.listening) {
                statusText.text = "● 等待对方连接"
                statusText.setTextColor(Color.parseColor(Ui.WARN))
                detailText.text = "本机端口 ${Link.localPort}   连接码 ${Link.token ?: "-"}\n把 IP + 端口 + 连接码发给对方"
            } else {
                statusText.text = "未连接"
                statusText.setTextColor(Color.parseColor(Ui.MUTED))
                detailText.text = "点「我当主机」生成连接码，或「加入对方」输入对方的地址"
            }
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
        handler.removeCallbacksAndMessages(null)
    }

    companion object {
        const val REQ_PICK = 4001
    }
}
