package dev.mahlernim.timelinevisualizer.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import dev.mahlernim.timelinevisualizer.data.TileRepository
import dev.mahlernim.timelinevisualizer.model.GeoPoint
import dev.mahlernim.timelinevisualizer.model.Journey
import dev.mahlernim.timelinevisualizer.model.WebMercator
import dev.mahlernim.timelinevisualizer.render.TileId
import dev.mahlernim.timelinevisualizer.render.Viewport
import dev.mahlernim.timelinevisualizer.render.VisibleTile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.asin
import kotlin.math.floor
import kotlin.math.sqrt

class TimelineEditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val tiles = TileRepository(context.applicationContext)
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val loading = ConcurrentHashMap.newKeySet<TileId>()

    // Main Coordinates List
    var pointsList = mutableListOf<GeoPoint>()
        private set

    // Selection States
    var selectedPointIndex = -1
        private set
    var selectedSegmentLineIndex = -1
        private set
    var isEditMode = false
        private set

    // Map camera view parameters
    private var centerX = 0.5
    private var centerY = 0.5
    private var zoom = 12

    // Touch gesture states
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var startTouchX = 0f
    private var startTouchY = 0f
    private var touchStartTime = 0L

    // Pinch to zoom gesture detector
    private var scaleAccumulator = 1.0f
    private val scaleGestureDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val factor = detector.scaleFactor
            scaleAccumulator *= factor
            if (scaleAccumulator > 1.25f) {
                if (zoom < 19) {
                    zoom++
                    scaleAccumulator = 1.0f
                    invalidate()
                }
            } else if (scaleAccumulator < 0.8f) {
                if (zoom > 1) {
                    zoom--
                    scaleAccumulator = 1.0f
                    invalidate()
                }
            }
            return true
        }
    })

    // Callbacks
    var onMapSegmentLineSelectedListener: ((index: Int, pA: GeoPoint?, pB: GeoPoint?) -> Unit)? = null
    var onPointSelectedListener: ((index: Int, point: GeoPoint?) -> Unit)? = null
    var onPointsChangedListener: (() -> Unit)? = null

    // Paints (visual design matched to existing app style)
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(233, 0, 100)
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val selectedSegmentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(233, 0, 100)
        style = Paint.Style.STROKE
        strokeWidth = 14f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        alpha = 150
    }

    private val originalPointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(28, 28, 30)
        style = Paint.Style.FILL
    }

    private val userCreatedPointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0, 122, 255)
        style = Paint.Style.FILL
    }

    private val stopPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(233, 0, 100)
        style = Paint.Style.FILL
    }

    private val whiteBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val selectedHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(120, 0, 122, 255)
        style = Paint.Style.FILL
    }

    fun setJourneyPoints(points: List<GeoPoint>) {
        pointsList = points.toMutableList()
        selectedPointIndex = -1
        selectedSegmentLineIndex = -1
        isEditMode = false
        if (pointsList.isNotEmpty()) {
            val proj = WebMercator.project(pointsList.first())
            centerX = proj.x
            centerY = proj.y
        }
        invalidate()
    }

    fun selectPoint(index: Int) {
        if (index in pointsList.indices) {
            selectedPointIndex = index
            selectedSegmentLineIndex = -1
            
            // Focus camera on selected point
            val proj = WebMercator.project(pointsList[index])
            centerX = proj.x
            centerY = proj.y
            
            onPointSelectedListener?.invoke(index, pointsList[index])
            onMapSegmentLineSelectedListener?.invoke(-1, null, null)
            invalidate()
        } else {
            selectedPointIndex = -1
            selectedSegmentLineIndex = -1
            onPointSelectedListener?.invoke(-1, null)
            onMapSegmentLineSelectedListener?.invoke(-1, null, null)
            invalidate()
        }
    }

    fun enterEditMode() {
        if (selectedPointIndex in pointsList.indices) {
            isEditMode = true
            invalidate()
        }
    }

    fun exitEditMode() {
        isEditMode = false
        invalidate()
    }

    fun addPointOnSelectedSegment() {
        val i = selectedSegmentLineIndex
        if (i in 0 until pointsList.size - 1) {
            val pA = pointsList[i]
            val pB = pointsList[i + 1]

            val lat = (pA.latitude + pB.latitude) / 2.0
            val lon = (pA.longitude + pB.longitude) / 2.0
            val time = Instant.ofEpochMilli((pA.instant.toEpochMilli() + pB.instant.toEpochMilli()) / 2)

            val newPoint = GeoPoint(
                instant = time,
                latitude = lat,
                longitude = lon,
                isStop = false,
                isUserCreated = true
            )

            pointsList.add(i + 1, newPoint)
            selectedPointIndex = i + 1
            selectedSegmentLineIndex = -1
            isEditMode = true

            onMapSegmentLineSelectedListener?.invoke(-1, null, null)
            onPointSelectedListener?.invoke(selectedPointIndex, newPoint)
            onPointsChangedListener?.invoke()
            invalidate()
        }
    }

    fun addPointAfterSelected() {
        val idx = selectedPointIndex
        if (idx in pointsList.indices) {
            val current = pointsList[idx]
            val newPoint = if (idx < pointsList.size - 1) {
                val next = pointsList[idx + 1]
                val lat = (current.latitude + next.latitude) / 2.0
                val lon = (current.longitude + next.longitude) / 2.0
                val time = Instant.ofEpochMilli((current.instant.toEpochMilli() + next.instant.toEpochMilli()) / 2)
                GeoPoint(time, lat, lon, isStop = false, isUserCreated = true)
            } else {
                val lat = current.latitude
                val lon = current.longitude + 0.001
                val time = current.instant.plusSeconds(60)
                GeoPoint(time, lat, lon, isStop = false, isUserCreated = true)
            }
            pointsList.add(idx + 1, newPoint)
            selectedPointIndex = idx + 1
            selectedSegmentLineIndex = -1
            isEditMode = true

            onPointSelectedListener?.invoke(selectedPointIndex, newPoint)
            onMapSegmentLineSelectedListener?.invoke(-1, null, null)
            onPointsChangedListener?.invoke()
            invalidate()
        }
    }

    fun deleteSelectedPoint() {
        if (selectedPointIndex in pointsList.indices) {
            pointsList.removeAt(selectedPointIndex)
            selectedPointIndex = -1
            isEditMode = false
            onPointSelectedListener?.invoke(-1, null)
            onPointsChangedListener?.invoke()
            invalidate()
        }
    }

    fun toggleSelectedPointStop() {
        if (selectedPointIndex in pointsList.indices) {
            val p = pointsList[selectedPointIndex]
            pointsList[selectedPointIndex] = p.copy(isStop = !p.isStop)
            onPointSelectedListener?.invoke(selectedPointIndex, pointsList[selectedPointIndex])
            onPointsChangedListener?.invoke()
            invalidate()
        }
    }

    private fun resequenceTimestamps() {
        if (pointsList.size <= 1) return
        val sortedTimestamps = pointsList.map { it.instant }.sorted()
        for (i in pointsList.indices) {
            pointsList[i] = pointsList[i].copy(instant = sortedTimestamps[i])
        }
    }

    fun movePointLeft(idx: Int) {
        if (idx <= 0 || idx >= pointsList.size) return
        val temp = pointsList[idx]
        pointsList[idx] = pointsList[idx - 1]
        pointsList[idx - 1] = temp
        
        resequenceTimestamps()
        selectedPointIndex = idx - 1
        
        onPointSelectedListener?.invoke(selectedPointIndex, pointsList[selectedPointIndex])
        onPointsChangedListener?.invoke()
        invalidate()
    }

    fun movePointRight(idx: Int) {
        if (idx < 0 || idx >= pointsList.size - 1) return
        val temp = pointsList[idx]
        pointsList[idx] = pointsList[idx + 1]
        pointsList[idx + 1] = temp
        
        resequenceTimestamps()
        selectedPointIndex = idx + 1
        
        onPointSelectedListener?.invoke(selectedPointIndex, pointsList[selectedPointIndex])
        onPointsChangedListener?.invoke()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!scope.coroutineContext[kotlinx.coroutines.Job]!!.isActive) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        }
    }

    override fun onDetachedFromWindow() {
        scope.cancel()
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleGestureDetector.onTouchEvent(event)
        if (scaleGestureDetector.isInProgress) return true

        val x = event.x
        val y = event.y

        val count = 1 shl zoom
        val spanX = width.toDouble() / (256.0 * count)
        val spanY = height.toDouble() / (256.0 * count)
        val minX = centerX - spanX / 2.0
        val minY = centerY - spanY / 2.0

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                startTouchX = x
                startTouchY = y
                lastTouchX = x
                lastTouchY = y
                touchStartTime = System.currentTimeMillis()
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = x - lastTouchX
                val dy = y - lastTouchY

                if (isEditMode && selectedPointIndex in pointsList.indices) {
                    val currentPoint = pointsList[selectedPointIndex]
                    val px = minX + (x.toDouble() / width) * spanX
                    val py = minY + (y.toDouble() / height) * spanY
                    val geo = worldToGeo(px, py, currentPoint.instant)
                    pointsList[selectedPointIndex] = geo.copy(
                        isStop = currentPoint.isStop,
                        isUserCreated = currentPoint.isUserCreated
                    )
                    invalidate()
                } else {
                    centerX -= dx.toDouble() / (256.0 * count)
                    centerY -= dy.toDouble() / (256.0 * count)
                    invalidate()
                }
                lastTouchX = x
                lastTouchY = y
            }

            MotionEvent.ACTION_UP -> {
                val duration = System.currentTimeMillis() - touchStartTime
                val dist = sqrt((x - startTouchX) * (x - startTouchX) + (y - startTouchY) * (y - startTouchY))

                if (duration < 300 && dist < 10) {
                    if (isEditMode) return true

                    val touchRadiusPx = 28f * resources.displayMetrics.density

                    // 1. Check point selection
                    var nearestIndex = -1
                    var minDistance = Double.MAX_VALUE

                    for (idx in pointsList.indices) {
                        val proj = WebMercator.project(pointsList[idx])
                        val sx = ((proj.x - minX) / spanX * width).toFloat()
                        val sy = ((proj.y - minY) / spanY * height).toFloat()
                        val d = sqrt((sx - x) * (sx - x) + (sy - y) * (sy - y)).toDouble()
                        if (d < touchRadiusPx && d < minDistance) {
                            minDistance = d
                            nearestIndex = idx
                        }
                    }

                    if (nearestIndex != -1) {
                        selectPoint(nearestIndex)
                        return true
                    }

                    // 2. Check segment line selection
                    var nearestLineIndex = -1
                    var minLineDistance = Double.MAX_VALUE
                    val lineTouchRadiusPx = 20f * resources.displayMetrics.density

                    for (i in 0 until pointsList.size - 1) {
                        val projA = WebMercator.project(pointsList[i])
                        val ax = ((projA.x - minX) / spanX * width).toFloat()
                        val ay = ((projA.y - minY) / spanY * height).toFloat()

                        val projB = WebMercator.project(pointsList[i + 1])
                        val bx = ((projB.x - minX) / spanX * width).toFloat()
                        val by = ((projB.y - minY) / spanY * height).toFloat()

                        val d = distanceToSegment(x.toDouble(), y.toDouble(), ax.toDouble(), ay.toDouble(), bx.toDouble(), by.toDouble())
                        if (d < lineTouchRadiusPx && d < minLineDistance) {
                            minLineDistance = d
                            nearestLineIndex = i
                        }
                    }

                    if (nearestLineIndex != -1) {
                        selectedSegmentLineIndex = nearestLineIndex
                        selectedPointIndex = -1
                        onPointSelectedListener?.invoke(-1, null)
                        onMapSegmentLineSelectedListener?.invoke(
                            selectedSegmentLineIndex,
                            pointsList[selectedSegmentLineIndex],
                            pointsList[selectedSegmentLineIndex + 1]
                        )
                        invalidate()
                        return true
                    }

                    // Clicked empty space: clear selection
                    selectedPointIndex = -1
                    selectedSegmentLineIndex = -1
                    onPointSelectedListener?.invoke(-1, null)
                    onMapSegmentLineSelectedListener?.invoke(-1, null, null)
                    invalidate()
                } else if (isEditMode) {
                    onPointsChangedListener?.invoke()
                }
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val count = 1 shl zoom
        val spanX = width.toDouble() / (256.0 * count)
        val spanY = height.toDouble() / (256.0 * count)
        val minX = centerX - spanX / 2.0
        val maxX = centerX + spanX / 2.0
        val minY = centerY - spanY / 2.0
        val maxY = centerY + spanY / 2.0

        // 1. Draw Map Tiles
        val xMin = floor(minX * count).toInt()
        val xMax = floor(maxX * count).toInt()
        val yMin = floor(minY * count).toInt().coerceIn(0, count - 1)
        val yMax = floor(maxY * count).toInt().coerceIn(0, count - 1)

        val visibleTiles = buildList {
            for (worldX in xMin..xMax) {
                val normalizedX = ((worldX % count) + count) % count
                for (y in yMin..yMax) add(VisibleTile(TileId(zoom, normalizedX, y), worldX))
            }
        }

        visibleTiles.forEach { tile ->
            val cached = tiles.cached(tile.id)
            if (cached != null) {
                val leftWorld = tile.worldX.toDouble() / count
                val rightWorld = (tile.worldX + 1).toDouble() / count
                val topWorld = tile.id.y.toDouble() / count
                val bottomWorld = (tile.id.y + 1).toDouble() / count
                val left = ((leftWorld - minX) / spanX * width).toFloat()
                val right = ((rightWorld - minX) / spanX * width).toFloat()
                val top = ((topWorld - minY) / spanY * height).toFloat()
                val bottom = ((bottomWorld - minY) / spanY * height).toFloat()
                canvas.drawBitmap(cached, null, RectF(left, top, right + 1, bottom + 1), null)
            } else if (loading.add(tile.id)) {
                scope.launch {
                    tiles.load(tile.id)
                    loading.remove(tile.id)
                    postInvalidate()
                }
            }
        }

        // 2. Draw Entire Route Path
        if (pointsList.size > 1) {
            val path = Path()
            val firstProj = WebMercator.project(pointsList.first())
            val firstSx = ((firstProj.x - minX) / spanX * width).toFloat()
            val firstSy = ((firstProj.y - minY) / spanY * height).toFloat()
            path.moveTo(firstSx, firstSy)

            for (i in 1 until pointsList.size) {
                val proj = WebMercator.project(pointsList[i])
                val sx = ((proj.x - minX) / spanX * width).toFloat()
                val sy = ((proj.y - minY) / spanY * height).toFloat()
                path.lineTo(sx, sy)
            }
            canvas.drawPath(path, routePaint)

            // Draw Segment Line Highlight in Point Editor
            val lineIdx = selectedSegmentLineIndex
            if (lineIdx in 0 until pointsList.size - 1) {
                val pA = WebMercator.project(pointsList[lineIdx])
                val ax = ((pA.x - minX) / spanX * width).toFloat()
                val ay = ((pA.y - minY) / spanY * height).toFloat()

                val pB = WebMercator.project(pointsList[lineIdx + 1])
                val bx = ((pB.x - minX) / spanX * width).toFloat()
                val by = ((pB.y - minY) / spanY * height).toFloat()

                canvas.drawLine(ax, ay, bx, by, selectedSegmentPaint)
            }
        }

        // 3. Draw Points with visual hierarchy and decimation
        val density = resources.displayMetrics.density
        val origRadius = 4f * density
        val userRadius = 6f * density
        val stopRadius = 9f * density
        val selectHaloRadius = 15f * density

        var lastDrawnSx = -1000f
        var lastDrawnSy = -1000f
        val minDrawSpacing = 16f * density

        pointsList.forEachIndexed { idx, point ->
            val proj = WebMercator.project(point)
            val sx = ((proj.x - minX) / spanX * width).toFloat()
            val sy = ((proj.y - minY) / spanY * height).toFloat()

            val isSelected = (idx == selectedPointIndex)
            val isDrawRequired = isSelected || point.isStop || point.isUserCreated || idx == 0 || idx == pointsList.lastIndex

            val dist = sqrt((sx - lastDrawnSx) * (sx - lastDrawnSx) + (sy - lastDrawnSy) * (sy - lastDrawnSy))
            if (isDrawRequired || dist >= minDrawSpacing) {
                lastDrawnSx = sx
                lastDrawnSy = sy

                if (isSelected) {
                    canvas.drawCircle(sx, sy, selectHaloRadius, selectedHaloPaint)
                }

                if (point.isStop) {
                    canvas.drawCircle(sx, sy, stopRadius, stopPaint)
                    canvas.drawCircle(sx, sy, stopRadius, whiteBorderPaint)
                } else if (point.isUserCreated) {
                    canvas.drawCircle(sx, sy, userRadius, userCreatedPointPaint)
                    canvas.drawCircle(sx, sy, userRadius, whiteBorderPaint)
                } else {
                    canvas.drawCircle(sx, sy, origRadius, originalPointPaint)
                    canvas.drawCircle(sx, sy, origRadius, whiteBorderPaint)
                }
            }
        }
    }

    private fun distanceToSegment(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        if (dx == 0.0 && dy == 0.0) {
            val rx = px - ax
            val ry = py - ay
            return sqrt(rx * rx + ry * ry)
        }
        val t = ((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy)
        val clampedT = t.coerceIn(0.0, 1.0)
        val nearestX = ax + clampedT * dx
        val nearestY = ay + clampedT * dy
        val rx = px - nearestX
        val ry = py - nearestY
        return sqrt(rx * rx + ry * ry)
    }

    private fun worldToGeo(x: Double, y: Double, time: Instant): GeoPoint {
        val longitude = x * 360.0 - 180.0
        val e = Math.exp((0.5 - y) * (4.0 * Math.PI))
        val sinLat = (e - 1.0) / (e + 1.0)
        val latitude = Math.toDegrees(asin(sinLat.coerceIn(-1.0, 1.0)))
        return GeoPoint(time, latitude, longitude)
    }
}
