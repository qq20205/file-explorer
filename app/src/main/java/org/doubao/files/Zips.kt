package org.doubao.files

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object Zips {

    /**
     * 压缩：把 sources 里的文件/目录（保持相对名）打进 out。
     * 返回写入的条目数，失败返回 -1。
     */
    fun compress(
        sources: List<File>,
        out: File,
        onProgress: (String) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): Int {
        var count = 0
        try {
            ZipOutputStream(FileOutputStream(out)).use { zos ->
                fun addFile(f: File, entryName: String) {
                    if (isCancelled()) return
                    onProgress(entryName)
                    zos.putNextEntry(ZipEntry(entryName))
                    if (f.isFile) {
                        FileInputStream(f).use { it.copyTo(zos, 8192) }
                    }
                    zos.closeEntry()
                    count++
                }

                fun walk(f: File, base: String) {
                    if (isCancelled()) return
                    if (f.isDirectory) {
                        val name = if (base.isEmpty()) f.name else "$base/${f.name}"
                        zos.putNextEntry(ZipEntry("$name/"))
                        zos.closeEntry()
                        f.listFiles()?.forEach { walk(it, name) }
                    } else {
                        addFile(f, if (base.isEmpty()) f.name else "$base/${f.name}")
                    }
                }

                sources.forEach { walk(it, "") }
            }
            return count
        } catch (e: Exception) {
            try {
                out.delete()
            } catch (ignored: Exception) {
            }
            return -1
        }
    }

    /** 解压到 outDir，做了 ZipSlip 防护。返回条目数，失败返回 -1 */
    fun extract(
        zip: File,
        outDir: File,
        onProgress: (String) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): Int {
        var count = 0
        val targetRoot = Fs.canonical(outDir)
        try {
            if (!outDir.exists()) outDir.mkdirs()
            ZipInputStream(BufferedInputStream(FileInputStream(zip))).use { zis ->
                while (true) {
                    if (isCancelled()) break
                    val entry = zis.nextEntry ?: break
                    val name = entry.name
                    onProgress(name)
                    val target = File(outDir, name)
                    // 防目录穿越
                    if (!Fs.canonical(target).startsWith(targetRoot + File.separator) &&
                        Fs.canonical(target) != targetRoot
                    ) {
                        zis.closeEntry()
                        continue
                    }
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { fos ->
                            zis.copyTo(fos, 8192)
                        }
                    }
                    zis.closeEntry()
                    count++
                }
            }
            return count
        } catch (e: Exception) {
            return -1
        }
    }
}
