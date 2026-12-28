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
    val lowConfirmed:BigDecimal?=null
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
    val planning=limit!=null && !enough && actual<limit
    // An empty ledger has no cash estimate. Let the user allocate the planned budget.
    private val budget=(limit ?: BigDecimal.ZERO)-spent
    val available=(if(planning && balance.signum()<=0) budget else balance.min(budget))-scheduled-debtReserve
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
    val baseRate=limit?.daily(periodDays)
    private val defaultGuide=when {
        limit==null -> cashCeiling
        exhausted -> requireNotNull(baseRate).min(cashCeiling)
        else -> requireNotNull(remainingLimit).daily(days).min(cashCeiling)
    }

    // Use the opening balance on the activation day. Its debits will enter the
    // carry in full tomorrow, even if they were logged before the limit was set.
    fun openingRate():BigDecimal {
        val todaySpent=expensesByDay[today] ?: BigDecimal.ZERO
        return copy(planStart=null,planRate=null,spent=spent-todaySpent,balance=balance+todaySpent).dailyGuide
    }

    // Recompute from the ledger so corrections, deleted entries and days without
    // opening the app all produce the same result. Today's debit belongs to tomorrow.
    val carry:BigDecimal? by lazy {
        val start=planStart ?: return@lazy null
        val rate=planRate ?: return@lazy null
        if(limit==null || exhausted || start>=today || start<=end.minusDays(periodDays.toLong())) return@lazy null
        val debits=expensesByDay.filterKeys { it>=start && it<today }.values.sumOf { it }
        rate*ChronoUnit.DAYS.between(start,today).toBigDecimal()-debits
    }
    val dailyGuide:BigDecimal by lazy {
        val delta=carry
        when {
            delta!=null -> {
                val total=(requireNotNull(planRate)+delta).max(BigDecimal.ZERO)
                if(planning) total.min(requireNotNull(limit))
                else total.min(cashCeiling).min(requireNotNull(remainingLimit))
            }
            planning -> requireNotNull(baseRate)
            else -> customLimit(0,defaultGuide,cashCeiling)
        }
    }

    // Only the optional mode advice deducts planned payments and reserves.
    // Today's purchases have already reduced both the limit and the balance.
    private val offers=SpendingMode.entries.map { mode -> lazy { calculate(mode) } }
    fun allowance(mode:SpendingMode):BigDecimal? = offers[mode.ordinal].value

    private fun calculate(mode:SpendingMode):BigDecimal? {
        if(planning) return if(left.signum()<=0) null else dailyGuide.min(left.daily(days))
        val ordinary=standardAllowance(mode) ?: return null
        return customLimit(mode.ordinal+1,ordinary,dailyGuide.min(left.daily(days)))
    }

    private fun standardAllowance(mode:SpendingMode):BigDecimal? {
        if(limit==null || left.signum()<=0 || days<=0) return null
        val base=left.per(days)
        if(days<=2) return left.daily(days).min(dailyGuide)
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
    val past=mutableMapOf<LocalDate,BigDecimal>()
    var bookedAhead=BigDecimal.ZERO
    var regularToday=BigDecimal.ZERO
    val start=month.minusMonths(2).atDay(1)
    val until=if(period.yearMode) LocalDate.of(today.year+1,1,1) else month.plusMonths(1).atDay(1)
    val periodStart=if(period.yearMode) today.withDayOfYear(1) else month.atDay(1)
    val pending=ScheduleForecast(rules,periodStart,today,until)
    readableDatabase.rawQuery(
        """SELECT substr(m.occurred,1,10),m.amount,c.kind,m.category_id,m.note,m.sub FROM movement m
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
    return Forecast(period,today,limit,report.selected.expense,balance,history,recent,expensesByDay=past,
        category=largest,previousWeek=daysSince(today.minusDays(13),today.minusDays(6)).sumOf { it },
        scheduled=pending.remaining,bookedAhead=bookedAhead,regularToday=regularToday,debts=loans)
}

internal fun Context.forecastSettings(data:Forecast):Forecast {
    val key=data.period.budgetKey
    fun saved(suffix:String)=forecastPrefs.getString(key+suffix,null)?.let(::parseAmount) ?: BigDecimal.ZERO
    val start=forecastPrefs.getString(key+".start",null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val rate=forecastPrefs.getString(key+".rate",null)?.toBigDecimalOrNull()
    // Start pre-existing budgets on their first visit after the update.
    val low=forecastPrefs.getString(key+".low",null)?.let(::parseAmount)
    val markedLow=low!=null && data.limit?.compareTo(low)==0
    if(data.limit!=null && !markedLow && !data.veryLow && (start==null || rate==null) && !data.exhausted) {
        forecastPrefs.edit().putString(key+".start",data.today.toString())
            .putString(key+".rate",data.openingRate().exact()).apply()
    }
    return data.copy(lowConfirmed=low,planStart=start,planRate=rate,plannedNext=forecastPrefs.getString(data.period.after(1).budgetKey,null)?.let(::parseAmount),
        savings=saved(".savings"),upcoming=saved(".upcoming"),cushion=saved(".cushion"),
        reservedDebtIds=forecastPrefs.getStringSet(key+".debts",null).orEmpty().mapNotNull { it.toLongOrNull() }.toSet())
}

internal fun Context.saveForecast(data:Forecast,mode:SpendingMode) {
    val key=data.period.budgetKey
    forecastPrefs.edit().apply {
        val previous=forecastPrefs.getString(key,null)?.let(::parseAmount)
        if(data.veryLow) putString(key+".low",data.limit?.exact()) else remove(key+".low")
        if(data.limit==null || data.exhausted || data.veryLow) {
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
        putString("mode",mode.name)
    }.apply()
}
