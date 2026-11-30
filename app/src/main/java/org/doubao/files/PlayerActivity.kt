package org.doubao.files

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Toast
import android.widget.VideoView
import java.io.File
import java.util.Locale

/**
 * 内置播放器：支持播放列表（上一个 / 下一个）、播放中删除当前文件。
 */
class PlayerActivity : Activity() {

    private lateinit var video: VideoView
    private lateinit var audioBox: LinearLayout
    private lateinit var audioName: TextView
    private lateinit var seek: SeekBar
    private lateinit var timeText: TextView
    private lateinit var titleText: TextView
    private lateinit var playBtn: TextView
    private lateinit var prevBtn: TextView
    private lateinit var nextBtn: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var prepared = false
    private var userSeeking = false

    private val list = ArrayList<File>()
    private var index = 0

    private val ticker = object : Runnable {
        override fun run() {
            updateProgress()
            handler.postDelayed(this, 500)
        }
    }

    private fun current(): File? = list.getOrNull(index)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.parseColor("#0B0B0D")

        val paths = intent.getStringArrayListExtra("paths")
        if (!paths.isNullOrEmpty()) {
            paths.forEach { p ->
                val f = File(p)
                if (f.exists()) list.add(f)
            }
            index = intent.getIntExtra("index", 0).coerceIn(0, (list.size - 1).coerceAtLeast(0))
        }
        if (list.isEmpty()) {
            val p = intent.getStringExtra("path")
            if (p.isNullOrEmpty() || !File(p).exists()) {
                finish()
                return
            }
            list.add(File(p))
            index = 0
        }

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)

        video = VideoView(this)
        video.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER
        )
        root.addView(video)

        audioBox = LinearLayout(this)
        audioBox.orientation = LinearLayout.VERTICAL
        audioBox.gravity = Gravity.CENTER
        audioBox.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
        )
        val bigIcon = TextView(this)
        bigIcon.text = "🎵"
        bigIcon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 64f)
        bigIcon.gravity = Gravity.CENTER
        audioBox.addView(bigIcon)
        audioName = TextView(this)
        audioName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        audioName.setTextColor(Color.parseColor(Ui.TEXT))
        audioName.gravity = Gravity.CENTER
        audioName.maxLines = 3
        audioName.ellipsize = TextUtils.TruncateAt.MIDDLE
        audioName.setPadding(Ui.dp(this, 24f), Ui.dp(this, 14f), Ui.dp(this, 24f), 0)
        audioBox.addView(audioName)
        root.addView(audioBox)

        // 顶栏
        val topBar = LinearLayout(this)
        topBar.orientation = LinearLayout.HORIZONTAL
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.setPadding(Ui.dp(this, 10f), Ui.dp(this, 12f), Ui.dp(this, 10f), Ui.dp(this, 6f))
        topBar.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP
        )
        val back = Ui.circle(this, "←", 36f, Ui.SURFACE2, Ui.TEXT, 15f)
        back.setOnClickListener { finish() }
        topBar.addView(back)

        titleText = TextView(this)
        titleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        titleText.setTextColor(Color.parseColor(Ui.TEXT))
        titleText.maxLines = 1
        titleText.ellipsize = TextUtils.TruncateAt.MIDDLE
        titleText.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        topBar.addView(titleText)

        val share = Ui.button(this, "分享")
        share.setOnClickListener { shareCurrent() }
        topBar.addView(share)

        val del = Ui.button(this, "删除")
        del.setOnClickListener { confirmDelete() }
        topBar.addView(del)
        root.addView(topBar)

        // 底部控制
        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.setPadding(Ui.dp(this, 16f), Ui.dp(this, 10f), Ui.dp(this, 16f), Ui.dp(this, 18f))
        bottom.background = Ui.rounded("#141821", 16f, this)
        val bLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        )
        bLp.setMargins(Ui.dp(this, 10f), 0, Ui.dp(this, 10f), Ui.dp(this, 20f))
        bottom.layoutParams = bLp

        seek = SeekBar(this)
        seek.max = 1000
        bottom.addView(seek, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && video.duration > 0) {
                    timeText.text = fmt(progress.toLong() * video.duration / 1000) +
                        " / " + fmt(video.duration.toLong())
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                userSeeking = true
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                userSeeking = false
                if (video.duration > 0) video.seekTo((seek.progress.toLong() * video.duration / 1000).toInt())
            }
        })

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        bottom.addView(row)

        timeText = Ui.muted(this, "00:00 / 00:00", 11f)
        timeText.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        row.addView(timeText)

        prevBtn = Ui.button(this, "上一个")
        prevBtn.setOnClickListener { playAt(index - 1) }
        row.addView(prevBtn)

        playBtn = Ui.button(this, "⏸ 暂停", true)
        playBtn.setOnClickListener { toggle() }
        row.addView(playBtn)

        nextBtn = Ui.button(this, "下一个")
        nextBtn.setOnClickListener { playAt(index + 1) }
        row.addView(nextBtn)
        root.addView(bottom)

        setContentView(root)

        val padTopBase = Ui.dp(this, 12f)
        val padBottomBase = Ui.dp(this, 18f)
        Ui.onSystemBarInsets(root) { t, b ->
            topBar.setPadding(Ui.dp(this, 8f), padTopBase + t, Ui.dp(this, 8f), Ui.dp(this, 8f))
            bottom.setPadding(Ui.dp(this, 16f), Ui.dp(this, 10f),
                Ui.dp(this, 16f), padBottomBase + b)
        }

        video.setOnPreparedListener { mp: MediaPlayer ->
            prepared = true
            mp.isLooping = false
            video.start()
            playBtn.text = "⏸ 暂停"
            updateProgress()
        }
        video.setOnCompletionListener {
            // 播完自动下一个，最后一个则停在结尾
            if (index < list.size - 1) {
                playAt(index + 1)
            } else {
                playBtn.text = "▶ 播放"
                seek.progress = 0
            }
        }
        video.setOnErrorListener { _, what, extra ->
            Toast.makeText(
                this, "播放失败（what=$what extra=$extra），可能格式不受系统支持", Toast.LENGTH_LONG
            ).show()
            true
        }

        loadCurrent()
    }

    private fun loadCurrent() {
        val f = current() ?: return
        prepared = false
        seek.progress = 0
        timeText.text = "00:00 / 00:00"
        titleText.text = if (list.size > 1) "${index + 1}/${list.size}  ${f.name}" else f.name
        audioName.text = f.name
        val isVideo = Fs.mime(f.name).startsWith("video/")
        audioBox.visibility = if (isVideo) View.GONE else View.VISIBLE
        // 音频也保持 VideoView 可见：INVISIBLE 会让 surface 不被创建，MediaPlayer 永远 prepare 不了
        video.visibility = View.VISIBLE
        prevBtn.isEnabled = index > 0
        nextBtn.isEnabled = index < list.size - 1
        try {
            video.setVideoPath(f.absolutePath)
            video.requestFocus()
        } catch (e: Exception) {
            Toast.makeText(this, "无法加载：" + f.name, Toast.LENGTH_SHORT).show()
        }
    }

    private fun playAt(i: Int) {
        if (i < 0 || i >= list.size) return
        index = i
        try {
            video.stopPlayback()
        } catch (e: Exception) {
        }
        loadCurrent()
    }

    private fun shareCurrent() {
        val f = current() ?: return
        val items = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        if (Link.connected()) {
            items.add("推送到已连接设备（不阻塞，可继续操作）")
            actions.add {
                val n = Link.enqueue(listOf(f))
                Toast.makeText(
                    this,
                    if (n > 0) "已加入发送队列：${f.name}" else "没有连上设备",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        items.add("系统分享")
        actions.add { systemShare(f) }

        AlertDialog.Builder(this)
            .setTitle("分享")
            .setItems(items.toTypedArray()) { _, which -> actions[which]() }
            .show()
    }

    private fun systemShare(f: File) {
        val intent = Intent(Intent.ACTION_SEND)
            .setType(AppPicker.mimeOf(f))
            .putExtra(Intent.EXTRA_STREAM, LocalFilesProvider.uriFor(f))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(intent, "分享"))
        } catch (e: Exception) {
            Toast.makeText(this, "分享失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmDelete() {
        val f = current() ?: return
        AlertDialog.Builder(this)
            .setTitle("删除")
            .setMessage("删除「${f.name}」？此操作不可撤销。")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ ->
                try {
                    video.stopPlayback()
                } catch (e: Exception) {
                }
                val ok = f.delete()
                if (!ok) {
                    Toast.makeText(this, "删除失败（可能没有写权限）", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                Toast.makeText(this, "已删除 ${f.name}", Toast.LENGTH_SHORT).show()
                list.removeAt(index)
                if (list.isEmpty()) {
                    finish()
                } else {
                    if (index >= list.size) index = list.size - 1
                    loadCurrent()
                }
            }
            .show()
    }

    private fun toggle() {
        if (!prepared) return
        if (video.isPlaying) {
            video.pause()
            playBtn.text = "▶ 播放"
        } else {
            video.start()
            playBtn.text = "⏸ 暂停"
        }
    }

    private fun updateProgress() {
        val dur = video.duration
        val pos = video.currentPosition
        if (dur > 0) {
            if (!userSeeking) seek.progress = (pos.toLong() * 1000 / dur).toInt()
            timeText.text = fmt(pos.toLong()) + " / " + fmt(dur.toLong())
        }
    }

    private fun fmt(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
        if (video.isPlaying) {
            video.pause()
            playBtn.text = "▶ 播放"
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(ticker)
        try {
            video.stopPlayback()
        } catch (e: Exception) {
        }
    }

    companion object {
        fun intentFor(ctx: android.content.Context, f: File, playlist: List<File>?, index: Int): Intent {
            val i = Intent(ctx, PlayerActivity::class.java)
            if (!playlist.isNullOrEmpty()) {
                i.putStringArrayListExtra("paths", ArrayList(playlist.map { it.absolutePath }))
                i.putExtra("index", index.coerceIn(0, playlist.size - 1))
            } else {
                i.putExtra("path", f.absolutePath)
            }
            i.putExtra("title", f.name)
            return i
        }
    }
}
