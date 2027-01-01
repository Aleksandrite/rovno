package ru.rovno.finance

import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView

/** Reuse the existing cards and scroll container when the order changes. */
internal class GoalOrder(private val host:MainActivity):LinearLayout(host) {
    private val cards=linkedMapOf<Long,View>()
    private val pins=mutableListOf<Long>()
    private var moving:View?=null
    private var busy=false

    init { orientation=VERTICAL }

    fun bind(goal:Goal,box:View,button:ImageView) {
        cards[goal.id]=box
        if(goal.slot>=0) pins.add(goal.id)
        fun update() {
            val pinned=goal.id in pins
            button.isSelected=pinned
            button.contentDescription=(if(pinned) "Открепить" else "Закрепить")+" · "+goal.title
            button.setColorFilter(if(pinned) FinanceStyle.bar else FinanceStyle.secondary)
            button.background=shape(if(pinned) FinanceStyle.accent else FinanceStyle.chip,20)
            button.rotation=if(pinned) 0f else 35f
            box.isLongClickable=pinned
        }
        button.tap {
            if(busy || moving!=null) return@tap
            busy=true
            host.query({ togglePin(goal.id) },{ busy=false }) {
                busy=false
                if(!pins.remove(goal.id)) pins.add(0,goal.id)
                update()
                animateOrder(box)
            }
        }
        enableDrag(box,goal.id)
        update()
    }

    private fun animateOrder(active:View) {
        val old=cards.values.associateWith { it.y }
        val ids=pins+cards.keys.filterNot { it in pins }.sortedDescending()
        var y=0
        for(id in ids) {
            val v=cards.getValue(id)
            v.animate().cancel()
            bringChildToFront(v)
            y+=(v.layoutParams as LayoutParams).topMargin
            v.translationY=old.getValue(v)-y
            y+=v.height
            v.translationZ=if(v==active) 6.dp.toFloat() else 0f
            v.animate().translationY(0f).translationZ(0f).setDuration(210).start()
        }
        requestLayout()
    }

    private fun enableDrag(box:View,id:Long) {
        var down=0f
        var finger=0f
        var initialScroll=0
        var destination=0
        fun place() {
            val scroll=parent?.parent as? ScrollView ?: return
            val last=cards.getValue(pins.last())
            val travel=(finger-down+scroll.scrollY-initialScroll)
                .coerceIn(-box.top.toFloat(),(last.bottom-box.bottom).coerceAtLeast(0).toFloat())
            box.translationY=travel
            val from=pins.indexOf(id)
            destination=from
            pins.forEachIndexed { index,otherId ->
                if(otherId==id) return@forEachIndexed
                val other=cards.getValue(otherId)
                // Move a neighbour as soon as the leading edge crosses its midpoint.
                val midpoint=other.top+other.height/2f
                val swap=if(index<from) box.top+travel<midpoint else box.bottom+travel>midpoint
                if(swap) destination+=if(index<from) -1 else 1
                val shift=if(!swap) 0 else (box.height+14.dp)*if(index<from) 1 else -1
                if(other.tag!=shift) {
                    other.tag=shift
                    other.animate().translationY(shift.toFloat()).setDuration(135).start()
                }
            }
        }
        val edgeScroll=object:Runnable {
            private val pos=IntArray(2)
            override fun run() {
                if(moving!==box || !isAttachedToWindow) return
                val scroll=parent?.parent as? ScrollView ?: return
                scroll.getLocationOnScreen(pos)
                val y=finger-pos[1]
                val step=when {
                    y<64.dp -> -7.dp
                    y>scroll.height-64.dp -> 7.dp
                    else -> 0
                }
                if(step!=0) {
                    scroll.scrollBy(0,step)
                    place()
                }
                postOnAnimation(this)
            }
        }
        box.setOnLongClickListener {
            if(busy || moving!=null || id !in pins || pins.size<2) return@setOnLongClickListener false
            val scroll=parent?.parent as? ScrollView ?: return@setOnLongClickListener false
            initialScroll=scroll.scrollY
            destination=pins.indexOf(id)
            moving=box
            box.animate().cancel()
            box.translationZ=10.dp.toFloat()
            box.alpha=.94f
            box.parent.requestDisallowInterceptTouchEvent(true)
            postOnAnimation(edgeScroll)
            true
        }
        box.setOnTouchListener { _,e ->
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { down=e.rawY; finger=down }
                MotionEvent.ACTION_MOVE -> if(moving===box) { finger=e.rawY; place() }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> if(moving===box) {
                    moving=null
                    removeCallbacks(edgeScroll)
                    box.parent.requestDisallowInterceptTouchEvent(false)
                    box.alpha=1f
                    cards.values.forEach { it.tag=null }
                    if(e.actionMasked==MotionEvent.ACTION_UP && destination!=pins.indexOf(id)) {
                        pins.remove(id)
                        pins.add(destination,id)
                        val order=pins.toList()
                        busy=true
                        host.query({ reorderPins(order) },{ busy=false; host.refresh(true) }) { busy=false }
                    }
                    animateOrder(box)
                }
            }
            false
        }
    }
}
