package org.doubao.files

import android.content.Context
import android.webkit.MimeTypeMap
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FileItem(
    val name: String,
    val file: File,
    val isDir: Boolean,
    val size: Long,
    val lastModified: Long,
    val childCount: Int
)

object SortKey {
    const val NAME = 0
    const val SIZE = 1
    const val DATE = 2
    const val TYPE = 3
}

object Fs {

    val EXTERNAL_ROOT: File
        get() = android.os.Environment.getExternalStorageDirectory()

    data class Volume(val label: String, val root: File, val removable: Boolean)

    /** 所有可访问的存储卷：内部存储 + 可移动 SD 卡（多卷） */
    fun volumes(ctx: Context): List<Volume> {
        val out = ArrayList<Volume>()
        val primary = EXTERNAL_ROOT
        out.add(Volume("内部存储", primary, false))
        val seen = HashSet<String>()
        seen.add(canonical(primary))
        try {
            ctx.getExternalFilesDirs(null).forEach { dir ->
                if (dir == null) return@forEach
                var p = dir.absolutePath
                val idx = p.indexOf("/Android/")
                if (idx > 0) p = p.substring(0, idx)
                val f = File(p)
                if (!f.exists()) return@forEach
                val c = canonical(f)
                if (c in seen) return@forEach
                // 内部存储的分区（emulated/1、emulated/2）不算独立卷
                if (p.startsWith("/storage/emulated/") && !p.startsWith("/storage/emulated/0")) return@forEach
                seen.add(c)
                out.add(Volume("SD 卡", f, true))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun volumeRootLabel(root: File): String {
        val p = canonical(root)
        if (p == canonical(EXTERNAL_ROOT)) return "内部存储"
        return "SD 卡"
    }

    fun humanSize(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / 1024.0 / 1024 / 1024)
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024)
        bytes >= 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    fun date(ms: Long): String =
        if (ms <= 0) "-" else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))

    fun ext(name: String): String {
        val i = name.lastIndexOf('.')
        return if (i in 0 until name.length - 1) name.substring(i + 1).lowercase(Locale.US) else ""
    }

    fun mime(name: String): String {
        val e = ext(name)
        if (e.isEmpty()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(e) ?: "application/octet-stream"
    }

    /** 返回 (emoji, 背景色) */
    fun icon(name: String, isDir: Boolean): Pair<String, String> {
        if (isDir) return "📁" to "#3A4A66"
        return when (ext(name)) {
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "svg" -> "🖼" to "#5B4B66"
            "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp" -> "🎬" to "#4B5B66"
            "mp3", "wav", "flac", "aac", "ogg", "m4a", "wma" -> "🎵" to "#66514B"
            "pdf" -> "📕" to "#663A46"
            "doc", "docx", "txt", "md", "rtf" -> "📄" to "#3A5566"
            "xls", "xlsx", "csv" -> "📊" to "#3A6650"
            "ppt", "pptx" -> "📽" to "#66463A"
            "zip", "rar", "7z", "tar", "gz", "bz2" -> "🗜" to "#4A4A66"
            "apk", "xapk" -> "📱" to "#3A6646"
            "html", "htm", "xml", "json", "js", "css" -> "🌐" to "#3A5A66"
            "java", "kt", "py", "c", "cpp", "go", "rs", "sh" -> "⌨" to "#464A66"
            else -> "📄" to "#333B49"
        }
    }

    fun item(f: File): FileItem {
        val isDir = f.isDirectory
        return FileItem(
            name = f.name,
            file = f,
            isDir = isDir,
            size = if (isDir) 0L else f.length(),
            lastModified = f.lastModified(),
            childCount = if (isDir) (f.list()?.size ?: 0) else 0
        )
    }

    /** 统一排序器：目录列表、搜索结果、按扩展名筛选都用它，保证「排序」在哪都生效 */
    fun sorter(sortKey: Int, asc: Boolean): Comparator<FileItem> {
        val cmp = Comparator<FileItem> { a, b ->
            val r = when (sortKey) {
                SortKey.SIZE -> a.size.compareTo(b.size)
                SortKey.DATE -> a.lastModified.compareTo(b.lastModified)
                SortKey.TYPE -> {
                    val ea = if (a.isDir) "" else ext(a.name)
                    val eb = if (b.isDir) "" else ext(b.name)
                    ea.compareTo(eb)
                }
                SortKey.NAME -> a.name.compareTo(b.name, ignoreCase = true)
                else -> a.name.compareTo(b.name, ignoreCase = true)
            }
            if (r != 0) r else a.name.compareTo(b.name, ignoreCase = true)
        }
        return if (asc) cmp else cmp.reversed()
    }

    fun applySort(items: List<FileItem>, sortKey: Int, asc: Boolean): List<FileItem> {
        val sorted = items.sortedWith(sorter(sortKey, asc))
        // 目录始终排前面，组内保持所选排序
        return sorted.filter { it.isDir } + sorted.filter { !it.isDir }
    }

    fun list(dir: File, showHidden: Boolean, sortKey: Int, asc: Boolean): List<FileItem> {
        val files = dir.listFiles() ?: return emptyList()
        val items = files
            .filter { showHidden || !it.name.startsWith(".") }
            .map { item(it) }
        return applySort(items, sortKey, asc)
    }

    /**
     * 按扩展名全盘查找（「安装包」「压缩包」分类用）。
     * 精确比对扩展名，不会把 xxx.apk.bak 当作安装包。
     */
    fun findByExt(
        root: File,
        exts: List<String>,
        limit: Int,
        isCancelled: () -> Boolean = { false }
    ): List<File> {
        val out = ArrayList<File>()
        val wanted = exts.map { it.lowercase(Locale.US) }.toSet()
        val stack = ArrayDeque<File>()
        stack.add(root)
        while (stack.isNotEmpty() && out.size < limit) {
            if (isCancelled()) break
            val d = stack.removeFirst()
            val children = d.listFiles() ?: continue
            for (c in children) {
                if (!c.isDirectory && ext(c.name) in wanted) {
                    out.add(c)
                    if (out.size >= limit) break
                }
                if (c.isDirectory && !c.name.startsWith(".")) stack.add(c)
            }
        }
        return out
    }

    fun sizeOf(f: File, isCancelled: () -> Boolean = { false }): Long {
        if (f.isFile) return f.length()
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.add(f)
        while (stack.isNotEmpty()) {
            if (isCancelled()) break
            val d = stack.removeFirst()
            val children = d.listFiles() ?: continue
            for (c in children) {
                if (c.isDirectory) stack.add(c) else total += c.length()
            }
        }
        return total
    }

    fun unique(dir: File, name: String): File {
        var target = File(dir, name)
        if (!target.exists()) return target
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (target.exists()) {
            target = File(dir, "$base ($i)$ext")
            i++
        }
        return target
    }

    fun deleteRecursive(f: File): Boolean {
        if (!f.exists()) return false
        if (f.isDirectory) {
            f.listFiles()?.forEach { deleteRecursive(it) }
        }
        return try {
            f.delete()
        } catch (e: Exception) {
            false
        }
    }

    /** 把 src 复制到 destDir，返回实际写入目标（失败返回 null） */
    fun copyInto(src: File, destDir: File, onProgress: (Int) -> Unit = {}): File? {
        if (!destDir.isDirectory) return null
        val target = unique(destDir, src.name)
        val ok = if (src.isDirectory) copyDir(src, target, onProgress) else copyFile(src, target)
        return if (ok) target else null
    }

    private fun copyFile(src: File, dst: File): Boolean {
        return try {
            src.inputStream().use { ins ->
                dst.outputStream().use { out -> ins.copyTo(out, 8192) }
            }
            dst.setLastModified(src.lastModified())
            true
        } catch (e: Exception) {
            dst.delete()
            false
        }
    }

    private fun copyDir(src: File, dst: File, onProgress: (Int) -> Unit): Boolean {
        if (!dst.exists() && !dst.mkdirs()) return false
        var count = 0
        val children = src.listFiles() ?: return true
        for (c in children) {
            val ok = if (c.isDirectory) copyDir(c, File(dst, c.name), onProgress) else copyFile(c, File(dst, c.name))
            if (!ok) return false
            count++
            onProgress(count)
        }
        return true
    }

    /** 递归搜索文件名，返回匹配项 */
    fun search(
        root: File,
        keyword: String,
        limit: Int,
        onFound: (Int) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): List<File> {
        val out = ArrayList<File>()
        val kw = keyword.lowercase(Locale.US)
        val stack = ArrayDeque<File>()
        stack.add(root)
        var scanned = 0
        while (stack.isNotEmpty() && out.size < limit) {
            if (isCancelled()) break
            val d = stack.removeFirst()
            val children = d.listFiles() ?: continue
            for (c in children) {
                scanned++
                if (scanned % 200 == 0) onFound(scanned)
                if (c.name.lowercase(Locale.US).contains(kw)) {
                    out.add(c)
                    if (out.size >= limit) break
                }
                if (c.isDirectory && !c.name.startsWith(".")) stack.add(c)
            }
        }
        return out
    }

    fun canonical(f: File): String = try {
        f.canonicalPath
    } catch (e: Exception) {
        f.absolutePath
    }

    fun isInside(parent: File, child: File): Boolean {
        val p = canonical(parent)
        val c = canonical(child)
        return c == p || c.startsWith(p + File.separator)
    }
}
