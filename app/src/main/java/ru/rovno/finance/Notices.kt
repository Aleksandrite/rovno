package ru.rovno.finance

import android.view.*
import android.widget.*
import java.time.LocalDate

internal val noticeTint get() = if(bankTheme) surface else 0xff212a39.toInt()
internal val noticeBackground get() = if(bankTheme) 0xff121212.toInt() else 0xff101929.toInt()
internal const val NOTICE_HEIGHT_DP = 48

internal data class Notice(val id:String,val title:String,val detail:String,val debt:Debt?=null)
internal fun MainActivity.notices(all: List<Debt>): List<Notice> = buildList {
    val today = LocalDate.now()
    val now = System.currentTimeMillis()
    if(!copies.contains("since")) copies.edit().putLong("since",now).apply()
    val last = copies.getLong("last",copies.getLong("since",now))
    if(copies.getBoolean("error",false) || (!autoCopies() && now-last>=DAY_MS))
        add(Notice("backup-$last-$today","Сохраните данные",
            if(autoCopies()) "Проверьте папку резервных копий" else "За последние сутки копий не было"))
    for(d in all) {
        val due = d.due ?: continue
        if(d.closed || due>today.plusDays(1)) continue
        val whenDue = when(due) {
            today -> "Сегодня"
            today.plusDays(1) -> "Завтра"
            else -> "Просрочено · "+due.format(dateFormat)
        }
        add(Notice("debt-${d.first.id}-$due-$today-${d.paid}", if(d.borrowed) "Вернуть долг" else "Забрать долг",
            "$whenDue · ${d.person} · ${amountText(d.remaining).replace(' ', '\u00a0')}",d))
    }
}
private fun MainActivity.unread(items:List<Notice>) = items.count {
    it.id !in copies.getStringSet("seen",emptySet()).orEmpty()
}
internal fun MainActivity.financePage(report:Report, debts:List<Debt>): View {
    val items = notices(debts)
    val n = unread(items)
    val caption = when {
        n==0 -> "Уведомления"
        n%100 in 11..14 -> "$n новых уведомлений"
        n%10==1 -> "$n новое уведомление"
        n%10 in 2..4 -> "$n новых уведомления"
        else -> "$n новых уведомлений"
    }
    var drawer: FrameLayout? = null
    val height = { content.height.coerceAtLeast(1).toFloat() }
    fun reveal():FrameLayout = drawer ?: noticePage(items).apply {
        translationY = -height()
        content.addView(this,fill,fill)
        drawer=this
    }
    fun settle(open:Boolean) {
        val layer=drawer ?: return
        layer.animate().cancel()
        if(open) {
            noticesOpen=true
            syncStatusBar()
            copies.edit().putStringSet("seen",items.map { it.id }.toSet()).apply()
        }
        layer.animate().translationY(if(open) 0f else -height())
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.35f))
            .setDuration(if(open) 230L else 150L).withEndAction {
                if(!open) {
                    content.removeView(layer)
                    if(drawer===layer) drawer=null
                } else if(layer.parent===content && content.childCount==2) {
                    content.removeViewAt(0)
                }
            }.start()
    }
    val strip = row().apply {
        background = android.graphics.drawable.InsetDrawable(shape(noticeTint,26,stroke).apply {
            cornerRadii = floatArrayOf(0f,0f,0f,0f,26.dp.toFloat(),26.dp.toFloat(),26.dp.toFloat(),26.dp.toFloat())
        },0,-1.dp,0,0)
        gravity = Gravity.CENTER
        put(icon(R.drawable.ic_bell,if(n>0 || !bankTheme) ink else muted,21),21.dp,21.dp)
        put(label(caption,15,if(n>0 || !bankTheme) ink else muted,true),wrap,left=10)
        if(n>0) put(View(context).apply { background=shape(0xffff4141.toInt(),5) },7.dp,7.dp,left=10)
        tap { reveal(); settle(true) }
        var start=0f
        var dragging=false
        val slop=ViewConfiguration.get(context).scaledTouchSlop
        setOnTouchListener { v,event ->
            val dy=event.rawY-start
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    start=event.rawY
                    dragging=false
                    v.parent.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    if(dy>slop) dragging=true
                    if(dragging) {
                        val layer=reveal()
                        layer.animate().cancel()
                        layer.translationY=(dy + v.height - height()).coerceIn(-height(),0f)
                    }
                }
                MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_UP -> {
                    v.parent.requestDisallowInterceptTouchEvent(false)
                    if(event.actionMasked==MotionEvent.ACTION_UP &&
                        (dy>=32.dp || (!dragging && kotlin.math.abs(dy)<=slop))) v.performClick()
                    else settle(false)
                }
            }
            true
        }
    }
    return column().apply { put(strip,h=NOTICE_HEIGHT_DP.dp); put(home(report)) }
}
internal fun MainActivity.noticePage(items:List<Notice>) = FrameLayout(this).apply {
    val bg=noticeBackground
    setBackgroundColor(bg)
    val scroll=ScrollView(context)
    addView(scroll,fill,fill)
    scroll.addView(noticeCards(items),fill,wrap)
    if(items.isEmpty()) {
        addView(label("Здесь пока ничего нет",18,muted,false,Gravity.CENTER),
            FrameLayout.LayoutParams(fill,wrap,Gravity.CENTER))
    }
    val footer=FrameLayout(context).apply {
        background=android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(bg and 0xffffff,bg,bg))
        val close=row().apply {
            gravity=Gravity.CENTER
            background=shape(if(bankTheme) 0xff303033.toInt() else field,26,stroke)
            pad(20,12)
            put(icon(R.drawable.ic_close,ink,21),21.dp,21.dp)
            put(label("Закрыть",16,ink,true),wrap,left=9)
            tap { go(Page.HOME) }
        }
        addView(close,FrameLayout.LayoutParams(wrap,48.dp,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin=14.dp
        })
    }
    addView(footer,FrameLayout.LayoutParams(fill,96.dp,Gravity.BOTTOM))
}

private fun MainActivity.noticeCards(items:List<Notice>) = column().apply {
    setPadding(16.dp,18.dp,16.dp,106.dp)
    put(label("Уведомления",25,ink,true))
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
                    if(d==null) {
                        focusBackup=true
                        go(Page.SETTINGS)
                    } else {
                        go(Page.DEBTS)
                        query({ debts(d.first.id).firstOrNull() }) { current ->
                            if(current!=null && !current.closed && page==Page.DEBTS) debtDetails(current)
                        }
                    }
                }
            },top=12)
            val text=card.put(column(),0,wrap,1f)
            text.put(label(item.title,17,ink,true))
            text.put(if(item.debt==null) label(item.detail,14,muted) else figure(item.detail,14,muted).apply {
                breakStrategy=android.text.Layout.BREAK_STRATEGY_SIMPLE
                hyphenationFrequency=android.text.Layout.HYPHENATION_FREQUENCY_NONE
            },top=4)
            card.put(icon(if(item.debt==null) R.drawable.ic_shield else R.drawable.ic_debts,blue,23,44,field),44.dp,44.dp,left=12)
        }
    }
}
