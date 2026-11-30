package org.doubao.files

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.Locale

/**
 * 「用哪个应用打开」：自己查 queryIntentActivities 把候选列出来，用户选，
 * 不再直接交给系统默认，避免 apk 被塞给某个默认安装器或其他文件管理器。
 */
object AppPicker {

    data class Handler(
        val label: String,
        val pkg: String?,          // null 表示「交给系统默认」
        val cls: String? = null,
        val icon: Drawable? = null
    )

    private const val PREFS = "open_with"

    /** 内置播放器的特殊包名 */
    const val BUILTIN = ":builtin"

    /** 内置图片查看器的特殊包名 */
    const val VIEWER = ":viewer"

    fun isImage(name: String): Boolean = Fs.mime(name).startsWith("image/")

    fun isMedia(name: String): Boolean {
        val m = Fs.mime(name)
        return m.startsWith("audio/") || m.startsWith("video/")
    }

    fun mimeOf(f: File): String =
        if (Fs.ext(f.name) == "apk") "application/vnd.android.package-archive" else Fs.mime(f.name)

    fun baseIntent(ctx: Context, f: File): Intent {
        val uri = LocalFilesProvider.uriFor(f)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mimeOf(f))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** 系统默认项 + 所有能处理的应用 */
    fun handlers(ctx: Context, f: File): List<Handler> {
        val out = ArrayList<Handler>()
        // 音视频第一项给「本 App 自带播放器」，图片第一项给内置查看器
        if (isMedia(f.name)) out.add(Handler("文件管家内置播放器", BUILTIN, null, null))
        else if (isImage(f.name)) out.add(Handler("文件管家内置看图", VIEWER, null, null))
        out.add(Handler("交给系统默认处理", null))

        val pm = ctx.packageManager
        val base = baseIntent(ctx, f)
        val list = try {
            pm.queryIntentActivities(base, 0)
        } catch (e: Exception) {
            emptyList()
        }

        val seen = HashSet<String>()
        list.forEach { ri ->
            val ai = ri.activityInfo ?: return@forEach
            val key = ai.packageName + "/" + ai.name
            if (!seen.add(key)) return@forEach
            val label = try {
                ri.loadLabel(pm)?.toString()?.trim()
            } catch (e: Exception) {
                null
            }
            val icon = try {
                ri.loadIcon(pm)
            } catch (e: Exception) {
                null
            }
            out.add(
                Handler(
                    label = label?.takeIf { it.isNotEmpty() } ?: ai.packageName,
                    pkg = ai.packageName,
                    cls = ai.name,
                    icon = icon
                )
            )
        }
        return out
    }

    fun open(
        ctx: Context,
        h: Handler,
        f: File,
        playlist: List<File>? = null,
        index: Int = 0
    ) {
        if (h.pkg == BUILTIN) {
            ctx.startActivity(
                PlayerActivity.intentFor(ctx, f, playlist, index).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        if (h.pkg == VIEWER) {
            ctx.startActivity(
                ImageViewerActivity.intentFor(ctx, f, playlist, index).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        val base = baseIntent(ctx, f)
        val intent = Intent(base)
        if (h.pkg != null) {
            if (h.cls != null) {
                intent.setClassName(h.pkg, h.cls)
            } else {
                // 只限定包名，让系统在该包内自己挑 Activity
                intent.setPackage(h.pkg)
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            ctx.startActivity(intent)
        } catch (e: Exception) {
            // 记忆的应用被卸载/禁用时回落到系统默认
            try {
                ctx.startActivity(
                    Intent(base).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e2: Exception) {
                android.widget.Toast.makeText(ctx, "没有可用的应用打开该文件", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ---------- 记忆 ----------

    fun remember(ctx: Context, ext: String, h: Handler) {
        if (ext.isEmpty() || h.pkg == null) return
        if (h.pkg == BUILTIN || h.pkg == VIEWER) {
            // 内置播放器/看图本身就是本 App，不写记忆
            return
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(ext, h.pkg + "/" + (h.cls ?: ""))
            .apply()
    }

    fun forget(ctx: Context, ext: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(ext).apply()
    }

    fun forgetAll(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun rememberedExts(ctx: Context): Map<String, String> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
            .mapValues { it.value as? String ?: "" }
            .filterValues { it.contains("/") }

    /** 返回仍然有效的记忆项；应用已卸载就清掉 */
    fun remembered(ctx: Context, ext: String, label: String = ""): Handler? {
        if (ext.isEmpty()) return null
        val v = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ext, null) ?: return null
        if (v == BUILTIN) return Handler("文件管家内置播放器", BUILTIN, null, null)
        if (v == VIEWER) return Handler("文件管家内置看图", VIEWER, null, null)
        val parts = v.split("/")
        if (parts.size != 2) return null
        val pkg = parts[0]
        val cls = parts[1]
        val pm = ctx.packageManager
        val ok = try {
            if (cls.isEmpty()) {
                pm.getPackageInfo(pkg, 0); true
            } else {
                pm.getActivityInfo(android.content.ComponentName(pkg, cls), 0); true
            }
        } catch (e: Exception) {
            false
        }
        if (!ok) {
            forget(ctx, ext)
            return null
        }
        return Handler(label.ifEmpty { pkg }, pkg, cls.ifEmpty { null })
    }

    // ---------- 选择弹窗 ----------

    fun showChooser(
        act: Activity,
        f: File,
        handlers: List<Handler>,
        onPick: (Handler, Boolean) -> Unit
    ) {
        val ctx: Context = act
        val ext = Fs.ext(f.name).uppercase(Locale.US)

        val body = LinearLayout(ctx)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(Ui.dp(ctx, 4f), Ui.dp(ctx, 4f), Ui.dp(ctx, 4f), Ui.dp(ctx, 6f))

        val scroll = ScrollView(ctx)
        scroll.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 320f)
        )
        val list = LinearLayout(ctx)
        list.orientation = LinearLayout.VERTICAL
        scroll.addView(list)
        body.addView(scroll)

        var dlg: AlertDialog? = null
        var remember = false

        handlers.forEachIndexed { index, h ->
            val row = LinearLayout(ctx)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(Ui.dp(ctx, 14f), Ui.dp(ctx, 9f), Ui.dp(ctx, 14f), Ui.dp(ctx, 9f))
            row.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )

            val iv = ImageView(ctx)
            val lp = LinearLayout.LayoutParams(Ui.dp(ctx, 34f), Ui.dp(ctx, 34f))
            lp.rightMargin = Ui.dp(ctx, 12f)
            iv.layoutParams = lp
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            if (h.icon != null) {
                iv.setImageDrawable(h.icon)
            } else {
                iv.setImageDrawable(Ui.rounded("#3A6646", 8f, ctx))
            }
            row.addView(iv)

            val box = LinearLayout(ctx)
            box.orientation = LinearLayout.VERTICAL
            box.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

            val name = TextView(ctx)
            name.text = if (h.pkg == null) "系统默认" else h.label
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            name.setTextColor(Color.parseColor(if (h.pkg == null) Ui.MUTED else Ui.TEXT))
            name.maxLines = 1
            box.addView(name)

            val sub = TextView(ctx)
            sub.text = when {
                h.pkg == null -> "让 Android 自己决定，本 App 不做记忆"
                h.pkg == BUILTIN -> "本 App 自带播放器，不跳出应用"
                h.pkg == VIEWER -> "本 App 自带看图，不跳出应用"
                else -> h.pkg ?: ""
            }
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            sub.setTextColor(Color.parseColor(Ui.MUTED))
            sub.maxLines = 1
            box.addView(sub)

            row.addView(box)

            row.setOnClickListener {
                if (remember && index > 0) onPick(h, true) else onPick(h, false)
                dlg?.dismiss()
            }

            list.addView(row)
            if (index != handlers.size - 1) list.addView(Ui.divider(ctx))
        }

        if (handlers.size <= 1) {
            val empty = Ui.muted(ctx, "没有查到能打开 .${Fs.ext(f.name)} 的应用（可能未安装对应软件，或系统限制了可见性）。", 12f)
            empty.setPadding(Ui.dp(ctx, 14f), Ui.dp(ctx, 10f), Ui.dp(ctx, 14f), Ui.dp(ctx, 10f))
            list.addView(empty)
        }

        if (ext.isNotEmpty()) {
            body.addView(Ui.divider(ctx))
            val toggle = TextView(ctx)
            toggle.text = "☐ 记住：.${Fs.ext(f.name)} 以后都用我选的这个"
            toggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            toggle.setTextColor(Color.parseColor(Ui.ACCENT))
            toggle.setPadding(Ui.dp(ctx, 14f), Ui.dp(ctx, 10f), Ui.dp(ctx, 14f), Ui.dp(ctx, 10f))
            toggle.setOnClickListener {
                remember = !remember
                toggle.text = (if (remember) "☑ 记住：." else "☐ 记住：.") + Fs.ext(f.name) + " 以后都用我选的这个"
            }
            body.addView(toggle)
        }

        dlg = AlertDialog.Builder(act)
            .setTitle("打开方式 · ${f.name}")
            .setView(body)
            .setNegativeButton("取消", null)
            .create()
        dlg!!.show()
    }
}
