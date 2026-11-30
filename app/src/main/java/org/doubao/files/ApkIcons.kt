package org.doubao.files

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors

/**
 * APK 图标/名称提取：
 * - getPackageArchiveInfo 读取包内 ApplicationInfo
 * - 必须先把 sourceDir / publicSourceDir 指到 apk 路径，否则 loadIcon 拿不到资源
 * - 结果按「路径 + 修改时间」缓存，滚动不回读磁盘
 */
object ApkIcons {

    data class Entry(val icon: Drawable?, val label: String?)

    private val cache = HashMap<String, Entry>()
    private val loading = HashSet<String>()
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    private fun key(f: File) = f.absolutePath + "@" + f.lastModified()

    fun cached(f: File): Entry? = synchronized(cache) { cache[key(f)] }

    fun load(ctx: Context, f: File, done: (Entry) -> Unit) {
        val k = key(f)
        synchronized(cache) {
            cache[k]?.let { return }
            if (!loading.add(k)) return
        }
        val app = ctx.applicationContext
        pool.execute {
            val e = parse(app, f)
            synchronized(cache) {
                cache[k] = e
                loading.remove(k)
            }
            main.post { done(e) }
        }
    }

    private fun parse(ctx: Context, f: File): Entry {
        val pm = ctx.packageManager
        return try {
            val info = pm.getPackageArchiveInfo(
                f.absolutePath,
                PackageManager.GET_ACTIVITIES or PackageManager.GET_META_DATA
            ) ?: return Entry(null, null)

            val ai = info.applicationInfo ?: return Entry(null, null)
            // 关键：不指定 sourceDir，loadIcon/loadLabel 都会退化到系统默认图标
            ai.sourceDir = f.absolutePath
            ai.publicSourceDir = f.absolutePath

            val icon = try {
                ai.loadIcon(pm)
            } catch (e: Throwable) {
                null
            }
            val label = try {
                ai.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() }
            } catch (e: Throwable) {
                null
            }
            Entry(icon, label)
        } catch (e: Throwable) {
            Entry(null, null)
        }
    }
}
