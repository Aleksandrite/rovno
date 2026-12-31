package ru.rovno.finance

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.math.BigDecimal
import java.math.RoundingMode

internal fun Int.daysText()=when {
    this==0 -> "меньше дня"
    this%100 in 11..14 -> "$this дней"
    this%10==1 -> "$this день"
    this%10 in 2..4 -> "$this дня"
    else -> "$this дней"
}

private const val GRAPH_KEY="guideGraph"


private class GuideGraph(ctx:Context,val data:Forecast,val style:Int,val color:Int,private val norm:BigDecimal):View(ctx) {
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap=Paint.Cap.ROUND }
    private val dash=DashPathEffect(floatArrayOf(3.dp.toFloat(),3.dp.toFloat()),0f)
    private val recent=List(7) { data.week.getOrNull(data.week.size-7+it) ?: BigDecimal.ZERO }
    private val ceiling=(recent.maxOrNull() ?: BigDecimal.ZERO).max(norm).max(BigDecimal("0.01"))
    private val ratios=recent.map { ratio(it) }
    private fun ratio(n:BigDecimal)=n.divide(ceiling,6,RoundingMode.HALF_UP).toFloat()
    init {
        contentDescription=if(style==2) "До конца периода ${data.days.daysText()} из ${data.periodDays}"
            else "Траты за семь дней, начиная с самого раннего. "+recent.joinToString { it.rubles() }+". Пунктир — ориентир на сегодня."
    }
    override fun onDraw(canvas:Canvas) {
        if(style==2) {
            val x=width/2f
            val y=height/2f
            val radius=minOf(x,y)-4.dp
            pen.style=Paint.Style.STROKE
            pen.strokeWidth=4.dp.toFloat()
            pen.color=tint(muted,52)
            canvas.drawCircle(x,y,radius,pen)
            pen.color=color
            canvas.drawArc(x-radius,y-radius,x+radius,y+radius,-90f,360f*data.days/data.periodDays,false,pen)
            pen.style=Paint.Style.FILL
            pen.textAlign=Paint.Align.CENTER
            pen.textSize=15.dp.toFloat()
            pen.color=ink
            canvas.drawText(data.days.toString(),x,y-(pen.ascent()+pen.descent())/2,pen)
            return
        }
        val step=width/7f
        val base=height-4.dp.toFloat()
        fun y(value:Float)=base-(base-5.dp)*value
        if(style==1) {
            val area=android.graphics.Path().apply {
                moveTo(step*.5f,base)
                for(i in ratios.indices) lineTo((i+.5f)*step,y(ratios[i]))
                lineTo(6.5f*step,base)
                close()
            }
            pen.shader=android.graphics.LinearGradient(0f,0f,0f,base,tint(FinanceStyle.accent,80),
                tint(FinanceStyle.accent,0),android.graphics.Shader.TileMode.CLAMP)
            canvas.drawPath(area,pen)
            pen.shader=null
        }
        pen.color=color
        pen.strokeWidth=1.dp.toFloat()
        pen.pathEffect=dash
        canvas.drawLine(1f,y(ratio(norm)),width-1f,y(ratio(norm)),pen)
        pen.pathEffect=null
        pen.strokeWidth=2.dp.toFloat()
        for(i in ratios.indices) {
            val x=(i+.5f)*step
            val top=y(ratios[i])
            pen.color=if(i==6) color else FinanceStyle.accent
            if(style==0) {
                val half=step*.34f
                canvas.drawRoundRect(x-half,minOf(top,base-1.dp),x+half,base+2.dp,2.dp.toFloat(),2.dp.toFloat(),pen)
            } else {
                if(i>0) canvas.drawLine(x-step,y(ratios[i-1]),x,top,pen)
                canvas.drawCircle(x,top,if(i==6) 3.dp.toFloat() else 2.dp.toFloat(),pen)
            }
        }
    }
}

internal fun Forecast.guideTitle(hidden:Boolean)=when {
    limit==null -> "Лимит"
    veryLow -> if(hidden) "Лимит на период" else "Очень низкий лимит"
    hidden -> "Ориентир на сегодня"
    !exhausted -> blockText(LimitBindings.title)
    actual>limit -> blockText(LimitBindings.over)
    else -> blockText(LimitBindings.empty)
}

private fun MainActivity.addForecastIncome() {
    query({ categories().filter { it.kind==Kind.INCOME && !it.archived && !it.debt } }) { options ->
        when(options.size) {
            0 -> categoryEditor(Kind.INCOME)
            1 -> entryEditor(options.single())
            else -> choose("Категория дохода",options.map { it.name },-1) { entryEditor(options[it]) }
        }
    }
}

internal fun MainActivity.forecastPanel(data:Forecast)=panel().apply {
    background=FinanceStyle.panel()
    pad(16,12)
    val host=this@forecastPanel
    val style=forecastPrefs.getInt(GRAPH_KEY,1).coerceIn(0..2)
    val hidden=privacy.hidden
    val caution=!hidden && data.exhausted
    val heading=put(row())
    val chat=ChatLauncher(host,this,data)
    fun openChat() { chat.open() }
    fun chatButton()=financeButton(R.drawable.ic_forecast_chat,"Обсудить прогноз",::openChat)
    val title=FinanceCards(host).title(FinanceCard.GUIDE,data.guideTitle(hidden))
    val warning=data.paymentWarning
    val status=when {
        warning!=null -> warning.title
        data.almostNoCash -> "Свободных денег почти нет"
        !data.balanceKnown -> "Доход пока не записан"
        else -> "Свободных денег нет"
    }
    fun LinearLayout.noCash() {
        put(label(if(hidden) "Суммы скрыты" else status,21,ink,true),top=4)
        if(data.balanceKnown) put(figure("Баланс: "+if(hidden) HIDDEN_AMOUNT else data.balance.limitText(),17,muted),top=6)
        val changeLimit=warning!=null && !warning.byBalance
        val note=when {
            hidden -> "Покажите суммы, чтобы проверить расчёт."
            warning!=null -> warning.details().replace(Regex("(?<=\\d) (?=[\\d₽])"),"\u00a0")
            data.almostNoCash -> "Если разделить баланс на оставшиеся дни, получится меньше копейки в день."
            data.needsOpeningBalance -> "Расходы уже записаны. Укажите, сколько денег осталось сейчас."
            !data.balanceKnown -> "Добавьте поступление, чтобы рассчитать доступный остаток."
            else -> "Отложите необязательные траты. Если есть незаписанный доход, добавьте его."
        }
        put(label(note,14,muted).apply { minLines=2 },top=8)
        if(data.needsOpeningBalance) put(button("Указать остаток") {
            host.recordStartingFunds(data,true) { host.refresh(true) }
        },top=12)
        else if(changeLimit) put(button("Обсудить лимит",action=::openChat),top=12)
        else put(button("Добавить доход",action=host::addForecastIncome),top=12)
    }
    heading.minimumHeight=42.dp
    if(data.limit==null) {
        pad(14,12)
        heading.put(label(title,17,ink,true).financeFont(680).apply {
            maxWidth=(resources.configuration.screenWidthDp-144).coerceAtLeast(100).dp
            single()
        },wrap,left=4)
        heading.put(View(context),0,1,1f)
        heading.put(chatButton(),40.dp,40.dp)
        tap(::openChat)
        if(warning!=null || data.needsOpeningBalance || (data.balanceKnown && !data.hasCash)) noCash()
        return@apply
    }
    val modes=SpendingMode.entries
    var selected=modes.firstOrNull { it.name==forecastPrefs.getString("mode",null) } ?: SpendingMode.BALANCED
    val overrun=data.overrunRemaining
    fun recommendation()=if(data.exhausted) overrun ?: data.dailyGuide else data.allowance(selected)
    val color=when {
        hidden -> ink
        warning!=null -> if(darkTheme) 0xffffbd72.toInt() else 0xff985000.toInt()
        !data.canShowGuide -> muted
        caution || data.veryLow -> if(darkTheme) 0xffffbd72.toInt() else 0xff985000.toInt()
        data.dailyGuide.signum()==0 -> muted
        else -> FinanceStyle.mint
    }
    val shortTitle=when {
        overrun!=null && !hidden -> "Сегодня"
        warning!=null && !hidden -> "Платежи"
        data.veryLow -> "Лимит"
        data.planOnly && !hidden -> "По плану"
        caution && data.canShowGuide && data.dailyGuide.signum()==0 -> title
        else -> "Сегодня"
    }
    fun shortAmount()=when {
        hidden -> HIDDEN_AMOUNT
        overrun!=null -> overrun.limitText()
        warning!=null -> when {
            warning.gap.signum()==0 -> "Нет остатка"
            else -> "Не хватает ${warning.gap.limitText()}"
        }
        data.reserveGap.signum()>0 -> "Не хватает ${data.reserveGap.limitText()}"
        !data.canShowGuide -> status
        data.veryLow -> data.limit.limitText()
        else -> recommendation()?.limitText() ?: "Нет остатка"
    }
    val caption=heading.put(label(title,16,ink,true).financeFont(680).single(),wrap)
    val arrow=heading.put(icon(R.drawable.ic_down,muted,17),17.dp,17.dp,left=3)
    val compact=heading.put(figure("",if(data.canShowGuide || overrun!=null) 19 else 15,color,Gravity.END).financeFont(700).single(),0,wrap,1f,left=5)
    var modePicker:SwipePicker?=null
    val info=if((data.canShowGuide || warning!=null) && !data.veryLow) heading.put(roundButton(R.drawable.ic_info,
        if(hidden) "Как рассчитан ориентир" else data.blockText(LimitBindings.infoTitle),{
            guideInfo(data,selected) { index ->
                modePicker?.let { linked ->
                    linked.select(index)
                    // Privacy or a ledger refresh may have replaced the card behind the sheet.
                    if(!linked.isAttachedToWindow) host.refresh(true)
                }
            }
        },muted,0),
        40.dp,40.dp,left=2) else null
    heading.put(chatButton(),40.dp,40.dp,left=6)
    var expanded=forecastPrefs.getBoolean("guideExpanded",true)
    fun header(open:Boolean) {
        caption.text=if(open) title else shortTitle
        caption.maxLines=if(open) 2 else 1
        caption.textSize=if(open) 16f else 17f
        caption.maxWidth=(resources.configuration.screenWidthDp-(if(open) 182 else 230)).coerceAtLeast(84).dp
        compact.text=if(open) "" else shortAmount()
        info?.visibility=if(open) View.VISIBLE else View.GONE
        contentDescription=if(open) "Свернуть карточку лимита" else "Развернуть карточку лимита"
    }
    header(expanded)
    val details=put(CategoryGrid(context,arrow,expanded,::header))
    tap {
        expanded=!expanded
        forecastPrefs.edit().putBoolean("guideExpanded",expanded).apply()
        details.setExpanded(expanded)
    }
    if(!data.canShowGuide && overrun==null) {
        details.noCash()
        return@apply
    }
    if(data.veryLow) {
        details.put(figure(if(hidden) HIDDEN_AMOUNT else data.limit.limitText(),29,
            if(hidden) ink else 0xffffbd72.toInt()).single(),top=2)
        details.put(label(if(hidden) "Суммы скрыты" else "На весь ${if(data.period.yearMode) "год" else "месяц"}. Дневной прогноз отключён.",14,muted).apply {
            minLines=2
        },top=5)
        details.put(button("Изменить лимит",action=::openChat),top=10)
        return@apply
    }
    val line=details.put(row(),top=8)
    val text=line.put(column(),0,wrap,1f)
    val number=text.put(figure("",36,color).financeFont(680).single().apply {
        minimumHeight=label("",36).lineHeight
    })
    val captionText=when {
        hidden -> "Суммы скрыты"
        data.exhausted -> data.blockText(LimitBindings.caption.replace("{статус}",when {
            requireNotNull(recommendation()) < requireNotNull(data.remainingBase) -> "С учётом баланса"
            data.spentToday.signum()>0 -> "Осталось на сегодня"
            else -> "Лимит на сегодня"
        }))
        data.simpleBudget -> data.blockText(LimitBindings.caption.replace("{статус}","На день"))
        data.planning -> data.blockText(LimitBindings.caption)
        else -> data.blockText(LimitBindings.caption.replace("{статус}","С учётом резервов"))
    }
    val periodCaption=text.put(label(captionText,13,FinanceStyle.secondary).financeFont(550).apply {
        minLines=if(data.planOnly && resources.configuration.screenWidthDp<420) 3 else 2
    },top=5)
    val graph=line.put(column(),if(style==2) 66.dp else 0,wrap,if(style==2) 0f else .68f,left=8,
        align=if(style==2) Gravity.CENTER_VERTICAL else Gravity.BOTTOM)
    graph.clipChildren=false
    line.clipChildren=false
    line.minimumHeight=96.dp
    // Align the last baselines, including when a long caption wraps on narrow displays.
    if(style!=2 && !hidden) line.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ ->
        val legend=graph.getChildAt(1) as? android.widget.TextView ?: return@addOnLayoutChangeListener
        val layout=periodCaption.layout ?: return@addOnLayoutChangeListener
        val last=periodCaption.baseline+layout.getLineBaseline(layout.lineCount-1)-layout.getLineBaseline(0)
        legend.translationY=(text.top+periodCaption.top+last-graph.top-legend.top-legend.baseline).toFloat()
    }
    // Carry and the base rate are available under “i”; only one figure is actionable here.
    fun render() {
        val advice=recommendation()
        number.text=when {
            hidden -> HIDDEN_AMOUNT
            advice==null -> "Нет остатка"
            else -> data.blockText(LimitBindings.main.replace("{норма}","{совет}"),advice)
        }
        graph.removeAllViews()
        if(!hidden) {
            graph.put(GuideGraph(context,data,style,color,advice ?: BigDecimal.ZERO),fill,60.dp)
            if(style!=2) graph.put(label("Траты за 7 дней",11,FinanceStyle.secondary,false,Gravity.CENTER).single(),top=3)
        }
    }
    render()
    if(data.exhausted) {
        if(!hidden && warning!=null)
            details.put(label(warning.details(),14,muted).financeFont(550),top=6)
        details.put(label(if(hidden) "" else data.blockText(LimitBindings.caution),14,muted),top=6)
        return@apply
    }
    if(recommendation()==null && !hidden)
        details.put(label(if(data.reserveGap.signum()>0) data.reserveGapText() else data.blockText(LimitBindings.unavailable),14,muted),top=6)
    if(data.simpleBudget) return@apply
    fun symbol(mode:SpendingMode)=when(mode) {
        SpendingMode.SAVE -> R.drawable.ic_shield
        SpendingMode.BALANCED -> R.drawable.ic_scales
        SpendingMode.FREE -> R.drawable.ic_sun
    }
    val titles=modes.map { host.figure(it.title,15,FinanceStyle.accent,Gravity.CENTER).financeFont(700).single() }
    val before=host.icon(symbol(selected),FinanceStyle.accent,21)
    val after=host.icon(symbol(selected),FinanceStyle.accent,21)
    fun display(index:Int) {
        before.setImageResource(symbol(modes[(index+modes.size-1)%modes.size]))
        after.setImageResource(symbol(modes[(index+1)%modes.size]))
    }
    display(selected.ordinal)
    val picker=SwipePicker(host,selected.ordinal,"Режим расходов",modes.map { it.title },
        titles,inset=44.dp) { index ->
        val mode=modes[index]
        forecastPrefs.edit().putString("mode",mode.name).apply()
        display(index)
        selected=mode
        render()
    }
    modePicker=picker
    for((side,icon) in listOf(Gravity.START to before,Gravity.END to after)) {
        icon.alpha=.55f
        picker.addView(icon,FrameLayout.LayoutParams(22.dp,22.dp,side or Gravity.CENTER_VERTICAL).apply {
            setMargins(12.dp,0,12.dp,0)
        })
    }
    picker.background=shape(FinanceStyle.chip,16)
    details.put(picker,h=50.dp,top=16)
}
