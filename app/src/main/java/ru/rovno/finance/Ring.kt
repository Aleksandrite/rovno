package ru.rovno.finance

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.*

internal data class Slice(val color: Int, val fraction: Float, val icon: String)

internal class Ring(context: Context, private val slices: List<Slice>) : View(context) {
    private val glyphs=slices.associate { it.icon to requireNotNull(context.getDrawable(categoryArt(it.icon).drawable)) }
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()
    private val occupied = mutableListOf<RectF>()

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val outer = minOf(cx - 36.dp, cy - 25.dp)
        if (outer < 36.dp) return
        val band = outer * .31f
        val r = outer - band / 2
        rect.set(cx-r, cy-r, cx+r, cy+r)
        var angle = -90f
        brush.style = Paint.Style.STROKE
        for (slice in slices) {
            val sweep = slice.fraction * 360f
            for (i in 1..5) {
                brush.strokeWidth = band + i * 5.dp
                brush.color = tint(slice.color, 6)
                canvas.drawArc(rect, angle, sweep, false, brush)
            }
            brush.strokeWidth = band
            brush.color = slice.color
            canvas.drawArc(rect, angle, sweep, false, brush)
            angle += sweep
        }
        occupied.clear()
        angle = -90f
        brush.style = Paint.Style.FILL
        for (slice in slices) {
            val sweep = slice.fraction * 360f
            val mid = Math.toRadians((angle + sweep / 2).toDouble())
            val label = "${(slice.fraction * 100).roundToInt()}%"
            text.textSize = 12.dp.toFloat()
            val x = cx + (outer + 17.dp) * cos(mid).toFloat()
            val y = cy + (outer + 15.dp) * sin(mid).toFloat()
            val half = text.measureText(label) / 2f + 2.dp
            val area = RectF(x-half,y-8.dp,x+half,y+8.dp)
            if (slice.fraction >= .01f && occupied.none { RectF.intersects(it,area) }) {
                occupied.add(area)
                text.color = muted
                canvas.drawText(label,x,y-(text.ascent()+text.descent())/2,text)
            }
            // Keep each symbol inside its own angular span, including across the 12 o'clock seam.
            val diameter = minOf(band, 1.94f * r * sin(Math.toRadians(minOf(180f,sweep).toDouble()/2)).toFloat())
            if (diameter >= 13.dp) {
                val a = Math.toRadians((angle + sweep - Math.toDegrees(asin((diameter / (2*r)).toDouble()))).toDouble())
                canvas.save()
                canvas.translate(cx + r*cos(a).toFloat(), cy + r*sin(a).toFloat())
                val radius=(diameter*.39f).roundToInt()
                glyphs.getValue(slice.icon).apply {
                    setBounds(-radius,-radius,radius,radius)
                    draw(canvas)
                }
                canvas.restore()
            }
            angle += sweep
        }
    }
}

internal fun Context.categoryBadge(slice: Slice) =
    FinanceGlass(this,slice.icon)
