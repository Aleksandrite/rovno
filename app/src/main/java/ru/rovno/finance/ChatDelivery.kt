package ru.rovno.finance

import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator

// A turn consists of the bubbles following the last sent reply, then its controls.
// Keep the history attached and append each new bubble just once.
internal class ChatDelivery(private val sheet:Sheet,private val indicator:(SpendingMode)->View) {
    private val handler=Handler(Looper.getMainLooper())
    private val body=sheet.body
    private data class Message(val mode:SpendingMode,val group:View,val bubbles:ViewGroup)
    private val messages=mutableListOf<Message>()
    private var generation=0

    fun reset() {
        generation++
        handler.removeCallbacksAndMessages(null)
        messages.clear()
    }

    fun sent()=messages.clear()
    fun register(mode:SpendingMode,group:View,bubbles:ViewGroup) {
        messages.add(Message(mode,group,bubbles))
    }

    fun deliver(afterReply:Boolean) {
        if(messages.isEmpty()) return
        val turn=generation
        val last=body.indexOfChild(messages.last().group)
        val controls=(last+1 until body.childCount).map { body.getChildAt(it) }
        val queue=mutableListOf<Pair<SpendingMode,()->Unit>>()
        for((mode,group,bubbles) in messages) {
            val parts=(0 until bubbles.childCount).map { bubbles.getChildAt(it) }
            body.removeView(group)
            bubbles.removeAllViews()
            parts.forEachIndexed { index,part ->
                queue.add(mode to {
                    if(index==0) body.addView(group)
                    bubbles.addView(part)
                    appear(if(index==0) group else part)
                })
            }
        }
        controls.forEach { body.removeView(it) }
        messages.clear()

        fun later(delay:Long,action:()->Unit) {
            handler.postDelayed({
                if(turn==generation && sheet.showing) action()
            },delay)
        }
        fun show(index:Int) {
            val (mode,append)=queue[index]
            fun reveal() {
                append()
                sheet.scrollToLatest(smooth=true)
                if(index<queue.lastIndex) later(500L) { show(index+1) }
                else if(controls.isNotEmpty()) later(270L) {
                    controls.forEach { body.addView(it); appear(it) }
                    sheet.scrollToLatest(smooth=true)
                }
            }
            if(index==0 && !afterReply) reveal()
            else {
                val line=body.put(indicator(mode),top=if(index==0) 10 else 4)
                sheet.scrollToLatest(smooth=true)
                later(REPLY_MS) {
                    body.removeView(line)
                    reveal()
                }
            }
        }
        show(0)
    }

    private fun appear(view:View) {
        if(!ValueAnimator.areAnimatorsEnabled()) return
        view.alpha=0f
        view.translationY=8.dp.toFloat()
        view.animate().alpha(1f).translationY(0f).setDuration(180L)
            .setInterpolator(DecelerateInterpolator()).start()
    }
}
