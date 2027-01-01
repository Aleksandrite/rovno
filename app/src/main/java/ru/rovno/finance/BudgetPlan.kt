package ru.rovno.finance

import java.math.BigDecimal
import java.math.RoundingMode

// A budget is a target, not a balance to repay. Round the cut down to kopecks.
internal fun reductionSteps(actual:BigDecimal,target:BigDecimal):List<BigDecimal> = buildList {
    if(target.signum()<=0) return@buildList
    var previous=actual
    while(previous>target) {
        val cut=previous.movePointLeft(1).setScale(2,RoundingMode.DOWN)
        if(cut.signum()==0) break
        previous=(previous-cut).max(target)
        add(previous)
    }
}

internal val Forecast.actual get()=(spent-bookedAhead).max(BigDecimal.ZERO)
internal val Forecast.steps get()=if(veryLow) emptyList() else limit?.let { reductionSteps(actual,it) }.orEmpty()
internal fun Period.after(count:Int)=copy(month=if(yearMode) month.plusYears(count.toLong()) else month.plusMonths(count.toLong()))

internal fun Forecast.baseRemainderText():String =
    "Сегодня потрачено ${spentToday.chatRubles()}. От базовой нормы осталось ${requireNotNull(remainingBase).chatRubles()}. Остаток на следующий день не переносится."

internal fun Forecast.exhaustedAdvice():String {
    if(!canShowGuide) return cashMessage(SpendingMode.BALANCED,false)
    val rate=requireNotNull(baseRate)
    val calculation="${requireNotNull(limit).chatRubles()} ÷ $periodDays ≈ ${rate.chatRubles()}"
    val cap=if(cashCeiling<requireNotNull(remainingBase)) Chat.cap(dailyGuide.chatRubles()).let { if(it.isBlank()) "" else " $it" } else ""
    return Chat.base(calculation," "+baseRemainderText()+cap)
}

internal fun Forecast.limitFeedback(hidden:Boolean):String {
    val target=requireNotNull(limit)
    if(paymentWarning!=null && !exhausted) return cashMessage(SpendingMode.BALANCED,hidden)
    if(hidden) return Chat.hiddenLimit()
    val excess=actual-target
    if(excess.signum()<0) {
        val left=(-excess).chatRubles()
        return if(committed>=target) Chat.committed(left)
            else Chat.within(left)
    }
    if(excess.signum()==0) return Chat.exact(actual.chatRubles(),exhaustedAdvice())
    val guide=exhaustedAdvice()
    val first=steps.firstOrNull() ?: return Chat.newTarget(guide)
    val cut=actual-first
    val percent=cut.movePointRight(2).divide(actual,1,RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.',',')
    val rate=if(percent=="0") "меньше 0,1%" else "около $percent%"
    val goal=if(first>target) Chat.gradual(target.chatRubles()) else Chat.back(target.chatRubles())
    return Chat.over(actual.chatRubles(),excess.chatRubles())+"\n$guide\n"+
        Chat.suggest(period.after(1).title,first.chatRubles(),cut.chatRubles(),rate,goal)
}

internal fun Forecast.firstThree():List<BigDecimal> {
    val plan=steps
    return List(3) { plan.getOrNull(it) ?: requireNotNull(limit) }
}

internal fun Forecast.planPreview(hidden:Boolean,page:Int=0):String {
    val values=steps
    val start=page*3
    val stop=minOf(start+3,values.size)
    val total=values.size
    val target=if(hidden) HIDDEN_AMOUNT else requireNotNull(limit).chatRubles()
    val range=Chat.range((start+1).toString(),stop.toString(),total.toString())
    val end=when {
        total<=3 -> Chat.shortPlan(target,when(total) {
            1 -> "один шаг. Дальше сохраним этот лимит."
            2 -> "два шага. Дальше сохраним этот лимит."
            else -> "три шага."
        })
        stop==total && stop-start==1 -> Chat.last(total.toString())
        stop==total -> Chat.finish(range,target)
        else -> {
            val goal=if(page==0) Chat.target(target) else ""
            val more=if(total-stop==1) Chat.oneMore(period.after(total).title)
                else Chat.continuePlan()
            "$range $goal $more"
        }
    }
    val pageValues=if(page==0) firstThree() else values.drop(start).take(3)
    val lines=pageValues.mapIndexed { i,value ->
        val date=period.after(page*3+i+1)
        val label=if(period.yearMode) date.month.year.toString() else date.title
        Chat.row(label,if(hidden) HIDDEN_AMOUNT else value.chatRubles())
    }
    return lines.joinToString("\n")+"\n"+end
}

internal fun Forecast.commonAdvice():BigDecimal? {
    val first = allowance(SpendingMode.BALANCED) ?: return null
    return first.takeIf { SpendingMode.entries.all { allowance(it)?.compareTo(first) == 0 } }
}

internal fun Forecast.reserveSummary(hidden:Boolean, includeGuide:Boolean=true):String {
    if(!canShowGuide) return cashMessage(SpendingMode.SAVE,hidden)
    if(hidden) return Chat.hiddenSummary()
    if(reserveGap.signum()>0) return reserveGapText()
    val parts=listOf(savings to "на накопления",upcoming to "на крупные покупки",cushion to "в запас",
        debtReserve to "на долги",scheduled to "на платежи").filter { it.first.signum()>0 }
    val split=parts.joinToString(" + ") { (sum,name) -> "${sum.chatRubles()} $name" }
    val total=if(parts.size>1) " = ${parts.sumOf { it.first }.chatRubles()}" else ""
    val balance=if(planOnly) "$PLAN_NOTE. После вычета резервов по плану остаётся ${left.max(BigDecimal.ZERO).chatRubles()}."
        else if(left.signum()>0) Chat.summaryLeft(end.paymentDate(),left.chatRubles())
        else Chat.summaryEmpty()
    val summary=if(parts.isEmpty()) balance else "$split$total. $balance"
    if (!includeGuide) return summary
    val explanation=carryExplanation(SpendingMode.BALANCED)
    return if(explanation!=null) "$summary\n$explanation" else Chat.summary(summary,dailyGuide.chatRubles())
}

internal fun Forecast.carryFormula():String? {
    val total=carriedRate ?: return null
    val rate=requireNotNull(planRate)
    val delta=total-rate
    if(delta.signum()>=0) return "${rate.limitText()} + ${delta.limitText()} = ${total.limitText()}"
    fun BigDecimal.number()=groupedDigits(exact()).replace('.',',')
    return "${rate.number()} − ${delta.abs().number()} = ${total.limitText().replace('.',',')}"
}

// Explain the two ceilings with the same amounts used by the card and the sheet.
internal fun Forecast.carryExplanation(mode:SpendingMode):String? {
    val delta=carry ?: return null
    val advice=allowance(mode) ?: return null
    val intro=if(delta.signum()<0)
        "Перерасход ${delta.abs().limitText().replace('.',',')} разделён на ${days.daysText()}"
        else if(delta.signum()>0 && planStart!=null && today>planStart.plusDays(1))
            "Экономия с ${planStart.format(dateFormat)} переносится полностью. Норма с переносом"
        else "С учётом переноса"
    val transfer="$intro: ${carryFormula()}."
    val guide=if(carriedRate?.compareTo(dailyGuide)==0) transfer
        else "$transfer С учётом баланса и лимита доступно ${dailyGuide.limitText()}."
    if(advice>=dailyGuide) return guide
    val breakdown=LimitBreakdown(this,mode)
    val why=if(advice.compareTo(breakdown.perDay)==0)
        "Чтобы денег хватило до конца периода, делим свободный остаток: ${breakdown.free.limitText()} ÷ ${days.daysText()} = ${advice.limitText()}."
        else "После платежей и резервов учитываем привычные траты. Совет на сегодня — ${advice.limitText()}."
    val lead=if (delta.signum()>0 && planStart!=null && today>planStart.plusDays(1))
        "На сегодня советую ${advice.limitText()}. " else ""
    return "$lead$guide $why"
}
