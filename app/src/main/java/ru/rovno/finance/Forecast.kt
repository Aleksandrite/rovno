package ru.rovno.finance

import android.content.Context
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

internal enum class SpendingMode(val title:String, val reserve:Int) {
    SAVE("Хранитель",20), BALANCED("Балансирующий",5), FREE("Щедрый",0)
}

internal val Context.forecastPrefs get()=getSharedPreferences("forecast",Context.MODE_PRIVATE)
internal val Period.budgetKey get()=if(yearMode) "year-${month.year}" else "month-$month"

internal const val PLAN_NOTE="Плановая сумма, доход пока не записан"

internal data class PaymentWarning(val total:BigDecimal, val gap:BigDecimal, val byBalance:Boolean) {
    val title get()=when {
        gap.signum()==0 -> if(byBalance) "Все деньги нужны на платежи" else "Весь остаток лимита уйдёт на платежи"
        byBalance -> "Не хватает денег на платежи"
        else -> "Платежи не укладываются в лимит"
    }
    fun details():String {
        val missing=if(gap.signum()==0) "На другие траты ничего не остаётся."
            else if(byBalance) "Не хватает ${gap.limitText()}."
            else "В лимите не хватает ${gap.limitText()}."
        return "До конца периода нужно ${total.limitText()}.\n$missing"
    }
}

internal data class Forecast(
    val period:Period, val today:LocalDate, val limit:BigDecimal?,
    val spent:BigDecimal, val balance:BigDecimal,
    val history:List<BigDecimal>, val week:List<BigDecimal>,
    val savings:BigDecimal=BigDecimal.ZERO, val upcoming:BigDecimal=BigDecimal.ZERO,
    val cushion:BigDecimal=BigDecimal.ZERO, val category:String?=null,
    val previousWeek:BigDecimal=BigDecimal.ZERO,
    val scheduled:BigDecimal=BigDecimal.ZERO, val bookedAhead:BigDecimal=BigDecimal.ZERO,
    val regularToday:BigDecimal=BigDecimal.ZERO,
    val debts:List<Debt> = emptyList(), val reservedDebtIds:Set<Long> = emptySet(),
    val plannedNext:BigDecimal?=null,
    val expensesByDay:Map<LocalDate,BigDecimal> = emptyMap(),
    val planStart:LocalDate?=null, val planRate:BigDecimal?=null,
    val lowConfirmed:BigDecimal?=null, val balanceKnown:Boolean=true,
    val historyReady:Boolean=history.count { it.signum()>0 }>=7,
    val simpleBudget:Boolean=false
) {
    val end:LocalDate=if(period.yearMode) today.withDayOfYear(today.lengthOfYear()) else period.month.atEndOfMonth()
    val days=ChronoUnit.DAYS.between(today,end).toInt()+1
    val borrowed=debts.filter { it.borrowed && it.first.time.toLocalDate()<=today }
    private val reserved=borrowed.filter { it.first.id in reservedDebtIds }
    val debtReserve=reserved.sumOf { it.remaining }
    val committed=spent+scheduled+debtReserve
    val enough=history.count { it.signum()>0 }>=7
    val veryLow=limit!=null && (limit<=1000.toBigDecimal() || lowConfirmed?.compareTo(limit)==0)
    fun needsWarning(amount:BigDecimal)=amount<=1000.toBigDecimal() ||
        (enough && amount*history.size.toBigDecimal()<history.sumOf { it })
    val planning=limit!=null && (simpleBudget || !balanceKnown || !enough) && actual<limit
    // The closing balance already deducts future debits. They are not posted expenses.
    val postedBalance=balance+bookedAhead
    val needsOpeningBalance=!balanceKnown && (actual.signum()>0 || postedBalance.signum()<0)
    val planOnly=planning && !balanceKnown && !needsOpeningBalance
    private val budget=(limit ?: BigDecimal.ZERO)-spent
    val available=(if(balanceKnown) balance.min(budget) else budget)-scheduled-debtReserve
    val left=available-savings-upcoming-cushion
    private val sorted=history.sorted()
    private fun BigDecimal.per(n:Int)=divide(n.toBigDecimal(),8,RoundingMode.DOWN)

    val periodDays=if(period.yearMode) period.month.lengthOfYear() else period.month.lengthOfMonth()
    val exhausted=limit!=null && actual>=limit
    // Actual spending excludes future bookings. The closing balance already accounts for them.
    val remainingLimit=limit?.let { (it-actual).max(BigDecimal.ZERO) }
    private fun BigDecimal.daily(count:Int)=if(count<=0) BigDecimal.ZERO else
        max(BigDecimal.ZERO).divide(count.toBigDecimal(),2,RoundingMode.DOWN)
    val cashCeiling=balance.daily(days)
    val almostNoCash=balanceKnown && balance.signum()>0 && cashCeiling.signum()==0
    val hasCash=balanceKnown && cashCeiling.signum()>0
    // Warn about debts due this period even when no optional reserve was selected.
    // Forward-dated debits are already included in both spent and closing balance.
    val unreservedDue=borrowed.filter { it.first.id !in reservedDebtIds && it.due!=null && it.due<=end }
        .sumOf { it.remaining }
    private fun checkPayments():PaymentWarning? {
        val pending=scheduled+debtReserve+unreservedDue
        val total=pending+bookedAhead
        if(total.signum()<=0) return null
        if(balanceKnown && balance<pending) return PaymentWarning(total,pending-balance,true)
        if(remainingLimit!=null && remainingLimit<total) return PaymentWarning(total,total-remainingLimit,false)
        if(balanceKnown && balance.compareTo(pending)==0) return PaymentWarning(total,BigDecimal.ZERO,true)
        if(remainingLimit?.compareTo(total)==0) return PaymentWarning(total,BigDecimal.ZERO,false)
        return null
    }
    val paymentWarning=checkPayments()
    val canShowGuide=(hasCash || planOnly) && paymentWarning==null
    // Savings and optional reserves are not bills. Explain a shortfall separately
    // without labelling optional savings as unpaid debt or changing the daily formula.
    val reserveGap=if(canShowGuide && limit!=null && !exhausted && left.signum()<0) -left else BigDecimal.ZERO
    fun reserveGapText():String {
        val where=if(balanceKnown && balance<budget) "На балансе" else "В лимите"
        return "$where не хватает ${reserveGap.limitText()} на платежи и резервы."
    }
    val baseRate=limit?.daily(periodDays)
    val spentToday=expensesByDay[today] ?: BigDecimal.ZERO
    val remainingBase=baseRate?.let { (it-spentToday).max(BigDecimal.ZERO) }
    // A period overrun alone must not hide today's remaining allowance. Actual
    // cash already reflects today's debits, so cap the remainder after subtracting them.
    val overrunRemaining:BigDecimal? by lazy {
        if(limit==null || actual<=limit || !hasCash || veryLow) return@lazy null
        val ceiling=(balance-scheduled-debtReserve-unreservedDue).daily(days)
        if(ceiling.signum()==0) null else requireNotNull(remainingBase).min(ceiling)
    }
    private val defaultGuide=when {
        limit==null -> cashCeiling
        exhausted -> requireNotNull(remainingBase).min(cashCeiling)
        else -> requireNotNull(remainingLimit).daily(days).min(cashCeiling)
    }

    // Include all activation-day debits in tomorrow's calculation, even if
    // they were logged before the limit was set.
    fun openingRate():BigDecimal {
        return copy(planStart=null,planRate=null,spent=spent-spentToday,balance=balance+spentToday).dailyGuide
    }

    // Recompute from the ledger so corrections, deleted entries and days without
    // opening the app all produce the same result. Today's debit belongs to tomorrow.
    val carry:BigDecimal? by lazy {
        if(simpleBudget) return@lazy null
        val start=planStart ?: return@lazy null
        val rate=planRate ?: return@lazy null
        if(!canShowGuide || limit==null || exhausted || start>=today || start<=end.minusDays(periodDays.toLong())) return@lazy null
        val debits=expensesByDay.filterKeys { it>=start && it<today }.values.sumOf { it }
        rate*ChronoUnit.DAYS.between(start,today).toBigDecimal()-debits
    }
    // Keep savings in full. Round a negative share towards minus infinity
    // so the resulting daily amount never rounds up by a kopeck.
    val carriedRate:BigDecimal? by lazy {
        val delta=carry ?: return@lazy null
        val adjustment=if(delta.signum()<0) delta.divide(days.toBigDecimal(),2,RoundingMode.FLOOR) else delta
        requireNotNull(planRate)+adjustment
    }
    val dailyGuide:BigDecimal by lazy {
        if(!canShowGuide) return@lazy BigDecimal.ZERO
        // Cap the result after today's debits, even for custom daily methods.
        if(exhausted) return@lazy customLimit(0,defaultGuide,defaultGuide)
        if(simpleBudget) return@lazy left.daily(days)
        val carried=carriedRate
        when {
            carried!=null -> {
                val total=carried.max(BigDecimal.ZERO)
                (if(planOnly) total else total.min(cashCeiling)).min(requireNotNull(remainingLimit))
            }
            planning -> requireNotNull(baseRate).let {
                (if(planOnly) it else it.min(cashCeiling)).min(requireNotNull(remainingLimit))
            }
            else -> customLimit(0,defaultGuide,cashCeiling)
        }
    }

    // Only the optional mode advice deducts planned payments and reserves.
    // Today's purchases have already reduced both the limit and the balance.
    private val offers=SpendingMode.entries.map { mode -> lazy { calculate(mode) } }
    fun allowance(mode:SpendingMode):BigDecimal? = offers[mode.ordinal].value

    private fun calculate(mode:SpendingMode):BigDecimal? {
        if(!canShowGuide) return null
        if(planning) return if(left.signum()<=0) null else dailyGuide.min(left.daily(days))
        val ordinary=standardAllowance(mode) ?: return null
        return customLimit(mode.ordinal+1,ordinary,dailyGuide.min(left.daily(days)))
    }

    // Only the standard, non-planning calculation holds back a mode-specific percentage.
    val appliesModeReserve get()=canShowGuide && !planning && !exhausted && days>2 && left.signum()>0

    private fun standardAllowance(mode:SpendingMode):BigDecimal? {
        if(limit==null || left.signum()<=0 || days<=0) return null
        val base=left.per(days)
        if(!appliesModeReserve) return left.daily(days).min(dailyGuide)
        val cap=base*(100-mode.reserve).toBigDecimal().movePointLeft(2)
        val result=if(!enough) cap else {
            val typical=when(mode) {
                SpendingMode.SAVE -> sorted[sorted.size/4]
                SpendingMode.BALANCED -> (sorted[(sorted.size-1)/2]+sorted[sorted.size/2]).per(2)
                SpendingMode.FREE -> {
                    val high=sorted[(sorted.size-1)*9/10]
                    sorted.sumOf { it.min(high) }.per(sorted.size).max(sorted[sorted.size/2])
                }
            }
            cap.min((base*7.toBigDecimal()+typical*3.toBigDecimal()).per(10))
        }
        return result.setScale(2,RoundingMode.DOWN).min(dailyGuide)
    }

    val runway:Int? get() {
        if(!enough || days<3 || left.signum()<=0 || week.isEmpty()) return null
        val pace=week.sumOf { it }.per(week.size)
        if(pace*days.toBigDecimal()<=left) return null
        return left.divideToIntegralValue(pace).toInt()
    }
}

// Read only the two preceding months and a rolling week, plus any future inflows
// already included in the closing balance. Future expenses stay reserved.
internal fun Ledger.forecast(period:Period,report:Report,limit:BigDecimal?,today:LocalDate=LocalDate.now(),
                             rules:List<Schedule> = schedules(),loans:List<Debt> = debts()):Forecast? {
    val month=YearMonth.from(today)
    if(if(period.yearMode) period.month.year!=today.year else period.month!=month) return null
    var balance=report.closing.balance
    // Opening funds come from earlier movements, including periods outside the
    // spending history window. A future income must not activate the cash cap.
    val balanceKnown=readableDatabase.rawQuery(
        """SELECT 1 FROM category c JOIN movement m ON m.category_id=c.id
           WHERE c.kind IN ('INCOME','RETURN') AND m.occurred<? LIMIT 1""",
        arrayOf(today.plusDays(1).toString())
    ).use { it.moveToFirst() }
    val past=mutableMapOf<LocalDate,BigDecimal>()
    var bookedAhead=BigDecimal.ZERO
    var regularToday=BigDecimal.ZERO
    val start=month.minusMonths(2).atDay(1)
    val until=if(period.yearMode) LocalDate.of(today.year+1,1,1) else month.plusMonths(1).atDay(1)
    val periodStart=if(period.yearMode) today.withDayOfYear(1) else month.atDay(1)
    val pending=ScheduleForecast(rules,periodStart,today,until)
    // Count purchases, including several on the same day. An earlier completed
    // period with actual spending also unlocks the extended discussion.
    val historyReady=readableDatabase.rawQuery(
        """SELECT m.occurred FROM accounted_movement m JOIN category c ON c.id=m.category_id
           WHERE c.kind='EXPENSE' AND c.debt=0 AND m.occurred<? ORDER BY m.occurred LIMIT 7""",
        arrayOf(today.plusDays(1).toString())
    ).use { it.count>=7 || (it.moveToFirst() && it.getString(0)<periodStart.toString()) }
    readableDatabase.rawQuery(
        """SELECT substr(m.occurred,1,10),m.amount,c.kind,m.category_id,m.note,m.sub FROM accounted_movement m
           JOIN category c ON c.id=m.category_id
           WHERE m.occurred>=? AND m.occurred<? AND
           (c.kind='EXPENSE' OR (m.occurred>=? AND c.kind IN ('INCOME','RETURN')))""",
        arrayOf(minOf(start,periodStart).toString(),until.toString(),today.plusDays(1).toString())
    ).use { cursor ->
        while(cursor.moveToNext()) {
            val day=LocalDate.parse(cursor.getString(0))
            val amount=cursor.getString(1).toBigDecimal()
            if(cursor.getString(2)!="EXPENSE") balance-=amount
            else {
                if(day>today) bookedAhead+=amount
                else past[day]=(past[day] ?: BigDecimal.ZERO)+amount
                if(day>=periodStart && pending.record(day,cursor.getLong(3),amount,cursor.getString(4),cursor.getString(5))
                    && day==today) regularToday+=amount
            }
        }
    }
    fun daysSince(first:LocalDate,last:LocalDate)=List(ChronoUnit.DAYS.between(first,last).toInt()) {
        past[first.plusDays(it.toLong())] ?: BigDecimal.ZERO
    }
    val first=past.keys.filter { it>=start }.minOrNull() ?: today
    val prior=if(first<month.atDay(1)) daysSince(first,month.atDay(1)) else emptyList()
    val history=if(prior.count { it.signum()>0 }>=7) prior else daysSince(first,today)
    val recent=daysSince(today.minusDays(6),today.plusDays(1))
    val largest=report.categories.filter { it.kind==Kind.EXPENSE && (report.amounts[it.id]?.signum() ?: 0)>0 }
        .maxByOrNull { report.amounts.getValue(it.id) }?.name
    return Forecast(period,today,limit,report.selected.expense,balance,history,recent,expensesByDay=past,balanceKnown=balanceKnown,
        category=largest,previousWeek=daysSince(today.minusDays(13),today.minusDays(6)).sumOf { it },
        scheduled=pending.remaining,bookedAhead=bookedAhead,regularToday=regularToday,debts=loans,historyReady=historyReady)
}

internal fun Context.forecastSettings(data:Forecast):Forecast {
    val key=data.period.budgetKey
    fun saved(suffix:String)=forecastPrefs.getString(key+suffix,null)?.let(::parseAmount) ?: BigDecimal.ZERO
    val start=forecastPrefs.getString(key+".start",null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val rate=forecastPrefs.getString(key+".rate",null)?.toBigDecimalOrNull()?.takeIf { it.signum()>0 }
    val configured=data.copy(simpleBudget=forecastPrefs.getBoolean("$key.simple",false),lowConfirmed=forecastPrefs.getString(key+".low",null)?.let(::parseAmount),
        planStart=start,planRate=rate,plannedNext=forecastPrefs.getString(data.period.after(1).budgetKey,null)?.let(::parseAmount),
        savings=saved(".savings"),upcoming=saved(".upcoming"),cushion=saved(".cushion"),
        reservedDebtIds=forecastPrefs.getStringSet(key+".debts",null).orEmpty().mapNotNull { it.toLongOrNull() }.toSet())
    // Start the carry only when a daily rate is available, after loading reserved debts.
    if(!configured.simpleBudget && configured.canShowGuide && configured.limit!=null && !configured.veryLow && (start==null || rate==null) && !configured.exhausted) {
        forecastPrefs.edit().putString(key+".start",configured.today.toString())
            .putString(key+".rate",configured.openingRate().exact()).apply()
    }
    // Called by the home screen's ledger query. Resolve the lazy offers on its
    // worker so opening details and swiping do not wait on the formula executor.
    if(configured.limit!=null && configured.canShowGuide && !configured.exhausted && !configured.veryLow) {
        SpendingMode.entries.forEach { configured.allowance(it) }
    }
    return configured
}

internal fun Context.saveForecast(data:Forecast,mode:SpendingMode) {
    val key=data.period.budgetKey
    forecastPrefs.edit().apply {
        val previous=forecastPrefs.getString(key,null)?.let(::parseAmount)
        if(data.veryLow) putString(key+".low",data.limit?.exact()) else remove(key+".low")
        if(data.simpleBudget) putBoolean("$key.simple",true) else remove("$key.simple")
        if(data.simpleBudget || !data.canShowGuide || data.limit==null || data.exhausted || data.veryLow) {
            remove(key+".start")
            remove(key+".rate")
        } else if(previous?.compareTo(data.limit)!=0 || !forecastPrefs.contains(key+".start")) {
            putString(key+".start",data.today.toString())
            putString(key+".rate",data.openingRate().exact())
        }
        putString(key,data.limit?.exact())
        putString(key+".savings",data.savings.exact())
        putString(key+".upcoming",data.upcoming.exact())
        putString(key+".cushion",data.cushion.exact())
        if(data.limit==null) remove(key+".debts")
        else putStringSet(key+".debts",data.reservedDebtIds.map { it.toString() }.toSet())
        if(!data.simpleBudget) putString("mode",mode.name)
    }.apply()
}
