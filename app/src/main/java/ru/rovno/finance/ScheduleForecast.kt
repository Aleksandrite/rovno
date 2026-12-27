package ru.rovno.finance

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

// Forecast only. Never advance the stored schedule or write ledger entries.
internal class ScheduleForecast(rules:List<Schedule>,start:LocalDate,today:LocalDate,until:LocalDate) {
    private data class Occurrence(val rule:Schedule,val pending:Boolean)
    private val byDay=mutableMapOf<LocalDate,MutableList<Occurrence>>()
    var remaining=BigDecimal.ZERO
        private set

    init {
        for(rule in rules) {
            if(rule.category.kind!=Kind.EXPENSE || rule.category.archived) continue
            // An automatic or manually confirmed payment has already advanced to its next date.
            // Today's matching debit is a fixed cost, not a second discretionary purchase.
            if(rule.due>today && rule.copy(due=today).next()==rule.due &&
                (rule.cycle==Cycle.WEEK || today.dayOfMonth==minOf(rule.anchor,today.lengthOfMonth()))) {
                byDay.getOrPut(today) { mutableListOf() }.add(Occurrence(rule,false))
            }
            var date=rule.due
            if(date<start) {
                // Jump directly to the current period, even for long-dormant templates.
                if(rule.cycle==Cycle.WEEK) date=date.plusWeeks(ChronoUnit.WEEKS.between(date,start))
                else {
                    val stride=if(rule.cycle==Cycle.YEAR) 12L else 1L
                    val first=YearMonth.from(date)
                    val target=first.plusMonths(ChronoUnit.MONTHS.between(first,YearMonth.from(start))/stride*stride)
                    date=target.atDay(minOf(rule.anchor,target.lengthOfMonth()))
                }
                if(date<start) date=rule.copy(due=date).next()
            }
            while(date<until) {
                byDay.getOrPut(date) { mutableListOf() }.add(Occurrence(rule,true))
                remaining+=rule.amount
                date=rule.copy(due=date).next()
            }
        }
    }

    fun record(day:LocalDate,category:Long,amount:BigDecimal,note:String,sub:String):Boolean {
        val candidates=byDay[day] ?: return false
        val match=candidates.firstOrNull {
            it.rule.category.id==category && it.rule.amount.compareTo(amount)==0 && it.rule.matchesEntry(note,sub)
        } ?: return false
        candidates.remove(match)
        if(match.pending) remaining-=amount
        return true
    }
}
