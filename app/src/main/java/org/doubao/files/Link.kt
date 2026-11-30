package org.doubao.files

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors

/**
 * 双向互联：两台手机都跑一个小 HTTP 服务（9633 起），互相知道对方地址后，
 * 两边都能往里推文件——谁都不是「服务器」，是对等的。
 *
 * 流程：
 *  1. A 点「开始被连接」→ 生成本机端口 + 4 位连接码
 *  2. B 输入 A 的 IP:端口 + 连接码 → B 调 A 的 /hello，并把自己的地址带过去
 *  3. A 记下 B 的地址，B 记下 A 的地址 → 双向可推
 *
 * 收到文件落在 /sdcard/FileLink/。
 */
object Link {

    private const val RECEIVE_DIR = "FileLink"
    private const val UDP_PORT = 9634
    private const val DISCOVER = "FILESHARE_DISCOVER"
    private const val OFFER = "FILESHARE_OFFER"

    @Volatile
    var localPort: Int = 0
        private set

    @Volatile
    var token: String? = null
        private set

    @Volatile
    var peerIp: String? = null
        private set

    @Volatile
    var peerPort: Int = 0
        private set

    @Volatile
    var listening: Boolean = false
        private set

    /** 收到文件时回调（主线程） */
    var onReceive: ((File) -> Unit)? = null
    var onPeerChange: (() -> Unit)? = null

    private var appCtx: Context? = null
    private var udpThread: Thread? = null

    @Volatile
    private var udpListening = false
    private var server: ServerSocket? = null
    private var thread: Thread? = null
    private val pool = Executors.newFixedThreadPool(4)

    // 传输记录
    enum class Dir { SEND, RECV }
    enum class State { QUEUED, RUNNING, DONE, FAILED }

    class Transfer(
        val id: Long,
        val name: String,
        val size: Long,
        val dir: Dir,
        val startedAt: Long,
        @Volatile var state: State = State.QUEUED,
        @Volatile var progress: Long = 0,
        @Volatile var error: String? = null
    )

    private val transfers = ArrayList<Transfer>()
    private val tLock = Any()
    private var seq = 0L

    var onTransferChange: (() -> Unit)? = null

    // 发送队列：加入后立刻返回，真正的传输在后台串行跑，界面不阻塞
    private val queue = ConcurrentLinkedQueue<Pair<File, Transfer>>()
    private val sender = Executors.newSingleThreadExecutor()

    @Volatile
    var queueRemaining: Int = 0
        private set

    @Volatile
    var queueDone: Int = 0
        private set

    @Volatile
    var queueFailed: Int = 0
        private set

    @Volatile
    var queueCurrent: String? = null
        private set

    var onQueueChange: (() -> Unit)? = null
    var onQueueIdle: ((Int, Int) -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())

    fun connected(): Boolean = peerIp != null && peerPort > 0 && token != null

    private var customReceive: String? = null

    /** 接收目录：可在设置里自定义，默认 /sdcard/FileLink */
    fun receiveDir(): File {
        val pref = customReceive
            ?: appCtx?.getSharedPreferences("link_prefs", Context.MODE_PRIVATE)?.getString("dir", null)
        val dir = if (!pref.isNullOrEmpty()) File(pref)
        else File(Environment.getExternalStorageDirectory(), RECEIVE_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun receiveDirPath(): String = receiveDir().absolutePath

    fun setReceiveDir(ctx: Context, path: String?) {
        val sp = ctx.getSharedPreferences("link_prefs", Context.MODE_PRIVATE)
        if (path.isNullOrEmpty()) {
            customReceive = null
            sp.edit().remove("dir").apply()
        } else {
            val f = File(path.trim())
            if (!f.exists()) f.mkdirs()
            if (!f.isDirectory || !f.canWrite()) {
                return
            }
            customReceive = f.absolutePath
            sp.edit().putString("dir", f.absolutePath).apply()
        }
        notifyTransfer()
    }

    fun canUseDir(path: String): Boolean {
        val f = File(path.trim())
        return f.isDirectory && f.canWrite()
    }

    fun init(ctx: Context) {
        if (appCtx == null) {
            appCtx = ctx.applicationContext
            loadPersisted()
        }
    }

    fun deviceName(): String = (Build.MODEL ?: "Android 手机").trim()

    /** 接口优先级：wlan 最优，其次热点 ap、有线，最后是其它；VPN/蜂窝排在后面 */
    private fun ifaceRank(name: String): Int = when {
        name.startsWith("wlan") -> 0
        name.startsWith("ap") || name.contains("softap") || name == "swlan0" -> 1
        name.startsWith("eth") -> 2
        name.startsWith("rndis") || name.startsWith("usb") -> 3
        name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("rmnet") -> 9
        else -> 5
    }

    fun localIps(): List<String> {
        val pairs = ArrayList<Pair<Int, String>>()
        try {
            for (nif in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp || nif.isLoopback) continue
                val rank = ifaceRank(nif.name)
                for (addr in Collections.list(nif.inetAddresses)) {
                    if (addr is java.net.Inet4Address && addr.isSiteLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (pairs.none { it.second == ip }) pairs.add(rank to ip)
                    }
                }
            }
        } catch (e: Exception) {
        }
        return pairs.sortedBy { it.first }.map { it.second }
    }

    /** 本机在局域网里的地址（优先 WiFi，其次热点） */
    fun localIp(): String? = localIps().firstOrNull()

    /** 与对方同网段的本机地址，找不到就退回最优地址 */
    fun ipForPeer(peer: String): String? {
        val target = peer.split(".")
        val all = localIps()
        if (target.size == 4) {
            val prefix = target.subList(0, 3).joinToString(".")
            all.firstOrNull { it.startsWith("$prefix.") }?.let { return it }
        }
        return all.firstOrNull()
    }

    private fun ipForPeer(peer: InetAddress): String? = ipForPeer(peer.hostAddress ?: "")

    fun newToken(): String {
        val t = String.format(Locale.US, "%04d", (1000..9999).random())
        token = t
        return t
    }

    /** 启动本机接收服务，返回端口（0 表示失败） */
    fun startServer(): Int {
        if (listening && localPort > 0) return localPort
        var socket: ServerSocket? = null
        var chosen = 0
        for (p in 9633..9643) {
            try {
                socket = ServerSocket(p)
                socket.reuseAddress = true
                chosen = p
                break
            } catch (e: Exception) {
                try {
                    socket?.close()
                } catch (e2: Exception) {
                }
                socket = null
            }
        }
        if (socket == null) return 0

        server = socket
        localPort = chosen
        listening = true

        thread = Thread {
            while (listening) {
                val c = try {
                    socket.accept()
                } catch (e: Exception) {
                    break
                }
                c.soTimeout = 20000
                pool.execute {
                    try {
                        handle(c)
                    } catch (e: Exception) {
                    } finally {
                        try {
                            c.close()
                        } catch (e: Exception) {
                        }
                    }
                }
            }
        }
        thread?.isDaemon = true
        thread?.start()
        startUdpResponder()
        return chosen
    }

    fun stopServer() {
        listening = false
        try {
            server?.close()
        } catch (e: Exception) {
        }
        server = null
        thread = null
        stopUdpResponder()
        localPort = 0
        peerIp = null
        peerPort = 0
        token = null
    }

    fun disconnect() {
        peerIp = null
        peerPort = 0
        clearQueue()
        notifyPeer()
    }

    /** 加入发送队列，立刻返回；返回实际入队的数量（0 表示没连上） */
    fun enqueue(files: List<File>): Int {
        if (!connected()) return 0
        val usable = files.filter { it.exists() && it.canRead() }
        if (usable.isEmpty()) return 0
        usable.forEach { f ->
            queue.add(f to addTransfer(f.name, f.length(), Dir.SEND, State.QUEUED))
        }
        queueRemaining = queue.size
        notifyQueue()
        sender.execute { drain() }
        return usable.size
    }

    fun clearQueue() {
        queue.clear()
        queueRemaining = 0
        queueCurrent = null
        notifyQueue()
    }

    private fun drain() {
        while (true) {
            val pair = queue.poll() ?: break
            val f = pair.first
            val rec = pair.second
            rec.state = State.RUNNING
            queueCurrent = f.name
            queueRemaining = queue.size + 1
            notifyQueue()
            val result = try {
                doPush(f, rec)
            } catch (e: Exception) {
                false to (e.message ?: "发送失败")
            }
            val ok = result.first
            finishTransfer(rec, ok, if (ok) null else result.second)
            if (ok) queueDone++ else queueFailed++
            queueCurrent = null
            queueRemaining = queue.size
            notifyQueue()
        }
        main.post { onQueueIdle?.invoke(queueDone, queueFailed) }
    }

    // ---------------- 传输记录 ----------------

    fun transferList(): List<Transfer> = synchronized(tLock) { ArrayList(transfers) }

    fun clearTransfers() {
        synchronized(tLock) { transfers.clear() }
        persist()
        notifyTransfer()
    }

    private fun addTransfer(name: String, size: Long, dir: Dir, state: State): Transfer {
        val item = Transfer(++seq, name, size, dir, System.currentTimeMillis(), state)
        synchronized(tLock) {
            transfers.add(0, item)
            while (transfers.size > 120) transfers.removeAt(transfers.size - 1)
        }
        notifyTransfer()
        return item
    }

    private fun setProgress(item: Transfer, bytes: Long) {
        item.progress = bytes
        notifyTransfer()
    }

    private fun finishTransfer(item: Transfer, ok: Boolean, error: String?) {
        item.state = if (ok) State.DONE else State.FAILED
        if (ok && item.size > 0) item.progress = item.size
        item.error = error
        notifyTransfer()
        persist()
    }

    private fun notifyTransfer() {
        main.post { onTransferChange?.invoke() }
    }

    private fun persist() {
        val ctx = appCtx ?: return
        try {
            val sp = ctx.getSharedPreferences("link_transfers", Context.MODE_PRIVATE)
            val text = synchronized(tLock) {
                transfers
                    .filter { it.state == State.DONE || it.state == State.FAILED }
                    .take(80)
                    .joinToString("\n") { item ->
                        listOf(
                            item.id, item.dir.ordinal, item.state.ordinal, item.size,
                            item.startedAt, item.name.replace("\n", " "),
                            (item.error ?: "").replace("\n", " ")
                        ).joinToString("\u001f")
                    }
            }
            sp.edit().putString("list", text).apply()
        } catch (e: Exception) {
        }
    }

    private fun loadPersisted() {
        val ctx = appCtx ?: return
        try {
            val sp = ctx.getSharedPreferences("link_transfers", Context.MODE_PRIVATE)
            val text = sp.getString("list", "") ?: ""
            if (text.isEmpty()) return
            val items = ArrayList<Transfer>()
            text.split("\n").forEach { line ->
                val f = line.split("\u001f")
                if (f.size >= 7) {
                    val id = f[0].toLongOrNull()
                        ?: return@forEach
                    val dir = if (f[1].toIntOrNull() == 1) Dir.RECV else Dir.SEND
                    val state = if (f[2].toIntOrNull() == 3) State.FAILED else State.DONE
                    val size = f[3].toLongOrNull() ?: 0L
                    val time = f[4].toLongOrNull() ?: 0L
                    items.add(Transfer(id, f[5], size, dir, time, state, size, f[6].ifEmpty { null }))
                    if (id > seq) seq = id
                }
            }
            synchronized(tLock) { transfers.addAll(items) }
        } catch (e: Exception) {
        }
    }

    private fun notifyQueue() {
        main.post { onQueueChange?.invoke() }
    }

    private fun notifyPeer() {
        main.post { onPeerChange?.invoke() }
    }

    // ---------------- 服务端 ----------------

    private fun handle(sock: Socket) {
        val input = BufferedInputStream(sock.getInputStream())
        val output = sock.getOutputStream()

        val requestLine = readLine(input) ?: return
        val p = requestLine.split(" ")
        if (p.size < 2) return
        val method = p[0].uppercase(Locale.US)
        val target = p[1]

        val path = target.substringBefore('?')
        val query = if (target.contains('?')) target.substringAfter('?') else ""

        var length = 0L
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0 && line.substring(0, idx).trim().equals("Content-Length", true)) {
                length = line.substring(idx + 1).trim().toLongOrNull() ?: 0L
            }
        }

        when {
            path == "/hello" -> {
                val t = param(query, "token")
                if (token != null && t != token) {
                    respond(output, 403, "连接码不匹配")
                    return
                }
                if (token == null && !t.isNullOrEmpty()) token = t

                // 注意：back 是 URL 编码过的，冒号会变成 %3A，必须先解码
                val rawBack = param(query, "back") ?: ""
                val back = try {
                    java.net.URLDecoder.decode(rawBack, "UTF-8")
                } catch (e: Exception) {
                    rawBack
                }
                var ip: String? = null
                var port = 0
                val fromBack = back.contains(":")
                if (fromBack) {
                    ip = back.substringBefore(":").trim()
                    port = back.substringAfter(":").trim().toIntOrNull() ?: 0
                }
                // 对方没带地址（老版本）时，用本次连接的来源 IP 兜底，端口默认 9633
                if (ip.isNullOrEmpty()) {
                    try {
                        ip = sock.inetAddress?.hostAddress
                    } catch (e: Exception) {
                    }
                    if (port <= 0) port = 9633
                }
                if (!ip.isNullOrEmpty() && port > 0) {
                    peerIp = ip
                    peerPort = port
                    notifyPeer()
                }
                respond(output, 200, "OK $localPort PEER ${if (peerIp != null) 1 else 0}")

                // 对方没带端口（旧版本）：异步在 9633-9643 里找它真正的服务端口
                val probeIp = ip
                if (!fromBack && !probeIp.isNullOrEmpty()) {
                    pool.execute { probePeer(probeIp) }
                }
            }

            path == "/push" -> {
                if (method != "POST") {
                    respond(output, 405, "只支持 POST")
                    return
                }
                val t = param(query, "token")
                if (token != null && t != token) {
                    respond(output, 403, "连接码不匹配")
                    return
                }
                var name = param(query, "name") ?: "received.bin"
                name = java.net.URLDecoder.decode(name, "UTF-8")
                // 防路径穿越：只取文件名
                name = name.replace("/", "_").replace("\\", "_")
                val dir = receiveDir()
                val dst = Fs.unique(dir, name)
                val rec = addTransfer(name, length, Dir.RECV, State.RUNNING)

                FileOutputStream(dst).use { out ->
                    copyLimited(input, out, length) { copied -> setProgress(rec, copied) }
                }
                if (!dst.exists() || dst.length() == 0L) {
                    dst.delete()
                    finishTransfer(rec, false, "写入失败")
                    respond(output, 500, "写入失败")
                    return
                }
                finishTransfer(rec, true, null)
                main.post { onReceive?.invoke(dst) }
                respond(output, 200, "OK ${dst.name}")
            }

            path == "/ping" -> respond(output, 200, "OK $localPort")
            else -> respond(output, 404, "未知请求")
        }
    }

    private fun copyLimited(
        input: InputStream,
        out: OutputStream,
        length: Long,
        onProgress: (Long) -> Unit = {}
    ): Long {
        val buf = ByteArray(8192)
        var remaining = if (length > 0) length else Long.MAX_VALUE
        var total = 0L
        var lastTick = 0L
        while (remaining > 0) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = input.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
            remaining -= n
            val now = SystemClock.uptimeMillis()
            if (now - lastTick > 120) {
                lastTick = now
                onProgress(total)
            }
        }
        out.flush()
        onProgress(total)
        return total
    }

    private fun respond(out: OutputStream, code: Int, msg: String) {
        val body = msg.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        try {
            out.write(head.toByteArray(Charsets.UTF_8))
            out.write(body)
            out.flush()
        } catch (e: Exception) {
        }
    }

    private fun param(query: String, key: String): String? {
        query.split("&").forEach { kv ->
            val i = kv.indexOf('=')
            if (i > 0 && kv.substring(0, i) == key) return kv.substring(i + 1)
        }
        return null
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c == -1) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().removeSuffix("\r")
            sb.append(c.toChar())
            if (sb.length > 8192) return sb.toString()
        }
    }

    // ---------------- 客户端 ----------------

    /**
     * 加入对方：请求对方 /hello，把自己地址带过去。
     * 成功后双方都记录彼此的 ip:port，任一方都能推文件。
     */
    fun join(rawIp: String, rawPort: Int, rawCode: String): Pair<Boolean, String> {
        val ip = rawIp.trim().removePrefix("http://").removePrefix("https://").substringBefore("/")
        val port = rawPort
        if (ip.isEmpty() || port <= 0) return false to "地址不完整"
        val code = rawCode.trim()

        val myPort = startServer()
        if (myPort == 0) return false to "本机服务启动失败（9633-9643 全部被占用）"
        token = code

        // 告诉对方「我这边的地址」，且优先挑与对方同网段的那个
        val myIp = ipForPeer(ip)
        val back = if (myIp != null) "$myIp:$myPort" else ""

        return try {
            val url = URL("http://$ip:$port/hello?token=${enc(code)}&back=${enc(back)}")
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 4000
            conn.readTimeout = 5000
            conn.requestMethod = "GET"
            conn.useCaches = false
            val status = conn.responseCode
            val body = try {
                (if (status in 200..299) conn.inputStream else conn.errorStream)
                    ?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            } catch (e: Exception) {
                ""
            }
            conn.disconnect()

            when {
                status == 200 -> {
                    peerIp = ip
                    peerPort = port
                    notifyPeer()
                    val bothWay = body.contains("PEER 1")
                    val reachable = pingPeer(ip, port)
                    val desc = when {
                        !bothWay -> "对方没记下你的地址，暂时只能单向推送（对方可能还是旧版本）"
                        reachable -> "双向就绪"
                        else -> "对方暂时没回应，可能后台被限制"
                    }
                    true to "已连接 $ip:$port · $desc"
                }
                status == 403 -> {
                    peerIp = null
                    peerPort = 0
                    false to "连接码不对：对方显示的 4 位数字才有效"
                }
                else -> {
                    peerIp = null
                    peerPort = 0
                    false to "对方拒绝连接（HTTP $status）$body"
                }
            }
        } catch (e: Exception) {
            peerIp = null
            peerPort = 0
            val m = e.message ?: ""
            val tip = when {
                m.contains("Cleartext", true) || m.contains("CLEARTEXT", true) ->
                    "系统拦下了明文 HTTP（v1.7 已放开，如仍出现请反馈）"
                m.contains("timed out", true) || m.contains("timeout", true) ->
                    "超时：检查两台手机是否在同一 WiFi，或路由器是否开了「AP 隔离」"
                m.contains("refused", true) ->
                    "对方端口没开：那边要先点「我当主机」"
                m.contains("No route", true) || m.contains("unreachable", true) ->
                    "网络不可达：确认对方 IP 是当前 WiFi 的地址"
                else -> m.ifEmpty { "网络错误" }
            }
            false to "连不上 $ip:$port：$tip"
        }
    }

    /** 对方没告诉我们端口时，扫 9633-9643 找出它真正的服务端口 */
    private fun probePeer(ip: String) {
        for (p in 9633..9643) {
            if (p == localPort) continue
            if (pingQuick(ip, p)) {
                peerIp = ip
                peerPort = p
                notifyPeer()
                return
            }
        }
    }

    private fun pingQuick(ip: String, port: Int): Boolean {
        return try {
            val conn = URL("http://$ip:$port/ping").openConnection() as HttpURLConnection
            conn.connectTimeout = 900
            conn.readTimeout = 900
            conn.requestMethod = "GET"
            val ok = conn.responseCode == 200
            conn.disconnect()
            ok
        } catch (e: Exception) {
            false
        }
    }

    /** 连上后用对方的 /ping 再确认一次链路 */
    private fun pingPeer(ip: String, port: Int): Boolean {
        return try {
            val conn = URL("http://$ip:$port/ping").openConnection() as HttpURLConnection
            conn.connectTimeout = 3000
            conn.readTimeout = 3000
            conn.requestMethod = "GET"
            val ok = conn.responseCode == 200
            conn.disconnect()
            ok
        } catch (e: Exception) {
            false
        }
    }

    /** 推一个文件给对方 */
    fun push(f: File): Pair<Boolean, String> {
        if (!f.exists() || !f.canRead()) return false to "读不到这个文件：${f.name}"
        if (!connected()) return false to "还没连上对方"
        val rec = addTransfer(f.name, f.length(), Dir.SEND, State.RUNNING)
        val r = doPush(f, rec)
        finishTransfer(rec, r.first, if (r.first) null else r.second)
        return r
    }

    private fun doPush(f: File, rec: Transfer): Pair<Boolean, String> {
        val ip = peerIp ?: return false to "还没连上对方"
        val port = if (peerPort > 0) peerPort else 9633
        val t = token ?: return false to "缺少连接码"
        if (!f.exists() || !f.canRead()) return false to "读不到这个文件：${f.name}"

        return try {
            val url = URL("http://$ip:$port/push?token=${enc(t)}&name=${enc(f.name)}&size=${f.length()}")
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 5000
            conn.readTimeout = 60000
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/octet-stream")
            conn.setFixedLengthStreamingMode(f.length())

            val out = BufferedOutputStream(conn.outputStream)
            f.inputStream().use { ins ->
                val buf = ByteArray(16 * 1024)
                var sent = 0L
                var lastTick = 0L
                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    sent += n
                    val now = SystemClock.uptimeMillis()
                    if (now - lastTick > 120) {
                        lastTick = now
                        setProgress(rec, sent)
                    }
                }
                setProgress(rec, sent)
            }
            out.flush()
            out.close()

            val status = conn.responseCode
            val body = try {
                (if (status in 200..299) conn.inputStream else conn.errorStream)
                    ?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            } catch (e: Exception) {
                ""
            }
            conn.disconnect()
            if (status in 200..299) true to "已发送 ${f.name}"
            else false to "发送失败（$status）：$body"
        } catch (e: Exception) {
            false to "发送失败：" + (e.message ?: "网络错误")
        }
    }

    // ---------------- 局域网自动发现（UDP 广播） ----------------

    fun startUdpResponder() {
        if (udpListening || appCtx == null) return
        udpListening = true
        udpThread = Thread {
            var lock: WifiManager.MulticastLock? = null
            var ds: DatagramSocket? = null
            try {
                val wifi = appCtx?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                lock = wifi?.createMulticastLock("filelink-udp")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
                ds = DatagramSocket(null)
                ds.reuseAddress = true
                ds.broadcast = true
                ds.bind(InetSocketAddress(UDP_PORT))
                ds.soTimeout = 2500
            } catch (e: Exception) {
                try { ds?.close() } catch (x: Exception) {}
                udpListening = false
                try { lock?.release() } catch (x: Exception) {}
                return@Thread
            }
            val socket = ds!!
            while (udpListening) {
                try {
                    val buf = ByteArray(512)
                    val pkt = DatagramPacket(buf, buf.size)
                    socket.receive(pkt)
                    val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                    if (msg.startsWith(DISCOVER)) {
                        val myIp = ipForPeer(pkt.address ?: return@Thread) ?: localIp() ?: ""
                        val reply = "$OFFER|${deviceName()}|$myIp|$localPort|${token ?: ""}"
                        val rp = DatagramPacket(
                            reply.toByteArray(Charsets.UTF_8), reply.length,
                            pkt.address, pkt.port
                        )
                        socket.send(rp)
                    }
                } catch (e: SocketTimeoutException) {
                    continue
                } catch (e: Exception) {
                    break
                }
            }
            try { socket.close() } catch (e: Exception) {}
            try { lock?.release() } catch (e: Exception) {}
        }
        udpThread?.isDaemon = true
        udpThread?.start()
    }

    fun stopUdpResponder() {
        udpListening = false
        try { udpThread?.interrupt() } catch (e: Exception) {}
        udpThread = null
    }

    data class Found(val name: String, val ip: String, val port: Int, val token: String)

    /** 广播搜索同网段开着互联的手机 */
    fun discover(timeoutMs: Long = 4500): List<Found> {
        val ctx = appCtx ?: return emptyList()
        val found = LinkedHashMap<String, Found>()
        var lock: WifiManager.MulticastLock? = null
        var socket: DatagramSocket? = null
        try {
            val wifi = ctx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            lock = wifi?.createMulticastLock("filelink-scan")?.apply {
                setReferenceCounted(false)
                acquire()
            }
            val s = DatagramSocket()
            socket = s
            s.broadcast = true
            s.soTimeout = 700

            val payload = ("$DISCOVER|${deviceName()}").toByteArray(Charsets.UTF_8)
            val targets = ArrayList<InetAddress>()
            try { targets.add(InetAddress.getByName("255.255.255.255")) } catch (e: Exception) {}
            localIps().forEach { ip ->
                val p = ip.split(".")
                if (p.size == 4) {
                    try {
                        targets.add(InetAddress.getByName("${p[0]}.${p[1]}.${p[2]}.255"))
                    } catch (e: Exception) {}
                }
            }

            val sender = Thread {
                repeat(4) {
                    targets.forEach { t ->
                        try {
                            s.send(DatagramPacket(payload, payload.size, t, UDP_PORT))
                        } catch (e: Exception) {
                        }
                    }
                    try { Thread.sleep(350) } catch (e: Exception) {}
                }
            }
            sender.isDaemon = true
            sender.start()

            val end = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < end) {
                try {
                    val buf = ByteArray(512)
                    val pkt = DatagramPacket(buf, buf.size)
                    s.receive(pkt)
                    val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                    if (msg.startsWith("$OFFER|")) {
                        val f = msg.split("|")
                        if (f.size >= 5) {
                            val ip = f[2]
                            val port = f[3].toIntOrNull() ?: 0
                            if (ip.isNotEmpty() && port > 0) {
                                found["$ip:$port"] = Found(f[1], ip, port, f[4])
                            }
                        }
                    }
                } catch (e: SocketTimeoutException) {
                    // 还在等，继续
                }
            }
        } catch (e: Exception) {
        } finally {
            try { socket?.close() } catch (e: Exception) {}
            try { lock?.release() } catch (e: Exception) {}
        }
        return found.values.toList()
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
