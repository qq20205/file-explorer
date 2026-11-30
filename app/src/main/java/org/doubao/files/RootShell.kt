package org.doubao.files

import java.io.BufferedReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.io.InputStreamReader
import java.io.File

/**
 * 拿到 root 之后的实际操作层：所有命令都走 su -c。
 *
 * 说明：/data、/system 这类目录普通 App 连 listFiles 都拿不到结果（SELinux + 权限），
 * 所以只能靠 shell 列表，再把 ls 输出解析成 FileItem。文件本身仍然不是「可读文件」，
 * 要打开就得先复制到 App 缓存目录再交给播放器/其他应用。
 */
object RootShell {

    @Volatile
    var granted = false

    data class Out(val exit: Int, val out: String, val err: String)

    /** 单引号转义，防止路径里的特殊字符被 shell 解释 */
    private fun q(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    fun exec(cmd: String, timeoutMs: Long = 30000): Out {
        var p: Process? = null
        return try {
            p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(false).start()
            var out = ""
            var err = ""
            val t = Thread {
                try {
                    BufferedReader(InputStreamReader(p!!.inputStream)).use { out = it.readText() }
                } catch (e: Exception) {
                }
            }
            t.isDaemon = true
            t.start()

            val deadline = System.currentTimeMillis() + timeoutMs
            var exit: Int? = null
            while (System.currentTimeMillis() < deadline) {
                try {
                    exit = p.exitValue()
                    break
                } catch (e: IllegalThreadStateException) {
                    Thread.sleep(40)
                }
            }
            if (exit == null) {
                try {
                    p.destroy()
                } catch (e: Exception) {
                }
                return Out(-1, out.trim(), "timeout")
            }
            try {
                err = p.errorStream?.let { BufferedReader(InputStreamReader(it)).use { b -> b.readText() } } ?: ""
            } catch (e: Exception) {
            }
            t.join(300)
            Out(exit, out, err.trim())
        } catch (e: Exception) {
            try {
                p?.destroy()
            } catch (e2: Exception) {
            }
            Out(-2, "", e.message ?: "exec failed")
        }
    }

    /** 列出目录；返回 null 表示 root 不可用或没有权限 */
    fun ls(path: String): List<FileItem>? {
        // 不用 --time-style：部分 ROM 的 toybox ls 不认这个参数，直接失败
        val o = exec("ls -la ${q(path)}")
        if (o.exit != 0) return null
        return parse(o.out, path)
    }

    // 权限 链接 属主 属组 大小 时间(日期+时刻 或 秒) 名称
    private val line = Regex("^([^\\s]+)\\s+([^\\s]+)\\s+([^\\s]+)\\s+([^\\s]+)\\s+([^\\s]+)\\s+(.*)$")
    private val epochRe = Regex("^(\\d{9,10})\\s+(.*)$")
    private val dateRe = Regex("^(\\d{4}-\\d{2}-\\d{2})\\s+(\\d{2}:\\d{2}(?::\\d{2})?)\\s+(.*)$")

    private fun parse(text: String, dirPath: String): List<FileItem> {
        val out = ArrayList<FileItem>()
        text.lineSequence().forEach { raw ->
            val s = raw.trimEnd()
            if (s.isEmpty() || s.startsWith("total")) return@forEach
            val m = line.find(s) ?: return@forEach

            val perms = m.groupValues[1]
            val size = m.groupValues[5].toLongOrNull() ?: 0L
            var rest = m.groupValues[6]

            var ts = 0L
            var name: String
            val ep = epochRe.find(rest)
            val dt = dateRe.find(rest)
            if (dt != null) {
                ts = try {
                    val fmt = SimpleDateFormat(
                        if (dt.groupValues[2].length == 5) "yyyy-MM-dd HH:mm" else "yyyy-MM-dd HH:mm:ss",
                        Locale.US
                    )
                    fmt.parse(dt.groupValues[1] + " " + dt.groupValues[2])?.time ?: 0L
                } catch (e: Exception) {
                    0L
                }
                name = dt.groupValues[3]
            } else if (ep != null) {
                ts = ep.groupValues[1].toLongOrNull()?.times(1000) ?: 0L
                name = ep.groupValues[2]
            } else {
                name = rest
            }

            val arrow = name.indexOf(" -> ")
            if (arrow > 0) name = name.substring(0, arrow)

            if (name == "." || name == ".." || name.isEmpty()) return@forEach
            if (perms.isEmpty()) return@forEach

            val isDir = perms.startsWith("d")
            val fullPath = if (name.startsWith("/")) name else dirPath.trimEnd('/') + "/" + name
            out.add(
                FileItem(
                    name = if (name.startsWith("/")) name.substringAfterLast('/').ifEmpty { name } else name,
                    file = File(fullPath),
                    isDir = isDir,
                    size = if (isDir) 0L else size,
                    lastModified = ts,
                    childCount = 0
                )
            )
        }
        return out
    }

    fun delete(path: String): Boolean = exec("rm -rf ${q(path)}").exit == 0

    fun mkdir(path: String): Boolean = exec("mkdir -p ${q(path)}").exit == 0

    fun rename(from: String, to: String): Boolean = exec("mv ${q(from)} ${q(to)}").exit == 0

    fun copyTo(src: String, dst: String): Boolean = exec("cp -a ${q(src)} ${q(dst)}").exit == 0

    /** 把 root 专属文件复制到可读目录，返回目标文件 */
    fun stage(src: String, cacheDir: File, name: String): File? {
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val safe = Fs.unique(cacheDir, name)
        val o = exec("cp ${q(src)} ${q(safe.absolutePath)} && chmod 644 ${q(safe.absolutePath)}", 60000)
        return if (o.exit == 0 && safe.exists()) safe else null
    }

    /** root 下按文件名搜索：find 拿路径，再一次 ls -lad 批量取属性（避免每个文件起一次 su） */
    fun search(rootPath: String, keyword: String, limit: Int): List<FileItem>? {
        val k = keyword.replace("'", "")
        val o = exec("find ${q(rootPath)} -iname ${q("*$k*")} 2>/dev/null | head -n $limit", 60000)
        if (o.out.isBlank()) return if (o.exit == 0) emptyList() else null

        val paths = o.out.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (paths.isEmpty()) return emptyList()

        val cmd = "ls -lad " + paths.joinToString(" ") { q(it) } + " 2>/dev/null"
        val o2 = exec(cmd, 60000)
        return parse(o2.out, "")
    }
}
