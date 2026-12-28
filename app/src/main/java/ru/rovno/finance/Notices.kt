package ru.rovno.finance

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.*
import android.widget.*
import java.time.LocalDate

internal val noticeTint get() = surface
internal val noticeBackground get() = backdrop
internal const val NOTICE_HEIGHT_DP = 48

internal data class Notice(val id:String,val title:String,val detail:String,val debt:Debt?=null,val rule:Schedule?=null)
internal fun MainActivity.notices(all: List<Debt>, rules:List<Schedule>): List<Notice> = buildList {
    val today = LocalDate.now()
    val now = System.currentTimeMillis()
    if(!copies.contains("since")) copies.edit().putLong("since",now).apply()
    val last = copies.getLong("last",copies.getLong("since",now))
    if(copies.getBoolean("error",false) || (!autoCopies() && now-last>=DAY_MS))
        add(Notice("backup-$last-$today","Сохраните данные",
            if(autoCopies()) "Проверьте папку резервных копий" else "За последние сутки копий не было"))
    for(rule in rules) {
        if(rule.category.archived || rule.due>today.plusDays(rule.lead.toLong())) continue
        add(Notice("schedule-${rule.id}-${rule.due}-$today",rule.fullTitle,
            rule.reminder(today)+" · "+amountText(rule.amount).replace(' ','\u00a0'),rule=rule))
    }
    for(group in all.filterNot { it.closed }.groupDebts()) {
        val d=group.lead
        val due = d.due ?: continue
        if(due>today.plusDays(1)) continue
        val whenDue = when(due) {
            today -> "Сегодня"
            today.plusDays(1) -> "Завтра"
            else -> "Просрочено · "+due.format(dateFormat)
        }
        add(Notice("debt-${group.ids.joinToString()}-$due-$today-${group.paid}", if(d.borrowed) "Вернуть долг" else "Забрать долг",
            "$whenDue · ${group.person} · ${amountText(group.remaining).replace(' ', '\u00a0')}",d))
    }
}
private fun MainActivity.unread(items:List<Notice>) = items.count {
    it.id !in copies.getStringSet("seen",emptySet()).orEmpty()
}
internal fun MainActivity.financePage(report:Report, debts:List<Debt>, rules:List<Schedule>,forecast:Forecast?): View {
    val drawer=NoticeDrawer(this,notices(debts,rules))
    noticeDrawer=drawer
    return column().apply { put(drawer.strip,h=NOTICE_HEIGHT_DP.dp); put(home(report,rules,forecast)) }
}

private fun MainActivity.noticeStrip(n:Int) = row().apply {
    val caption = when {
        n==0 -> "Уведомления"
        n%100 in 11..14 -> "$n новых уведомлений"
        n%10==1 -> "$n новое уведомление"
        n%10 in 2..4 -> "$n новых уведомления"
        else -> "$n новых уведомлений"
    }
    background = android.graphics.drawable.InsetDrawable(shape(noticeTint,26,stroke).apply {
        cornerRadii = floatArrayOf(0f,0f,0f,0f,26.dp.toFloat(),26.dp.toFloat(),26.dp.toFloat(),26.dp.toFloat())
    },0,-1.dp,0,0)
    gravity = Gravity.CENTER
    val color=if(n>0) ink else muted
    put(icon(R.drawable.ic_bell,color,21),21.dp,21.dp)
    put(label(caption,15,color,true),wrap,left=10)
    if(n>0) put(View(context).apply { background=shape(0xffff4141.toInt(),5) },7.dp,7.dp,left=10)
}

// Only the lower edge travels. The page under it and the notification text stay in place.
internal class NoticeDrawer(private val host:MainActivity,private val items:List<Notice>) {
    private val height get()=host.content.height.coerceAtLeast(NOTICE_HEIGHT_DP.dp+1)
    private val travel get()=(height-NOTICE_HEIGHT_DP.dp).toFloat()
    private var fraction=0f
    private var origin=0f
    private var pulled:Float?=null
    private var motion:ValueAnimator?=null
    private var layer:FrameLayout?=null
    private lateinit var body:FrameLayout
    private lateinit var lip:View
    private lateinit var footer:View
    val showing get()=layer!=null
    val strip=host.noticeStrip(host.unread(items)).apply { bind(false) }

    private fun View.bind(close:Boolean) {
        isFocusable=true
        setOnClickListener { settle(!close) }
        pullHandle({
            stop()
            origin=fraction
        },{ dy ->
            if(dy>0 || showing) {
                val distance=origin*travel+dy
                pulled=distance
                display(distance/travel)
            }
        },{ dy,v,cancel ->
            val open=when {
                cancel -> host.noticesOpen
                v>550.dp -> true
                v< -550.dp -> false
                dy>=32.dp -> true
                dy<= -32.dp -> false
                else -> origin>=.5f
            }
            settle(open)
        })
    }

    private fun detach() {
        strip.alpha=1f
        host.content.removeView(layer)
        layer=null
        host.content.getChildAt(0).importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    private fun attach() {
        val scroll=ScrollView(host).apply { addView(host.noticeCards(items),fill,wrap) }
        val home=host.content.getChildAt(0)
        val shade=android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK)
        var down=0f
        var leaving=false
        fun shift(y:Float) {
            down=y.coerceIn(0f,height.toFloat())
            layer?.translationY=down-(1f-fraction)*travel
            shade.setBounds(0,home.scrollY,home.width,home.scrollY+home.height)
            shade.alpha=(153*(1f-down/height)).toInt()
        }
        fun finish(close:Boolean,speed:Float=0f) {
            stop()
            leaving=close
            motion=pullAnimation(down,if(close) height.toFloat() else 0f,::shift).apply {
                if(close) followRelease(height-down,speed)
                addListener(object:AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation:Animator) {
                        motion=null
                        home.overlay.remove(shade)
                        if(host.noticeDrawer!==this@NoticeDrawer) return
                        if(close) {
                            host.noticesOpen=false
                            host.syncStatusBar()
                            fraction=0f
                            detach()
                        } else if(fraction<1f) settle(true)
                    }
                })
            }
            motion?.start()
        }
        val frame=object:FrameLayout(host) {
            private var lowerHandle=false
            private val pull=SheetPull(this,scroll,{
                stop()
                pulled=null
                home.overlay.add(shade)
                down
            },::shift,::finish)
            override fun dispatchTouchEvent(event:MotionEvent):Boolean {
                if(leaving) return true
                // The original lower handle still supports swiping the curtain up.
                if(event.actionMasked==MotionEvent.ACTION_DOWN) lowerHandle=event.y>=footer.top
                if(lowerHandle) return super.dispatchTouchEvent(event)
                return pull.dispatch(event) { super.dispatchTouchEvent(it) }
            }
            override fun onDetachedFromWindow() {
                home.overlay.remove(shade)
                super.onDetachedFromWindow()
            }
        }
        layer=frame
        body=FrameLayout(host).apply {
            setBackgroundColor(noticeBackground)
            val stack=host.column()
            stack.put(host.label("Уведомления",25,ink,true).apply { pad(16,4) },top=24)
            stack.put(scroll,fill,0,1f)
            addView(stack,fill,fill)
            addView(View(host).apply { background=shape(0x557c8baa,4) },
                FrameLayout.LayoutParams(38.dp,4.dp,Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin=10.dp })
            if(items.isEmpty()) addView(host.label("Здесь пока ничего нет",18,muted,false,Gravity.CENTER),
                FrameLayout.LayoutParams(fill,wrap,Gravity.CENTER))
        }
        frame.addView(body,fill,fill)
        footer=FrameLayout(host).apply {
            background=android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(noticeBackground and 0xffffff,noticeBackground,noticeBackground))
            val close=host.row().apply {
                gravity=Gravity.CENTER
                background=shape(field,26,stroke)
                pad(20,12)
                put(host.icon(R.drawable.ic_close,ink,21),21.dp,21.dp)
                put(host.label("Закрыть",16,ink,true),wrap,left=9)
                bind(true)
                setOnClickListener {
                    home.overlay.add(shade)
                    finish(true)
                }
            }
            addView(close,FrameLayout.LayoutParams(wrap,48.dp,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin=14.dp
            })
        }
        frame.addView(footer,FrameLayout.LayoutParams(fill,96.dp,Gravity.BOTTOM))
        lip=host.noticeStrip(host.unread(items)).apply { bind(false) }
        frame.addView(lip,FrameLayout.LayoutParams(fill,NOTICE_HEIGHT_DP.dp,Gravity.BOTTOM))
        host.content.getChildAt(0).importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        host.content.addView(frame,fill,fill)
        strip.alpha=0f
        frame.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ ->
            if(layer===frame && down==0f) display(pulled?.div(travel) ?: fraction)
        }
    }

    private fun display(value:Float) {
        if(layer==null) attach()
        fraction=value.coerceIn(0f,1f)
        val offset=(1f-fraction)*travel
        layer!!.translationY= -offset
        body.translationY=offset
        val fade=(offset/88.dp).coerceIn(0f,1f)
        lip.alpha=fade
        lip.visibility=if(fade==0f) View.INVISIBLE else View.VISIBLE
        footer.alpha=1f-fade
        footer.visibility=if(fade==1f) View.INVISIBLE else View.VISIBLE
    }

    private fun stop() {
        motion?.removeAllListeners()
        motion?.cancel()
        motion=null
    }

    fun restore() { display(1f) }
    fun close() { settle(false) }

    private fun settle(open:Boolean) {
        stop()
        if(host.noticeDrawer!==this@NoticeDrawer || (layer==null && !open)) return
        pulled=null
        host.noticesOpen=open
        host.syncStatusBar()
        val target=if(open) 1f else 0f
        display(fraction)
        motion=pullAnimation(fraction,target,::display).apply {
            addListener(object:AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation:Animator) {
                    motion=null
                    if(host.noticeDrawer!==this@NoticeDrawer || host.page!=Page.HOME) return
                    if(open) {
                        host.copies.edit().putStringSet("seen",items.map { it.id }.toSet()).apply()
                        // The finance screen stays mounted during closing, including its scroll position.
                        val clean=host.noticeStrip(0)
                        strip.removeAllViews()
                        while(clean.childCount>0) {
                            val child=clean.getChildAt(0)
                            clean.removeViewAt(0)
                            strip.addView(child)
                        }
                    } else {
                        detach()
                    }
                }
            })
        }
        motion?.start()
    }
}

private fun MainActivity.noticeCards(items:List<Notice>) = column().apply {
    setPadding(16.dp,4.dp,16.dp,106.dp)
    for((title,group) in listOf("Важное" to items.filter { it.debt?.due?.isAfter(LocalDate.now())!=true },
        "Завтра" to items.filter { it.debt?.due?.isAfter(LocalDate.now())==true })) {
        if(group.isEmpty()) continue
        put(label(title,22,ink,true,Gravity.CENTER),top=24)
        for(item in group) {
            val card=put(row().apply {
                background=shape(surface,22)
                pad(16,18)
                tap {
                    val d=item.debt
                    if(item.rule!=null) {
                        scheduleEditor(item.rule)
                    } else if(d==null) {
                        focusBackup=true
                        go(Page.SETTINGS)
                    } else {
                        go(Page.DEBTS)
                        query({ debts().filterNot { it.closed }.groupDebts().find { d.first.id in it.ids } }) { current ->
                            if(current!=null && page==Page.DEBTS) debtDetails(current)
                        }
                    }
                }
            },top=12)
            val text=card.put(column(),0,wrap,1f)
            text.put(label(item.title,17,ink,true))
            text.put(if(item.debt==null && item.rule==null) label(item.detail,14,muted) else figure(item.detail,14,muted).apply {
                breakStrategy=android.text.Layout.BREAK_STRATEGY_SIMPLE
                hyphenationFrequency=android.text.Layout.HYPHENATION_FREQUENCY_NONE
            },top=4)
            card.put(icon(if(item.rule!=null) R.drawable.ic_history else if(item.debt==null) R.drawable.ic_shield else R.drawable.ic_debts,blue,23,44,field),44.dp,44.dp,left=12)
        }
    }
}
