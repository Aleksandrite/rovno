package ru.rovno.finance

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.roundToInt

// The rail keeps its scroll position when the grid opens. Only build the grid on demand.
internal class ScheduleDeck(ctx:Context, private val count:Int, private val tile:(Int,Boolean)->View):
    FrameLayout(ctx),CardFold {
    private val rail=ctx.row()
    private var spread=0f
    private val scroller=object:HorizontalScrollView(ctx) {
        override fun onMeasure(w:Int,h:Int) {
            val available=MeasureSpec.getSize(w)
            val compact=((available-16.dp)/2.30f).roundToInt()
            val wide=(available-8.dp)/2f
            val tileWidth=(compact+(wide-compact)*spread).roundToInt()
            for(i in 0 until rail.childCount) {
                val child=rail.getChildAt(i)
                if(child.layoutParams.width!=tileWidth) {
                    child.layoutParams.width=tileWidth
                    child.forceLayout()
                    rail.forceLayout()
                }
            }
            super.onMeasure(w,h)
        }
    }
    private var grid:LinearLayout?=null
    private var motion:ValueAnimator?=null
    private var extra=0f
    private var travel=0f
    private var expanded=false
    private var origin=0f
    val handle=FrameLayout(ctx).apply {
        addView(View(ctx).apply { background=shape(tint(muted,150),3) },
            LayoutParams(40.dp,4.dp,Gravity.CENTER))
        contentDescription="Развернуть регулярные операции"
        isFocusable=true
        setOnClickListener { settle(!expanded) }
        pullHandle({
            stop()
            prepare()
            scroller.visibility=VISIBLE
            grid?.visibility=VISIBLE
            show(extra)
            origin=extra
        },{ dy ->
            show((origin+dy).coerceIn(0f,travel))
        },{ dy,v,cancel ->
            val open=when {
                cancel -> expanded
                abs(v)>550.dp -> v>0
                abs(dy)>=32.dp -> dy>0
                else -> expanded
            }
            settle(open)
        })
    }

    init {
        for(i in 0 until count) rail.put(tile(i,false),1,fill,left=if(i==0) 0 else 8)
        scroller.isHorizontalScrollBarEnabled=false
        scroller.overScrollMode=OVER_SCROLL_NEVER
        scroller.addView(rail,wrap,wrap)
        addView(scroller,fill,wrap)
    }

    private fun prepare() {
        if(grid!=null) return
        val rows=context.column().apply { clipChildren=false }
        for(i in 0 until count step 2) {
            val line=rows.put(context.row().apply { clipChildren=false },top=if(i==0) 0 else 8)
            line.put(tile(i,true),0,fill,1f)
            line.put(if(i+1<count) tile(i+1,true) else View(context),0,fill,1f,left=8)
        }
        rows.alpha=0f
        rows.importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(rows,fill,wrap)
        grid=rows
        rows.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),MeasureSpec.UNSPECIFIED)
        travel=(rows.measuredHeight-scroller.measuredHeight).coerceAtLeast(1).toFloat()
    }

    override fun onMeasure(w:Int,h:Int) {
        super.onMeasure(w,h)
        val base=scroller.measuredHeight
        grid?.let { travel=(it.measuredHeight-base).coerceAtLeast(1).toFloat() }
        if(expanded && motion==null && extra>=travel) extra=travel
        setMeasuredDimension(measuredWidth,base+extra.roundToInt())
    }

    private fun show(pixels:Float) {
        extra=pixels
        // Grow the existing first two tiles into their grid positions. Only the new
        // row is revealed below them, so text never blinks or appears twice.
        if(scroller.scrollX==0) {
            spread=(pixels/travel.coerceAtLeast(1f)).coerceIn(0f,1f)
            scroller.alpha=1f
            scroller.forceLayout()
            grid?.getChildAt(0)?.visibility=INVISIBLE
            grid?.alpha=1f
        } else {
            // A scrolled rail can contain entirely different payments.
            spread=0f
            grid?.getChildAt(0)?.visibility=VISIBLE
            val fraction=(pixels/28.dp).coerceIn(0f,1f)
            scroller.alpha=1f-fraction
            grid?.alpha=fraction
        }
        requestLayout()
    }

    fun pauseForPickup(paused:Boolean) {
        if(paused) motion?.pause() else motion?.resume()
    }

    override fun foldForDrag():ValueAnimator? {
        if(!expanded) return null
        animateRows(open=false)
        return motion
    }

    override fun restoreAfterDrag() {
        if(expanded) animateRows(open=true)
    }

    private fun stop() {
        motion?.removeAllListeners()
        motion?.cancel()
        motion=null
    }

    private fun animateRows(open:Boolean,preview:Boolean=false) {
        stop()
        prepare()
        scroller.visibility=VISIBLE
        grid?.visibility=VISIBLE
        show(extra)
        val target=if(open || preview) travel else 0f
        motion=pullAnimation(extra,target,::show).apply {
            if(preview) {
                duration=1500L
                repeatMode=ValueAnimator.REVERSE
                repeatCount=1
                interpolator=AccelerateDecelerateInterpolator()
            }
            addListener(object:AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation:Animator) {
                    motion=null
                    scroller.visibility=if(open) INVISIBLE else VISIBLE
                    grid?.visibility=if(open) VISIBLE else INVISIBLE
                    grid?.getChildAt(0)?.visibility=VISIBLE
                    grid?.importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_AUTO
                }
            })
        }
        motion?.start()
    }

    private fun settle(open:Boolean) {
        expanded=open
        handle.contentDescription=if(open) "Свернуть регулярные операции" else "Развернуть регулярные операции"
        animateRows(open)
    }

    fun hint() {
        // With exactly three templates the full grid adds one complete row.
        if(count!=3 || !ValueAnimator.areAnimatorsEnabled()) return
        // The panel is built before attachment. Wait for the rail's actual width
        // and height before measuring the extra row, including at large font sizes.
        addOnLayoutChangeListener(object:OnLayoutChangeListener {
            override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,ol:Int,ot:Int,or:Int,ob:Int) {
                if(width==0 || height==0) return
                removeOnLayoutChangeListener(this)
                post {
                    if(isAttachedToWindow && motion==null && !expanded) animateRows(open=false,preview=true)
                }
            }
        })
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
