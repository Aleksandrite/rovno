package ru.rovno.finance

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.widget.TextView

/** The group and transcript share materials, without changing the general sheet theme. */
internal object ChatStyle {
    val header = 0xff1d1e26.toInt()
    val canvas = 0xff101116.toInt()
    val text = 0xfff1f2f7.toInt()
    val secondary = 0xffa7adbe.toInt()
    val control = 0xffd6d9e5.toInt()
    val accent = 0xffb6caff.toInt()
    val danger = 0xffff9e9a.toInt()

    // Match the translucent sRGB overlays used in the design.
    private fun mix(base:Int, color:Int, fraction:Float):Int {
        fun blend(a:Int,b:Int)=(a+(b-a)*fraction+.5f).toInt()
        return Color.rgb(blend(Color.red(base),Color.red(color)),blend(Color.green(base),Color.green(color)),
            blend(Color.blue(base),Color.blue(color)))
    }

    fun panel(start:Int,end:Int,radius:Int,border:Int=0) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(start,end)).apply {
            cornerRadius=radius.dp.toFloat()
            if(border!=0) setStroke(1.dp,border)
        }

    fun lens() = panel(0x10ffffff,0x07ffffff,24,0x0effffff)
    fun send() = panel(0xff324468.toInt(),0xff25324b.toInt(),24,0x1cb1ccff)
    fun submit() = panel(0xff627fdc.toInt(),0xff4060b8.toInt(),24,0x23ffffff)
    fun avatar(color:Int,large:Boolean) = panel(
        mix(0xff191b22.toInt(),color,.21f),mix(0xff191b22.toInt(),color,.045f),
        if(large) 16 else 14,tint(color,48)
    )
    fun action(danger:Boolean) = if(danger) panel(0xff3b2c34.toInt(),0xff31262d.toInt(),16,0x09ffffff)
        else panel(0xff303443.toInt(),0xff282c38.toInt(),16,0x09ffffff)

    fun outgoing(sent:Boolean) = (if(sent)
        panel(0xff546cca.toInt(),0xff395bb1.toInt(),19,0x18ffffff)
        else panel(0xff293858.toInt(),0xff202d49.toInt(),22,0x4087abff)).apply {
        val r=(if(sent) 19 else 22).dp.toFloat()
        val corner=(if(sent) 6 else 7).dp.toFloat()
        cornerRadii=floatArrayOf(r,r,r,r,corner,corner,r,r)
    }

    fun incoming(color:Int,first:Boolean,last:Boolean):GradientDrawable {
        val start=if(first) mix(0xff252730.toInt(),color,.055f) else 0xff272932.toInt()
        return panel(start,0xff22242d.toInt(),19,0x07ffffff).apply {
            val r=19.dp.toFloat()
            val top=(if(first) 5 else 7).dp.toFloat()
            val bottom=if(last) r else 7.dp.toFloat()
            cornerRadii=floatArrayOf(top,top,r,r,r,r,bottom,bottom)
        }
    }
}

internal val SpendingMode.chatColor get()=when(this) {
    SpendingMode.SAVE -> 0xff77e9be.toInt()
    SpendingMode.BALANCED -> 0xffa9bdff.toInt()
    SpendingMode.FREE -> 0xffffc884.toInt()
}

internal fun Context.chatAvatar(mode:SpendingMode,large:Boolean=false) =
    icon(mode.symbol,mode.chatColor,if(large) 23 else 21,if(large) 44 else 36).apply {
        background=ChatStyle.avatar(mode.chatColor,large)
    }

private val rubleAmount=Regex("""[−-]?\d+(?:[ \u00a0\u202f]\d{3})*(?:[.,]\d+)?[ \u00a0\u202f]*₽""")

// Manrope uses a variable weight axis, including within a single line of text.
internal class ChatMoneySpan(private val face:Typeface):MetricAffectingSpan() {
    override fun updateMeasureState(paint:TextPaint) { paint.typeface=face }
    override fun updateDrawState(paint:TextPaint) = updateMeasureState(paint)
}

/** Preserve the original characters, nonbreaking spaces and any existing emoji spans. */
internal fun TextView.chatText(value:String,weight:Int=510) {
    financeFont(weight)
    chatSymbols(value)
    if('₽' in value) {
        val styled=SpannableString(text)
        for(amount in rubleAmount.findAll(value)) {
            styled.setSpan(ChatMoneySpan(context.financeFace(710)),amount.range.first,amount.range.last+1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        text=styled
    }
}

/** Fixed to the chat viewport. The curves are built only when its bounds change. */
internal class ChatWallpaper:Drawable() {
    private val lines=Path()
    private val line=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style=Paint.Style.STROKE
        color=0x14a3b2fa
    }
    private val glow=Paint()
    private val reflection=Paint()

    override fun onBoundsChange(bounds:Rect) {
        val w=bounds.width().toFloat()
        val h=bounds.height().toFloat()
        if(w<=0f || h<=0f) return
        glow.shader=RadialGradient(.98f*w,.15f*h,.78f*w,0x342b3346,0x002b3346,Shader.TileMode.CLAMP)
        reflection.shader=RadialGradient(.01f*w,.83f*h,.74f*w,0x45293048,0x00293048,Shader.TileMode.CLAMP)
        fun x(n:Int)=w*(1.18f*n/440-.09f)
        fun y(n:Int)=h*(n-100)/740
        line.strokeWidth=.66f*w/400
        lines.reset()
        repeat(26) { i ->
            lines.moveTo(x(-25),y(465+i*6))
            lines.cubicTo(x(218+i*4),y(585+i*7),x(254-i*2),y(186+i*8),x(490),y(260+7*i))
            lines.moveTo(x(-38),y(648+i*7))
            lines.cubicTo(x(210-i*3),y(490+i*7),x(270+i*4),y(880-i*3),x(505),y(726+i*5))
        }
    }

    override fun draw(canvas:Canvas) {
        canvas.drawColor(ChatStyle.canvas)
        canvas.drawRect(bounds,glow)
        canvas.drawRect(bounds,reflection)
        canvas.drawPath(lines,line)
    }
    override fun setAlpha(alpha:Int) {}
    override fun setColorFilter(filter:ColorFilter?) {}
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.OPAQUE
}
