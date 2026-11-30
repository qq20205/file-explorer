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
        val rel = uri.pathSegments.drop(1).joinToString("/")
        val root = Environment.getExternalStorageDirectory()
        val target = File(root, rel)
        if (!Fs.isInside(root, target)) throw FileNotFoundException("路径不合法：$rel")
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
            val root = Environment.getExternalStorageDirectory()
            val canonicalRoot = Fs.canonical(root)
            val canonicalFile = Fs.canonical(f)
            val rel = if (canonicalFile.startsWith(canonicalRoot)) {
                canonicalFile.substring(canonicalRoot.length).trimStart(File.separatorChar)
            } else {
                f.absolutePath.trimStart(File.separatorChar)
            }
            return Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath("ext")
                .appendPath(rel)
                .build()
        }
    }
}
