package com.github.tvbox.osc.player.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.util.LruCache
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 播放过渡动画。移植自 Yumilo 播放设置里的「动画」三项：
 *  - POSTER 海报碎片：海报被一条起伏的裂缝从右往左撕开，碎片带 3D 旋转与高光飞出
 *  - DISC 唱片：海报收成圆盘，旋转着缩进右下角，同时底下已经在放视频
 *  - NONE 不播放过渡
 *
 * 参数沿用原版：碎片网格 23×11、裂缝推进宽度 1.42W、碎片窗口 0.34W、
 * 碎片时长 1200ms 线性；唱片 780ms 缓动 (0.18,0.18,0.24,1)。
 *
 * 本轮优化（观感不动，只把力气花在少干活上）：
 *  - 三角剖分、碎片路径、碎片小图全部放到后台线程做一次，主线程不再算几何
 *  - 每片碎片预渲染成自己的小图，翻页时只画小图，不再每帧 clipPath + 整张海报重画
 *  - 圆盘预裁成圆图，省掉每帧 clipPath
 *  - 未撕开的那一块复用同一个 Path 对象，不再每帧新建
 */
class PlaybackTransferView : View {

    enum class Style { POSTER, DISC, NONE }

    var onFinished: (() -> Unit)? = null

    private val poster: Bitmap
    private val style: Style

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dest = RectF()
    private val camera = Camera().apply {
        setLocation(0f, 0f, resources.displayMetrics.density * -12f)
    }
    private val matrix = Matrix()
    private val intactPath = Path()
    private val shade: Array<LightingColorFilter> = Array(16) { i ->
        val v = ((i * 95) / 15 + 160).coerceIn(0, 255)
        LightingColorFilter(Color.rgb(v, v, v), 0)
    }

    @Volatile
    private var shards: List<Shard> = emptyList()

    @Volatile
    private var disc: DiscSlice? = null

    @Volatile
    private var ready = false

    private var buildThread: Thread? = null
    private var animator: ValueAnimator? = null
    private var progress = 0f
    private var pendingStart = false
    private var startedAt = 0L
    private var builtFor = 0L

    constructor(context: Context, bitmap: Bitmap, style: Style) : super(context) {
        this.poster = bitmap
        this.style = style
        setLayerType(LAYER_TYPE_HARDWARE, null)
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO)
        isClickable = false
        tag = "playback-transfer"
    }

    fun start() {
        if (animator != null || startedAt != 0L) return
        if (style == Style.NONE) {
            finish()
            return
        }
        pendingStart = true
        if (ready) {
            begin()
        } else {
            // 万一几何算得慢，180ms 后照样起动画，不能让过渡层一直盖着
            postDelayed({
                if (startedAt == 0L && pendingStart && width > 0 && height > 0) {
                    ready = true
                    begin()
                }
            }, 180L)
        }
    }

    private fun begin() {
        if (!pendingStart || animator != null) return
        pendingStart = false
        val duration = when (style) {
            Style.POSTER -> 1200L
            Style.DISC -> 780L
            Style.NONE -> 1L
        }
        val anim = ValueAnimator.ofFloat(0f, 1f)
        anim.duration = duration
        anim.interpolator = if (style == Style.POSTER) {
            LinearInterpolator()
        } else {
            PathInterpolator(0.18f, 0.18f, 0.24f, 1f)
        }
        anim.addUpdateListener {
            progress = it.animatedValue as Float
            invalidate()
        }
        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                finish()
            }
        })
        animator = anim
        startedAt = System.currentTimeMillis()
        anim.start()
    }

    private fun finish() {
        animator?.removeAllListeners()
        animator?.cancel()
        animator = null
        val cb = onFinished
        onFinished = null
        cb?.invoke()
    }

    override fun onDetachedFromWindow() {
        animator?.removeAllListeners()
        animator?.cancel()
        animator = null
        buildThread?.interrupt()
        buildThread = null
        shards = emptyList()
        disc = null
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val key = key(w, h)
        if (key == builtFor) return
        builtFor = key
        updateDest(w, h)
        if (poster.isRecycled || poster.width <= 0 || poster.height <= 0) {
            // 海报本身不可用（被回收/尺寸异常）时不做几何计算，直接放行动画层
            ready = true
            if (pendingStart) begin()
            return
        }
        if (style == Style.POSTER) {
            shards = emptyList()
            ready = false
            buildInBackground(w, h, key)
        } else {
            val cached = discCache.get(key)
            // buildDisc 在尺寸异常时会返回 null，不能直接塞进 LruCache（会抛 NPE）
            val slice = cached ?: buildDisc(w, h)?.also { discCache.put(key, it) }
            disc = slice?.takeIf { !it.bitmap.isRecycled }
            ready = true
            if (pendingStart) begin()
        }
    }

    private fun buildInBackground(w: Int, h: Int, key: Long) {
        buildThread?.interrupt()
        val thread = Thread({
            val built = try {
                buildShards(w, h)
            } catch (th: Throwable) {
                emptyList()
            }
            if (Thread.currentThread().isInterrupted) return@Thread
            post {
                if (builtFor != key) return@post
                shards = built
                ready = true
                if (pendingStart) begin()
                invalidate()
            }
        }, "playback-transfer-shards")
        thread.priority = Thread.MIN_PRIORITY
        buildThread = thread
        thread.start()
    }

    private fun updateDest(w: Int, h: Int) {
        val scale = max(w.toFloat() / poster.width, h.toFloat() / poster.height)
        val dw = poster.width * scale
        val dh = poster.height * scale
        dest.set((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f)
    }

    override fun onDraw(canvas: Canvas) {
        if (poster.isRecycled) return
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        paint.colorFilter = null
        paint.alpha = 255

        if (style == Style.DISC) {
            drawDisc(canvas, w, h)
            return
        }

        val t = progress
        if (t <= 0.001f) {
            canvas.drawBitmap(poster, null, dest, paint)
            return
        }
        val list = shards
        if (!ready || list.isEmpty()) {
            // 几何还在后台算，先把完整海报画出来，不闪也不卡
            canvas.drawBitmap(poster, null, dest, paint)
            return
        }
        val crackX = (w * 1.42f * t) + (w * -0.08f)
        val stripW = w * 0.34f

        // 1) 还没被撕开的那一块：从裂缝往右，整整齐齐连着（复用同一个 Path）
        intactPath.reset()
        intactPath.moveTo(w.toFloat(), 0f)
        intactPath.lineTo(w.toFloat(), h.toFloat())
        for (i in 32 downTo -1) {
            val y = h * i / 32f
            intactPath.lineTo((crackWave(y, t, h) + crackX).coerceIn(0f, w.toFloat()), y)
        }
        intactPath.close()
        canvas.save()
        canvas.clipPath(intactPath)
        canvas.drawBitmap(poster, null, dest, paint)
        canvas.restore()

        // 2) 已经飞出去的碎片：每片一张小图，直接画图，不再 clipPath
        for (f in list) {
            val q = ((crackWave(f.cy, t, h) + crackX) - f.cx) / stripW
            if (q <= 0f || q >= 1f) continue
            val fade = ((0.3f * q) + 0.7f) * q * q
            val s = sin(q * Math.PI.toFloat())
            val wobble = sin((((3f * f.r) + 5.5f) * q)) - sin(f.r * 6.28f)
            val dir = if (f.cx < w / 2f) -1f else 1f
            val rotY = ((22f * wobble * q) + (((f.r * 170f) + 145f) * q)) * dir
            val rotX = (wobble * 14f) + (q * 105f * f.r * s)
            val rotZ = (dir * 24f) + (s * 100f * f.r * fade)
            val tx = f.cx + (0.2f * f.jitter * wobble * s) +
                ((f.r * 0.35f + 0.55f) * ((crackWave(f.cy, t, h) + crackX) - f.cx))
            val ty = f.cy + (((0.4f * wobble * q) + (dir * 0.8f * s * f.r * 5.5f * fade)) * f.jitter)

            canvas.save()
            canvas.translate(tx, ty)
            camera.save()
            camera.rotateX(rotX)
            camera.rotateY(rotY)
            camera.rotateZ(rotZ)
            camera.getMatrix(matrix)
            camera.restore()
            canvas.concat(matrix)
            val sc = (s * 0.1f + 1f) - (0.22f * q)
            canvas.scale(sc, sc)
            canvas.translate(-f.cx, -f.cy)
            paint.alpha = (255f * ramp(q / 0.06f) * ramp((1f - q) / 0.16f)).toInt().coerceIn(0, 255)
            val light = (abs(cos(rotY * Math.PI.toFloat() / 180f)) * abs(cos(rotX * Math.PI.toFloat() / 180f)) * 15f)
                .toInt().coerceIn(0, 15)
            paint.colorFilter = shade[light]
            canvas.drawBitmap(f.bitmap, f.left, f.top, paint)
            canvas.restore()
        }
        paint.colorFilter = null
    }

    private fun drawDisc(canvas: Canvas, w: Int, h: Int) {
        val slice = disc
        if (slice == null) {
            canvas.drawBitmap(poster, null, dest, paint)
            return
        }
        val t = progress
        val radius = slice.radius
        val angle = -720f * t
        val shrink = 1f - 0.86f * t
        val cx = w / 2f + (w * 0.34f) * t * t
        val cy = h / 2f + (h * 0.34f) * t * t

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(angle)
        canvas.scale(shrink, shrink)
        paint.alpha = (255f * (1f - t * t)).toInt().coerceIn(0, 255)
        canvas.drawBitmap(slice.bitmap, -radius, -radius, paint)
        canvas.restore()
        // 唱片中心的轴孔，跟着一起转，视觉上才像唱片
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(shrink, shrink)
        paint.alpha = (255f * (1f - t)).toInt().coerceIn(0, 120)
        paint.color = Color.BLACK
        canvas.drawCircle(0f, 0f, radius * 0.09f, paint)
        canvas.restore()
        paint.alpha = 255
    }

    /** 裂缝的起伏，原版同一组正弦叠加；越靠右推进越快。 */
    private fun crackWave(y: Float, t: Float, h: Int): Float {
        val hh = if (h < 1) 1 else h
        val ny = y / hh
        return ((sin(t * 5f + ny * 83f) * 0.008f) +
            (sin(39f * ny - 11f * t) * 0.011f) +
            (sin(7f * t + 17f * ny) * 0.014f)) * width
    }

    private fun ramp(v: Float) = v.coerceIn(0f, 1f)

    private class Shard(
        val bitmap: Bitmap,
        val left: Float,
        val top: Float,
        val cx: Float,
        val cy: Float,
        val r: Float,
        val jitter: Float,
    )

    private class DiscSlice(val bitmap: Bitmap, val radius: Float)

    private fun buildDisc(w: Int, h: Int): DiscSlice? {
        return try {
            val dw = dest.width()
            val dh = dest.height()
            val radius = min(dw, dh) / 2f
            if (radius <= 1f) return null
            val size = ceil(radius * 2f).toInt().coerceAtLeast(2)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val path = Path().apply { addCircle(radius, radius, radius, Path.Direction.CW) }
            canvas.clipPath(path)
            canvas.drawBitmap(poster, null, RectF(0f, 0f, dw, dh), paint)
            DiscSlice(bmp, radius)
        } catch (th: Throwable) {
            null
        }
    }

    private fun buildShards(w: Int, h: Int): List<Shard> {
        val cellW = w / 23f
        val cellH = h / 11f
        val pts = ArrayList<PointF>(23 * 11)
        for (row in 0 until 11) {
            for (col in 0 until 23) {
                val x = ((rand(col + 13, row + 21) * 0.8f) + col + 0.1f) * cellW
                val y = ((rand(col + 43, row + 7) * 0.8f) + row + 0.1f) * cellH
                pts.add(PointF(x, y))
            }
        }
        val tris = delaunay(pts, w.toFloat(), h.toFloat())
        val out = ArrayList<Shard>(tris.size)
        for (tri in tris) {
            if (Thread.currentThread().isInterrupted) return out
            val r = rand(tri[0].hashCode() / 7 + 71, tri.size + 31)
            val jitter = rand(tri[1].hashCode() / 3 + 5, 91) - 0.5f
            val path = buildShardPath(tri, r) ?: continue
            val cx = (tri[0].x + tri[1].x + tri[2].x) / 3f
            val cy = (tri[0].y + tri[1].y + tri[2].y) / 3f
            val shard = renderShard(path, cx, cy, r, jitter) ?: continue
            out.add(shard)
        }
        return out
    }

    /** 把一片碎片预渲染成自己的小图，之后每帧只画这张图。 */
    private fun renderShard(path: Path, cx: Float, cy: Float, r: Float, jitter: Float): Shard? {
        val bounds = RectF()
        path.computeBounds(bounds, true)
        val left = bounds.left - 2f
        val top = bounds.top - 2f
        val width = (bounds.width() + 4f).coerceAtLeast(1f)
        val height = (bounds.height() + 4f).coerceAtLeast(1f)
        if (bounds.isEmpty) return null
        val bmp = try {
            Bitmap.createBitmap(
                ceil(width).toInt().coerceAtLeast(1),
                ceil(height).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
        } catch (th: Throwable) {
            return null
        }
        val canvas = Canvas(bmp)
        canvas.translate(-left, -top)
        canvas.clipPath(path)
        canvas.drawBitmap(poster, null, dest, paint)
        return Shard(bmp, left, top, cx, cy, r, jitter)
    }

    /** 三角形往重心缩一圈，边用二次曲线收成带弧度的碎片，缺口像撕纸。 */
    private fun buildShardPath(tri: List<PointF>, r: Float): Path? {
        if (tri.size < 3) return null
        val cx = (tri[0].x + tri[1].x + tri[2].x) / 3f
        val cy = (tri[0].y + tri[1].y + tri[2].y) / 3f
        val inset = r * 0.12f + 0.32f
        val keep = 1f - inset
        val shrunken = tri.map { PointF(cx + (it.x - cx) * keep, cy + (it.y - cy) * keep) }
        val path = Path()
        path.moveTo(shrunken[0].x, shrunken[0].y)
        val n = shrunken.size
        for (i in 0 until n) {
            val a = shrunken[i]
            val b = shrunken[(i + 1) % n]
            path.quadTo(a.x, a.y, (b.x * 0.5f) + (a.x * 0.5f), (b.y * 0.5f) + (a.y * 0.5f))
            path.lineTo(b.x, b.y)
        }
        path.close()
        return path
    }

    /** Bowyer-Watson 三角剖分，和原版一样先抖动网格再切三角。 */
    private fun delaunay(points: List<PointF>, w: Float, h: Float): List<List<PointF>> {
        val margin = max(w, h) * 10f
        val all = ArrayList<PointF>(points.size + 3)
        all.addAll(points)
        all.add(PointF(-margin, -margin))
        all.add(PointF(w + margin * 2f, -margin))
        all.add(PointF(-margin, h + margin * 2f))
        var tris = mutableListOf<Tri>()
        tris.add(Tri(points.size, points.size + 1, points.size + 2))
        for (i in points.indices) {
            val p = points[i]
            val edges = ArrayList<Pair<Int, Int>>()
            val keep = mutableListOf<Tri>()
            for (tri in tris) {
                if (inCircle(p, all[tri.a], all[tri.b], all[tri.c])) {
                    edges.add(tri.a to tri.b)
                    edges.add(tri.b to tri.c)
                    edges.add(tri.c to tri.a)
                } else {
                    keep.add(tri)
                }
            }
            for (e in edges) {
                val dup = edges.any { it !== e && ((it.first == e.second && it.second == e.first)) }
                if (!dup) keep.add(Tri(e.first, e.second, i))
            }
            tris = keep
        }
        return tris.filter { it.a < points.size && it.b < points.size && it.c < points.size }
            .map { listOf(all[it.a], all[it.b], all[it.c]) }
    }

    private fun inCircle(p: PointF, a: PointF, b: PointF, c: PointF): Boolean {
        val ax = a.x - p.x
        val ay = a.y - p.y
        val bx = b.x - p.x
        val by = b.y - p.y
        val cx = c.x - p.x
        val cy = c.y - p.y
        val det = (ax * ax + ay * ay) * (bx * cy - cx * by) -
            (bx * bx + by * by) * (ax * cy - cx * ay) +
            (cx * cx + cy * cy) * (ax * by - bx * ay)
        return det > 0
    }

    private data class Tri(val a: Int, val b: Int, val c: Int)

    companion object {
        private val discCache = LruCache<Long, DiscSlice>(1)

        private fun key(w: Int, h: Int): Long = (w.toLong() shl 32) or (h.toLong() and 0xffffffffL)

        /** 和原版同一套整数散列，保证碎片分布是确定性的。 */
        private fun rand(x: Int, y: Int): Float {
            val i3 = (y * 668265263) + (x * 374761393)
            val i4 = ((i3 ushr 13) xor i3) * 1274126177
            return ((i4 xor (i4 ushr 16)) and 0xFFFF) / 65535f
        }
    }
}
