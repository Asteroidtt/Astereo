package com.example.mplayer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

class PeqCurveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {
    var onBandChanged: ((Int, PeqBandModel) -> Unit)? = null
    var onActiveBandChanged: ((Int) -> Unit)? = null

    private val bands = mutableListOf<PeqBandModel>()
    private var activeBandIndex = 0
    private var globalGainDb = 0f
    private var draggingBandIndex = -1

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.surface_outline)
        strokeWidth = dp(1f)
    }
    private val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent_cyan)
        strokeWidth = dp(2.5f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text_secondary)
        textSize = sp(9f)
    }
    private val nodeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.white)
        textSize = sp(9f)
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create(
            android.graphics.Typeface.DEFAULT,
            android.graphics.Typeface.BOLD,
        )
    }

    init {
        contentDescription = context.getString(R.string.peq_curve_description)
        isFocusable = true
    }

    fun setBands(value: List<PeqBandModel>, activeIndex: Int = activeBandIndex) {
        bands.clear()
        bands.addAll(value)
        activeBandIndex = activeIndex.coerceIn(0, (bands.size - 1).coerceAtLeast(0))
        invalidate()
    }

    fun setGlobalGain(gainDb: Float) {
        globalGainDb = gainDb.coerceIn(MIN_DB, MAX_DB)
        invalidate()
    }

    fun setActiveBand(index: Int) {
        if (bands.isEmpty()) return
        activeBandIndex = index.coerceIn(0, bands.lastIndex)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val plot = Plot(
            left = paddingLeft + dp(42f),
            top = paddingTop + dp(12f),
            right = width - paddingRight - dp(8f),
            bottom = height - paddingBottom - dp(28f),
        )
        if (plot.right <= plot.left || plot.bottom <= plot.top) return

        drawGrid(canvas, plot)
        drawResponseCurve(canvas, plot)
        drawBandNodes(canvas, plot)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                draggingBandIndex = findNearestBand(event.x, event.y)
                if (draggingBandIndex == -1) return false
                activeBandIndex = draggingBandIndex
                onActiveBandChanged?.invoke(activeBandIndex)
                parent?.requestDisallowInterceptTouchEvent(true)
                updateDraggedBand(event.x, event.y)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (draggingBandIndex == -1) return false
                updateDraggedBand(event.x, event.y)
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (draggingBandIndex == -1) return false
                updateDraggedBand(event.x, event.y)
                draggingBandIndex = -1
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                draggingBandIndex = -1
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun drawGrid(canvas: Canvas, plot: Plot) {
        val dbTicks = floatArrayOf(MAX_DB, 6f, 0f, -6f, MIN_DB)
        dbTicks.forEach { db ->
            val y = yForGain(db, plot)
            canvas.drawLine(plot.left, y, plot.right, y, gridPaint)
            labelPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(
                "${db.toInt()} dB",
                plot.left - dp(6f),
                y + labelPaint.textSize * 0.35f,
                labelPaint,
            )
        }

        FREQUENCY_TICKS.forEachIndexed { index, frequency ->
            val x = xForFrequency(frequency.toFloat(), plot)
            canvas.drawLine(x, plot.top, x, plot.bottom, gridPaint)
            labelPaint.textAlign = when (index) {
                0 -> Paint.Align.LEFT
                FREQUENCY_TICKS.lastIndex -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            canvas.drawText(
                formatFrequency(frequency),
                x,
                plot.bottom + dp(17f),
                labelPaint,
            )
        }
    }

    private fun drawResponseCurve(canvas: Canvas, plot: Plot) {
        if (bands.isEmpty()) return
        val pointCount = 360
        val logMin = ln(MIN_FREQUENCY.toDouble())
        val logRange = ln(MAX_FREQUENCY.toDouble()) - logMin
        val path = Path()
        var previousX = 0f
        var previousY = 0f
        var currentX = 0f
        var currentY = 0f

        for (index in 0..pointCount) {
            val ratio = index.toDouble() / pointCount
            val frequency = exp(logMin + ratio * logRange).toFloat()
            val gain = (globalGainDb + bands.sumOf {
                responseForBand(it, frequency).toDouble()
            }.toFloat()).coerceIn(MIN_DB, MAX_DB)
            val x = plot.left + ratio.toFloat() * (plot.right - plot.left)
            val y = yForGain(gain, plot)
            when (index) {
                0 -> path.moveTo(x, y)
                1 -> {
                    previousX = plot.left
                    previousY = yForGain(
                        (globalGainDb + bands.sumOf {
                            responseForBand(it, MIN_FREQUENCY).toDouble()
                        }.toFloat()).coerceIn(MIN_DB, MAX_DB),
                        plot,
                    )
                    currentX = x
                    currentY = y
                }

                else -> {
                    val midpointX = (previousX + currentX) / 2f
                    val midpointY = (previousY + currentY) / 2f
                    path.quadTo(previousX, previousY, midpointX, midpointY)
                    previousX = currentX
                    previousY = currentY
                    currentX = x
                    currentY = y
                }
            }
        }
        path.lineTo(currentX, currentY)
        path.lineTo(plot.right, yForGain(
            (globalGainDb + bands.sumOf {
                responseForBand(it, MAX_FREQUENCY).toDouble()
            }.toFloat()).coerceIn(MIN_DB, MAX_DB),
            plot,
        ))
        canvas.drawPath(path, curvePaint)
    }

    private fun drawBandNodes(canvas: Canvas, plot: Plot) {
        bands.forEachIndexed { index, band ->
            val x = xForFrequency(band.freqHz, plot)
            val y = yForGain(band.gainDb, plot)
            val isActive = index == activeBandIndex
            nodePaint.color = context.getColor(
                if (isActive) R.color.accent else R.color.peq_node_inactive,
            )
            val nodeRadius = dp(if (isActive) 12f else 10f)
            canvas.drawCircle(x, y, nodeRadius, nodePaint)
            canvas.drawCircle(
                x,
                y,
                nodeRadius,
                curvePaint.apply {
                    color = if (isActive) context.getColor(R.color.accent_cyan) else
                        context.getColor(R.color.surface_outline)
                    style = Paint.Style.STROKE
                    strokeWidth = dp(1.5f)
                },
            )
            canvas.drawText(
                band.index.toString(),
                x,
                y + nodeTextPaint.textSize * 0.35f,
                nodeTextPaint,
            )
        }
        curvePaint.style = Paint.Style.STROKE
        curvePaint.color = context.getColor(R.color.accent_cyan)
        curvePaint.strokeWidth = dp(2.5f)
    }

    private fun findNearestBand(touchX: Float, touchY: Float): Int {
        if (bands.isEmpty()) return -1
        val plot = Plot(
            left = paddingLeft + dp(42f),
            top = paddingTop + dp(12f),
            right = width - paddingRight - dp(8f),
            bottom = height - paddingBottom - dp(28f),
        )
        val maxDistance = dp(24f) * dp(24f)
        var nearest = -1
        var nearestDistance = maxDistance
        bands.forEachIndexed { index, band ->
            val dx = xForFrequency(band.freqHz, plot) - touchX
            val dy = yForGain(band.gainDb, plot) - touchY
            val distance = dx * dx + dy * dy
            if (distance <= nearestDistance) {
                nearest = index
                nearestDistance = distance
            }
        }
        return nearest
    }

    private fun updateDraggedBand(touchX: Float, touchY: Float) {
        val plot = Plot(
            left = paddingLeft + dp(42f),
            top = paddingTop + dp(12f),
            right = width - paddingRight - dp(8f),
            bottom = height - paddingBottom - dp(28f),
        )
        if (draggingBandIndex !in bands.indices) return
        val frequencyRatio =
            ((touchX - plot.left) / (plot.right - plot.left)).coerceIn(0f, 1f)
        val frequency = exp(
            ln(MIN_FREQUENCY.toDouble()) +
                frequencyRatio * (ln(MAX_FREQUENCY.toDouble()) - ln(MIN_FREQUENCY.toDouble())),
        ).toFloat()
        val gain = (
            MAX_DB - (touchY - plot.top) / (plot.bottom - plot.top) * (MAX_DB - MIN_DB)
            ).coerceIn(MIN_DB, MAX_DB)
        val updated = bands[draggingBandIndex].copy(freqHz = frequency, gainDb = gain)
        bands[draggingBandIndex] = updated
        onBandChanged?.invoke(draggingBandIndex, updated)
        invalidate()
    }

    private fun responseForBand(band: PeqBandModel, frequency: Float): Float {
        val center = band.freqHz.coerceIn(MIN_FREQUENCY, MAX_FREQUENCY)
        val ratio = (frequency / center).toDouble().coerceAtLeast(0.000001)
        val q = band.qFactor.coerceIn(0.1f, 10f).toDouble()
        val slope = (q * 2.0).coerceIn(0.2, 20.0)
        return when (band.filterType) {
            PeqFilterType.P,
            PeqFilterType.BP,
            -> {
                val octaves = ln(ratio) / LN_2
                val width = 1.0 / q
                (band.gainDb * exp(-0.5 * (octaves / width).pow(2.0))).toFloat()
            }

            PeqFilterType.LS -> (band.gainDb / (1.0 + ratio.pow(slope))).toFloat()
            PeqFilterType.HS -> (band.gainDb / (1.0 + (1.0 / ratio).pow(slope))).toFloat()
            PeqFilterType.LP -> {
                val lowPassWeight = 1.0 / (1.0 + ratio.pow(4.0))
                (band.gainDb * lowPassWeight - 10.0 * ln(1.0 + ratio.pow(4.0)) / LN_10)
                    .toFloat()
            }

            PeqFilterType.HP -> {
                val highPassWeight = 1.0 / (1.0 + (1.0 / ratio).pow(4.0))
                (
                    band.gainDb * highPassWeight -
                        10.0 * ln(1.0 + (1.0 / ratio).pow(4.0)) / LN_10
                    ).toFloat()
            }

            PeqFilterType.AP -> 0f
        }
    }

    private fun xForFrequency(frequency: Float, plot: Plot): Float {
        val ratio = (ln(frequency.coerceIn(MIN_FREQUENCY, MAX_FREQUENCY).toDouble()) -
            ln(MIN_FREQUENCY.toDouble())) /
            (ln(MAX_FREQUENCY.toDouble()) - ln(MIN_FREQUENCY.toDouble()))
        return plot.left + ratio.toFloat() * (plot.right - plot.left)
    }

    private fun yForGain(gain: Float, plot: Plot): Float {
        val ratio = (MAX_DB - gain.coerceIn(MIN_DB, MAX_DB)) / (MAX_DB - MIN_DB)
        return plot.top + ratio * (plot.bottom - plot.top)
    }

    private fun formatFrequency(frequency: Int): String =
        if (frequency >= 1_000) "${frequency / 1_000}k" else frequency.toString()

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private data class Plot(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    )

    private companion object {
        const val MIN_FREQUENCY = 20f
        const val MAX_FREQUENCY = 20_000f
        const val MIN_DB = -12f
        const val MAX_DB = 12f
        const val LN_2 = 0.6931471805599453
        const val LN_10 = 2.302585092994046
        val FREQUENCY_TICKS = intArrayOf(
            20, 50, 100, 200, 500, 1_000, 2_000, 5_000, 10_000, 20_000,
        )
    }
}
