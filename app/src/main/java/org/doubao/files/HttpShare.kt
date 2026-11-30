package org.doubao.files

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Collections
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 局域网 / 热点 文件共享：一个 HTTP 服务，WiFi 与「手机开热点、别人连你」本质相同，
 * 只是别的设备用哪个 IP 访问。所以两种模式共用同一个服务，界面上分成两个入口展示地址。
 *
 * 只做只读浏览 + 下载（含 Range 支持，浏览器里能拖进度条看视频），不做上传/删除，
 * 避免任何人连上就能改你手机里的文件。
 */
object HttpShare {

    @Volatile
    var running = false
        private set

    @Volatile
    var port: Int = 0
        private set

    @Volatile
    var root: File = Fs.EXTERNAL_ROOT
        private set

    @Volatile
    var lastError: String? = null
        private set

    private var server: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val pool = Executors.newFixedThreadPool(6)

    fun start(r: File): Boolean {
        if (running) return true
        root = r
        lastError = null
        var socket: ServerSocket? = null
        var chosen = 0
        for (p in 8080..8099) {
            try {
                socket = ServerSocket(p)
                socket.reuseAddress = true
                chosen = p
                break
            } catch (e: Exception) {
                socket?.close()
                socket = null
            }
        }
        if (socket == null) {
            lastError = "端口 8080-8099 全部被占用"
            return false
        }
        server = socket
        port = chosen
        running = true

        acceptThread = Thread {
            while (running) {
                val client = try {
                    socket.accept()
                } catch (e: Exception) {
                    break
                }
                client.soTimeout = 15000
                pool.execute {
                    try {
                        handle(client, r)
                    } catch (e: Exception) {
                    } finally {
                        try {
                            client.close()
                        } catch (e: Exception) {
                        }
                    }
                }
            }
        }
        acceptThread?.isDaemon = true
        acceptThread?.start()
        return true
    }

    fun stop() {
        running = false
        try {
            server?.close()
        } catch (e: Exception) {
        }
        server = null
        acceptThread?.interrupt()
        acceptThread = null
    }

    fun ips(): List<String> {
        val out = ArrayList<String>()
        try {
            for (nif in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp || nif.isLoopback) continue
                for (addr in Collections.list(nif.inetAddresses)) {
                    if (addr is Inet4Address && addr.isSiteLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (!out.contains(ip)) out.add(ip)
                    }
                }
            }
        } catch (e: Exception) {
        }
        return out
    }

    /** 192.168.43.x / 192.168.42.x 之类通常是手机热点 */
    fun isHotspotIp(ip: String): Boolean =
        ip.startsWith("192.168.43.") || ip.startsWith("192.168.42.") ||
            ip.startsWith("172.20.10.") || ip.startsWith("192.168.44.")

    fun urlFor(ip: String): String = "http://$ip:$port/"

    // ---------------- HTTP ----------------

    private fun handle(sock: Socket, rootDir: File) {
        val input = BufferedInputStream(sock.getInputStream())
        val output = BufferedOutputStream(sock.getOutputStream())

        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) {
            writeSimple(output, 400, "Bad Request", "请求格式错误")
            return
        }
        val method = parts[0].uppercase(Locale.US)
        val rawPath = parts[1]

        var rangeHeader: String? = null
        var contentLengthHeader: String? = null
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) {
                val k = line.substring(0, idx).trim().lowercase(Locale.US)
                val v = line.substring(idx + 1).trim()
                when (k) {
                    "range" -> rangeHeader = v
                    "content-length" -> contentLengthHeader = v
                }
            }
        }

        if (method != "GET" && method != "HEAD") {
            writeSimple(output, 405, "Method Not Allowed", "只支持浏览和下载")
            return
        }

        val pathOnly = rawPath.substringBefore('?')
        val decoded = try {
            URLDecoder.decode(pathOnly.trimStart('/'), "UTF-8")
        } catch (e: Exception) {
            ""
        }

        val target = if (decoded.isEmpty()) {
            rootDir
        } else {
            File(rootDir, decoded)
        }

        if (!Fs.isInside(rootDir, target)) {
            writeSimple(output, 403, "Forbidden", "路径越界")
            return
        }

        when {
            target.isDirectory -> serveDirectory(output, target, method, rangeHeader)
            target.isFile -> serveFile(output, target, method, rangeHeader)
            else -> writeSimple(output, 404, "Not Found", "文件不存在：$decoded")
        }
    }

    private fun serveDirectory(
        output: OutputStream,
        dir: File,
        method: String,
        rangeHeader: String?
    ) {
        val children = dir.listFiles()?.toList() ?: emptyList()
        val sorted = children.sortedWith(
            compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase(Locale.US) }
        )

        val rel = relative(dir)
        val title = if (rel.isEmpty()) "文件管家 · 共享根目录" else "文件管家 · $rel"

        val sb = StringBuilder()
        sb.append("<!doctype html><html lang=\"zh\"><head><meta charset=\"utf-8\">")
        sb.append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        sb.append("<title>").append(esc(title)).append("</title>")
        sb.append(
            "<style>body{margin:0;background:#0e1014;color:#e9ecf1;font:14px system-ui,'PingFang SC',sans-serif}" +
                "a{color:#5aa9ff;text-decoration:none}.h{padding:16px 18px;background:#141821;position:sticky;top:0}" +
                ".h b{font-size:16px}.h span{color:#8b93a1;font-size:12px;display:block;margin-top:4px}" +
                ".r{display:flex;align-items:center;gap:10px;padding:12px 18px;border-bottom:1px solid #1d222b}" +
                ".r:active{background:#1a1f27}.i{width:26px;text-align:center}.n{flex:1;word-break:break-all}" +
                ".s{color:#8b93a1;font-size:12px;white-space:nowrap}.f{padding:20px;color:#8b93a1;text-align:center}</style>"
        )
        sb.append("</head><body>")
        sb.append("<div class=\"h\"><b>").append(esc(title)).append("</b>")
        sb.append("<span>").append(sorted.size).append(" 项 · 只读共享</span></div>")

        if (rel.isNotEmpty()) {
            sb.append("<div class=\"r\"><div class=\"i\">↩</div><div class=\"n\"><a href=\"/")
            sb.append(encodePath(dir.parentFile?.let { relative(it) } ?: ""))
            sb.append("\">返回上一级</a></div><div class=\"s\"></div></div>")
        }

        sorted.forEach { f ->
            val childRel = relative(f)
            val href = "/" + encodePath(childRel)
            val icon = if (f.isDirectory) "📁" else iconFor(f.name)
            val size = if (f.isDirectory) "${f.list()?.size ?: 0} 项" else Fs.humanSize(f.length())
            sb.append("<div class=\"r\"><div class=\"i\">").append(icon).append("</div>")
            sb.append("<div class=\"n\"><a href=\"").append(href).append("\">")
            sb.append(esc(f.name)).append("</a></div>")
            sb.append("<div class=\"s\">").append(esc(size)).append("</div></div>")
        }

        if (sorted.isEmpty()) sb.append("<div class=\"f\">这个目录是空的</div>")
        sb.append("<div class=\"f\">由「文件管家」提供 · 同一 WiFi 或热点下访问</div></body></html>")

        val bytes = sb.toString().toByteArray(Charsets.UTF_8)
        val head = StringBuilder()
        head.append("HTTP/1.1 200 OK\r\n")
        head.append("Content-Type: text/html; charset=utf-8\r\n")
        head.append("Content-Length: ").append(bytes.size).append("\r\n")
        head.append("Cache-Control: no-cache\r\n")
        head.append("Connection: close\r\n\r\n")
        output.write(head.toString().toByteArray(Charsets.UTF_8))
        if (method != "HEAD") output.write(bytes)
        output.flush()
    }

    private fun serveFile(
        output: OutputStream,
        f: File,
        method: String,
        rangeHeader: String?
    ) {
        val total = f.length()
        val mime = AppPicker.mimeOf(f)

        var start = 0L
        var end = total - 1
        var partial = false
        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            val spec = rangeHeader.removePrefix("bytes=").substringBefore(',')
            val seg = spec.split("-")
            try {
                if (seg[0].isNotEmpty()) {
                    start = seg[0].toLong()
                    if (seg.size > 1 && seg[1].isNotEmpty()) end = seg[1].toLong()
                    partial = true
                } else if (seg.size > 1 && seg[1].isNotEmpty()) {
                    start = (total - seg[1].toLong()).coerceAtLeast(0)
                    partial = true
                }
            } catch (e: Exception) {
            }
        }
        if (end > total - 1) end = total - 1
        if (start > end || start >= total) {
            writeSimple(output, 416, "Range Not Satisfiable", "请求范围无效")
            return
        }

        val length = end - start + 1
        val head = StringBuilder()
        head.append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
        head.append("Content-Type: ").append(mime).append("\r\n")
        head.append("Accept-Ranges: bytes\r\n")
        head.append("Content-Length: ").append(length).append("\r\n")
        if (partial) head.append("Content-Range: bytes ").append(start).append("-").append(end)
            .append("/").append(total).append("\r\n")
        head.append("Content-Disposition: attachment; filename=\"").append(f.name.replace("\"", "")).append("\"\r\n")
        head.append("Connection: close\r\n\r\n")
        output.write(head.toString().toByteArray(Charsets.UTF_8))

        if (method != "HEAD") {
            FileInputStream(f).use { ins ->
                ins.channel.position(start)
                var remaining = length
                val buf = ByteArray(8192)
                while (remaining > 0) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val n = ins.read(buf, 0, toRead)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                    remaining -= n
                }
            }
        }
        output.flush()
    }

    private fun writeSimple(output: OutputStream, code: Int, title: String, message: String) {
        val html = "<!doctype html><meta charset=utf-8><body style=\"background:#0e1014;color:#e9ecf1;font:14px system-ui;padding:24px\"><h3>$code $title</h3><p>$message</p></body>"
        val body = html.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code $title\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        try {
            output.write(head.toByteArray(Charsets.UTF_8))
            output.write(body)
            output.flush()
        } catch (e: IOException) {
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        var prev = -1
        while (true) {
            val c = input.read()
            if (c == -1) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) {
                return sb.toString().removeSuffix("\r")
            }
            sb.append(c.toChar())
            if (sb.length > 8192) return sb.toString()
            prev = c
        }
    }

    private fun relative(f: File): String {
        val rootC = Fs.canonical(root)
        val targetC = Fs.canonical(f)
        if (targetC == rootC) return ""
        return targetC.removePrefix(rootC).trimStart(File.separatorChar).replace(File.separatorChar, '/')
    }

    private fun encodePath(rel: String): String =
        if (rel.isEmpty()) "" else rel.split("/").joinToString("/") {
            URLEncoder.encode(it, "UTF-8").replace("+", "%20")
        }

    private fun iconFor(name: String): String {
        val (emoji, _) = Fs.icon(name, false)
        return emoji
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
