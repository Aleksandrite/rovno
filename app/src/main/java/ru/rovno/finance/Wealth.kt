package ru.rovno.finance

import android.content.Context
import android.graphics.*
import android.view.View
import android.widget.FrameLayout
import java.math.BigDecimal
import android.graphics.RadialGradient
import android.graphics.Shader

internal val Context.showDecor get() = !getSharedPreferences("balance",0).getBoolean("hideDecor",false)
internal enum class Decoration { NONE, WEB, COINS, CROWN, DIAMONDS }

internal fun decoration(balance:BigDecimal,enabled:Boolean,hidden:Boolean) = when {
    !enabled || hidden -> Decoration.NONE
    balance < 10000.toBigDecimal() -> Decoration.WEB
    balance < 50000.toBigDecimal() -> Decoration.COINS
    balance < 60000.toBigDecimal() -> Decoration.CROWN
    else -> Decoration.DIAMONDS
}

private const val CASH = "💵"
private const val CROWN = "👑"
private const val GEM = "💎"

internal class FinancePattern(private val host:View,level:Decoration):android.graphics.drawable.Drawable() {
    private val symbols = listOf(CASH,CROWN,GEM).take(level.ordinal-1)
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha=26 }
    override fun draw(canvas:Canvas) {
        val pitch=62.dp
        for(row in 0..bounds.height()/pitch) {
            for(col in 0..bounds.width()/pitch) {
                val x=(col*pitch+if(row%2==0) 9.dp else 37.dp).toFloat()
                val y=(row*pitch+11.dp+((col*7+row*3)%14).dp).toFloat()
                val index=(col+row*2)%symbols.size
                pen.textSize=(17+((row*3+col*5)%9)).dp.toFloat()
                canvas.save()
                canvas.rotate(((col*23+row*17)%64-32).toFloat(),x,y)
                host.context.drawEmoji(canvas,symbols[index],x,y,pen)
                canvas.restore()
            }
        }
    }
    override fun setAlpha(alpha:Int) { pen.alpha=alpha }
    override fun setColorFilter(filter:ColorFilter?) { pen.colorFilter=filter }
    @Deprecated("No opacity optimization")
    override fun getOpacity()=PixelFormat.TRANSLUCENT
}

internal class BalanceFrame(context:Context,private val card:View,val level:Decoration):FrameLayout(context) {
    private val art=WealthArt()
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    init {
        addView(card,LayoutParams(fill,wrap).apply { setMargins(14.dp,if(level>=Decoration.COINS) 26.dp else 14.dp,14.dp,12.dp) })
    }

    override fun dispatchDraw(canvas:Canvas) {
        // Draw before the opaque panel so the icons never cover its contents.
        if(level>=Decoration.COINS) {
            fun stamp(symbol:String,x:Int,y:Int,size:Int,angle:Float) {
                pen.textSize=size.dp.toFloat()
                canvas.save()
                canvas.rotate(angle,x.toFloat(),y.toFloat())
                context.drawEmoji(canvas,symbol,x.toFloat(),y.toFloat(),pen)
                canvas.restore()
            }
            stamp(CASH,card.right-71.dp,card.top-13.dp,25,-14f)
            if(level>=Decoration.CROWN) stamp(CROWN,card.left+8.dp,card.top-10.dp,30,-21f)
            if(level>=Decoration.DIAMONDS) {
                stamp(GEM,card.left-7.dp,card.top+card.height/2,15,12f)
                stamp(GEM,card.right+4.dp,card.bottom+1.dp,22,-18f)
            }
        }
        super.dispatchDraw(canvas)
        if(level==Decoration.WEB) {
            val d=resources.displayMetrics.density
            canvas.save()
            canvas.translate(card.left.toFloat(),card.top.toFloat())
            canvas.scale(d,d)
            art.web(canvas,card.width/d+11f,-11f,1f)
            art.web(canvas,-11f,card.height/d+10f,-.79f)
            canvas.restore()
        }
    }
}

// Local coordinates are in dp. Decorations never receive touches.
internal class WealthArt {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin=Paint.Join.ROUND
        strokeCap=Paint.Cap.ROUND
    }
    private val path=Path()
    private fun fill(color:Long) {
        paint.style=Paint.Style.FILL
        paint.color=color.toInt()
    }
    private fun line(color:Long,width:Float) {
        fill(color)
        paint.style=Paint.Style.STROKE
        paint.strokeWidth=width
    }
    // A fan of silk stretched between the two edges of the card. The spokes
    // have independent anchor points and the cross threads sag between them.
    fun web(c:Canvas,x:Float,y:Float,size:Float) = with(c) {
        save()
        translate(x,y)
        scale(-size,size)
        val top=size>0
        val random=java.util.Random(if(top) 57L else 211L)
        val ax=if(top) 4.5f else 10f
        val ay=if(top) 7f else 3f
        val ends=if(top) floatArrayOf(
            116f,10f, 85f,14f, 59f,17f, 41f,21f, 31f,26f,
            23f,32f, 17f,44f, 13f,62f, 11f,90f, 3f,57f
        ) else floatArrayOf(
            91f,5f, 105f,12f, 71f,16f, 48f,24f, 32f,30f,
            22f,39f, 16f,62f, 9f,94f, 4f,65f
        )
        val n=ends.size/2
        fun silk(alpha:Int,thickness:Float) {
            line(0xffe6f4ff,thickness)
            paint.shader=RadialGradient(ax,ay,if(top) 106f else 98f,
                intArrayOf(0x55b8cdea,0xf6e8f7ff.toInt(),0xa3c9e6ff.toInt(),0x08d9ebff),
                floatArrayOf(0f,.26f,.64f,1f),Shader.TileMode.CLAMP)
            paint.alpha=alpha
            drawPath(path,paint)
            paint.shader=null
        }
        val dx=FloatArray(n) { ends[it*2]-ax }
        val dy=FloatArray(n) { ends[it*2+1]-ay }
        val bow=FloatArray(n) { (random.nextFloat()-.3f)*3.2f }
        fun px(i:Int,t:Float)=ax+dx[i]*t+bow[i]*t*(1-t)
        fun py(i:Int,t:Float)=ay+dy[i]*t+2.6f*t*(1-t)
        for(i in 0 until n) {
            path.rewind()
            path.moveTo(ax,ay)
            path.quadTo(ax+(dx[i]+bow[i])/2,ay+dy[i]/2+1.3f,px(i,1f),py(i,1f))
            silk(145+random.nextInt(90),if(i%3==0) .68f else .46f)
        }
        val spacing=floatArrayOf(.17f,.24f,.32f,.415f,.53f,.66f,.81f,.965f)
        val tension=FloatArray(n) { .82f+random.nextFloat()*.17f }
        for((j,r) in spacing.withIndex()) {
            val t=FloatArray(n) { r*tension[it]+(random.nextFloat()-.5f)*.033f }
            path.rewind()
            path.moveTo(px(0,t[0]),py(0,t[0]))
            for(i in 1 until n) {
                val x0=px(i-1,t[i-1])
                val y0=py(i-1,t[i-1])
                val x1=px(i,t[i])
                val y1=py(i,t[i])
                val sag=.13f+random.nextFloat()*.28f
                if((j<3 && random.nextInt(5)==0) || (!top && j==6 && i==3))
                    path.moveTo(x1,y1)
                else path.quadTo((x0+x1)/2-(y1-y0)*sag,(y0+y1)/2+(x1-x0)*sag,x1,y1)
            }
            silk(102+random.nextInt(89),if(j==7) .65f else .43f)
        }
        repeat(if(top) 15 else 9) {
            val i=1+random.nextInt(n-2)
            val t=.34f+random.nextFloat()*.59f
            val radius=.24f+random.nextFloat()*.58f
            fill(0x33b4e1ff)
            drawCircle(px(i,t),py(i,t),radius*1.7f,paint)
            fill(0xccecf9ff)
            drawCircle(px(i,t),py(i,t),radius,paint)
        }
        restore()
    }
}
