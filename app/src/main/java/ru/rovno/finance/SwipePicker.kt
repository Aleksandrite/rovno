package ru.rovno.finance

import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout

internal class SwipePicker(
    host:MainActivity, initial:Int, private val caption:String, private val titles:List<String>,
    private val pages:List<View>, private val inset:Int=0,
    private val changed:(Int)->Unit={}
):FrameLayout(host) {
    var selectedIndex=initial
        private set
    private val track=FrameLayout(host)
    private var start=0f
    private var shift=0f
    private var pressedX=0f
    private var tapped=true
    private var settling:android.animation.ValueAnimator?=null
    private val stride get() = (if(inset==0) track.width*.425f else (track.width-2*inset).toFloat()).coerceAtLeast(1f)

    private fun position(distance:Float) {
        shift=distance
        pages.forEachIndexed { index,page ->
            val relative=index-selectedIndex+distance/stride
            val offset=relative-pages.size*kotlin.math.floor((relative+pages.size/2f)/pages.size)
            val away=kotlin.math.abs(offset).coerceAtMost(1f)
            page.translationX=offset*stride
            page.alpha=1f-.57f*away
            page.scaleX=1f-.22f*away
            page.scaleY=page.scaleX
            if(inset>0) page.visibility=if(away>=1f) INVISIBLE else VISIBLE
            page.isSelected=index==selectedIndex
            page.importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
    }

    /** Reflect a choice made in the linked details sheet through the same change callback. */
    fun select(index:Int) {
        if(index==selectedIndex) return
        val forward=(index-selectedIndex+pages.size)%pages.size
        move(if(forward>pages.size/2) forward-pages.size else forward)
    }

    private fun move(step:Int) {
        settling?.cancel()
        selectedIndex=(selectedIndex+step+pages.size)%pages.size
        track.contentDescription="$caption · "+titles[selectedIndex]
        position(shift+step*stride)
        settling=android.animation.ValueAnimator.ofFloat(shift,0f).apply {
            duration=if(inset==0) 185L else 245L
            addUpdateListener { position(it.animatedValue as Float) }
            start()
        }
        if(step!=0) {
            changed(selectedIndex)
            announceForAccessibility(titles[selectedIndex])
        }
    }

    override fun onDetachedFromWindow() {
        settling?.cancel()
        super.onDetachedFromWindow()
    }

    init {
        // The middle strip clips sliding titles before they reach the fixed side icons.
        track.setPadding(inset,0,inset,0)
        track.clipToPadding=true
        pages.forEach { track.addView(it,LayoutParams(fill,fill)) }
        background=shape(field,18)
        clipToOutline=true
        addView(track,LayoutParams(fill,fill))
        track.contentDescription="$caption · "+titles[selectedIndex]
        track.isFocusable=true
        track.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> position(shift) }
        track.setAccessibilityDelegate(object:View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host:View,info:android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host,info)
                info.isScrollable=true
                info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
                info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            }
            override fun performAccessibilityAction(host:View,action:Int,args:android.os.Bundle?):Boolean {
                when(action) {
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> move(1)
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> move(-1)
                    else -> return super.performAccessibilityAction(host,action,args)
                }
                return true
            }
        })
        track.setOnTouchListener { v,e ->
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    settling?.cancel()
                    pressedX=e.x
                    tapped=true
                    start=e.x-shift

                }
                MotionEvent.ACTION_MOVE -> {
                    if(kotlin.math.abs(e.x-pressedX)>8.dp) {
                        tapped=false
                        v.parent.requestDisallowInterceptTouchEvent(true)
                    }
                    position((e.x-start).coerceIn(-stride,stride))
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> {
                    v.parent.requestDisallowInterceptTouchEvent(false)
                    val threshold=minOf(42.dp.toFloat(),stride*.28f)
                    move(when {
                        e.actionMasked==MotionEvent.ACTION_CANCEL -> 0
                        tapped && kotlin.math.abs(e.x-pressedX)<=8.dp && e.x>v.width/2f+stride/2 -> 1
                        tapped && kotlin.math.abs(e.x-pressedX)<=8.dp && e.x<v.width/2f-stride/2 -> -1
                        shift < -threshold -> 1
                        shift > threshold -> -1
                        else -> 0
                    })
                }
            }
            true
        }
    }
}
