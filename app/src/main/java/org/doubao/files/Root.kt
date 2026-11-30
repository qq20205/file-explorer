package org.doubao.files

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * 尝试获取 root。只做「探测 + 报告」，不做任何越权写操作：
 * 1) 执行 su -c id，判断输出里的 uid=0
 * 2) su 不存在时用 which su 区分「没有 root 管理程序」和「用户拒绝授权」
 */
object Root {

    data class Result(
        val granted: Boolean,
        val brand: String,
        val message: String,
        val raw: String
    )

    /** Shizuku 装没装：它有 shell(uid 2000) 权限，但不是 root */
    private fun hasShizuku(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
        true
    } catch (e: Exception) {
        false
    }

    fun request(ctx: Context): Result {
        val which = exec(arrayOf("which", "su"), 4000)
        val hasSu = which.exit == 0 && which.out.isNotBlank()

        // 真正申请：部分 ROM 会在这里弹授权框，所以给了 20 秒
        val r = exec(arrayOf("su", "-c", "id"), 20000)
        val combined = (r.out + "\n" + r.err).trim()

        if (combined.contains("uid=0")) {
            val ver = exec(arrayOf("su", "-v"), 5000).out.trim()
            val isu = exec(arrayOf("su", "-V"), 5000).out.trim()
            val brand = when {
                ver.isNotEmpty() -> ver
                isu.isNotEmpty() -> isu
                else -> "su 可用"
            }
            return Result(true, brand, "已获得 root（uid=0）", combined)
        }

        if (!hasSu) {
            val shizuku = hasShizuku(ctx)
            if (shizuku) {
                return Result(
                    false, "Shizuku（非 root）",
                    "检测到 Shizuku。Shizuku 提供的是 shell（uid 2000）权限，不是 root，所以 su 不存在、root 一定申请不到 —— 这不是本 App 的问题。\n\n" +
                        "想让 App 借用 Shizuku 执行命令（浏览 /data、静默装 APK 之类），需要接入 Shizuku API 并在 Shizuku 里授权，「文件管家」还没接入，可作为下一版功能。",
                    combined.ifBlank { "which su：未找到；已检测到 moe.shizuku.privileged.api" }
                )
            }
            return Result(
                false, "无 su",
                "这台机器没有 su / Magisk 之类的 root 管理程序，无法申请 root。",
                combined.ifBlank { "which su：未找到" }
            )
        }

        val shizuku = hasShizuku(ctx)
        val shizukuHint = if (shizuku) {
            "\n\n另外检测到 Shizuku：它只给 shell 权限，不能提供 root。若你的 su 来自 Shizuku 的模块，也需要在 Shizuku 里单独授权。"
        } else ""

        val hint = when {
            combined.contains("denied", true) || combined.contains("permission", true) ->
                "有 su 程序，但被拒绝或未授权。到 Magisk / SuperSU 的「超级用户」列表里给「文件管家」授权后重试。" + shizukuHint
            combined.isBlank() || r.exit < 0 ->
                "su 调用超时或无输出：多半是授权弹窗没点确认，或该 su 版本对非交互调用静默失败。"
            else -> "su 存在，但没有返回 root 身份。" + shizukuHint
        }
        return Result(false, "su 可用", hint, combined)
    }

    private class Out(val exit: Int, val out: String, val err: String)

    private fun exec(cmd: Array<String>, timeoutMs: Long): Out {
        var p: Process? = null
        return try {
            p = ProcessBuilder(*cmd).redirectErrorStream(false).start()

            var out = ""
            var err = ""
            val tOut = Thread {
                try {
                    BufferedReader(InputStreamReader(p!!.inputStream)).use { out = it.readText() }
                } catch (e: Exception) {
                }
            }
            tOut.isDaemon = true
            tOut.start()

            // API 24/25 没有 Process.waitFor(long, TimeUnit)，手写轮询
            val deadline = System.currentTimeMillis() + timeoutMs
            var exit: Int? = null
            while (System.currentTimeMillis() < deadline) {
                try {
                    exit = p.exitValue()
                    break
                } catch (e: IllegalThreadStateException) {
                    Thread.sleep(50)
                }
            }

            if (exit == null) {
                try {
                    p.destroy()
                } catch (e: Exception) {
                }
                tOut.join(300)
                return Out(-1, out.trim(), "timeout")
            }

            try {
                err = p.errorStream?.let { BufferedReader(InputStreamReader(it)).use { b -> b.readText() } } ?: ""
            } catch (e: Exception) {
            }
            tOut.join(300)
            Out(exit, out.trim(), err.trim())
        } catch (e: Exception) {
            try {
                p?.destroy()
            } catch (e2: Exception) {
            }
            Out(-2, "", e.message ?: "exec failed")
        }
    }
}
