package org.doubao.files

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * 极简本地文件 Provider（替代 androidx FileProvider，保持零依赖）。
 *
 * URI 形式：content://<applicationId>.local/ext/<相对路径>
 * 只允许访问外部存储根目录之下的文件，防止被第三方应用构造路径越界读取。
 */
class LocalFilesProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String {
        val name = uri.lastPathSegment ?: return "application/octet-stream"
        return Fs.mime(name)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val segs = uri.pathSegments
        if (segs.size < 2) throw FileNotFoundException("路径不合法：$uri")
        val kind = segs[0]
        val rel = segs.drop(1).joinToString("/")

        val target = when (kind) {
            "ext" -> File(Environment.getExternalStorageDirectory(), rel)
            "abs" -> File("/" + rel)
            else -> throw FileNotFoundException("未知路径类型：$kind")
        }

        // 只允许外部存储 / 应用自己的 cache、files 目录，避免被第三方构造越界路径
        val allowed = ArrayList<File>()
        allowed.add(Environment.getExternalStorageDirectory())
        context?.let { c ->
            Fs.volumes(c).forEach { v -> allowed.add(v.root) }
        }
        context?.let { c ->
            allowed.add(c.cacheDir)
            allowed.add(c.filesDir)
            c.getExternalFilesDir(null)?.let { allowed.add(it) }
            allowed.add(c.codeCacheDir)
        }
        if (!allowed.any { Fs.isInside(it, target) }) throw FileNotFoundException("路径不在允许范围：${target.absolutePath}")
        if (!target.exists()) throw FileNotFoundException("文件不存在：${target.absolutePath}")

        val flags = when (mode) {
            "w", "wt" -> ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE
            "wa" -> ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_APPEND
            "rw", "rwt" -> ParcelFileDescriptor.MODE_READ_WRITE
            else -> ParcelFileDescriptor.MODE_READ_ONLY
        }
        return ParcelFileDescriptor.open(target, flags)
    }

    companion object {
        const val AUTHORITY = "org.doubao.files.local"

        fun uriFor(f: File): Uri {
            val root = Fs.canonical(Environment.getExternalStorageDirectory())
            val target = Fs.canonical(f)
            val builder = Uri.Builder().scheme("content").authority(AUTHORITY)
            return if (target.startsWith(root)) {
                val rel = target.substring(root.length).trimStart(File.separatorChar)
                builder.appendPath("ext").appendPath(rel).build()
            } else {
                // cache / files 等应用私有位置：用绝对路径，provider 内部再做白名单校验
                builder.appendPath("abs").appendPath(target.trimStart(File.separatorChar)).build()
            }
        }
    }
}
