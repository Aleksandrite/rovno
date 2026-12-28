package ru.rovno.finance

import android.animation.ValueAnimator
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs

internal const val PULL_MS=230L
internal fun pullAnimation(from:Float,to:Float,update:(Float)->Unit) =
    ValueAnimator.ofFloat(from,to).apply {
        duration=PULL_MS
        interpolator=DecelerateInterpolator(1.35f)
        addUpdateListener { update(it.animatedValue as Float) }
    }

// Screen coordinates stay stable even while the handle itself is moving.
internal fun View.pullHandle(begin:()->Unit, move:(Float)->Unit, release:(Float,Float,Boolean)->Unit) {
    val slop=ViewConfiguration.get(context).scaledTouchSlop
    var start=0f
    var last=0f
    var stamp=0L
    var velocity=0f
    var dragging=false
    var cancelled=false
    setOnTouchListener { view,e ->
        val dy=e.rawY-start
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                start=e.rawY
                last=start
                stamp=e.eventTime
                dragging=false
                cancelled=false
                velocity=0f
                begin()
            }
            MotionEvent.ACTION_POINTER_DOWN -> cancelled=true
            MotionEvent.ACTION_MOVE -> if(!cancelled) {
                if(abs(dy)>slop) dragging=true
                if(dragging) {
                    if(e.rawY!=last) {
                        velocity=(e.rawY-last)*1000f/(e.eventTime-stamp).coerceAtLeast(8L)
                        stamp=e.eventTime
                        last=e.rawY
                    }
                    move(dy)
                }
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if(e.eventTime-stamp>60) velocity=0f
                if(cancelled || e.actionMasked==MotionEvent.ACTION_CANCEL) release(0f,0f,true)
                else if(!dragging && abs(dy)<=slop) view.performClick()
                else release(dy,velocity,false)
            }
        }
        true
    }
}

// Cubic Hermite curve. Match finger velocity on release and reach the bottom at rest.
// Restrict the initial slope to the monotone range so fast flings cannot overshoot.
internal fun ValueAnimator.followRelease(pixels:Float,speed:Float) {
    if(pixels<=0f) return
    val velocity=speed.coerceAtLeast(0f)
    if(velocity>0f) duration=minOf(duration,(2700f*pixels/velocity).toLong().coerceAtLeast(32))
    val slope=(velocity*duration/(1000f*pixels)).coerceAtMost(3f)
    interpolator=android.animation.TimeInterpolator { t ->
        t*(slope*(1f-t)*(1f-t)+t*(3f-2f*t))
    }
}
