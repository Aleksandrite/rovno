package ru.rovno.finance

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import java.math.BigDecimal
import java.math.RoundingMode

private val peach=0xffffad98.toInt()
private val lilac=0xffbebfff.toInt()
private val mint=FinanceStyle.mint
private val excessColor=0xffff968e.toInt()
private val secondary=0xffb6bbce.toInt()
private val zeroAmount=BigDecimal.ZERO

/** Reconcile the period total with the same forecast that drives the card.
 * Booked future debits reduce the closing balance but aren't spending yet. */
internal class LimitBreakdown(val data:Forecast,val mode:SpendingMode) {
    val remaining=requireNotNull(data.remainingLimit)
    val excess=(data.actual-requireNotNull(data.limit)).max(zeroAmount)
    // When the card warns about a shortfall it includes all debts due, even if not reserved.
    val extraDue=if(data.paymentWarning!=null) data.unreservedDue else zeroAmount
    val beforeReserve=(data.left-extraDue).max(zeroAmount)
    val percent=if(data.appliesModeReserve) mode.reserve else 0
    val free=(beforeReserve*(100-percent).toBigDecimal()).movePointLeft(2).setScale(2,RoundingMode.DOWN)
    val buffer=beforeReserve-free
    val held=data.bookedAhead+data.reserves+extraDue+buffer
    val unfunded=(remaining-held-free).max(zeroAmount)
    val perDay=free.divide(data.days.toBigDecimal(),2,RoundingMode.DOWN)
    val advice=if(data.exhausted || !data.canShowGuide) null else data.allowance(mode)
    val segments:List<BigDecimal> get()=when {
        data.exhausted -> listOf(requireNotNull(data.limit),zeroAmount,zeroAmount,zeroAmount,excess)
        else -> listOf(data.actual,held.min(remaining),free,unfunded,zeroAmount)
    }
}

private class LimitMeter(context:Context):View(context) {
    private val colors=intArrayOf(peach,lilac,mint,0xff71788b.toInt(),excessColor)
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    private var parts=FloatArray(colors.size)
    private var slide:ValueAnimator?=null
    fun update(summary:LimitBreakdown) {
        val values=summary.segments
        val total=values.sumOf { it }.max(BigDecimal("0.01"))
        val next=FloatArray(values.size) { values[it].divide(total,9,RoundingMode.HALF_UP).toFloat() }
        slide?.cancel()
        if(!isLaidOut || !ValueAnimator.areAnimatorsEnabled()) {
            parts=next
            invalidate()
            return
        }
        val from=parts.copyOf()
        slide=ValueAnimator.ofFloat(0f,1f).apply {
            duration=245
            addUpdateListener {
                for(i in parts.indices) parts[i]=from[i]+(next[i]-from[i])*it.animatedFraction
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        slide?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas:Canvas) {
        val gap=3.dp.toFloat()
        val h=height.toFloat()
        val usable=width-(parts.count { it>0 }-1)*gap
        var left=0f
        parts.forEachIndexed { i,f ->
            if(f<=0) return@forEachIndexed
            val right=left+usable*f
            paint.color=colors[i]
            canvas.drawRoundRect(left,0f,right,h,h/2,h/2,paint)
            if(i==colors.lastIndex) {
                path.reset()
                path.addRoundRect(left,0f,right,h,h/2,h/2,Path.Direction.CW)
                canvas.save()
                canvas.clipPath(path)
                paint.color=0x663e1426
                paint.strokeWidth=3.dp.toFloat()
                var x=left-h
                while(x<right) {
                    canvas.drawLine(x,h,x+h*.75f,0f,paint)
                    x+=7.dp
                }
                canvas.restore()
            }
            left=right+gap
        }
    }
}

private class LimitWave(context:Context):View(context) {
    private val curves=Path()
    private val line=Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.STROKE }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        if(w==0 || h==0) return
        curves.reset()
        fun x(n:Float)=w*(.55f+n*.45f/170f)
        fun y(n:Float)=h*n/130f
        repeat(24) { i ->
            curves.moveTo(x(-20f+3*i),y(145f))
            curves.cubicTo(x(131f+i*1.6f),y(77f),x(7f+i*4.4f),y(49f),x(132f+i*4.6f),y(-10f))
        }
        line.strokeWidth=.6f*resources.displayMetrics.density
        line.shader=LinearGradient(0f,0f,0f,h.toFloat(),intArrayOf(0x00aab8f9,0x55aab8f9,0x42aab8f9,0x00aab8f9),
            floatArrayOf(0f,.26f,.74f,1f),Shader.TileMode.CLAMP)
    }
    override fun onDraw(canvas:Canvas)=canvas.drawPath(curves,line)
}

private fun MainActivity.calculationPage(summary:LimitBreakdown):View=column().apply {
    val data=summary.data
    val mode=summary.mode
    val color=mode.chatColor
    gravity=Gravity.CENTER
    val title=put(figure(mode.title,16,color,Gravity.CENTER).financeFont(710).single(),wrap)
    title.compoundDrawablePadding=7.dp
    title.setCompoundDrawables(getDrawable(mode.symbol)!!.mutate().apply {
        setTint(color)
        setBounds(0,0,20.dp,20.dp)
    },null,null,null)
    val day=summary.advice
    val adjusted=day!=null && day.compareTo(summary.perDay)!=0
    val divisor=data.days.daysText()
    val result=day?.limitText() ?: "Нет остатка"
    val formula=when {
        day==null -> result
        !adjusted -> "${summary.free.limitText()} ÷ $divisor = $result"
        data.carry!=null && day.compareTo(data.dailyGuide)==0 &&
            (requireNotNull(data.planRate)+requireNotNull(data.carry)).compareTo(day)==0 -> {
            val delta=requireNotNull(data.carry)
            val sign=if(delta.signum()<0) "−" else "+"
            "${requireNotNull(data.planRate).limitText()} $sign ${delta.abs().limitText()} = $result"
        }
        data.planning && data.baseRate?.compareTo(day)==0 ->
            "${requireNotNull(data.limit).limitText()} ÷ ${data.periodDays.daysText()} = $result"
        else -> "На сегодня  $result"
    }
    val start=formula.length-result.length
    val styled=SpannableString(formula).apply {
        setSpan(ForegroundColorSpan(color),start,length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(RelativeSizeSpan(1.33f),start,length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    put(label("",16,ChatStyle.text,false,Gravity.CENTER).financeFont(670).apply {
        text=styled
        maxLines=1
        setAutoSizeTextTypeUniformWithConfiguration(9,17,1,TypedValue.COMPLEX_UNIT_SP)
    },h=34.dp,top=6)
    val note=when {
        day==null -> "После платежей и резервов"
        !adjusted -> "Ориентир на сегодня · ${data.today.paymentDate()}"
        data.carry!=null && data.dailyGuide.compareTo(day)==0 -> "С учётом переноса со вчера"
        data.planning -> "Плановая норма на день"
        data.dailyGuide.compareTo(day)==0 -> "С учётом дневного ограничения"
        else -> "С учётом привычных расходов"
    }
    put(figure(note,12,secondary,Gravity.CENTER).financeFont(550).single(),top=2)
}

internal fun MainActivity.guideInfo(data:Forecast,initial:SpendingMode,changed:(Int)->Unit) {
    val host=this
    val limit=requireNotNull(data.limit)
    val sheet=Sheet(this,data.period.title,groupPanel=true)
    val narrow=resources.configuration.screenWidthDp<360
    val inset=if(narrow) 14.dp else 20.dp
    val body=sheet.body
    body.setPadding(inset,0,inset,20.dp)
    sheet.heading.apply {
        textSize=16f
        financeFont(680)
        setTextColor(0xffd0d4e5.toInt())
        compoundDrawablePadding=9.dp
        setCompoundDrawables(getDrawable(R.drawable.ic_date)!!.mutate().apply {
            setTint(secondary)
            setBounds(0,0,19.dp,19.dp)
        },null,null,null)
    }
    var mode=initial
    var expanded=false
    fun render() {
        body.removeAllViews()
        if(privacy.hidden) {
            sheet.text("Суммы скрыты. Расчёт учитывает лимит, баланс и число дней до конца периода.")
            return
        }
        val summaries=SpendingMode.entries.map { LimitBreakdown(data,it) }
        val current=summaries[mode.ordinal]
        val over=current.excess.signum()>0
        val hero=body.put(column(),top=7)
        val layer=hero.put(FrameLayout(host))
        layer.addView(LimitWave(host),fill,fill)
        val total=column()
        layer.addView(total,fill,wrap)
        val caption=when {
            over -> "Сверх лимита"
            data.exhausted -> "Лимит исчерпан"
            else -> "Осталось в лимите"
        }
        total.put(label(caption,17,ChatStyle.text).financeFont(670),top=9)
        total.put(figure((if(over) current.excess else current.remaining).limitText(),
            if(narrow) 36 else 42,if(over) excessColor else ChatStyle.text).financeFont(720).single(),top=4)
        val meter=hero.put(LimitMeter(host),h=10.dp,top=16)
        body.put(View(host),h=11.dp)
        fun line(name:String,res:Int,color:Int,amount:BigDecimal,arrow:View?=null):TextView {
            val row=body.put(row().apply { minimumHeight=48.dp })
            row.put(icon(res,color,18,32).apply { background=shape(tint(color,21),11) },32.dp,32.dp)
            val key=row.put(row(),0,wrap,1.35f,left=9)
            key.put(figure(name,if(narrow) 13 else 15,0xffe0e2ef.toInt()).financeFont(590).single(),0,wrap,1f)
            if(arrow!=null) key.put(arrow,16.dp,16.dp,left=3)
            return row.put(figure(amount.limitText(),17,color,Gravity.END).financeFont(710).single(),0,wrap,1f,left=3)
        }
        line("Лимит",R.drawable.ic_limit_flag,ChatStyle.text,limit)
        line("Потрачено",R.drawable.ic_out,peach,data.actual)
        val arrow=icon(R.drawable.ic_down,secondary,16)
        val held=line("Платежи и резервы",R.drawable.ic_limit_lock,lilac,current.held,arrow)
        val breakdown=body.put(CategoryGrid(host,arrow,expanded).apply {
            setPadding(25.dp,0,0,4.dp)
        },left=15)
        breakdown.background=object:android.graphics.drawable.ColorDrawable(Color.TRANSPARENT) {
            private val paint=Paint().apply { color=0xff50536b.toInt(); strokeWidth=1.dp.toFloat() }
            override fun draw(canvas:Canvas) {
                canvas.drawLine(1f,0f,1f,bounds.height()-15.dp.toFloat(),paint)
            }
        }
        (held.parent as View).apply {
            tap {
                expanded=!expanded
                isSelected=expanded
                breakdown.setExpanded(expanded)
            }
            isSelected=expanded
        }
        fun part(name:String,sum:BigDecimal) {
            val row=breakdown.put(row().apply { minimumHeight=31.dp })
            row.put(figure(name,13,secondary).financeFont(550).single(),0,wrap,1.8f)
            row.put(figure(sum.limitText(),14,0xffe0e1f3.toInt(),Gravity.END).financeFont(630).single(),0,wrap,1f,left=4)
        }
        val partitions=listOf(
            "Вернуть долг" to data.debtReserve+current.extraDue,"Регулярные платежи" to data.scheduled,
            "Будущие расходы" to data.bookedAhead,"Накопления" to data.savings,
            "Крупные покупки" to data.upcoming,"Подушка" to data.cushion
        )
        body.divider(5)
        val free=line("Свободно на ${data.days.daysText()}",R.drawable.ic_finance,mint,current.free)
        if(current.unfunded.signum()>0)
            line("Не покрыто балансом",R.drawable.ic_info,secondary,current.unfunded)
        fun update(summary:LimitBreakdown) {
            held.text=summary.held.limitText()
            free.text=summary.free.limitText()
            meter.update(summary)
            breakdown.removeAllViews()
            for((name,sum) in partitions) if(sum.signum()>0) part(name,sum)
            if(data.appliesModeReserve)
                part("Запас · ${summary.percent}% от ${summary.beforeReserve.limitText()}",summary.buffer)
            if(breakdown.childCount==0) part("Нет платежей и резервов",zeroAmount)
        }
        update(current)
        fun note(text:String)=body.put(label(text,14,secondary).financeFont(540),top=10)
        if(data.unreservedDue.signum()>0 && data.paymentWarning==null)
            note("Без резерва остался долг ${data.unreservedDue.limitText()} до конца периода.")
        data.paymentWarning?.let { note(it.details()) }
        when {
            data.exhausted -> {
                val rate=requireNotNull(data.baseRate)
                val remaining=data.overrunRemaining ?: data.dailyGuide
                fun dailyLine(name:String,amount:BigDecimal,highlight:Boolean=false) {
                    val item=body.put(row(),top=9)
                    item.put(label(name,14,secondary).financeFont(540),0,wrap,1f)
                    item.put(figure(amount.limitText(),if(highlight) 17 else 15,
                        if(highlight) 0xffffbd72.toInt() else ChatStyle.text,Gravity.END)
                        .financeFont(if(highlight) 710 else 610).single(),0,wrap,1f,left=5)
                }
                body.divider(top=8)
                dailyLine("Лимит на сегодня",rate)
                body.put(figure("${limit.limitText()} ÷ ${data.periodDays.daysText()}",13,secondary)
                    .financeFont(510).single(),top=3)
                dailyLine("Потрачено сегодня",data.spentToday)
                dailyLine("Осталось на сегодня",remaining,true)
                note(if(remaining<requireNotNull(data.remainingBase))
                    "Остаток ограничен доступным балансом. Без переноса на завтра."
                    else "Без переноса на завтра.")
            }
            data.paymentWarning!=null -> Unit
            data.reserveGap.signum()>0 -> note(data.reserveGapText())
            current.beforeReserve.signum()==0 -> note("После платежей и резервов свободных денег нет.")
            data.simpleBudget -> note("${current.free.limitText()} ÷ ${data.days.daysText()} = ${data.dailyGuide.limitText()} в день")
            else -> {
                val explanation=label("",14,secondary).financeFont(540)
                fun explain() {
                    val text=data.carryExplanation(mode)
                    explanation.visibility=if(text==null) View.GONE else View.VISIBLE
                    explanation.text=text
                }
                val picker=SwipePicker(host,mode.ordinal,"Ориентир",SpendingMode.entries.map { it.title },
                    summaries.map { calculationPage(it) },inset=36.dp) { index ->
                    mode=SpendingMode.entries[index]
                    update(summaries[index])
                    explain()
                    changed(index)
                }
                picker.background=ChatStyle.panel(0xff303446.toInt(),0xff252936.toInt(),20,0x0effffff)
                for((side,res) in listOf(Gravity.START to R.drawable.ic_back,Gravity.END to R.drawable.ic_next)) {
                    picker.addView(icon(res,secondary,18,36),FrameLayout.LayoutParams(36.dp,36.dp,side or Gravity.TOP).apply {
                        topMargin=6.dp
                    })
                }
                body.put(picker,h=112.dp,top=11)
                if(data.planOnly) note(PLAN_NOTE)
                body.put(explanation,top=10)
                explain()
            }
        }
        data.plannedNext?.let { note("${data.period.after(1).title} · лимит ${it.chatRubles()}") }
    }
    sheet.privacyChanged=::render
    render()
    sheet.show()
}
