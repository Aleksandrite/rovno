package ru.rovno.finance

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.TextView
import java.math.BigDecimal

// Shared chrome for history and secondary tabs. Home and chat keep their own styles.
internal val Context.sectionStyle: Boolean
    get() = when ((this as? MainActivity)?.page) {
        Page.HISTORY, Page.GOALS, Page.STATS, Page.DEBTS, Page.SETTINGS -> true
        else -> false
    }

internal fun Context.sectionColor(color: Int) = if (!sectionStyle) color else when (color) {
    blue -> FinanceStyle.accent
    muted -> FinanceStyle.secondary
    green -> FinanceStyle.mint
    coral -> FinanceStyle.peach
    else -> color
}

internal object FinanceStyle {
    val canvas = 0xff0f1014.toInt()
    val bar = 0xff1a1b22.toInt()
    val accent = 0xffc0c6ff.toInt()
    val secondary = 0xffb5b6c6.toInt()
    val mint = 0xff83e7ba.toInt()
    val peach = 0xffffa999.toInt()
    val chip = 0xff323440.toInt()
    const val border = 0x16ffffff
    fun inputBox() = shape(0x10ffffff, 16, 0x10ffffff)
    fun panel() = GradientDrawable(GradientDrawable.Orientation.TR_BL,
        intArrayOf(0xff292936.toInt(),0xff20212a.toInt(),0xff1c1d24.toInt())).apply {
        cornerRadius=24.dp.toFloat()
        setStroke(1.dp,border)
    }
}

// UI-thread cache of immutable faces. Avoid recreating variations while measuring text.
private val faces=android.util.SparseArray<Typeface>()
internal fun Context.financeFace(weight:Int):Typeface = faces[weight] ?: Paint().apply {
    typeface=resources.getFont(R.font.finance_manrope)
    setFontVariationSettings("'wght' $weight")
}.typeface!!.also { faces.put(weight,it) }

internal fun <T:TextView> T.financeFont(weight:Int=600):T = apply {
    typeface=context.financeFace(weight)
    letterSpacing=-.018f
}

internal fun Context.financeButton(id:Int, description:String, click:()->Unit) =
    roundButton(id,description,click,FinanceStyle.accent,FinanceStyle.chip)

internal fun MainActivity.financeSwitch(title: String, enabled: Boolean) = toggle(title, enabled).financeFont(550).apply {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    // Switch positions the thumb before drawing the track. Use that position
    // for both colors, including during dragging and mid-animation reversals.
    fun progress(): Float {
        val track = trackDrawable.bounds
        val thumb = thumbDrawable.bounds
        val distance = track.width() - thumb.width()
        if (distance <= 0) return if (isChecked) 1f else 0f
        val x = ((thumb.left - track.left).toFloat() / distance).coerceIn(0f, 1f)
        return if (layoutDirection == View.LAYOUT_DIRECTION_RTL) 1f - x else x
    }
    splitTrack = false
    trackDrawable = object : GradientDrawable() {
        init { setSize(43.dp, 25.dp) }
        override fun draw(canvas: Canvas) {
            paint.color = blendColor(0xff535563.toInt(), FinanceStyle.accent, progress())
            val r = bounds.height() / 2f
            canvas.drawRoundRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(),
                bounds.bottom.toFloat(), r, r, paint)
        }
    }
    thumbDrawable = object : GradientDrawable() {
        init { setSize(25.dp, 25.dp) }
        override fun draw(canvas: Canvas) {
            paint.color = blendColor(0xffeef0fa.toInt(), 0xff26273c.toInt(), progress())
            canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), bounds.width()/2f - 3.dp, paint)
        }
    }
    switchMinWidth = 43.dp
}

/** Four stops preserve the highlights, body, shadow and reflected light of the original artwork. */
internal data class GlassTone(val light:Int, val body:Int, val shadow:Int, val reflection:Int) {
    fun blend(other:GlassTone, t:Float) = GlassTone(
        mix(light,other.light,t),mix(body,other.body,t),
        mix(shadow,other.shadow,t),mix(reflection,other.reflection,t)
    )

    // The neutral vectors use #fff, #e7e1ef, #beb7cd and #d6cfe0 as their material stops.
    // Keep dark inset details (e.g. wheels, windows and the rouble sign) intact.
    fun applyTo(bitmap:Bitmap) {
        val lookup=IntArray(256) { v ->
            when {
                v<=65 -> 0x413753
                v<=190 -> mix(0x413753,shadow,(v-65)/125f)
                v<=214 -> mix(shadow,reflection,(v-190)/24f)
                v<=231 -> mix(reflection,body,(v-214)/17f)
                else -> mix(body,light,(v-231)/24f)
            }
        }
        val n=bitmap.width
        val pixels=IntArray(n*n)
        bitmap.getPixels(pixels,0,n,0,0,n,n)
        for(i in pixels.indices) {
            val p=pixels[i]
            pixels[i]=(p and 0xff000000.toInt()) or lookup[Color.red(p)]
        }
        bitmap.setPixels(pixels,0,n,0,0,n,n)
    }

    private fun mix(a:Int,b:Int,t:Float):Int {
        fun channel(bit:Int):Int {
            val x=(a shr bit) and 255
            val y=(b shr bit) and 255
            return (x+(y-x)*t+.5f).toInt() shl bit
        }
        return channel(16) or channel(8) or channel(0)
    }
}

private val calm=GlassTone(0xc2ffdd,0x63e9a1,0x25c37c,0x47dc95)
private val slight=GlassTone(0xffdfd8,0xffaaa2,0xf37674,0xff9285)
private val high=GlassTone(0xffb5a3,0xff675b,0xec3a3b,0xff5650)
private val severe=GlassTone(0xff7b82,0xff2849,0xc00432,0xf41137)
private val pendingIncome=GlassTone(0xe4eeff,0xaedaff,0x6799ee,0x8ec6ff)

internal fun planTint(kind:Kind,value:BigDecimal,plan:BigDecimal,hidden:Boolean):GlassTone? {
    if(hidden || plan.signum()<=0) return null
    if(kind==Kind.INCOME) return if(value>=plan) calm else pendingIncome
    if(value<=plan) return calm
    val multiple=value.divide(plan,6,java.math.RoundingMode.HALF_UP).toFloat()
    return when {
        multiple>=3f -> severe
        multiple>=2f -> high.blend(severe,multiple-2f)
        else -> slight.blend(high,multiple-1f)
    }
}

internal class FinanceGlass(context:Context,val iconId:String,val tone:GlassTone?=null):View(context) {
    private val art=categoryArt(iconId)
    private val glass=Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim=Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.STROKE }
    private val image=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val area=RectF()
    private var glyph:Bitmap?=null
    init { contentDescription="Значок «${art.title}»" }

    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        val size=minOf(w,h)
        if(size<=0) return
        val s=size.toFloat()
        // Mobile-Icons dark tile, 130-unit frame around a 96-unit drawing.
        rim.strokeWidth=s*1.5f/130f
        val edge=rim.strokeWidth/2
        area.set(edge,edge,s-edge,s-edge)
        glass.shader=LinearGradient(.2f*s,0f,.8f*s,s,
            intArrayOf(0xff565658.toInt(),0xff303034.toInt(),0xff222225.toInt()),
            floatArrayOf(0f,.48f,1f),Shader.TileMode.CLAMP)
        rim.shader=LinearGradient(.12f*s,0f,.86f*s,s,
            intArrayOf(0xffd5d5d6.toInt(),0xff49484f.toInt(),0xff2e2e33.toInt(),0xff55555a.toInt()),
            floatArrayOf(0f,.45f,.78f,1f),Shader.TileMode.CLAMP)
        // Rasterise at final density only when the view changes size, never during a drag.
        glyph=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas=Canvas(bitmap)
            canvas.translate(s*17/130,s*17/130)
            canvas.scale(96f/130,96f/130)
            requireNotNull(context.getDrawable(art.drawable)).mutate().apply {
                setBounds(0,0,size,size)
                draw(canvas)
            }
            tone?.applyTo(bitmap)
        }
    }

    override fun onDraw(canvas:Canvas) {
        val radius=area.width()*33/128.5f
        canvas.drawRoundRect(area,radius,radius,glass)
        canvas.drawRoundRect(area,radius,radius,rim)
        glyph?.let { canvas.drawBitmap(it,0f,0f,image) }
    }
}

internal fun MainActivity.financeBalance(totals:Totals,amount:BigDecimal,caption:String,card:Card?) =
    BalancePanel(this,finance=true).apply {
        setPadding(18.dp,15.dp,18.dp,17.dp)
        val textColor=0xffd5d4e0.toInt()
        put(label(caption,14,textColor).financeFont(550).single())
        val top=put(row())
        top.put(figure(amountText(amount),36).financeFont(650).single().apply {
            letterSpacing=-.043f
            minimumHeight=lineHeight
        },0,wrap,1f)
        val history=top.put(row().apply {
            gravity=Gravity.CENTER_VERTICAL
            contentDescription="История"
            minimumHeight=48.dp
            minimumWidth=42.dp
            tap { go(Page.HISTORY) }
        },wrap,wrap,left=9)
        history.put(icon(R.drawable.ic_card,textColor,20),20.dp,20.dp)
        if(!card?.digits.isNullOrEmpty() && !privacy.hidden) {
            history.put(label("•• "+card!!.digits.takeLast(4),14,textColor).financeFont(540).single(),wrap,left=7)
        }
        history.put(icon(R.drawable.ic_next,textColor,15),15.dp,15.dp,left=6)
        put(View(context).apply { setBackgroundColor(0x20ffffff) },fill,1.dp,top=16)
        val split=put(row(),top=13)
        fun metric(incoming:Boolean,subtotal:BigDecimal) {
            val box=split.put(column().apply { if(!incoming) setPadding(16.dp,0,0,0) },0,wrap,1f)
            val heading=box.put(row())
            heading.put(icon(if(incoming) R.drawable.ic_in else R.drawable.ic_out,
                if(incoming) FinanceStyle.mint else FinanceStyle.peach,17),17.dp,17.dp)
            heading.put(label(if(incoming) "Доходы" else "Расходы",13,textColor).financeFont(550),wrap,left=6)
            box.put(figure(amountText(subtotal),20).financeFont(630).single().apply {
                letterSpacing=-.032f
                minimumHeight=lineHeight
            },top=5)
        }
        metric(true,totals.income)
        split.put(View(context).apply { setBackgroundColor(0x20ffffff) },1.dp,android.view.ViewGroup.LayoutParams.MATCH_PARENT,left=10)
        metric(false,totals.expense)
    }
