package ru.rovno.finance

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import kotlin.math.roundToInt

val Int.dp get() = (this * Resources.getSystem().displayMetrics.density).roundToInt()
const val fill = ViewGroup.LayoutParams.MATCH_PARENT
const val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
// The app has a single activity. Read the persisted appearance before inflating any views.
internal object Appearance {
    var dark = true
    var apple = false
}
internal val darkTheme get() = Appearance.dark
internal val backdrop get() = if (darkTheme) 0xff121212.toInt() else 0xfff2f3f6.toInt()
val ink get() = if (darkTheme) 0xfff6f7f8.toInt() else 0xff191b21.toInt()
val muted get() = if (darkTheme) 0xffa0a4ad.toInt() else 0xff626873.toInt()
val blue get() = if (darkTheme) 0xff619eff.toInt() else 0xff175fbe.toInt()
val green get() = if (darkTheme) 0xff19d65d.toInt() else 0xff00783d.toInt()
val coral get() = if (darkTheme) 0xffff8571.toInt() else 0xffbc372c.toInt()
val surface get() = if (darkTheme) 0xff1d1d1f.toInt() else Color.WHITE
val field get() = if (darkTheme) 0xff333336.toInt() else 0xffeff1f5.toInt()
val stroke get() = if (darkTheme) 0x0dffffff else 0x17102036
val accent get() = if (darkTheme) 0xff236bce.toInt() else 0xff155fc3.toInt()
val Kind.color get() = if(isTransfer) blue else if (this == Kind.INCOME) green else ink

fun tint(color: Int, alpha: Int) = (color and 0xffffff) or (alpha shl 24)
fun shape(color: Int, radius: Int = 18, border: Int = 0) = GradientDrawable().apply {
    cornerRadius = radius.dp.toFloat()
    setColor(color)
    if (border != 0) setStroke(1.dp, border)
}

fun View.pad(x: Int, y: Int = x) = setPadding(x.dp, y.dp, x.dp, y.dp)
fun View.tap(action: () -> Unit) {
    isFocusable = true
    foreground = RippleDrawable(ColorStateList.valueOf(0x24ffffff), null, shape(Color.WHITE, 16))
    setOnClickListener { action() }
}

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.row() = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    isBaselineAligned = false
}

fun <T: View> LinearLayout.put(child: T, w: Int = fill, h: Int = wrap, weight: Float = 0f,
                              top: Int = 0, left: Int = 0, align: Int = -1): T {
    addView(child, LinearLayout.LayoutParams(w, h, weight).apply {
        topMargin = top.dp
        leftMargin = left.dp
        gravity = align
    })
    return child
}

fun LinearLayout.divider(top: Int = 0) = put(View(context).apply { setBackgroundColor(stroke) }, fill, 1.dp, top = top)

fun Context.label(value: CharSequence, size: Int = 15, color: Int = ink, bold: Boolean = false,
                  align: Int = Gravity.START or Gravity.CENTER_VERTICAL) = TextView(this).apply {
    textSize = size.toFloat()
    text = context.styledEmoji(value, textSize)
    setTextColor(context.sectionColor(color))
    typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    if (context.sectionStyle) financeFont(if (bold) 710 else 550)
    gravity = align
    includeFontPadding = false
}

fun TextView.single() = apply {
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
}

// Shrink to fit a line when practical. Very long decimal values can wrap without ellipses.
class Figure @JvmOverloads constructor(context: Context, sp: Int = 15) : TextView(context) {
    private val display = resources.displayMetrics
    private val largest = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp.toFloat(), display)
    private val smallest = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, minOf(11, sp - 1).toFloat(), display)
    private var veil: AmountVeil? = null

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus && veil != null) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (text != HIDDEN_AMOUNT && text != "из $HIDDEN_AMOUNT") {
            super.onDraw(canvas)
            return
        }
        val dots = veil ?: AmountVeil().also { veil = it }
        dots.draw(this, canvas)
        if (isShown && windowVisibility == VISIBLE && hasWindowFocus() &&
            android.animation.ValueAnimator.areAnimatorsEnabled()) postInvalidateDelayed(33L)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        // Shrinking a long figure must not change row height when it is masked.
        if (minimumHeight==0) minimumHeight=lineHeight
        if (width > 0 && text.isNotEmpty() && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val full = paint.measureText(text.toString()) * largest / paint.textSize
            val minSize = if (maxLines == 1) 1f else smallest
            val target = (largest * (width - 2.dp).coerceAtLeast(1) / full).coerceIn(minSize, largest)
            if (kotlin.math.abs(target - textSize) > 0.1f) setTextSize(TypedValue.COMPLEX_UNIT_PX, target)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

fun Context.figure(value: String, size: Int, color: Int = ink, align: Int = Gravity.START) =
    Figure(this, size).apply {
        text = value
        textSize = size.toFloat()
        includeFontPadding = false
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        if (context.sectionStyle) financeFont(680)
        setTextColor(context.sectionColor(color))
        gravity = align or Gravity.CENTER_VERTICAL
    }

fun Context.icon(res: Int, color: Int, iconSize: Int, boxSize: Int = iconSize,
                 bg: Int = 0, description: String? = null) = ImageView(this).apply {
    setImageResource(res)
    setColorFilter(context.sectionColor(color))
    contentDescription = description
    if (bg != 0) background = shape(if (context.sectionStyle && bg == tint(blue,24)) FinanceStyle.chip else bg, boxSize / 2)
    pad((boxSize - iconSize) / 2)
    scaleType = ImageView.ScaleType.FIT_CENTER
}

fun Context.roundButton(res: Int, desc: String, action: () -> Unit, color: Int = blue, bg: Int = tint(color, 24)) =
    icon(res, color, 22, 40, bg, desc).apply { tap(action) }

fun Context.button(title: String, primary: Boolean = false, danger: Boolean = false, action: () -> Unit) =
    label(title, 16, if (primary) Color.WHITE else if (danger) coral else blue, true, Gravity.CENTER).apply {
        background = shape(if (primary) { if (danger) 0xffb53f48.toInt() else accent } else field, 15)
        if (context.sectionStyle) {
            financeFont(730)
            setTextColor(when {
                danger -> FinanceStyle.peach
                primary -> 0xff191c32.toInt()
                else -> FinanceStyle.accent
            })
            background = shape(when {
                danger -> 0xff452f35.toInt()
                primary -> FinanceStyle.accent
                else -> FinanceStyle.chip
            }, 16)
        }
        minimumHeight = 50.dp
        pad(12, 12)
        tap(action)
    }

fun Context.segment(options: List<String>, index: Int, onSelect: (Int) -> Unit) = row().apply {
    background = if (context.sectionStyle) shape(0xff22232c.toInt(),16,FinanceStyle.border) else shape(if(darkTheme) 0xff29292b.toInt() else 0xffe6e8ed.toInt(), 30)
    pad(4)
    fun select(i: Int) {
        for (j in 0 until childCount) {
            val child = getChildAt(j) as TextView
            child.isSelected = i == j
            child.setTextColor(if (context.sectionStyle && i == j) FinanceStyle.accent else if (i == j) ink else context.sectionColor(muted))
            child.background = if (i != j) null else if (context.sectionStyle) shape(0xff393b50.toInt(),12) else shape(if(darkTheme) 0xff505052.toInt() else surface, 26)
            child.pad(2, 6)
        }
    }
    options.forEachIndexed { i, option ->
        put(label(option, 14, ink, true, Gravity.CENTER).apply {
            minimumHeight = 34.dp
            tap {
                if (!isSelected) {
                    select(i)
                    onSelect(i)
                }
            }
        }, 0, wrap, 1f)
    }
    select(index)
}

fun Context.panel() = column().apply { background = if (context.sectionStyle) FinanceStyle.panel() else shape(surface, 22, stroke) }

val palette = intArrayOf(0xff51c5dd.toInt(), 0xffff9879.toInt(), 0xff67d497.toInt(),
    0xffffb41f.toInt(), 0xffff902c.toInt(), 0xffb6cfdc.toInt(), 0xff9591ec.toInt(), 0xff60daca.toInt())
val Category.hue get() = palette[((id - 1).coerceAtLeast(0) % palette.size).toInt()]

enum class BalanceStyle { BLACK, SILVER, GRAPHITE }
class BalancePanel @JvmOverloads constructor(context: Context, val style: BalanceStyle = BalanceStyle.GRAPHITE, private val finance:Boolean=false) : LinearLayout(context) {
    internal var waveColor = 0x1bcdadff
    private val lines = Path()
    private val edgeClip = Path()
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.STROKE; strokeWidth=1.dp.toFloat(); color=if(darkTheme) 0x22ffffff else stroke }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    init {
        orientation = VERTICAL
        val colors = when (style) {
            BalanceStyle.BLACK -> intArrayOf(0xff242424.toInt(), 0xff393939.toInt(), 0xff2b2b2b.toInt())
            BalanceStyle.SILVER -> intArrayOf(0xff808ca6.toInt(), 0xff505f71.toInt(), 0xff728595.toInt())
            BalanceStyle.GRAPHITE -> if(!darkTheme) intArrayOf(surface,field) else intArrayOf(0xff252527.toInt(), 0xff343436.toInt())
        }
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = 24.dp.toFloat()
            if (this@BalancePanel.style == BalanceStyle.BLACK || this@BalancePanel.style == BalanceStyle.SILVER) setStroke(1.dp, 0x28ffffff)
        }
        if(finance) background=GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xff2b2d38.toInt(),0xff1d1e26.toInt(),0xff242530.toInt())).apply {
            cornerRadius=25.dp.toFloat()
            setStroke(1.dp,0x24ffffff)
        }
        clipToOutline = true
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        lines.reset()
        if (style == BalanceStyle.SILVER || w==0 || h==0) return
        if(finance) {
            paint.style=Paint.Style.STROKE
            edgeClip.reset()
            edgeClip.addRoundRect(0f,0f,w.toFloat(),h.toFloat(),25.dp.toFloat(),25.dp.toFloat(),Path.Direction.CW)
            paint.color=waveColor
            paint.strokeWidth=w*.58f/210f*.75f
            fun x(v:Int) = w*(.42f+.58f*v/210f)
            fun y(v:Int) = h*v/190f
            repeat(27) { i ->
                lines.moveTo(x(6+i*3),y(208))
                lines.cubicTo(x(210-i*2),y(104),x(22+i*6),y(60),x(153+i*4),y(-10))
            }
            return
        }
        if (style == BalanceStyle.GRAPHITE) {
            paint.style = Paint.Style.FILL
            // The diagonal meets the top at 71.5% and the bottom at 33% of the width.
            val slope=.385f*w/h
            val span=1.385f*w/(1f+slope*slope)
            val split=.715f/1.385f
            paint.shader = LinearGradient(0f,0f,span,span*slope,
                if(!darkTheme) intArrayOf(surface,0xfff6f8fc.toInt(),0xffe8edf5.toInt(),0xfff3f6fb.toInt())
                else intArrayOf(0xff262627.toInt(),0xff363637.toInt(),0xff252526.toInt(),0xff343435.toInt()),
                floatArrayOf(0f,split,split+.002f,1f),Shader.TileMode.CLAMP)
            return
        }
        if (style == BalanceStyle.BLACK) {
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(0f, 0f, w * .5f, h * .15f,
                0xff383838.toInt(), 0xff050505.toInt(), Shader.TileMode.CLAMP)
            lines.moveTo(0f, 0f)
            lines.lineTo(w * .31f, 0f)
            lines.cubicTo(w * .44f, 0f, w * .47f, h * .12f, w * .505f, h * .21f)
            lines.lineTo(w * .61f, h * .5f)
            lines.lineTo(w * .505f, h * .79f)
            lines.cubicTo(w * .47f, h * .88f, w * .44f, h.toFloat(), w * .31f, h.toFloat())
            lines.lineTo(0f, h.toFloat())
            lines.close()
            return
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if(finance) {
            val save=canvas.save()
            canvas.clipPath(edgeClip)
            canvas.drawPath(lines,paint)
            canvas.restoreToCount(save)
        } else if(style==BalanceStyle.GRAPHITE) {
            canvas.drawRoundRect(0f,0f,width.toFloat(),height.toFloat(),24.dp.toFloat(),24.dp.toFloat(),paint)
            val edge=1.dp/2f
            canvas.drawRoundRect(edge,edge,width-edge,height-edge,24.dp.toFloat(),24.dp.toFloat(),outlinePaint)
        } else canvas.drawPath(lines, paint)
    }
}

internal class PlanRing(value: java.math.BigDecimal, plan: java.math.BigDecimal, private val progress: Int, expense:Boolean=true) :
    android.graphics.drawable.Drawable() {
    private val width = 3.dp.toFloat()
    private val rect = RectF()
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }
    private val laps = if(expense && plan.signum()>0) value.divide(plan,java.math.MathContext.DECIMAL64).toFloat() else 0f
    internal val sweep = when {
        plan.signum() == 0 || value.signum() == 0 -> 0f
        value >= plan -> 360f
        else -> 360f * value.divide(plan, java.math.MathContext.DECIMAL64).toFloat()
    }
    override fun onBoundsChange(bounds: Rect) {
        rect.set(bounds)
        rect.inset(width / 2, width / 2)
    }
    override fun draw(canvas: Canvas) {
        brush.color = if (darkTheme) 0xff404043.toInt() else 0xffdfe3e9.toInt()
        canvas.drawOval(rect, brush)
        if(laps>1f) {
            canvas.progressLaps(rect,brush,laps,progress,0xfff34148.toInt(),0xffa00e28.toInt())
        } else if (sweep > 0) {
            brush.color = progress
            canvas.drawArc(rect, -90f, sweep, false, brush)
        }
    }
    override fun setAlpha(alpha: Int) { brush.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { brush.colorFilter = filter }
    @Deprecated("No opacity optimization")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

// Only the drawn arc saturates. Completed laps remain underneath the next arc.
internal fun Canvas.progressLaps(bounds:RectF, paint:Paint, ratio:Float, first:Int, second:Int, third:Int) {
    val laps=ratio.coerceIn(0f,3f)
    val base=when {
        laps>=3f -> third
        laps>=2f -> second
        else -> first
    }
    paint.shader=null
    paint.color=base
    if(laps<=1f) {
        if(laps>0f) drawArc(bounds,-90f,360f*laps,false,paint)
        return
    }
    val part=laps-laps.toInt()
    if(part>0f) {
        // One closed stroke, with the same colour on both sides of twelve o'clock.
        // The narrow transition at the moving end marks the actual progress.
        val next=if(laps<2f) second else third
        val edge=minOf(.004f,part/10f,(1f-part)/3f)
        paint.shader=SweepGradient(bounds.centerX(),bounds.centerY(),
            intArrayOf(base,next,next,base,base),
            floatArrayOf(0f,part*.83f,part-edge,part+edge,1f)).apply {
            setLocalMatrix(Matrix().apply { setRotate(-90f,bounds.centerX(),bounds.centerY()) })
        }
    }
    drawOval(bounds,paint)
    paint.shader=null
}
