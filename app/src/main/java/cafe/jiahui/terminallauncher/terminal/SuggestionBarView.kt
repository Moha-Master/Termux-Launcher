package cafe.jiahui.terminallauncher.terminal

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.OvershootInterpolator
import cafe.jiahui.terminallauncher.model.ChipEntry
import com.termux.terminal.WcWidth

class SuggestionBarView(
    context: Context,
    private val textSize: Int,
    typeface: Typeface,
    chipTextColor: Int = Color.WHITE,
    private val firstChipColor: Int = 0xFF00796B.toInt(),
    private val defaultChipColor: Int = 0xFF424242.toInt(),
    private val onChipClick: (ChipEntry) -> Unit,
    private val onLongPress: ((ChipEntry) -> Unit)? = null,
) : View(context) {

    private val fontPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        this.textSize = this@SuggestionBarView.textSize.toFloat()
        color = chipTextColor
    }

    private val fontWidth: Float = run {
        val bounds = android.graphics.Rect()
        fontPaint.getTextBounds("M", 0, 1, bounds)
        bounds.width().toFloat()
    }

    private val fontHeight: Float = fontPaint.fontMetrics.run { descent - ascent }

    private val chipPaddingH: Float = fontWidth * 0.8f
    private val chipPaddingV: Float = fontWidth * 0.3f
    private val chipSpacing: Float = fontWidth * 2f
    private val chipCornerRadius: Float = fontWidth * 0.6f

    private val chipBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private data class ChipRect(val entry: ChipEntry, val left: Float, val right: Float, val isFirst: Boolean)

    private var chipEntries: List<ChipEntry> = emptyList()
    private var chipRects: List<ChipRect> = emptyList()
    private var scrollX: Float = 0f
    private var maxScroll: Float = 0f
    private var velocityTracker: VelocityTracker? = null

    private var downX = 0f
    private var downY = 0f
    private var isDragging = false
    private var longPressFired = false
    private var longPressChip: ChipEntry? = null

    private val flingAnimator = android.animation.ValueAnimator().apply {
        duration = 350
        interpolator = OvershootInterpolator(1.0f)
    }

    private val longPressRunnable = Runnable {
        longPressFired = true
        longPressChip?.let { onLongPress?.invoke(it) }
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, (fontHeight + chipPaddingV * 2).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutChips()
    }

    fun setChips(newChips: List<ChipEntry>) {
        if (newChips === chipEntries) return
        chipEntries = newChips
        scrollX = 0f
        layoutChips()
        invalidate()
    }

    private fun layoutChips() {
        if (width == 0 || chipEntries.isEmpty()) {
            chipRects = emptyList()
            maxScroll = 0f
            return
        }
        val result = mutableListOf<ChipRect>()
        var x = chipSpacing
        for (chip in chipEntries) {
            val tw = measureText(chip.label)
            val chipW = tw + chipPaddingH * 2
            val isFirst = result.isEmpty()
            result.add(ChipRect(chip, x, x + chipW, isFirst))
            x += chipW + chipSpacing
        }
        chipRects = result
        maxScroll = (x - width).coerceAtLeast(0f)
        scrollX = scrollX.coerceIn(0f, maxScroll)
    }

    private fun measureText(text: String): Float {
        var w = 0f
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            w += fontWidth * WcWidth.width(cp)
            i += Character.charCount(cp)
        }
        return w
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())

        for (chip in chipRects) {
            val left = chip.left - scrollX
            val right = chip.right - scrollX
            if (right < 0 || left > width) continue

            val top = chipPaddingV * 0.5f
            val bottom = height - chipPaddingV * 0.5f
            val rect = RectF(left, top, right, bottom)

            chipBgPaint.color = if (chip.isFirst) firstChipColor else defaultChipColor
            canvas.drawRoundRect(rect, chipCornerRadius, chipCornerRadius, chipBgPaint)

            val textY = height / 2f - (fontPaint.ascent() + fontPaint.descent()) / 2f
            canvas.drawText(chip.entry.label, left + chipPaddingH, textY, fontPaint)
        }

        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain()
                velocityTracker?.addMovement(event)
                flingAnimator.cancel()

                downX = event.x
                downY = event.y
                isDragging = false
                longPressFired = false

                longPressChip = hitTest(event.x)
                longPressChip?.let {
                    postDelayed(longPressRunnable, 600L)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)

                val dx = event.x - downX
                val dy = event.y - downY

                if (!isDragging && (dx * dx + dy * dy) > touchSlop * touchSlop) {
                    isDragging = true
                    removeCallbacks(longPressRunnable)
                    longPressChip = null
                }

                if (isDragging) {
                    scrollX = (scrollX - dx).coerceIn(0f, maxScroll)
                    downX = event.x
                    downY = event.y
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                velocityTracker?.addMovement(event)
                velocityTracker?.computeCurrentVelocity(1000)
                val vx = velocityTracker?.xVelocity ?: 0f

                if (isDragging && Math.abs(vx) > 300) {
                    val target = (scrollX - vx * 0.3f).coerceIn(0f, maxScroll)
                    flingAnimator.cancel()
                    flingAnimator.setFloatValues(scrollX, target)
                    flingAnimator.addUpdateListener {
                        scrollX = it.animatedValue as Float
                        invalidate()
                    }
                    flingAnimator.start()
                } else if (!isDragging && !longPressFired) {
                    hitTest(event.x)?.let { onChipClick(it) }
                }

                velocityTracker?.recycle()
                velocityTracker = null
                longPressChip = null
                longPressFired = false
                isDragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                velocityTracker?.recycle()
                velocityTracker = null
                longPressChip = null
                longPressFired = false
                isDragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun hitTest(x: Float): ChipEntry? {
        val adjustedX = x + scrollX
        val col = (adjustedX / fontWidth).toInt()
        return chipRects.firstOrNull {
            col >= (it.left / fontWidth).toInt() && col < (it.right / fontWidth).toInt()
        }?.entry
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
