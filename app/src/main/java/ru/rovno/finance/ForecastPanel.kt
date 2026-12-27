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

private fun Int.daysText()=when {
    this==0 -> "меньше дня"
    this%100 in 11..14 -> "$this дней"
    this%10==1 -> "$this день"
    this%10 in 2..4 -> "$this дня"
    else -> "$this дней"
}

private class SpendingChart(ctx:Context,val recent:List<BigDecimal>):View(ctx) {
    var norm=BigDecimal.ZERO
    var color=green
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    private val dash=DashPathEffect(floatArrayOf(3.dp.toFloat(),3.dp.toFloat()),0f)
    override fun onDraw(canvas:Canvas) {
        val top=recent.maxOrNull()?.max(norm) ?: return
        if(top.signum()==0) return
        fun y(n:BigDecimal)=height-(height-5.dp)*n.divide(top,5,RoundingMode.HALF_UP).toFloat()
        val stride=width.toFloat()/recent.size
        pen.pathEffect=null
        recent.forEachIndexed { index,amount ->
            pen.color=if(index==recent.lastIndex) color else tint(muted,132)
            val h=if(amount.signum()==0) 2.dp.toFloat() else (height-y(amount)).coerceAtLeast(3.dp.toFloat())
            canvas.drawRoundRect(index*stride+2.dp,height-h,(index+1)*stride-2.dp,height.toFloat(),
                3.dp.toFloat(),3.dp.toFloat(),pen)
        }
        pen.color=color
        pen.strokeWidth=1.dp.toFloat()
        pen.pathEffect=dash
        canvas.drawLine(0f,y(norm),width.toFloat(),y(norm),pen)
    }
}

internal fun MainActivity.forecastPanel(data:Forecast,steps:Boolean=resources.configuration.screenHeightDp<700)=panel().apply {
    pad(16,12)
    val host=this@forecastPanel
    val heading=put(row())
    val prompt=heading.put(column(),0,wrap,1f)
    prompt.put(label(when {
        data.limit==null || privacy.hidden -> "Безопасно тратить в день"
        data.actual>data.limit -> "Как вернуться к плану"
        data.committed>=data.limit -> "Бюджет на период"
        else -> "Ещё можно потратить сегодня"
    },16,ink,true))
    if(data.limit==null) prompt.put(label("Задать лимит",14,blue),top=5)
    fun openChat() { host.forecastChat(data) }
    prompt.tap { openChat() }
    if(!steps) heading.put(roundButton(R.drawable.ic_forecast_chat,"Обсудить прогноз",{ openChat() }),40.dp,40.dp,left=6)
    if(data.limit==null) {
        if(steps) put(chatButton(::openChat),top=8)
        return@apply
    }
    val line=put(row(),top=4)
    val text=line.put(column(),0,wrap,1f)
    val amount=text.put(figure("",31,green).single())
    val detail=text.put(label("",14,muted),top=3)
    if(data.scheduled.signum()>0 && !privacy.hidden && data.committed<data.limit)
        put(label("На регулярные платежи отложено ${data.scheduled.chatRubles()}",13,muted),top=7)
    if(data.debtReserve.signum()>0 && !privacy.hidden && data.committed<data.limit)
        put(label("На возврат долгов отложено ${data.debtReserve.chatRubles()}",13,muted),top=7)
    val graph=line.put(SpendingChart(context,data.week),0,51.dp,.57f,left=10)
    val modes=SpendingMode.entries
    val initial=modes.firstOrNull { it.name==forecastPrefs.getString("mode",null) } ?: SpendingMode.BALANCED
    fun render(mode:SpendingMode) {
        val value=data.allowance(mode)
        val warning=data.runway
        val color=if(!privacy.hidden && (value==null || value.signum()==0 || warning!=null)) coral else green
        graph.visibility=if(privacy.hidden || value==null || data.week.none { it.signum()>0 }) View.GONE else View.VISIBLE
        graph.norm=(data.dailyTarget(mode) ?: BigDecimal.ZERO)+data.fixedToday
        graph.color=color
        graph.invalidate()
        amount.setTextColor(color)
        amount.text=when {
            privacy.hidden -> HIDDEN_AMOUNT
            value==null -> ""
            else -> amountText(value)
        }
        amount.visibility=if(!privacy.hidden && value==null) View.GONE else View.VISIBLE
        detail.setTextColor(if(color==coral) coral else muted)
        detail.visibility=if(privacy.hidden) View.GONE else View.VISIBLE
        val status=when {
            privacy.hidden -> ""
            data.committed>=data.limit -> data.limitFeedback(hidden=false,brief=true)
            data.balance.signum()<0 -> "Отрицательный баланс"
            data.balance.signum()==0 -> "На счёте не осталось денег"
            value==null -> "Весь остаток отложен"
            value.signum()==0 -> "Дневная норма исчерпана"
            data.days==1 -> "Последний день"
            warning==0 -> "При таком темпе хватит меньше чем на день"
            warning!=null -> "При таком темпе хватит на "+warning.daysText()
            !data.enough && data.days>=3 -> "Прогноз по остатку · "+data.days.daysText()
            else -> "До "+data.end.paymentDate()+" · "+data.days.daysText()
        }
        detail.text=if(!privacy.hidden && data.committed<data.limit && value!=null && warning==null && value.signum()>0)
            "В лимите · $status" else status
    }
    render(initial)
    val pages=modes.map { mode ->
        val symbol=when(mode) {
            SpendingMode.SAVE -> R.drawable.ic_shield
            SpendingMode.BALANCED -> R.drawable.ic_scales
            SpendingMode.FREE -> R.drawable.ic_sun
        }
        FrameLayout(context).apply {
            addView(host.icon(symbol,blue,23),FrameLayout.LayoutParams(26.dp,26.dp,Gravity.CENTER))
            addView(host.figure(mode.title,16,blue,Gravity.CENTER).single(),FrameLayout.LayoutParams(fill,fill).apply {
                setMargins(44.dp,0,44.dp,0)
            })
        }
    }
    val picker=SwipePicker(host,initial.ordinal,"Режим расходов",modes.map { it.title },pages,
        transform={ page,away ->
            page as FrameLayout
            page.getChildAt(0).alpha=((away-.42f)*2f).coerceIn(0f,1f)
            page.getChildAt(1).alpha=(1f-away*2.35f).coerceIn(0f,1f)
        }) { index ->
        val mode=modes[index]
        forecastPrefs.edit().putString("mode",mode.name).apply()
        render(mode)
    }
    put(picker,h=48.dp,top=12)
    if(steps) put(chatButton(::openChat),top=10)
}

private fun MainActivity.chatButton(open:()->Unit)=row().apply {
    background=shape(tint(blue,24),20).apply {
        cornerRadii=floatArrayOf(20.dp.toFloat(),20.dp.toFloat(),20.dp.toFloat(),20.dp.toFloat(),
            20.dp.toFloat(),20.dp.toFloat(),4.dp.toFloat(),4.dp.toFloat())
    }
    pad(14,10)
    gravity=Gravity.CENTER
    put(icon(R.drawable.ic_forecast_chat,blue,21),21.dp,21.dp)
    put(label("Обсудить прогноз",15,blue,true),wrap,left=8)
    tap(open)
}
