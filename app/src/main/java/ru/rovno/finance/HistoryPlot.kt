package ru.rovno.finance

import android.animation.ValueAnimator
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.*

private val colors = listOf("c2c7ff","f2b5ae","90dbca","a5caff","f5cd96","dcb7ff","8bd7ea","ecabcf")
    .map { Color.parseColor("#$it") }
internal fun historyColor(index: Int) = colors[index.mod(colors.size)]

internal class HistoryPlot(
    private val host: MainActivity, private val filter: HistoryFilter, private val data: HistoryChart,
    private val change: (HistoryFilter) -> Unit
) : View(host) {
    private val window = requireNotNull(filter.window)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = host.financeFace(650)
        textAlign = Paint.Align.CENTER
    }
    private val gradients = colors.map {
        LinearGradient(0f,20f,0f,218f,it,blendColor(it,0xff262452.toInt(),.37f),Shader.TileMode.CLAMP)
    }
    private val sum = data.slices.fold(BigDecimal.ZERO) { a,s -> a+s.amount }
    private val sweeps = data.slices.map { it.amount.divide(sum,MathContext.DECIMAL64).toFloat()*360 }
    private val icons = data.slices.mapIndexed { i,s ->
        if (sweeps[i]<24) null else FinanceGlass(host,s.category.icon).apply { layout(0,0,36.dp,36.dp) }
    }
    private val selected = filter.slice?.id
    private var old = selected
    private var fraction = 1f
    private var animation: ValueAnimator? = null
    private val value = data.bars.getOrNull(filter.bucket) ?: data.total
    private val label = when {
        filter.bucket >= 0 -> when(window.unit) {
            HistoryUnit.YEAR -> months[filter.bucket]
            HistoryUnit.WEEK -> window.range(filter.bucket).from.format(dateFormat)
            HistoryUnit.MONTH -> window.tick(filter.bucket) + " " + months[window.start.monthValue-1].take(3).lowercase(russian)
        }
        else -> filter.slice?.name ?: filter.kind?.title ?: "Оборот"
    }
    private val total = host.amountText(value)
    private val diff = value-data.previous
    private val comparison = when {
        filter.bucket >= 0 || host.privacy.hidden -> ""
        selected != null -> "${data.slices.find { it.category.id == selected }?.percent ?: 0}% от суммы"
        else -> diff.signedRubles()
    }
    private val maximum = data.bars.maxOrNull() ?: BigDecimal.ZERO
    private val ticks = data.bars.indices.map(window::tick)
    private val scale get() = width/360f
    private var downX=0f
    private var downY=0f
    private var dragging=false
    private val slop = ViewConfiguration.get(host).scaledTouchSlop

    init {
        contentDescription = listOf(label,total,comparison).joinToString(" ")
        isClickable = true
    }

    override fun onMeasure(w: Int,h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width,(width*238f/360).roundToInt())
    }

    fun enter(previous: HistoryFilter?) {
        if (previous == null || !ValueAnimator.areAnimatorsEnabled()) return
        val before = previous.window ?: return
        if (before.unit == window.unit && window.start != before.start) {
            translationX = (if(window.start > before.start) 90 else -90).dp.toFloat()
            alpha = .35f
            animate().translationX(0f).alpha(1f).setDuration(250).start()
        } else if (previous.slice?.id != selected && !filter.bars) {
            old = previous.slice?.id
            fraction = 0f
            animation = ValueAnimator.ofFloat(0f,1f).apply {
                duration = 240
                addUpdateListener { fraction = it.animatedValue as Float; invalidate() }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        animation?.cancel()
        fraction = 1f
        super.onDetachedFromWindow()
    }

    private fun Canvas.caption(s: String, x: Float, y: Float, size: Float, color: Int, max: Float) {
        if (s.isEmpty()) return
        text.color = color
        text.textSize = size
        val width = text.measureText(s)
        if (width > max) text.textSize = maxOf(10f,size*max/width)
        val fitted = if (width <= max) s else android.text.TextUtils.ellipsize(s,text,max,android.text.TextUtils.TruncateAt.END)
        drawText(fitted.toString(),x,y,text)
    }

    override fun onDraw(canvas: Canvas) = with(canvas) {
        save()
        scale(this@HistoryPlot.scale,this@HistoryPlot.scale)
        if (filter.bars) bars(this) else ring(this)
        val y = if (filter.bars) 16f else 91f
        val max = if (filter.bars) 320f else 128f
        caption(label,180f,y,14f,FinanceStyle.secondary,max)
        text.typeface = host.financeFace(760)
        caption(total,180f,y+30,24f,Color.WHITE,max)
        text.typeface = host.financeFace(650)
        val good = if(filter.kind==Kind.EXPENSE) diff.signum()<0 else filter.kind==Kind.INCOME && diff.signum()>0
        caption(comparison,180f,y+49,13f,if(good && selected==null) FinanceStyle.mint else FinanceStyle.accent,max)
        if (comparison.isNotEmpty() && selected==null)
            caption(window.unit.comparison,180f,y+65,11f,FinanceStyle.secondary,max+4)
        restore()
    }

    private fun ring(canvas: Canvas) = with(canvas) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 23f
        paint.color = 0x199a9fc8
        for (dir in listOf(-1,1)) if (window.shifted(dir)!=null) drawCircle(180+264f*dir,119f,86f,paint)
        if (sweeps.isEmpty() || host.privacy.hidden) {
            drawCircle(180f,119f,86f,paint)
            return@with
        }
        var angle = -90f
        sweeps.forEachIndexed { i,sweep ->
            val slice = data.slices[i]
            val id = slice.category.id
            fun weight(target: Long?) = if(target==id) 1f else 0f
            val focus = weight(old)*(1-fraction)+weight(selected)*fraction
            val fade = (if(old==null || old==id) 1f else .31f)*(1-fraction) +
                (if(selected==null || selected==id) 1f else .31f)*fraction
            val opacity = (fade*255).roundToInt()
            paint.shader = gradients[i%colors.size]
            paint.alpha = opacity
            paint.strokeWidth = 23+7*focus
            val gap = if(sweeps.size==1) 0f else min(1.2f,sweep*.1f)
            drawArc(94f,33f,266f,205f,angle+gap,sweep-2*gap,false,paint)
            paint.shader = null
            val mid = Math.toRadians((angle+sweep/2).toDouble())
            val dx = cos(mid).toFloat()
            val dy = sin(mid).toFloat()
            angle += sweep
            val icon = icons[i] ?: return@forEachIndexed
            val size = (24.dp + (36.dp-24.dp)*focus)/this@HistoryPlot.scale
            save()
            translate(180+86*dx-size/2,119+86*dy-size/2)
            scale(size/icon.width,size/icon.height)
            if (opacity<255) saveLayerAlpha(0f,0f,icon.width.toFloat(),icon.height.toFloat(),opacity)
            icon.draw(this)
            if (opacity<255) restore()
            restore()
            if(!host.privacy.hidden) caption("${slice.percent}%",180+124*dx,123+112*dy,13f,tint(historyColor(i),opacity),39f)
        }
    }

    private fun bars(canvas: Canvas) = with(canvas) {
        val step = 328f/window.count
        paint.style=Paint.Style.FILL
        paint.color=FinanceStyle.border
        paint.strokeWidth=1f
        for (j in 0..2) drawLine(16f,202-j*40f,344f,202-j*40f,paint)
        data.bars.forEachIndexed { i,v ->
            val x = 16+(i+.5f)*step
            val h = if(maximum.signum()==0 || host.privacy.hidden) 0f else v.divide(maximum,MathContext.DECIMAL64).toFloat()*76
            val active = filter.bucket<0 || filter.bucket==i
            val color = if(v==maximum && v.signum()>0 && !host.privacy.hidden) FinanceStyle.mint else FinanceStyle.accent
            paint.color = tint(color,if(active) 255 else 75)
            drawRoundRect(x-step*.24f,202-max(h,2f),x+step*.24f,202f,5f,5f,paint)
            caption(ticks[i],x,223f,if(window.count==12) 11f else 13f,if(filter.bucket==i) Color.WHITE else FinanceStyle.secondary,step-1)
            if(!host.privacy.hidden && v.signum()>0 && (window.count<=5 || i==data.bars.indexOf(maximum)))
                caption(v.rubles(),x,194-h,11f,Color.WHITE,min(step+8,min(x,360-x)*2-4))
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val dx = event.x-downX
        val dy = event.y-downY
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX=event.x; downY=event.y; dragging=false }
            MotionEvent.ACTION_MOVE -> if(dragging || (abs(dx)>slop && abs(dx)>abs(dy))) {
                dragging=true
                parent.requestDisallowInterceptTouchEvent(true)
                translationX=dx*.38f
            }
            MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_UP -> {
                parent.requestDisallowInterceptTouchEvent(false)
                translationX=0f
                if(event.actionMasked==MotionEvent.ACTION_CANCEL) return true
                if(dragging || abs(dx)>slop || abs(dy)>slop) {
                    if(abs(dx)>32.dp && abs(dx)>abs(dy)) shift(if(dx<0) 1 else -1)
                    return true
                }
                performClick()
                val x=event.x/scale
                val y=event.y/scale
                if(filter.bars) {
                    if(y>=84f && x in 16f..343.99f) {
                        val index=((x-16)*window.count/328).toInt()
                        change(filter.copy(bucket=if(index==filter.bucket) -1 else index))
                    }
                } else if(x<25 || x>335) shift(if(x<25) -1 else 1)
                else if(!host.privacy.hidden && hypot(x-180,y-119) in 64f..108f) {
                    var deg=(Math.toDegrees(atan2((y-119).toDouble(),(x-180).toDouble()))+450)%360
                    for ((i,sweep) in sweeps.withIndex()) {
                        deg-=sweep
                        if(deg<0) {
                            val item=data.slices[i].category
                            change(filter.copy(slice=item.takeUnless { it.id==selected }))
                            break
                        }
                    }
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    fun shift(direction: Int) {
        window.shifted(direction)?.let { change(filter.copy(window=it,bucket=-1)) }
    }
}
