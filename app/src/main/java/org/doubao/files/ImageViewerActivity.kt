package org.doubao.files

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import java.io.File

/**
 * 内置图片查看器：双指缩放、拖动、双击复位，支持上一个 / 下一个 / 删除。
 */
class ImageViewerActivity : Activity() {

    private lateinit var imageView: ImageView
    private lateinit var status: TextView
    private lateinit var titleText: TextView
    private lateinit var prevBtn: TextView
    private lateinit var nextBtn: TextView

    private val matrix = Matrix()
    private var baseMatrix = Matrix()
    private var bitmap: Bitmap? = null
    private var fitted = false

    private val list = ArrayList<File>()
    private var index = 0

    private val scaleDetector by lazy { ScaleGestureDetector(this, scaleListener) }
    private val gestureDetector by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                reset()
                return true
            }
        })
    }
    private var lastX = 0f
    private var lastY = 0f

    private fun current(): File? = list.getOrNull(index)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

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

        imageView = ImageView(this)
        imageView.scaleType = ImageView.ScaleType.MATRIX
        imageView.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        root.addView(imageView)

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(Ui.dp(this, 8f), Ui.dp(this, 12f), Ui.dp(this, 8f), Ui.dp(this, 8f))
        top.background = Ui.rounded("#99000000", 0f, this)
        top.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP
        )
        val back = Ui.circle(this, "←", 36f, Ui.SURFACE2, Ui.TEXT, 15f)
        back.setOnClickListener { finish() }
        top.addView(back)

        titleText = TextView(this)
        titleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        titleText.setTextColor(Color.parseColor(Ui.TEXT))
        titleText.maxLines = 1
        titleText.ellipsize = TextUtils.TruncateAt.MIDDLE
        titleText.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        top.addView(titleText)

        val del = Ui.button(this, "删除")
        del.setOnClickListener { confirmDelete() }
        top.addView(del)

        val share = Ui.button(this, "分享")
        share.setOnClickListener { shareCurrent() }
        top.addView(share)
        root.addView(top)

        status = Ui.label(this, "正在解码…", 11f, Ui.MUTED, false)
        status.gravity = Gravity.CENTER
        status.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
        )
        root.addView(status)

        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.HORIZONTAL
        bottom.gravity = Gravity.CENTER
        bottom.setPadding(Ui.dp(this, 16f), Ui.dp(this, 8f), Ui.dp(this, 16f), Ui.dp(this, 22f))
        bottom.background = Ui.rounded("#99000000", 0f, this)
        bottom.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        )
        prevBtn = Ui.button(this, "‹ 上一张")
        prevBtn.setOnClickListener { loadAt(index - 1) }
        bottom.addView(prevBtn)
        nextBtn = Ui.button(this, "下一张 ›")
        nextBtn.setOnClickListener { loadAt(index + 1) }
        bottom.addView(nextBtn)
        root.addView(bottom)

        setContentView(root)

        val padSide = Ui.dp(this, 8f)
        val padTopBase = Ui.dp(this, 12f)
        val padBottomBase = Ui.dp(this, 22f)
        Ui.onSystemBarInsets(root) { t, b ->
            top.setPadding(padSide, padTopBase + t, padSide, Ui.dp(this, 8f))
            bottom.setPadding(Ui.dp(this, 16f), Ui.dp(this, 8f),
                Ui.dp(this, 16f), padBottomBase + b)
        }

        imageView.setOnTouchListener { _, ev ->
            scaleDetector.onTouchEvent(ev)
            gestureDetector.onTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = ev.x
                    lastY = ev.y
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!scaleDetector.isInProgress && ev.pointerCount == 1 && fitted) {
                        matrix.postTranslate(ev.x - lastX, ev.y - lastY)
                        lastX = ev.x
                        lastY = ev.y
                        imageView.imageMatrix = matrix
                    }
                }
            }
            true
        }

        loadCurrent()
    }

    private val scaleListener = object : ScaleGestureDetector.OnScaleGestureListener {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            if (!fitted) return false
            matrix.postScale(detector.scaleFactor, detector.scaleFactor, detector.focusX, detector.focusY)
            imageView.imageMatrix = matrix
            return true
        }

        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean = true
        override fun onScaleEnd(detector: ScaleGestureDetector) {}
    }

    private fun loadAt(i: Int) {
        if (i < 0 || i >= list.size) return
        index = i
        loadCurrent()
    }

    private fun loadCurrent() {
        val f = current() ?: return
        fitted = false
        status.visibility = View.VISIBLE
        status.text = "正在解码…"
        titleText.text = if (list.size > 1) "${index + 1}/${list.size}  ${f.name}" else f.name
        prevBtn.isEnabled = index > 0
        nextBtn.isEnabled = index < list.size - 1

        val old = bitmap
        bitmap = null
        imageView.setImageDrawable(null)
        old?.recycle()

        Thread {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.absolutePath, opts)
            if (opts.outWidth <= 0) {
                runOnUiThread { status.text = "无法解码：格式不支持或文件损坏" }
                return@Thread
            }

            val target = 2600
            var sample = 1
            while (opts.outWidth / sample > target || opts.outHeight / sample > target) sample *= 2

            val real = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = try {
                BitmapFactory.decodeFile(f.absolutePath, real)
            } catch (e: OutOfMemoryError) {
                null
            }
            runOnUiThread {
                // 避免快速切换时把旧图贴上来
                if (current() != f) {
                    bmp?.recycle()
                    return@runOnUiThread
                }
                if (bmp == null) {
                    status.text = "内存不足，无法加载该图片"
                    return@runOnUiThread
                }
                bitmap = bmp
                imageView.setImageBitmap(bmp)
                status.visibility = View.GONE
                imageView.post { fit() }
            }
        }.start()
    }

    private fun fit() {
        val b = bitmap ?: return
        val vw = imageView.width.toFloat()
        val vh = imageView.height.toFloat()
        if (vw <= 0f || vh <= 0f) return
        val scale = minOf(vw / b.width, vh / b.height)
        val dx = (vw - b.width * scale) / 2f
        val dy = (vh - b.height * scale) / 2f
        baseMatrix = Matrix()
        baseMatrix.postScale(scale, scale)
        baseMatrix.postTranslate(dx, dy)
        matrix.set(baseMatrix)
        imageView.imageMatrix = matrix
        fitted = true
    }

    private fun reset() {
        if (!fitted) {
            fit()
            return
        }
        matrix.set(baseMatrix)
        imageView.imageMatrix = matrix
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
            startActivity(Intent.createChooser(intent, "分享图片"))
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

    override fun onDestroy() {
        super.onDestroy()
        bitmap?.recycle()
        bitmap = null
    }

    companion object {
        fun intentFor(ctx: android.content.Context, f: File, playlist: List<File>?, index: Int): Intent {
            val i = Intent(ctx, ImageViewerActivity::class.java)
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
