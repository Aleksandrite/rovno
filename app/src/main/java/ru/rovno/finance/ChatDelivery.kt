package ru.rovno.finance

import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator

// A turn consists of the bubbles following the last sent reply, then its controls.
// Keep the history attached and append each new bubble just once.
internal class ChatDelivery(private val sheet:Sheet,private val timeline:ChatTimeline,private val indicator:(SpendingMode)->View) {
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

    fun welcome(joins:List<View>,count:(Int)->Unit) {
        val turn=generation
        val first=body.indexOfChild(joins.first())
        val rest=(first+joins.size until body.childCount).map { body.getChildAt(it) }
        body.removeViews(first,body.childCount-first)
        count(1)
        joins.forEachIndexed { index,view ->
            handler.postDelayed({
                if(turn!=generation || !sheet.showing) return@postDelayed
                body.addView(view)
                appear(view)
                count(index+2)
                if(index==joins.lastIndex) {
                    rest.forEach { body.addView(it) }
                    deliver(afterReply=true)
                }
                sheet.scrollToLatest(smooth=true)
            },Chat.joinMs*(index+1))
        }
    }

    fun deliver(afterReply:Boolean,schedule:List<Long>?=null,done:()->Unit={}) {
        if(messages.isEmpty()) {
            timeline.finish()
            done()
            return
        }
        val turn=generation
        val last=body.indexOfChild(messages.last().group)
        val controls=(last+1 until body.childCount).map { body.getChildAt(it) }
        val queue=mutableListOf<Pair<SpendingMode,()->Unit>>()
        val now=System.currentTimeMillis()
        val sent=schedule?.takeWhile { it in 1..now }?.size ?: 0
        var position=0
        for((mode,group,bubbles) in messages) {
            val parts=(0 until bubbles.childCount).map { bubbles.getChildAt(it) }
            if(position>=sent) body.removeView(group)
            parts.forEachIndexed { index,part ->
                if(position++<sent) return@forEachIndexed
                bubbles.removeView(part)
                queue.add(mode to {
                    if(index==0) body.addView(group)
                    bubbles.addView(part)
                    appear(if(index==0) group else part)
                })
            }
        }
        messages.clear()
        if(queue.isEmpty()) {
            timeline.finish()
            done()
            return
        }
        controls.forEach { body.removeView(it) }
        timeline.finish()

        fun later(delay:Long,action:()->Unit) {
            handler.postDelayed({
                if(turn==generation && sheet.showing) action()
            },delay)
        }
        fun show(index:Int,typing:Long=Chat.typingMs) {
            val (mode,append)=queue[index]
            fun reveal() {
                append()
                timeline.reveal()
                sheet.scrollToLatest(smooth=true)
                if(index<queue.lastIndex) later(Chat.pauseMs) { show(index+1) }
                else {
                    done()
                    if(controls.isNotEmpty()) later(Chat.answersMs) {
                        controls.forEach { body.addView(it); appear(it) }
                        sheet.scrollToLatest(smooth=true)
                    }
                }
            }
            if(index==0 && !afterReply) reveal()
            else {
                val line=body.put(indicator(mode),top=if(index==0) 10 else 4)
                sheet.scrollToLatest(smooth=true)
                later(typing) {
                    body.removeView(line)
                    reveal()
                }
            }
        }
        if(schedule!=null) {
            // Resume even in the middle of a multi-bubble reply. No tick animation
            // for a choice already sent before the sheet opened.
            val remaining=if(schedule[sent]>0) (schedule[sent]-now).coerceAtLeast(0L)
                else Chat.typingMs+Chat.pauseMs
            later((remaining-Chat.typingMs).coerceAtLeast(0L)) { show(0,minOf(remaining,Chat.typingMs)) }
            return
        }
        val reply=if(afterReply) timeline.lastReply() else null
        if(reply==null) show(0) else {
            reply.ticks=0
            val flight=if(ValueAnimator.areAnimatorsEnabled()) Chat.replyMs else 0L
            later(flight+60L) {
                reply.ticks=1
                later(200L) {
                    reply.ticks=2
                    later(100L) { show(0) }
                }
            }
        }
    }

    private fun appear(view:View) {
        if(!ValueAnimator.areAnimatorsEnabled()) return
        view.alpha=0f
        view.translationY=8.dp.toFloat()
        view.animate().alpha(1f).translationY(0f).setDuration(Chat.appearMs)
            .setInterpolator(DecelerateInterpolator()).start()
    }
}
