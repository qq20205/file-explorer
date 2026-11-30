package org.doubao.files

import android.content.Context
import android.provider.MediaStore
import java.io.File
import java.util.Locale

/**
 * 媒体索引：优先查 MediaStore（快、按时间倒序、包含相机/下载/各应用写入的媒体），
 * 查不到（权限或索引未更新）再回退到全盘按扩展名扫描。
 *
 * 之前「图片/视频/音乐只有几个」就是因为只打开了 Pictures/Movies/Music 三个目录，
 * 而 Android 的媒体实际散落在 DCIM、Download、微信/QQ/浏览器目录、以及各 App 的私有媒体目录里。
 */
object MediaIndex {

    const val IMAGE = "image"
    const val VIDEO = "video"
    const val AUDIO = "audio"

    private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "svg", "dng", "tif", "tiff")
    private val videoExt = setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp", "ts", "m4v", "mpg", "mpeg", "rmvb")
    private val audioExt = setOf("mp3", "wav", "flac", "aac", "ogg", "m4a", "wma", "amr", "opus", "ape", "mid", "midi")

    fun exts(kind: String): Set<String> = when (kind) {
        IMAGE -> imageExt
        VIDEO -> videoExt
        else -> audioExt
    }

    fun match(kind: String, name: String): Boolean = Fs.ext(name) in exts(kind)

    fun label(kind: String): String = when (kind) {
        IMAGE -> "图片"
        VIDEO -> "视频"
        else -> "音频"
    }

    private fun uriOf(kind: String) = when (kind) {
        IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    }

    /** MediaStore 查询，失败返回空表 */
    fun query(ctx: Context, kind: String, limit: Int): List<FileItem> {
        val out = ArrayList<FileItem>()
        val proj = arrayOf(
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED
        )
        try {
            ctx.contentResolver.query(
                uriOf(kind), proj, null, null,
                MediaStore.MediaColumns.DATE_MODIFIED + " DESC"
            )?.use { c ->
                val iData = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                val iName = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val iSize = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val iDate = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                while (c.moveToNext() && out.size < limit) {
                    val path = if (iData >= 0) c.getString(iData) else null
                    if (path.isNullOrEmpty()) continue
                    val f = File(path)
                    if (!f.exists()) continue
                    val name = (if (iName >= 0) c.getString(iName) else null)?.takeIf { it.isNotBlank() }
                        ?: f.name
                    val size = if (iSize >= 0) c.getLong(iSize) else f.length()
                    val date = if (iDate >= 0) c.getLong(iDate) * 1000 else f.lastModified()
                    out.add(FileItem(name, f, false, size, date, 0))
                }
            }
        } catch (e: Exception) {
            // 权限缺失/Provider 异常：交给 scan 兜底
        }
        return out
    }

    /** 全盘扫描兜底（后台线程调用），跳过隐藏目录与 Android/data 等不可读区 */
    fun scan(ctx: Context, kind: String, limit: Int, isCancelled: () -> Boolean = { false }): List<FileItem> {
        val wanted = exts(kind)
        val out = ArrayList<FileItem>()
        val roots = ArrayList<File>()
        roots.add(Fs.EXTERNAL_ROOT)
        try {
            ctx.getExternalFilesDirs(null)?.forEach { d ->
                var p: File? = d
                // 只取外部存储根，不取自己的应用目录
                while (p != null && p.name.isNotEmpty() && p.parentFile != null &&
                    p.absolutePath.contains("Android/data")
                ) {
                    p = p.parentFile
                }
                p?.let { if (it.exists()) roots.add(it) }
            }
        } catch (e: Exception) {
        }

        val stack = ArrayDeque<File>()
        roots.distinctBy { Fs.canonical(it) }.forEach { stack.add(it) }

        while (stack.isNotEmpty() && out.size < limit) {
            if (isCancelled()) break
            val d = stack.removeFirst()
            val children = d.listFiles() ?: continue
            for (c in children) {
                if (c.isDirectory) {
                    val n = c.name
                    if (n.startsWith(".")) continue
                    // 这些目录要么是系统垃圾，要么无权读
                    if (d.absolutePath == Fs.canonical(Fs.EXTERNAL_ROOT) &&
                        (n == "Android" || n == "LOST.DIR" || n == "data")
                    ) continue
                    stack.add(c)
                } else if (Fs.ext(c.name) in wanted) {
                    out.add(Fs.item(c))
                    if (out.size >= limit) break
                }
            }
        }
        return out
    }

    fun load(ctx: Context, kind: String, limit: Int): List<FileItem> {
        val fromStore = query(ctx, kind, limit)
        if (fromStore.isNotEmpty()) return fromStore
        return scan(ctx, kind, limit)
    }

    fun summary(items: List<FileItem>): String {
        val total = items.sumOf { it.size }
        return "${items.size} 项 · ${Fs.humanSize(total)}"
    }
}
