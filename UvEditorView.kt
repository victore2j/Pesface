package com.pesfacestudio

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Lightweight 2D texture/UV workspace: pan, pinch zoom, UV wireframe and direct texture painting. */
class UvEditorView(
    context: Context,
    private val bitmap: Bitmap,
    private val uvs: List<FloatArray>,
    private val uvTriangles: List<IntArray>,
    private val brushColor: Int,
    private val brushRadius: Float,
    private val brushOpacity: Float,
    private val paintUv: (Float, Float) -> Unit
) : View(context) {
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 40, 235, 255); style = Paint.Style.STROKE; strokeWidth = 1.4f
    }
    private val bgPaint = Paint().apply { color = Color.rgb(22, 29, 38) }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2f
    }
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var base = RectF()
    private var drawing = false
    private var lastX = 0f
    private var lastY = 0f
    private var pinchStart = 0f
    private var pinchZoom = 1f
    private var showWireframe = true
    private var paintMode = true
    private var symmetricPaint = false
    private var moveUvMode = false
    private var selectedUv = -1
    private var draggingUv = false
    private var regionSelectMode = false
    private var regionSelecting = false
    private var lassoMode = false
    private val lassoPoints = mutableListOf<PointF>()
    private var regionStartX = 0f
    private var regionStartY = 0f
    private var regionEndX = 0f
    private var regionEndY = 0f
    private val selectedUvs = linkedSetOf<Int>()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(13, 19, 27))
        val availableW = width.toFloat() - paddingLeft - paddingRight - 24f
        val availableH = height.toFloat() - paddingTop - paddingBottom - 24f
        val fit = min(availableW / bitmap.width, availableH / bitmap.height).coerceAtLeast(0.01f)
        val w = bitmap.width * fit * zoom
        val h = bitmap.height * fit * zoom
        val left = (width - w) / 2f + panX
        val top = (height - h) / 2f + panY
        base = RectF(left, top, left + w, top + h)
        canvas.drawRect(base, bgPaint)
        canvas.drawBitmap(bitmap, null, base, imagePaint)
        canvas.drawRect(base, framePaint)
        // Reference axes at the center of the texture (U=0.5 and V=0.5).
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(150, 255, 205, 70)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(9f, 7f), 0f)
        }
        canvas.drawLine(base.centerX(), base.top, base.centerX(), base.bottom, axisPaint)
        canvas.drawLine(base.left, base.centerY(), base.right, base.centerY(), axisPaint)
        if (showWireframe) {
            canvas.save()
            canvas.clipRect(base)
            for (tri in uvTriangles) {
                if (tri.size < 3 || tri.any { it !in uvs.indices }) continue
                val a = uvPoint(uvs[tri[0]])
                val b = uvPoint(uvs[tri[1]])
                val c = uvPoint(uvs[tri[2]])
                canvas.drawLine(a.x, a.y, b.x, b.y, linePaint)
                canvas.drawLine(b.x, b.y, c.x, c.y, linePaint)
                canvas.drawLine(c.x, c.y, a.x, a.y, linePaint)
            }
            canvas.restore()
        }
        if (moveUvMode || regionSelectMode) {
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.YELLOW; style = Paint.Style.FILL }
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2.5f }
            val unique = HashSet<Int>()
            for (tri in uvTriangles) for (index in tri) {
                if (index !in uvs.indices || !unique.add(index)) continue
                val point = uvPoint(uvs[index])
                canvas.drawCircle(point.x, point.y, if (index == selectedUv) 9f else 4f, dot)
                canvas.drawCircle(point.x, point.y, if (index == selectedUv) 12f else 5.5f, ring)
            }
        }
        if (lassoMode && lassoPoints.size > 1) {
            val path = Path().apply { moveTo(lassoPoints[0].x, lassoPoints[0].y); lassoPoints.drop(1).forEach { lineTo(it.x, it.y) } }
            val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(70, 220, 150); style = Paint.Style.STROKE; strokeWidth = 2.5f }
            canvas.drawPath(path, lp)
        }
        if (regionSelectMode || regionSelecting || lassoMode) {
            val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 170, 35); style = Paint.Style.FILL }
            val selectedRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2f }
            for (index in selectedUvs) if (index in uvs.indices) {
                val point = uvPoint(uvs[index]); canvas.drawCircle(point.x, point.y, 7f, selectedPaint); canvas.drawCircle(point.x, point.y, 9f, selectedRing)
            }
            if (regionSelecting) {
                val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(55, 255, 170, 35); style = Paint.Style.FILL }
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 170, 35); style = Paint.Style.STROKE; strokeWidth = 2f }
                val rect = RectF(regionStartX, regionStartY, regionEndX, regionEndY).apply { sort() }
                canvas.drawRect(rect, selectionPaint); canvas.drawRect(rect, border)
            }
        }
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 26f }
        canvas.drawText("UV  •  ${bitmap.width} × ${bitmap.height}  •  ${if (showWireframe) "malha ligada" else "malha oculta"}  •  ${if (symmetricPaint) "pintura simétrica" else "pintura livre"}", 16f, 30f, label)
        val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.LTGRAY; textSize = 20f }
        val hintText = when { regionSelectMode -> "Seleção retangular: arraste sobre os pontos UV • ${selectedUvs.size} selecionados"; moveUvMode -> "Mover UV: toque num ponto e arraste • selecionado: ${if (selectedUv >= 0) selectedUv + 1 else "nenhum"}"; else -> "Pintura 2D: arraste para pintar • dois dedos para zoom" }
        canvas.drawText(hintText, 16f, height - 18f, hint)
    }

    private fun uvPoint(uv: FloatArray): PointF = PointF(base.left + uv[0] * base.width(), base.bottom - uv[1] * base.height())

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x; lastY = event.y
                if (lassoMode) {
                    regionSelecting = true; lassoPoints.clear(); lassoPoints.add(PointF(event.x, event.y))
                    drawing = false; draggingUv = false; invalidate()
                } else if (regionSelectMode) {
                    regionSelecting = true; regionStartX = event.x; regionStartY = event.y; regionEndX = event.x; regionEndY = event.y
                    drawing = false; draggingUv = false; invalidate()
                } else if (moveUvMode) {
                    selectedUv = findNearestUv(event.x, event.y, 24f)
                    draggingUv = selectedUv >= 0
                    drawing = false
                    invalidate()
                } else {
                    drawing = paintMode && base.contains(event.x, event.y)
                    if (drawing) paintAt(event.x, event.y)
                }
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    val dx = event.getX(0) - event.getX(1); val dy = event.getY(0) - event.getY(1)
                    pinchStart = sqrt(dx * dx + dy * dy).coerceAtLeast(1f); pinchZoom = zoom
                    drawing = false
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val dx = event.getX(0) - event.getX(1); val dy = event.getY(0) - event.getY(1)
                    zoom = (pinchZoom * sqrt(dx * dx + dy * dy) / pinchStart).coerceIn(0.25f, 8f)
                    invalidate()
                } else if (lassoMode && regionSelecting) {
                    val last = lassoPoints.lastOrNull()
                    if (last == null || kotlin.math.hypot((event.x-last.x).toDouble(), (event.y-last.y).toDouble()) >= 5.0) lassoPoints.add(PointF(event.x, event.y))
                    invalidate()
                } else if (regionSelectMode && regionSelecting) {
                    regionEndX = event.x; regionEndY = event.y; invalidate()
                } else if (moveUvMode && draggingUv && selectedUv in uvs.indices) {
                    val uv = uvs[selectedUv]
                    val du = (event.x - lastX) / base.width()
                    val dv = -(event.y - lastY) / base.height()
                    if (selectedUvs.size > 1 && selectedUvs.contains(selectedUv)) {
                        for (index in selectedUvs) { uvs[index][0] = (uvs[index][0] + du).coerceIn(-4f, 4f); uvs[index][1] = (uvs[index][1] + dv).coerceIn(-4f, 4f) }
                    } else {
                        uv[0] = (uv[0] + du).coerceIn(-4f, 4f)
                        uv[1] = (uv[1] + dv).coerceIn(-4f, 4f)
                    }
                    lastX = event.x; lastY = event.y; invalidate()
                } else if (drawing) {
                    val dx = event.x - lastX; val dy = event.y - lastY
                    val distance = sqrt(dx * dx + dy * dy)
                    val steps = max(1, (distance / 5f).toInt())
                    for (i in 1..steps) paintAt(lastX + dx * i / steps, lastY + dy * i / steps)
                    lastX = event.x; lastY = event.y
                } else {
                    panX += event.x - lastX; panY += event.y - lastY
                    lastX = event.x; lastY = event.y; invalidate()
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> { pinchStart = 0f; lastX = event.x; lastY = event.y; return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (regionSelecting && lassoMode) {
                    if (lassoPoints.size >= 3) {
                        selectedUvs.clear(); val seen = HashSet<Int>()
                        for (tri in uvTriangles) for (index in tri) if (index in uvs.indices && seen.add(index)) {
                            val p = uvPoint(uvs[index]); if (insidePolygon(p, lassoPoints)) selectedUvs.add(index)
                        }
                    }
                    lassoPoints.clear()
                } else if (regionSelecting) {
                    val rect = RectF(regionStartX, regionStartY, regionEndX, regionEndY).apply { sort() }
                    selectedUvs.clear()
                    val seen = HashSet<Int>()
                    for (tri in uvTriangles) for (index in tri) if (index in uvs.indices && seen.add(index)) {
                        val p = uvPoint(uvs[index]); if (rect.contains(p.x, p.y)) selectedUvs.add(index)
                    }
                }
                drawing = false; draggingUv = false; regionSelecting = false; invalidate(); performClick(); return true
            }
        }
        return true
    }

    private fun paintAt(x: Float, y: Float) {
        if (base.width() <= 0f || base.height() <= 0f || !base.contains(x, y)) return
        val u = ((x - base.left) / base.width()).coerceIn(0f, 1f)
        val v = ((base.bottom - y) / base.height()).coerceIn(0f, 1f)
        paintUv(u, v)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = brushColor
            alpha = (brushOpacity * 255f).toInt().coerceIn(0, 255)
        }
        val canvas = Canvas(bitmap)
        val radius = brushRadius.coerceIn(2f, 100f)
        canvas.drawCircle(u * bitmap.width, (1f - v) * bitmap.height, radius, p)
        if (symmetricPaint) {
            val mirroredU = 1f - u
            paintUv(mirroredU, v)
            canvas.drawCircle(mirroredU * bitmap.width, (1f - v) * bitmap.height, radius, p)
        }
        invalidate()
    }

    private fun findNearestUv(x: Float, y: Float, radius: Float): Int {
        var best = -1
        var bestDistance = radius * radius
        val unique = HashSet<Int>()
        for (tri in uvTriangles) for (index in tri) {
            if (index !in uvs.indices || !unique.add(index)) continue
            val p = uvPoint(uvs[index])
            val dx = p.x - x; val dy = p.y - y
            val d = dx * dx + dy * dy
            if (d < bestDistance) { bestDistance = d; best = index }
        }
        return best
    }

    private fun insidePolygon(point: PointF, polygon: List<PointF>): Boolean {
        var inside = false; var j = polygon.lastIndex
        for (i in polygon.indices) {
            val a = polygon[i]; val b = polygon[j]
            if (((a.y > point.y) != (b.y > point.y)) && point.x < (b.x-a.x) * (point.y-a.y) / ((b.y-a.y).takeIf { kotlin.math.abs(it) > 0.0001f } ?: 0.0001f) + a.x) inside = !inside
            j = i
        }
        return inside
    }

    fun setLassoMode(enabled: Boolean) { lassoMode = enabled; regionSelectMode = false; moveUvMode = false; regionSelecting = false; lassoPoints.clear(); invalidate() }
    fun setSymmetricPaint(enabled: Boolean) { symmetricPaint = enabled; invalidate() }
    fun isSymmetricPaintEnabled(): Boolean = symmetricPaint
    fun nudgeSelected(du: Float, dv: Float) { for (index in selectedUvs) { uvs[index][0] = (uvs[index][0] + du).coerceIn(-4f,4f); uvs[index][1] = (uvs[index][1] + dv).coerceIn(-4f,4f) }; invalidate() }
    /** Mirrors selected UV coordinates around the texture center axis (U=0.5 or V=0.5). */
    fun mirrorSelected(horizontal: Boolean) {
        mirrorSelectedAbout(horizontal, 0.5f)
    }

    /** horizontal=true mirrors left/right across U=center; false mirrors top/bottom across V=center. */
    fun mirrorSelectedAbout(horizontal: Boolean, center: Float) {
        if (selectedUvs.isEmpty()) return
        for (index in selectedUvs) {
            if (horizontal) uvs[index][0] = 2f * center - uvs[index][0]
            else uvs[index][1] = 2f * center - uvs[index][1]
        }
        invalidate()
    }

    fun selectedBounds(): FloatArray? {
        if (selectedUvs.isEmpty()) return null
        val us = selectedUvs.map { uvs[it][0] }; val vs = selectedUvs.map { uvs[it][1] }
        return floatArrayOf(us.minOrNull() ?: return null, vs.minOrNull() ?: return null,
            us.maxOrNull() ?: return null, vs.maxOrNull() ?: return null)
    }
    fun toggleWireframe() { showWireframe = !showWireframe; invalidate() }
    fun setMoveUvMode(enabled: Boolean) { moveUvMode = enabled; regionSelectMode = false; drawing = false; draggingUv = false; invalidate() }
    fun setRegionSelectMode(enabled: Boolean) { lassoMode = false; regionSelectMode = enabled; moveUvMode = false; drawing = false; draggingUv = false; regionSelecting = false; invalidate() }
    fun selectedUvCount(): Int = selectedUvs.size
    fun clearRegionSelection() { selectedUvs.clear(); invalidate() }
    fun transformSelected(scale: Float = 1f, rotationDegrees: Float = 0f) {
        if (selectedUvs.isEmpty()) return
        val cx = selectedUvs.map { uvs[it][0] }.average().toFloat()
        val cy = selectedUvs.map { uvs[it][1] }.average().toFloat()
        val angle = Math.toRadians(rotationDegrees.toDouble()); val cs = kotlin.math.cos(angle).toFloat(); val sn = kotlin.math.sin(angle).toFloat()
        for (index in selectedUvs) {
            val u = (uvs[index][0] - cx) * scale; val v = (uvs[index][1] - cy) * scale
            uvs[index][0] = cx + u * cs - v * sn
            uvs[index][1] = cy + u * sn + v * cs
        }
        invalidate()
    }
    fun resetView() { zoom = 1f; panX = 0f; panY = 0f; invalidate() }
    fun release() { if (!bitmap.isRecycled) bitmap.recycle() }
    override fun performClick(): Boolean { super.performClick(); return true }
}
