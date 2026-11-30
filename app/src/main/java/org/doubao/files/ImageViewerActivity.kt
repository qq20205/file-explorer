package org.doubao.files

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

/**
 * 内置图片查看器：双指缩放、拖动、双击复位。
 * 大图按 inSampleSize 降采样解码，避免一次把几十 MB 的 JPEG 全展开导致 OOM。
 */
class ImageViewerActivity : Activity() {

    private lateinit var imageView: ImageView
    private lateinit var status: TextView
    private val matrix = Matrix()
    private var baseMatrix = Matrix()
    private var bitmap: Bitmap? = null
    private var fitted = false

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

    private val path by lazy { intent.getStringExtra("path") ?: "" }
    private val title by lazy { intent.getStringExtra("title") ?: File(path).name }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        if (path.isEmpty()) {
            finish()
            return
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
        val back = Ui.button(this, "← 返回")
        back.setOnClickListener { finish() }
        top.addView(back)

        val name = TextView(this)
        name.text = title
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        name.setTextColor(Color.parseColor(Ui.TEXT))
        name.maxLines = 1
        name.ellipsize = TextUtils.TruncateAt.MIDDLE
        name.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        top.addView(name)

        val share = Ui.button(this, "分享")
        share.setOnClickListener {
            val f = File(path)
            val intent = Intent(Intent.ACTION_SEND)
                .setType(AppPicker.mimeOf(f))
                .putExtra(Intent.EXTRA_STREAM, LocalFilesProvider.uriFor(f))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try {
                startActivity(Intent.createChooser(intent, "分享图片"))
            } catch (e: Exception) {
                android.widget.Toast.makeText(this, "分享失败", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        top.addView(share)
        root.addView(top)

        status = Ui.label(this, "正在解码…", 11f, Ui.MUTED, false)
        status.gravity = Gravity.CENTER
        status.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
        )
        root.addView(status)

        root.setOnClickListener { }
        setContentView(root)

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

        load()
    }

    private val scaleListener = object : ScaleGestureDetector.OnScaleGestureListener {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            if (!fitted) return false
            val factor = detector.scaleFactor
            matrix.postScale(factor, factor, detector.focusX, detector.focusY)
            imageView.imageMatrix = matrix
            return true
        }

        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean = true
        override fun onScaleEnd(detector: ScaleGestureDetector) {}
    }

    private fun load() {
        Thread {
            val f = File(path)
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

    override fun onDestroy() {
        super.onDestroy()
        bitmap?.recycle()
        bitmap = null
    }

    companion object {
        fun intentFor(ctx: android.content.Context, f: File): Intent =
            Intent(ctx, ImageViewerActivity::class.java)
                .putExtra("path", f.absolutePath)
                .putExtra("title", f.name)
    }
}
