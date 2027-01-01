package ru.rovno.finance

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

internal data class Slice(val color: Int, val fraction: Float)

/** Labels and percentages live in the legend so even tiny segments remain readable. */
internal class Ring(context: Context, private val slices: List<Slice>) : View(context) {
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val outer = minOf(cx, cy)
        brush.strokeWidth = outer * .24f
        val r = outer - brush.strokeWidth / 2
        var angle = -90f
        for (slice in slices) {
            val sweep = 360f * slice.fraction
            brush.color = slice.color
            canvas.drawArc(cx-r, cy-r, cx+r, cy+r, angle, sweep, false, brush)
            angle += sweep
        }
    }
}
