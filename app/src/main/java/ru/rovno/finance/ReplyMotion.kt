package ru.rovno.finance

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import kotlin.math.sin

/** Move the actual option views over the new layout. No chat bitmaps or delayed answers. */
internal class ReplyMotion(private val sheet:Sheet) {
    private val options=mutableListOf<ViewGroup>()
    private val sent=mutableListOf<ViewGroup>()
    private var running:ValueAnimator?=null
    fun reset() {
        running?.cancel()
        options.clear()
        sent.clear()
    }
    fun register(row:ViewGroup,posted:Boolean) {
        if(posted) sent.add(row) else options.add(row)
    }
    fun select(choice:ViewGroup,typed:Boolean=false,submit:()->Unit) {
        if(choice.parent!=sheet.body) return
        if(!ValueAnimator.areAnimatorsEnabled() || Chat.replyMs==0L || choice.width==0) {
            submit()
            return
        }
        running?.cancel()
        val root=sheet.content
        fun bounds(v:View)=Rect(0,0,v.width,v.height).also { root.offsetDescendantRectToMyCoords(v,it) }
        val count=sent.size
        val rows=options.filter { it.parent==sheet.body }.associateWith { bounds(it) }
        val start=bounds(choice.getChildAt(0))
        rows.forEach { (row,at) ->
            row.animate().cancel()
            row.translationY=0f
            sheet.body.removeView(row)
            root.overlay.add(row)
            row.layout(at.left,at.top,at.right,at.bottom)
        }
        submit()
        val target=sent.lastOrNull()?.takeIf { (sent.size>count || typed) && it.parent==sheet.body }
        target?.alpha=0f
        // Typed input fades in place. Fly the formatted, privacy-aware bubble
        // from the field instead of moving the editor, keyboard and calculator.
        var landing:Rect?=null
        val animation=ValueAnimator.ofFloat(0f,1f)
        running=animation
        animation.duration=Chat.replyMs
        animation.interpolator=LinearInterpolator()
        animation.addUpdateListener { frame ->
            val t=frame.animatedFraction
            val progress=((t-.14f)/.86f).coerceIn(0f,1f)
            val ease=progress*progress*(3f-2f*progress)
            val fade=(1f-t*1.7f).coerceAtLeast(0f)
            for(row in rows.keys) {
                if(row!=choice || target==null) row.alpha=fade
                else if(target.isAttachedToWindow && target.width>0) {
                    val end=landing ?: bounds(target).also { landing=it }
                    val scale=1f+.055f*sin(Math.PI*(t*2.2f).coerceAtMost(1f)).toFloat()
                    if(typed) {
                        row.alpha=fade
                        target.alpha=(t*4f).coerceAtMost(1f)
                        target.scaleX=scale
                        target.scaleY=scale
                        target.translationX=(start.centerX()-end.centerX())*(1f-ease)
                        target.translationY=(start.centerY()-end.centerY())*(1f-ease)-12.dp*sin(Math.PI*progress).toFloat()
                        continue
                    }
                    row.scaleX=scale
                    row.scaleY=scale
                    row.translationX=(end.left-start.left)*ease
                    row.translationY=(end.top-start.top)*ease-12.dp*sin(Math.PI*progress).toFloat()
                    row.getChildAt(1)?.alpha=fade
                    // Amount shortcuts may have a shorter label in the transcript.
                    target.alpha=((t-.72f)/.28f).coerceIn(0f,1f)
                    row.alpha=1f-target.alpha
                }
            }
        }
        animation.addListener(object:AnimatorListenerAdapter() {
            override fun onAnimationEnd(animator:Animator) {
                rows.keys.forEach { root.overlay.remove(it) }
                target?.apply {
                    alpha=1f
                    scaleX=1f
                    scaleY=1f
                    translationX=0f
                    translationY=0f
                }
                running=null
            }
        })
        animation.start()
    }
}
