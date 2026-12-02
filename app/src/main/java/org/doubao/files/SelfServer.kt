package org.doubao.files

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

/**
 * 给「装到别的手机」用的专用下载服务。
 *
 * 只对外提供一样东西：本应用的安装包。
 * 打开首页就是一张下载页，点按钮即下载；任何路径带 /apk 也直接给文件。
 * 和 HttpShare（分享目录）完全独立，互不打断。
 */
object SelfServer {

    @Volatile
    var running = false
        private set

    @Volatile
    var port = 0
        private set

    @Volatile
    var apk: File? = null
        private set

    @Volatile
    private var version: String = ""

    private var server: ServerSocket? = null
    private var accept: Thread? = null
    private val pool = Executors.newFixedThreadPool(4)

    /** 返回空串表示成功，否则是失败原因 */
    fun start(file: File, versionName: String): String {
        stop()
        version = versionName
        if (!file.exists() || !file.canRead()) return "安装包读不出来：${file.absolutePath}"
        apk = file

        var sock: ServerSocket? = null
        var chosen = 0
        for (p in 8080..8099) {
            try {
                val s = ServerSocket(p)
                s.reuseAddress = true
                sock = s
                chosen = p
                break
            } catch (e: Exception) {
                try {
                    sock?.close()
                } catch (ex: Exception) {
                }
                sock = null
            }
        }
        if (sock == null) return "8080-8099 端口都被占用了，关掉别的分享再试"

        server = sock
        port = chosen
        running = true

        accept = Thread {
            while (running) {
                val client = try {
                    sock.accept()
                } catch (e: Exception) {
                    break
                }
                try {
                    client.soTimeout = 20000
                } catch (e: Exception) {
                }
                pool.execute {
                    try {
                        handle(client)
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
        accept?.isDaemon = true
        accept?.start()
        return ""
    }

    fun stop() {
        running = false
        try {
            server?.close()
        } catch (e: Exception) {
        }
        server = null
        try {
            accept?.interrupt()
        } catch (e: Exception) {
        }
        accept = null
    }

    fun ips(): List<String> {
        val out = ArrayList<String>()
        try {
            for (nif in java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp || nif.isLoopback) continue
                for (addr in java.util.Collections.list(nif.inetAddresses)) {
                    if (addr is java.net.Inet4Address && addr.isSiteLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (!out.contains(ip)) out.add(ip)
                    }
                }
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun urlFor(ip: String): String = "http://$ip:$port/"

    private fun handle(sock: Socket) {
        val input: InputStream = BufferedInputStream(sock.getInputStream())
        val output: OutputStream = BufferedOutputStream(sock.getOutputStream())

        val first = readLine(input) ?: return
        val parts = first.split(" ")
        if (parts.size < 2) return
        val method = parts[0].uppercase()
        val raw = parts[1]

        // 吃掉请求头
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
        }
        if (method != "GET" && method != "HEAD") {
            writeText(output, 405, "只支持浏览和下载")
            return
        }

        val path = try {
            URLDecoder.decode(raw.substringBefore('?').trimStart('/'), "UTF-8")
        } catch (e: Exception) {
            ""
        }
        val f = apk ?: run {
            writeText(output, 404, "没有准备好安装包")
            return
        }

        when {
            path.isEmpty() || path == "index.html" -> sendPage(output, f, method)
            path == "apk" || path == "download" || path == "download.apk" || path == f.name ->
                sendApk(output, f, method)
            else -> writeText(output, 404, "这里只有本应用的安装包，去首页点下载")
        }
    }

    private fun sendPage(output: OutputStream, f: File, method: String) {
        val size = humanSize(f.length())
        val html = """<!doctype html>
<html><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>文件管家 安装包</title>
<style>
body{margin:0;min-height:100vh;background:#0f1115;color:#eceff4;
font-family:-apple-system,"PingFang SC","Microsoft YaHei",system-ui;display:flex;
align-items:center;justify-content:center;padding:24px}
.card{width:100%;max-width:420px;background:#171a20;border-radius:20px;padding:28px 24px;
box-shadow:0 12px 40px rgba(0,0,0,.45);text-align:center}
.badge{display:inline-block;padding:4px 10px;border-radius:99px;background:#23324a;
color:#7fb2ff;font-size:12px;margin-bottom:14px}
h1{font-size:20px;margin:6px 0 4px}
.meta{color:#8b93a1;font-size:13px;margin-bottom:22px}
a.btn{display:block;background:#3b82f6;color:#fff;text-decoration:none;padding:15px;
border-radius:12px;font-size:16px;font-weight:600}
a.btn:active{background:#2f6fd8}
.tip{margin-top:18px;color:#6f7684;font-size:12px;line-height:1.7;text-align:left}
</style>
<div class="card">
  <div class="badge">安装包已就绪</div>
  <h1>文件管家 v$version</h1>
  <div class="meta">Android 安装包 · $size</div>
  <a class="btn" href="/apk">下载安装包</a>
  <div class="tip">
    1. 下载完成后点开文件安装；<br>
    2. 若提示「禁止安装未知来源应用」，到设置里允许浏览器安装即可；<br>
    3. 这个页面只在局域网内可访问，关掉分享后立即失效。
  </div>
</div>
</html>"""
        val body = html.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        output.write(head.toByteArray(Charsets.UTF_8))
        if (method != "HEAD") output.write(body)
        output.flush()
    }

    private fun sendApk(output: OutputStream, f: File, method: String) {
        val total = f.length()
        val head = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: application/vnd.android.package-archive\r\n" +
            "Content-Length: $total\r\n" +
            "Content-Disposition: attachment; filename=\"${f.name.replace("\"", "")}\"\r\n" +
            "Connection: close\r\n\r\n"
        output.write(head.toByteArray(Charsets.UTF_8))
        if (method != "HEAD") {
            FileInputStream(f).use { ins ->
                val buf = ByteArray(16384)
                var n = ins.read(buf)
                while (n > 0) {
                    output.write(buf, 0, n)
                    n = ins.read(buf)
                }
            }
        }
        output.flush()
    }

    private fun writeText(output: OutputStream, code: Int, msg: String) {
        val html = "<!doctype html><meta charset=utf-8><body style=\"background:#0f1115;" +
            "color:#eceff4;font:15px system-ui;padding:28px\"><h3>$code</h3><p>$msg</p></body>"
        val body = html.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        try {
            output.write(head.toByteArray(Charsets.UTF_8))
            output.write(body)
            output.flush()
        } catch (e: Exception) {
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == 13) continue
            if (c == 10) return sb.toString()
            sb.append(c.toChar())
            if (sb.length > 2048) return sb.toString()
        }
    }

    private fun humanSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.0f KB", kb)
        return String.format("%.1f MB", kb / 1024.0)
    }
}
