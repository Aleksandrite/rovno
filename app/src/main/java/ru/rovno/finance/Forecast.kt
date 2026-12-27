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
    val plannedNext:BigDecimal?=null
) {
    val end:LocalDate=if(period.yearMode) today.withDayOfYear(today.lengthOfYear()) else period.month.atEndOfMonth()
    val days=ChronoUnit.DAYS.between(today,end).toInt()+1
    val borrowed=debts.filter { it.borrowed && it.first.time.toLocalDate()<=today }
    private val reserved=borrowed.filter { it.first.id in reservedDebtIds }
    val debtReserve=reserved.sumOf { it.remaining }
    val fixedToday=regularToday+reserved.sumOf { loan ->
        loan.payments.filter { it.time.toLocalDate()==today }.sumOf { it.amount }
    }
    val committed=spent+scheduled+debtReserve
    val available=balance.min((limit ?: BigDecimal.ZERO)-spent)-scheduled-debtReserve
    val left=available-savings-upcoming-cushion
    val enough=history.count { it.signum()>0 }>=7
    private val sorted=history.sorted()
    private fun BigDecimal.per(n:Int)=divide(n.toBigDecimal(),8,RoundingMode.DOWN)

    // The rolling week ends today. Both the limit and balance already exclude today's
    // expenses, so add them back only when computing the full daily target.
    val spentToday=((week.lastOrNull() ?: BigDecimal.ZERO)-fixedToday).max(BigDecimal.ZERO)

    fun allowance(mode:SpendingMode):BigDecimal? =
        dailyTarget(mode)?.let { (it-spentToday).coerceIn(BigDecimal.ZERO,left) }

    fun dailyTarget(mode:SpendingMode):BigDecimal? {
        if(limit==null || left.signum()<=0 || days<=0) return null
        val beforeToday=left+spentToday
        if(days==1) return beforeToday
        val base=beforeToday.per(days)
        if(days==2) return base.setScale(2,RoundingMode.DOWN)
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
        return result.setScale(2,RoundingMode.DOWN)
    }

    val runway:Int? get() {
        if(days<3 || left.signum()<=0 || week.isEmpty()) return null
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
                else if(day>=start) past[day]=(past[day] ?: BigDecimal.ZERO)+amount
                if(day>=periodStart && pending.record(day,cursor.getLong(3),amount,cursor.getString(4),cursor.getString(5))
                    && day==today) regularToday+=amount
            }
        }
    }
    fun daysSince(first:LocalDate,last:LocalDate)=List(ChronoUnit.DAYS.between(first,last).toInt()) {
        past[first.plusDays(it.toLong())] ?: BigDecimal.ZERO
    }
    val first=past.keys.minOrNull() ?: today
    val prior=if(first<month.atDay(1)) daysSince(first,month.atDay(1)) else emptyList()
    val recent=daysSince(today.minusDays(6),today.plusDays(1))
    val largest=report.categories.filter { it.kind==Kind.EXPENSE && (report.amounts[it.id]?.signum() ?: 0)>0 }
        .maxByOrNull { report.amounts.getValue(it.id) }?.name
    return Forecast(period,today,limit,report.selected.expense,balance,prior,recent,
        category=largest,previousWeek=daysSince(today.minusDays(13),today.minusDays(6)).sumOf { it },
        scheduled=pending.remaining,bookedAhead=bookedAhead,regularToday=regularToday,debts=loans)
}

internal fun Context.forecastSettings(data:Forecast):Forecast {
    val key=data.period.budgetKey
    fun saved(suffix:String)=forecastPrefs.getString(key+suffix,null)?.let(::parseAmount) ?: BigDecimal.ZERO
    return data.copy(plannedNext=forecastPrefs.getString(data.period.after(1).budgetKey,null)?.let(::parseAmount),
        savings=saved(".savings"),upcoming=saved(".upcoming"),cushion=saved(".cushion"),
        reservedDebtIds=forecastPrefs.getStringSet(key+".debts",null).orEmpty().mapNotNull { it.toLongOrNull() }.toSet())
}

internal fun Context.saveForecast(data:Forecast,mode:SpendingMode) {
    val key=data.period.budgetKey
    forecastPrefs.edit().apply {
        putString(key,data.limit?.exact())
        putString(key+".savings",data.savings.exact())
        putString(key+".upcoming",data.upcoming.exact())
        putString(key+".cushion",data.cushion.exact())
        if(data.limit==null) remove(key+".debts")
        else putStringSet(key+".debts",data.reservedDebtIds.map { it.toString() }.toSet())
        putString("mode",mode.name)
    }.apply()
}
