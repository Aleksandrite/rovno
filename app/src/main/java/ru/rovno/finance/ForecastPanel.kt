package ru.rovno.finance

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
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
private val graphNames=listOf("Столбики","Линия","Кольцо")

private class GuideGraph(ctx:Context,val data:Forecast,val style:Int,val color:Int):View(ctx) {
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap=Paint.Cap.ROUND }
    private val dash=DashPathEffect(floatArrayOf(3.dp.toFloat(),3.dp.toFloat()),0f)
    private val recent=List(7) { data.week.getOrNull(data.week.size-7+it) ?: BigDecimal.ZERO }
    private val norm=data.dailyGuide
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
        pen.color=color
        pen.strokeWidth=1.dp.toFloat()
        pen.pathEffect=dash
        canvas.drawLine(1f,y(ratio(norm)),width-1f,y(ratio(norm)),pen)
        pen.pathEffect=null
        pen.strokeWidth=2.dp.toFloat()
        for(i in ratios.indices) {
            val x=(i+.5f)*step
            val top=y(ratios[i])
            pen.color=if(i==6) color else tint(muted,145)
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

private fun Forecast.transferText():String {
    val delta=requireNotNull(carry)
    val sign=if(delta.signum()<0) "−" else "+"
    return "Со вчера "+sign+delta.abs().limitText()+" · норма "+requireNotNull(planRate).limitText()
}

private fun MainActivity.guideInfo(data:Forecast,style:Int) {
    val sheet=Sheet(this,if(privacy.hidden) "Как рассчитан ориентир" else data.blockText(LimitBindings.infoTitle))
    fun render() {
        sheet.body.removeAllViews()
        sheet.heading.text=if(privacy.hidden) "Как рассчитан ориентир" else data.blockText(LimitBindings.infoTitle)
        if(privacy.hidden) sheet.text("Суммы скрыты. Расчёт учитывает лимит, баланс и число дней до конца периода.")
        else {
            sheet.caption("${data.period.title} · ${data.days.daysText()} до конца, включая сегодня")
            when {
                data.limit==null -> sheet.text(data.blockText(LimitBindings.infoNone))
                data.carry!=null -> {
                    sheet.text("С "+requireNotNull(data.planStart).paymentDate()+" переносим разницу между дневной нормой и расходами за каждый завершённый день.")
                    sheet.text(data.transferText())
                    sheet.text("Расходы за сегодня войдут в расчёт завтра. Если перерасход больше нормы, ориентир на сегодня равен нулю.")
                }
                data.planning -> sheet.text("Пока мало записей, делим лимит на все дни периода. "+requireNotNull(data.limit).limitText()+" ÷ "+data.periodDays+" = "+data.dailyGuide.limitText()+" в день. Это плановая сумма, а не баланс счёта.")
                data.exhausted -> {
                    sheet.text(data.blockText(LimitBindings.infoOver))
                    val excess=data.actual-data.limit
                    if(excess.signum()>0) {
                        sheet.text("Сверх лимита потрачено ${excess.limitText()}. В чате можно пересмотреть лимит на следующий ${if(data.period.yearMode) "год" else "месяц"}.")
                    }
                }
                else -> {
                    sheet.text(data.blockText(LimitBindings.info))
                    data.runway?.let { sheet.text("При темпе трат за последние 7 дней свободных денег хватит на ${it.daysText()}.") }
                }
            }
            if(!data.planning) sheet.text(data.blockText(LimitBindings.infoCap))
            sheet.caption(data.blockText(LimitBindings.title)+" · "+data.dailyGuide.limitText())
            data.plannedNext?.let { sheet.text("${data.period.after(1).title} · лимит ${it.limitText().replace(' ','\u00a0')}") }
        }
        sheet.caption("Вид графика")
        val selected=forecastPrefs.getInt(GRAPH_KEY,style)
        val note=label("",14,muted)
        fun explain(index:Int) {
            note.text=if(index==2) "Дуга показывает оставшуюся часть месяца или года. В центре — число дней, включая сегодня."
                else "Траты за последние 7 дней. Справа — сегодня. Пунктир показывает сегодняшний ориентир."
        }
        explain(selected)
        sheet.body.put(segment(graphNames,selected) { index ->
            forecastPrefs.edit().putInt(GRAPH_KEY,index).apply()
            explain(index)
            refresh(true)
        },top=8)
        sheet.body.put(note,top=10)
        sheet.action(if(!privacy.hidden && data.exhausted) "Пересмотреть лимит" else "Обсудить в чате") { sheet.close(); forecastChat(data) }
    }
    sheet.privacyChanged={ render() }
    render()
    sheet.show()
}

internal fun Forecast.guideTitle(hidden:Boolean)=when {
    limit==null -> "Лимит"
    veryLow -> if(hidden) "Лимит на период" else "Очень низкий лимит"
    hidden -> "Ориентир на сегодня"
    !exhausted -> blockText(LimitBindings.title)
    actual>limit -> blockText(LimitBindings.over)
    else -> blockText(LimitBindings.empty)
}

internal fun MainActivity.forecastPanel(data:Forecast)=panel().apply {
    pad(16,12)
    val host=this@forecastPanel
    val style=forecastPrefs.getInt(GRAPH_KEY,0).coerceIn(graphNames.indices)
    val hidden=privacy.hidden
    val caution=!hidden && data.exhausted
    val heading=put(row())
    fun openChat() { host.forecastChat(data) }
    fun chatButton()=roundButton(R.drawable.ic_forecast_chat,"Обсудить прогноз",::openChat)
    val title=FinanceCards(host).title(FinanceCard.GUIDE,data.guideTitle(hidden))
    if(data.limit==null) {
        pad(14,12)
        heading.minimumHeight=42.dp
        heading.put(label(title,20,ink,true).apply {
            maxWidth=(resources.configuration.screenWidthDp-144).coerceAtLeast(100).dp
            single()
        },wrap,left=4)
        heading.put(View(context),0,1,1f)
        heading.put(chatButton(),40.dp,40.dp)
        tap(::openChat)
        return@apply
    }
    heading.put(label(title,16,ink,true),0,wrap,1f)
    if(data.veryLow) {
        heading.put(chatButton(),40.dp,40.dp,left=2)
        put(figure(if(hidden) HIDDEN_AMOUNT else requireNotNull(data.limit).limitText(),29,
            if(hidden) ink else 0xffffbd72.toInt()).single(),top=2)
        put(label(if(hidden) "Суммы скрыты" else "На весь ${if(data.period.yearMode) "год" else "месяц"}. Дневной прогноз отключён.",14,muted).apply {
            minLines=2
        },top=5)
        put(button("Изменить лимит",action=::openChat),top=10)
        return@apply
    }
    heading.put(roundButton(R.drawable.ic_info,if(hidden) "Как рассчитан ориентир" else data.blockText(LimitBindings.infoTitle),{ guideInfo(data,style) },muted,0),
        40.dp,40.dp,left=2)
    heading.put(chatButton(),40.dp,40.dp,left=2)
    val color=when {
        hidden -> ink
        caution -> if(darkTheme) 0xffffbd72.toInt() else 0xff985000.toInt()
        data.dailyGuide.signum()==0 -> muted
        else -> green
    }
    val line=put(row(),top=2)
    val text=line.put(column(),0,wrap,1f)
    val main=if(hidden) HIDDEN_AMOUNT else data.blockText(LimitBindings.main)
    text.put(figure(main,31,color).apply { if(main.length<=16 && !main.contains('\n')) single() })
    // Keep both columns and the same number of lines when amounts are masked.
    text.put(host.label(if(hidden) "Суммы скрыты" else data.blockText(LimitBindings.caption),14,muted).apply {
        minLines=2
    },top=2)
    line.put(if(hidden) View(context) else GuideGraph(context,data,style,color),
        if(style==2) 66.dp else 0,58.dp,if(style==2) 0f else .55f,left=9)
    if(data.carry!=null) put(label(if(hidden) "Перенос скрыт" else data.transferText(),14,muted),top=6)
    if(data.exhausted) {
        put(label(if(hidden) "" else data.blockText(LimitBindings.caution),14,muted),top=6)
        return@apply
    }
    val modes=SpendingMode.entries
    val initial=modes.firstOrNull { it.name==forecastPrefs.getString("mode",null) } ?: SpendingMode.BALANCED
    val detail=put(label("",14,muted),top=6)
    fun render(mode:SpendingMode) {
        val amount=data.allowance(mode)
        detail.minLines=2
        detail.text=when {
            hidden -> ""
            amount==null -> data.blockText(LimitBindings.unavailable)
            else -> data.blockText(LimitBindings.advice,amount)
        }
    }
    render(initial)
    fun symbol(mode:SpendingMode)=when(mode) {
        SpendingMode.SAVE -> R.drawable.ic_shield
        SpendingMode.BALANCED -> R.drawable.ic_scales
        SpendingMode.FREE -> R.drawable.ic_sun
    }
    val titles=modes.map { host.figure(it.title,16,blue,Gravity.CENTER).single() }
    val before=host.icon(symbol(initial),blue,21)
    val after=host.icon(symbol(initial),blue,21)
    fun display(index:Int) {
        before.setImageResource(symbol(modes[(index+modes.size-1)%modes.size]))
        after.setImageResource(symbol(modes[(index+1)%modes.size]))
    }
    display(initial.ordinal)
    val picker=SwipePicker(host,initial.ordinal,"Режим расходов",modes.map { it.title },
        titles,inset=44.dp) { index ->
        val mode=modes[index]
        forecastPrefs.edit().putString("mode",mode.name).apply()
        display(index)
        render(mode)
    }
    for((side,icon) in listOf(Gravity.START to before,Gravity.END to after)) {
        icon.alpha=.55f
        picker.addView(icon,FrameLayout.LayoutParams(22.dp,22.dp,side or Gravity.CENTER_VERTICAL).apply {
            setMargins(12.dp,0,12.dp,0)
        })
    }
    put(picker,h=48.dp,top=12)
}
