package org.doubao.files

import android.app.Activity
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
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.VideoView
import java.io.File
import java.util.Locale

/**
 * 内置播放器：音频/视频都用 VideoView（底层就是 MediaPlayer）。
 * 纯音频时 VideoView 不留黑底，改显示封面占位。
 */
class PlayerActivity : Activity() {

    private lateinit var video: VideoView
    private lateinit var audioBox: LinearLayout
    private lateinit var seek: SeekBar
    private lateinit var timeText: TextView
    private lateinit var playBtn: Button
    private lateinit var titleText: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var prepared = false
    private var userSeeking = false

    private val ticker = object : Runnable {
        override fun run() {
            updateProgress()
            handler.postDelayed(this, 500)
        }
    }

    private val path by lazy { intent.getStringExtra("path") ?: "" }
    private val title by lazy { intent.getStringExtra("title") ?: File(path).name }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.parseColor("#0B0B0D")

        if (path.isEmpty() || !File(path).exists()) {
            finish()
            return
        }

        val isVideo = Fs.mime(title).startsWith("video/")

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)

        video = VideoView(this)
        video.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER
        )
        root.addView(video)

        // 纯音频的占位层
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
        val fileName = TextView(this)
        fileName.text = title
        fileName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        fileName.setTextColor(Color.parseColor(Ui.TEXT))
        fileName.gravity = Gravity.CENTER
        fileName.maxLines = 3
        fileName.ellipsize = TextUtils.TruncateAt.MIDDLE
        fileName.setPadding(Ui.dp(this, 24f), Ui.dp(this, 14f), Ui.dp(this, 24f), 0)
        audioBox.addView(fileName)
        audioBox.visibility = if (isVideo) View.GONE else View.VISIBLE
        root.addView(audioBox)

        val topBar = LinearLayout(this)
        topBar.orientation = LinearLayout.HORIZONTAL
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.setPadding(Ui.dp(this, 10f), Ui.dp(this, 12f), Ui.dp(this, 10f), Ui.dp(this, 6f))
        topBar.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP
        )
        val back = Ui.button(this, "← 返回")
        back.setOnClickListener { finish() }
        topBar.addView(back)

        titleText = TextView(this)
        titleText.text = title
        titleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        titleText.setTextColor(Color.parseColor(Ui.TEXT))
        titleText.maxLines = 1
        titleText.ellipsize = TextUtils.TruncateAt.MIDDLE
        titleText.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        topBar.addView(titleText)
        root.addView(topBar)

        // 底部控制条
        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.setPadding(Ui.dp(this, 16f), Ui.dp(this, 10f), Ui.dp(this, 16f), Ui.dp(this, 20f))
        bottom.background = Ui.rounded("#141821", 16f, this)
        val bLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        )
        bLp.setMargins(Ui.dp(this, 10f), 0, Ui.dp(this, 10f), Ui.dp(this, 24f))
        bottom.layoutParams = bLp

        seek = SeekBar(this)
        seek.max = 1000
        seek.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    timeText.text = fmt(progress.toLong() * video.duration / 1000) + " / " + fmt(video.duration.toLong())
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
        bottom.addView(seek)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        bottom.addView(row)

        timeText = Ui.muted(this, "00:00 / 00:00", 11f)
        timeText.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        row.addView(timeText)

        val back10 = Ui.button(this, "« 10s")
        back10.setOnClickListener { seekBy(-10000) }
        row.addView(back10)

        playBtn = Ui.button(this, "⏸ 暂停", true)
        playBtn.setOnClickListener { toggle() }
        row.addView(playBtn)

        val fwd10 = Ui.button(this, "10s »")
        fwd10.setOnClickListener { seekBy(10000) }
        row.addView(fwd10)

        root.addView(bottom)
        setContentView(root)

        video.setOnPreparedListener { mp: MediaPlayer ->
            prepared = true
            mp.isLooping = false
            if (isVideo) video.start() else video.start()
            playBtn.text = "⏸ 暂停"
            updateProgress()
        }
        video.setOnCompletionListener {
            playBtn.text = "▶ 播放"
            seek.progress = 0
            updateProgress()
        }
        video.setOnErrorListener { _, what, extra ->
            android.widget.Toast.makeText(
                this, "播放失败（what=$what extra=$extra），可能格式不受系统支持", android.widget.Toast.LENGTH_LONG
            ).show()
            true
        }

        video.setVideoPath(path)
        video.requestFocus()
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

    private fun seekBy(deltaMs: Int) {
        if (video.duration <= 0) return
        val target = (video.currentPosition + deltaMs).coerceIn(0, video.duration)
        video.seekTo(target)
        updateProgress()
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
        if (prepared && !video.isPlaying) {
            // 从后台回来不自动续播，交给用户点
        }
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
        fun intentFor(ctx: android.content.Context, f: File): Intent =
            Intent(ctx, PlayerActivity::class.java)
                .putExtra("path", f.absolutePath)
                .putExtra("title", f.name)
    }
}
