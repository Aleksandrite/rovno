package ru.rovno.finance

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

internal fun blendColor(a: Int, b: Int, t: Float): Int {
    fun channel(x: Int, y: Int) = (x + (y - x) * t).roundToInt()
    return Color.argb(channel(Color.alpha(a), Color.alpha(b)), channel(Color.red(a), Color.red(b)),
        channel(Color.green(a), Color.green(b)), channel(Color.blue(a), Color.blue(b)))
}

// One highlight behind the labels. Recompute its geometry on draw so resizing,
// font scaling and unequal rounded child widths cannot displace the selection.
internal open class SegmentRow(context: Context, radius: Int = if (context.sectionStyle) 12 else 26) : LinearLayout(context) {
    private val corner = radius.dp.toFloat()
    private val highlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (context.sectionStyle) 0xff393b50.toInt() else if (darkTheme) 0xff505052.toInt() else surface
    }
    private val active = if (context.sectionStyle) FinanceStyle.accent else ink
    private val inactive = context.sectionColor(muted)
    private var motion: ValueAnimator? = null
    private var selected = -1
    internal var position = -1f
        private set

    init {
        gravity = Gravity.CENTER_VERTICAL
        isBaselineAligned = false
    }

    protected open fun titleAt(index: Int) = getChildAt(index) as TextView

    // A month/year change rebuilds the page while the highlight is moving.
    fun continueFrom(old: SegmentRow) {
        if (old.motion?.isRunning != true || old.childCount != childCount || old.selected != selected) return
        position = old.position
        for (i in 0 until childCount) titleAt(i).setTextColor(old.titleAt(i).currentTextColor)
        slide(selected, (220L - old.motion!!.currentPlayTime).coerceAtLeast(1L))
    }

    fun select(index: Int) {
        if (index == selected) return
        motion?.cancel()
        selected = index
        for (i in 0 until childCount) getChildAt(i).isSelected = i == index
        if (!isLaidOut || !isAttachedToWindow || position < 0 || !ValueAnimator.areAnimatorsEnabled()) {
            settle()
            return
        }
        slide(index, 220L)
    }

    private fun slide(index: Int, millis: Long) {
        val start = position
        val colors = IntArray(childCount) { titleAt(it).currentTextColor }
        motion = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = millis
            interpolator = PathInterpolator(.2f, 0f, .2f, 1f)
            addUpdateListener { frame ->
                val t = frame.animatedFraction
                position = start + (index - start) * t
                for (i in colors.indices) titleAt(i).setTextColor(blendColor(colors[i], if (i == index) active else inactive, t))
                invalidate()
            }
            start()
        }
    }

    private fun settle() {
        position = selected.toFloat()
        for (i in 0 until childCount) titleAt(i).setTextColor(if (i == selected) active else inactive)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        motion?.cancel()
        motion = null
        settle()
        super.onDetachedFromWindow()
    }

    override fun dispatchDraw(canvas: Canvas) {
        val i = position.toInt()
        if (i in 0 until childCount) {
            val a = getChildAt(i)
            val b = getChildAt(minOf(i + 1, childCount - 1))
            val t = position - i
            canvas.drawRoundRect(a.left + (b.left - a.left) * t, a.top + (b.top - a.top) * t,
                a.right + (b.right - a.right) * t, a.bottom + (b.bottom - a.bottom) * t, corner, corner, highlight)
        }
        super.dispatchDraw(canvas)
    }
}
