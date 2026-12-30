package ru.rovno.finance

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout

/** A temporary layer above the scroll view. No duplicate text or screenshots of the chat. */
internal class ReplySelection(private val sheet:Sheet,private val delivery:ChatDelivery) {
    private var removal:ValueAnimator?=null
    fun finishRemoval() { removal?.end() }

    // Stagger the rows from newest to oldest, keeping the total duration bounded.
    private fun removeBranch(reply:View,edit:()->Unit) {
        val body=sheet.body
        val first=body.indexOfChild(reply)
        if(first<0 || removal!=null) return
        delivery.reset()
        if(!ValueAnimator.areAnimatorsEnabled()) {
            edit()
            return
        }
        val rows=(body.childCount-1 downTo first).map { body.getChildAt(it) }
        val delay=minOf(Chat.staggerMs.toFloat(),Chat.staggerMs*4.45f/(rows.size-1).coerceAtLeast(1))
        val root=sheet.content
        val blocker=View(body.context).apply { isClickable=true }
        root.addView(blocker,fill,fill)
        rows.forEach { row ->
            row.animate().cancel()
            row.pivotX=row.width*.5f
            row.pivotY=0f
        }
        val animation=ValueAnimator.ofFloat(0f,1f)
        removal=animation
        animation.duration=Chat.eraseMs+(delay*(rows.size-1)).toLong()
        animation.interpolator=android.view.animation.LinearInterpolator()
        animation.addUpdateListener { frame ->
            val elapsed=frame.animatedFraction*animation.duration
            rows.forEachIndexed { index,row ->
                val t=((elapsed-delay*index)/Chat.eraseMs.toFloat()).coerceIn(0f,1f)
                val ease=t*t*(3f-2f*t)
                row.alpha=1f-ease
                row.translationY=-12.dp*ease
                row.scaleX=1f-.06f*ease
                row.scaleY=1f-.12f*ease
            }
        }
        animation.addListener(object:AnimatorListenerAdapter() {
            override fun onAnimationEnd(animator:Animator) {
                removal=null
                root.removeView(blocker)
                edit()
            }
        })
        animation.start()
    }

    private var layer:FrameLayout?=null
    private val scrollListener=ViewTreeObserver.OnScrollChangedListener { clear() }

    fun clear(animate:Boolean=false) {
        val old=layer ?: return
        layer=null
        sheet.dismissAction=null
        val root=sheet.content
        root.viewTreeObserver.removeOnScrollChangedListener(scrollListener)
        old.animate().cancel()
        old.isClickable=false
        old.getChildAt(old.childCount-1).apply { isClickable=false; contentDescription=null }
        old.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if(animate) old.animate().alpha(0f).setDuration(Chat.dismissMs).withEndAction { root.removeView(old) }.start()
        else root.removeView(old)
    }

    fun show(reply:View,edit:()->Unit) {
        if(removal!=null || !sheet.showing || !reply.isAttachedToWindow) return
        clear()
        val root=sheet.content
        val size=48.dp
        // Lay out after the scroll view so resize and keyboard changes use the new coordinates.
        val overlay=object:FrameLayout(reply.context) {
            private val bounds=Rect()
            override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) = alignWithReply()
            override fun dispatchDraw(canvas:android.graphics.Canvas) {
                // ScrollView can advance its scroller between layout and drawing.
                alignWithReply()
                super.dispatchDraw(canvas)
            }
            private fun alignWithReply() {
                if(!reply.isAttachedToWindow) return
                bounds.set(0,0,reply.width,reply.height)
                root.offsetDescendantRectToMyCoords(reply,bounds)
                getChildAt(0).layout(0,bounds.top-4.dp,width,bounds.bottom+4.dp)
                getChildAt(1).layout(bounds.left,bounds.top,bounds.right,bounds.bottom)
                val x=(bounds.centerX()-size/2).coerceIn(0,(width-size).coerceAtLeast(0))
                val y=(bounds.top-size+4.dp).coerceAtLeast(0)
                getChildAt(2).layout(x,y,x+size,y+size)
            }
        }
        layer=overlay
        sheet.dismissAction={ clear(true) }
        overlay.contentDescription="Отменить выделение"
        overlay.setOnClickListener { clear(true) }
        val glow=View(reply.context).apply {
            background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                IntArray(12) { tint(ChatStyle.accent,if(it==0 || it==11) 0 else 35) })
        }
        overlay.addView(glow,fill,reply.height+8.dp)
        val light=View(reply.context).apply {
            background=shape(tint(Color.WHITE,34)).apply {
                val r=19.dp.toFloat()
                cornerRadii=floatArrayOf(r,r,r,r,6.dp.toFloat(),6.dp.toFloat(),r,r)
            }
        }
        overlay.addView(light,reply.width,reply.height)
        val pencil=reply.context.icon(R.drawable.ic_edit,Color.WHITE,21,36).apply {
            background=ChatStyle.submit()
            elevation=4.dp.toFloat()
        }
        val target=FrameLayout(reply.context).apply {
            addView(pencil,FrameLayout.LayoutParams(36.dp,36.dp,android.view.Gravity.CENTER))
            isFocusable=true
            contentDescription="Редактировать"
            setOnClickListener {
                if(layer===overlay && sheet.showing) {
                    clear()
                    removeBranch(reply,edit)
                }
            }
        }
        overlay.addView(target,size,size)
        root.addView(overlay,fill,fill)
        root.viewTreeObserver.addOnScrollChangedListener(scrollListener)
        overlay.alpha=0f
        overlay.animate().alpha(1f).setDuration(Chat.selectMs).start()
        target.scaleX=.8f
        target.scaleY=.8f
        target.animate().scaleX(1f).scaleY(1f).setDuration(Chat.selectMs).start()
    }
}
