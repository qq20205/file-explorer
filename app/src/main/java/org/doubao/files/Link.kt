package org.doubao.files

import android.content.Context
import android.os.Environment
import android.os.Handler
import android.os.Looper
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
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

    private var server: ServerSocket? = null
    private var thread: Thread? = null
    private val pool = Executors.newFixedThreadPool(4)
    private val main = Handler(Looper.getMainLooper())

    fun connected(): Boolean = peerIp != null && peerPort > 0 && token != null

    fun receiveDir(): File {
        val dir = File(Environment.getExternalStorageDirectory(), RECEIVE_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /** 本机在局域网里的地址 */
    fun localIp(): String? = HttpShare.ips().firstOrNull()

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
        localPort = 0
        peerIp = null
        peerPort = 0
        token = null
    }

    fun disconnect() {
        peerIp = null
        peerPort = 0
        notifyPeer()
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
                val back = param(query, "back")
                if (token != null && t != token) {
                    respond(output, 403, "连接码不匹配")
                    return
                }
                if (back != null && back.contains(":")) {
                    peerIp = back.substringBefore(":")
                    peerPort = back.substringAfter(":").toIntOrNull() ?: 0
                    notifyPeer()
                }
                // 旧版客户端用旧 token 连接时同步
                if (token == null) token = t
                respond(output, 200, "OK $localPort")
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

                FileOutputStream(dst).use { out ->
                    copyLimited(input, out, length)
                }
                if (!dst.exists() || dst.length() == 0L) {
                    dst.delete()
                    respond(output, 500, "写入失败")
                    return
                }
                main.post { onReceive?.invoke(dst) }
                respond(output, 200, "OK ${dst.name}")
            }

            path == "/ping" -> respond(output, 200, "OK $localPort")
            else -> respond(output, 404, "未知请求")
        }
    }

    private fun copyLimited(input: InputStream, out: OutputStream, length: Long) {
        val buf = ByteArray(8192)
        var remaining = if (length > 0) length else Long.MAX_VALUE
        while (remaining > 0) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = input.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            remaining -= n
        }
        out.flush()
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
    fun join(ip: String, port: Int, code: String): Pair<Boolean, String> {
        val myPort = startServer()
        if (myPort == 0) return false to "本机服务启动失败（9633-9643 被占用）"
        token = code

        val myIp = localIp()
        val back = if (myIp != null) "$myIp:$myPort" else ""

        return try {
            val url = URL("http://$ip:$port/hello?token=${enc(code)}&back=${enc(back)}")
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 4000
            conn.readTimeout = 4000
            conn.requestMethod = "GET"
            val resp = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            val status = conn.responseCode
            conn.disconnect()
            if (status == 200) {
                peerIp = ip
                peerPort = port
                notifyPeer()
                true to "已连接 $ip:$port"
            } else {
                // 读错误流，保持连接状态干净
                peerIp = null
                peerPort = 0
                false to "连接被拒绝（$status）：连接码可能不对"
            }
        } catch (e: Exception) {
            peerIp = null
            peerPort = 0
            false to "连不上 $ip:$port：" + (e.message ?: "网络不通")
        }
    }

    /** 推一个文件给对方 */
    fun push(f: File): Pair<Boolean, String> {
        val ip = peerIp ?: return false to "还没连上对方"
        val port = peerPort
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
                ins.copyTo(out, 8192)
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

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
