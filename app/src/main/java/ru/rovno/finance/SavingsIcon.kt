package ru.rovno.finance

import android.content.Context
import android.graphics.*
import android.view.View

/** All silhouettes share a 200 × 160 viewport. Only the artwork saturates at the target. */
internal class SavingsIcon(context: Context, design: Design, fraction: Float) : View(context) {
    private val progress = fraction.coerceIn(0f, 1f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glass = gradient(0x99d4dbff.toInt(), 0x7085a0f5, 0x598996e1, 0x57707fc4)
    private val rim = gradient(0xebf6f7ff.toInt(), 0x98c3cbff.toInt(), 0x64a6afff, 0x99d8dcff.toInt())
    private val liquid = if (progress >= 1f) gradient(0xffb8ffe6.toInt(), FinanceStyle.mint, 0xff55c29f.toInt())
        else gradient(0xffd9deff.toInt(), FinanceStyle.accent, 0xff949eee.toInt())

    private fun gradient(vararg colors: Int) =
        LinearGradient(60f, 8f, 130f, 150f, colors, null, Shader.TileMode.CLAMP)

    private val outline = Path().apply {
        when (design) {
            Design.PIG -> {
                moveTo(40f,49f)
                quadTo(57f,25f,89f,25f)
                lineTo(115f,25f)
                quadTo(126f,13f,145f,8f)
                quadTo(155f,5f,152f,16f)
                lineTo(146f,36f)
                quadTo(164f,48f,169f,68f)
                lineTo(178f,68f)
                quadTo(186f,68f,184f,77f)
                lineTo(181f,94f)
                quadTo(180f,100f,174f,100f)
                lineTo(166f,100f)
                quadTo(159f,117f,143f,126f)
                lineTo(143f,136f)
                arcTo(119f,124f,143f,148f,0f,180f,false)
                lineTo(119f,133f)
                lineTo(81f,133f)
                lineTo(81f,136f)
                arcTo(57f,124f,81f,148f,0f,180f,false)
                lineTo(57f,122f)
                quadTo(30f,100f,34f,64f)
                cubicTo(13f,66f,15f,37f,31f,43f)
                quadTo(36f,44f,40f,49f)
                close()
            }
            Design.CHEST -> addRoundRect(36f,14f,164f,142f,23f,23f,Path.Direction.CW)
            Design.CIRCLE -> addCircle(100f,78f,67f,Path.Direction.CW)
            Design.BAG -> {
                moveTo(76f,45f)
                lineTo(60f,13f)
                quadTo(76f,7f,94f,16f)
                quadTo(110f,24f,140f,10f)
                lineTo(124f,45f)
                cubicTo(186f,91f,190f,148f,126f,148f)
                lineTo(74f,148f)
                cubicTo(10f,148f,14f,91f,76f,45f)
                close()
            }
        }
    }
    private val lid = Path().apply {
        moveTo(38f,43f)
        quadTo(47f,31f,58f,38f)
        quadTo(68f,23f,82f,32f)
        quadTo(100f,12f,118f,32f)
        quadTo(132f,23f,142f,38f)
        quadTo(153f,31f,162f,43f)
        lineTo(162f,62f)
        quadTo(162f,70f,154f,70f)
        lineTo(46f,70f)
        quadTo(38f,70f,38f,62f)
        close()
    }
    private val level = Path().apply {
        val bounds = RectF()
        outline.computeBounds(bounds, true)
        val y = bounds.bottom - bounds.height() * progress
        val wave = minOf(4f, y - bounds.top, bounds.bottom - y)
        moveTo(10f, y)
        repeat(4) { rQuadTo(22.5f, if (it % 2 == 0) -wave else wave, 45f, 0f) }
        lineTo(190f,160f)
        lineTo(10f,160f)
        close()
    }
    private val style = design

    init { contentDescription = design.title }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        with(canvas) {
            save()
            val scale = minOf(w / 200f, h / 160f)
            translate((w - scale * 200) / 2, (h - scale * 160) / 2)
            scale(scale, scale)
            paint.style = Paint.Style.FILL
            paint.shader = glass
            drawPath(outline, paint)
            if (style == Design.CIRCLE) {
                paint.shader = null
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 21f
                paint.color = 0x49ebefff
                drawCircle(100f,78f,57f,paint)
                paint.color = Color.WHITE
                paint.shader = liquid
                drawArc(43f,21f,157f,135f,-90f,360f * progress,false,paint)
            } else if (progress > 0f) {
                save()
                clipPath(outline)
                paint.shader = liquid
                drawPath(level, paint)
                restore()
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.6f
            paint.shader = rim
            drawPath(outline, paint)
            paint.style = Paint.Style.FILL
            paint.shader = null
            val dark = 0xff424a71.toInt()
            when (style) {
                Design.PIG -> {
                    paint.color = if (progress > .58f) dark else ink
                    drawCircle(137f,66f,7f,paint)
                }
                Design.CHEST -> {
                    paint.color = 0x88f1f4ff.toInt()
                    drawPath(lid, paint)
                    paint.color = if (progress > .30f) dark else ink
                    drawRoundRect(93f,92f,107f,114f,7f,7f,paint)
                }
                Design.BAG -> {
                    paint.color = ink
                    drawRoundRect(69f,41f,131f,50f,4f,4f,paint)
                }
                Design.CIRCLE -> Unit
            }
            restore()
        }
    }
}
