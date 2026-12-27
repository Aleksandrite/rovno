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
internal val Forecast.steps get()=limit?.let { reductionSteps(actual,it) }.orEmpty()
internal fun Period.after(count:Int)=copy(month=if(yearMode) month.plusYears(count.toLong()) else month.plusMonths(count.toLong()))

internal fun Forecast.limitFeedback(hidden:Boolean,brief:Boolean=false):String {
    val target=requireNotNull(limit)
    if(hidden) return "Суммы скрыты. Вы можете оставить лимит или изменить его."
    val excess=actual-target
    if(excess.signum()<0) {
        val left=(-excess).chatRubles()
        return if(committed>=target) "Вы в лимите. Осталось $left, но эти деньги уже нужны на платежи и резервы."
            else "Вы в лимите. До него осталось $left."
    }
    if(excess.signum()==0) return "Вы потратили ${actual.chatRubles()}. Это ровно ваш лимит. Снижать его не нужно."
    val next=if(period.yearMode) "следующий год" else "следующий месяц"
    val intro="Мы вышли за лимит на ${excess.chatRubles()}."
    if(brief && plannedNext!=null) return "$intro Ваш лимит на $next — ${plannedNext.chatRubles()}."
    val first=steps.firstOrNull() ?: return "$intro Можно сохранить цель или выбрать другую сумму."
    if(brief) return "$intro Предлагаю на $next ${first.chatRubles()}. Обсудим план?"
    val end=if(first>target) "К цели будем идти постепенно." else "Так мы вернёмся к цели за один шаг."
    return "Вы потратили ${actual.chatRubles()}. $intro\nНа $next предлагаю ${first.chatRubles()}. Это на ${(actual-first).chatRubles()} меньше. $end"
}

internal fun Forecast.firstThree():List<BigDecimal> {
    val plan=steps
    return List(3) { plan.getOrNull(it) ?: requireNotNull(limit) }
}

internal fun Forecast.planPreview(hidden:Boolean,page:Int=0):String {
    val values=steps
    val end=if(values.size>(page+1)*3) "Всего шагов до цели — ${values.size}. Можно принять показанные шаги или посмотреть продолжение."
        else "Когда достигнем цели, оставим лимит на этом уровне."
    val pageValues=if(page==0) firstThree() else values.drop(page*3).take(3)
    val lines=pageValues.mapIndexed { i,value ->
        val date=period.after(page*3+i+1)
        val label=if(period.yearMode) date.month.year.toString() else date.title
        "$label — ${if(hidden) HIDDEN_AMOUNT else value.chatRubles()}"
    }
    return lines.joinToString("\n")+"\n"+end
}
