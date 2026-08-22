package dev.mahlernim.timelinevisualizer.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import dev.mahlernim.timelinevisualizer.model.GeoPoint
import kotlin.math.sqrt

class TimelineKeyframesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private var points: List<GeoPoint> = emptyList()
    var selectedIndex: Int = -1
        private set

    // Layout configuration (scaled by screen density)
    private val density = resources.displayMetrics.density
    private val spacingPx = 48f * density
    private val paddingStartPx = 32f * density
    private val paddingEndPx = 32f * density
    private val trackYPx = 25f * density

    // Paints
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(220, 220, 225)
        style = Paint.Style.STROKE
        strokeWidth = 4f * density
    }

    private val origNodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(28, 28, 30)
        style = Paint.Style.FILL
    }

    private val userNodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0, 122, 255)
        style = Paint.Style.FILL
    }

    private val stopNodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(233, 0, 100)
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(120, 0, 122, 255)
        style = Paint.Style.FILL
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(100, 100, 105)
        textSize = 10f * density
        textAlign = Paint.Align.CENTER
        style = Paint.Style.FILL
    }

    private val selectedLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(28, 28, 30)
        textSize = 10.5f * density
        textAlign = Paint.Align.CENTER
        style = Paint.Style.FILL
        isFakeBoldText = true
    }

    // Callback
    var onKeyframeSelectedListener: ((index: Int) -> Unit)? = null

    fun setPoints(newPoints: List<GeoPoint>, selectedIdx: Int) {
        this.points = newPoints
        this.selectedIndex = selectedIdx

        // Adjust view width dynamically
        val totalSpacing = if (points.size > 1) (points.size - 1) * spacingPx else 0f
        val calculatedWidth = (paddingStartPx + paddingEndPx + totalSpacing).toInt()
        val currentLp = layoutParams
        if (currentLp != null && currentLp.width != calculatedWidth) {
            currentLp.width = calculatedWidth
            layoutParams = currentLp
        }
        requestLayout()
        invalidate()
    }

    fun selectKeyframe(idx: Int) {
        if (idx in points.indices) {
            selectedIndex = idx
            invalidate()
        }
    }

    fun getXForIndex(idx: Int): Float {
        return paddingStartPx + idx * spacingPx
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredHeight = (50f * density).toInt()
        val height = resolveSize(desiredHeight, heightMeasureSpec)
        
        val totalSpacing = if (points.size > 1) (points.size - 1) * spacingPx else 0f
        val desiredWidth = (paddingStartPx + paddingEndPx + totalSpacing).toInt()
        val width = resolveSize(desiredWidth, widthMeasureSpec)
        
        setMeasuredDimension(width, height)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val tx = event.x
            val ty = event.y

            val touchRadius = 24f * density
            var clickedIndex = -1
            for (i in points.indices) {
                val nx = getXForIndex(i)
                val ny = trackYPx
                val dist = sqrt((tx - nx) * (tx - nx) + (ty - ny) * (ty - ny))
                if (dist < touchRadius) {
                    clickedIndex = i
                    break
                }
            }

            if (clickedIndex != -1) {
                onKeyframeSelectedListener?.invoke(clickedIndex)
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (points.isEmpty()) return

        val nodeRadius = 6f * density
        val stopRadius = 9f * density
        val haloRadius = 15f * density

        // 1. Draw track line
        if (points.size > 1) {
            val startX = getXForIndex(0)
            val endX = getXForIndex(points.size - 1)
            canvas.drawLine(startX, trackYPx, endX, trackYPx, trackPaint)
        }

        // 2. Draw keyframe nodes
        points.forEachIndexed { i, p ->
            val nx = getXForIndex(i)
            val ny = trackYPx

            // Halo for selected point
            if (i == selectedIndex) {
                canvas.drawCircle(nx, ny, haloRadius, haloPaint)
            }

            // Draw circle based on point type
            val activeRadius = if (p.isStop) stopRadius else nodeRadius
            val activePaint = when {
                p.isStop -> stopNodePaint
                p.isUserCreated -> userNodePaint
                else -> origNodePaint
            }

            canvas.drawCircle(nx, ny, activeRadius, activePaint)
            canvas.drawCircle(nx, ny, activeRadius, borderPaint)

            // Draw keyframe index label under node
            val label = (i + 1).toString()
            val textPaint = if (i == selectedIndex) selectedLabelPaint else labelPaint
            canvas.drawText(label, nx, trackYPx + 20f * density, textPaint)
        }
    }
}
