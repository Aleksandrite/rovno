package ru.rovno.finance

import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/** Observe the stream before the scroll view. Take ownership only in the closing direction. */
internal class SheetPull(
    private val panel:View,
    private val scroll:View,
    private val grab:()->Float,
    private val move:(Float)->Unit,
    upward:Boolean=false,
    private val headerOnly: () -> Boolean = { false },
    private val settle:(Boolean,Float)->Unit
) {
    private val direction=if(upward) -1 else 1
    private val slop=ViewConfiguration.get(panel.context).scaledTouchSlop
    private val pos=IntArray(2)
    private var tracker:VelocityTracker?=null
    private var header=false
    private var x=0f
    private var y=0f
    private var offset=0f
    private var distance=0f
    private var dragging=false
    private var swallow=false

    private fun reset() {
        tracker?.recycle()
        tracker=null
        dragging=false
    }

    fun dispatch(e:MotionEvent, child:(MotionEvent)->Boolean):Boolean {
        if(e.actionMasked==MotionEvent.ACTION_DOWN) {
            reset()
            swallow=false
            panel.getLocationOnScreen(pos)
            x=e.rawX
            y=e.rawY
            if(x<pos[0] || x>=pos[0]+panel.width || y<pos[1] || y>=pos[1]+panel.height) return child(e)
            scroll.getLocationOnScreen(pos)
            header=y<pos[1]
            if (!header && headerOnly()) return child(e)
            tracker=VelocityTracker.obtain()
        }
        if(swallow) return true
        val velocity=tracker ?: return child(e)
        // The panel moves during the gesture. Use screen positions even in translated parents.
        val sample=MotionEvent.obtain(e)
        sample.setLocation(e.rawX,e.rawY)
        velocity.addMovement(sample)
        sample.recycle()
        when(e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if(!dragging) {
                    val dx=abs(e.rawX-x)
                    val dy=(e.rawY-y)*direction
                    if((dx>slop && dx>abs(dy)) || dy < -slop) {
                        reset()
                        return child(e)
                    }
                    if(!header && scroll.canScrollVertically(-direction)) {
                        // Hand off only the part of the gesture after the content reaches the relevant edge.
                        x=e.rawX
                        y=e.rawY
                        velocity.clear()
                        return child(e)
                    }
                    if(dy<=slop || dy<=dx) return child(e)
                    dragging=true
                    val cancel=MotionEvent.obtain(e)
                    cancel.action=MotionEvent.ACTION_CANCEL
                    child(cancel)
                    cancel.recycle()
                    offset=grab()
                }
                distance=((e.rawY-y)*direction).coerceAtLeast(0f)
                move(offset+distance)
                return true
            }
            MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_UP -> {
                if(dragging) {
                    if(e.actionMasked==MotionEvent.ACTION_UP) {
                        distance=((e.rawY-y)*direction).coerceAtLeast(0f)
                        move(offset+distance)
                    }
                    velocity.computeCurrentVelocity(1000)
                    val speed=velocity.yVelocity*direction
                    val threshold=minOf(panel.height*.28f,112.dp.toFloat())
                    val close=e.actionMasked==MotionEvent.ACTION_UP &&
                        (distance>=threshold || speed>800.dp) && speed > -800.dp
                    reset()
                    swallow=true
                    settle(close,speed)
                    return true
                }
                reset()
            }
        }
        // Keep receiving events even when the handle is a non-clickable decorative view.
        val handled=child(e)
        return handled || tracker!=null
    }
}
