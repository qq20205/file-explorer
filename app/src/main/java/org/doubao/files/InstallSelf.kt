package org.doubao.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File

/**
 * 把「本应用自己的安装包」拿出来，方便装到没装过它的手机上。
 *
 * 三条路：局域网下载（对方浏览器直接下）、系统分享（微信/蓝牙/互传）、存到 Download 目录。
 */
object InstallSelf {

    fun versionName(ctx: Context): String {
        return try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    /** 把本机正在运行的这份 APK 复制到 files/installer/ 下，返回文件 */
    fun apkFile(ctx: Context): File {
        val srcPath = ctx.applicationInfo.sourceDir ?: throw IllegalStateException("取不到本机安装包路径")
        val src = File(srcPath)
        if (!src.exists()) throw IllegalStateException("安装包不存在：$srcPath")

        val dir = File(ctx.filesDir, "installer")
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("无法创建目录：$dir")

        val name = "文件管家-v" + versionName(ctx).ifEmpty { "unknown" } + ".apk"
        val dst = File(dir, name)

        // 已经复制过同一份就不再重复拷贝
        if (dst.exists() && dst.length() == src.length() && dst.lastModified() >= src.lastModified()) return dst

        try {
            src.inputStream().use { ins ->
                dst.outputStream().use { out -> ins.copyTo(out, 8192) }
            }
            dst.setLastModified(src.lastModified())
        } catch (e: Exception) {
            throw IllegalStateException("复制安装包失败：" + (e.message ?: ""))
        }
        return dst
    }

    /** 系统分享（微信 / QQ / 蓝牙 / 手机互传都在这） */
    fun share(ctx: Context, apk: File): Boolean {
        val uri: Uri = LocalFilesProvider.uriFor(apk)
        val intent = Intent(Intent.ACTION_SEND)
            .setType("application/vnd.android.package-archive")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            ctx.startActivity(Intent.createChooser(intent, "把安装包发到另一台手机"))
            true
        } catch (e: Exception) {
            false
        }
    }

    /** 复制一份到 /sdcard/Download，对方随便用什么传都行 */
    fun saveToDownload(ctx: Context, apk: File): File? {
        return try {
            val dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            if (!dir.exists()) dir.mkdirs()
            val dst = Fs.unique(dir, apk.name)
            apk.inputStream().use { ins ->
                dst.outputStream().use { out -> ins.copyTo(out, 8192) }
            }
            dst
        } catch (e: Exception) {
            null
        }
    }
}
