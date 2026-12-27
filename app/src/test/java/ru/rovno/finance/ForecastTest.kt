package ru.rovno.finance

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class ForecastTest {
    private val today=LocalDate.of(2026,12,22)
    private val data=Forecast(Period(YearMonth.from(today)),today,44000.toBigDecimal(),
        28000.toBigDecimal(),32730.toBigDecimal(),emptyList(),emptyList())
    @Test fun noHistoryAndBudgetCeiling() {
        assertEquals(10,data.days)
        assertFalse(data.enough)
        assertEquals(listOf("1280","1520","1600"),SpendingMode.entries.map { data.allowance(it)!!.exact() })
        assertEquals("10",data.copy(balance=100.toBigDecimal()).allowance(SpendingMode.FREE)!!.exact())
        for(d in listOf(data.copy(limit=null),data.copy(balance=BigDecimal.ONE.negate()),
            data.copy(spent=data.limit!!),data.copy(spent=50000.toBigDecimal()))) {
            assertNull(d.allowance(SpendingMode.FREE))
        }
    }

    @Test fun spikesAndRunway() {
        val history=(1..30).map { (it*100).toBigDecimal() }
        val fast=data.copy(week=List(7){2600.toBigDecimal()},history=history)
        assertEquals(6,fast.runway)
        assertNull(data.copy(week=List(7){500.toBigDecimal()}).runway)
        val amounts=SpendingMode.entries.map { fast.dailyTarget(it)!! }
        assertTrue(amounts[0]<amounts[1] && amounts[1]<amounts[2])
        for(mode in SpendingMode.entries) {
            assertEquals(fast.dailyTarget(mode),fast.copy(history=history.dropLast(1)+999999.toBigDecimal()).dailyTarget(mode))
            assertTrue(fast.dailyTarget(mode)!!*10.toBigDecimal()<=fast.left+fast.spentToday)
            assertEquals("0",fast.allowance(mode)!!.exact())
        }
    }

    @Test fun todaysPurchasesReduceOnlyTodaysRemainingAllowance() {
        val morning=data.copy(limit=38000.toBigDecimal())
        val after=morning.copy(spent=28350.toBigDecimal(),balance=32380.toBigDecimal(),
            week=listOf(190.toBigDecimal(),350.toBigDecimal()))
        for(mode in SpendingMode.entries) {
            assertEquals(morning.allowance(mode),after.dailyTarget(mode))
            assertEquals(morning.allowance(mode)!!-350.toBigDecimal(),after.allowance(mode))
        }
        assertEquals("650",after.allowance(SpendingMode.FREE)!!.exact())
        val overspent=after.copy(spent=29300.toBigDecimal(),week=listOf(1300.toBigDecimal()))
        assertEquals("0",overspent.allowance(SpendingMode.FREE)!!.exact())
        val tomorrow=overspent.copy(today=today.plusDays(1),week=overspent.week+0.toBigDecimal())
        assertEquals("966.66",tomorrow.allowance(SpendingMode.FREE)!!.exact())
    }

    @Test fun shortPeriodsAndCashCeilingIncludeTodaysDebitOnce() {
        val limited=data.copy(balance="600.25".toBigDecimal(),savings=100.toBigDecimal(),
            week=listOf(200.toBigDecimal()),today=today.withDayOfMonth(30))
        for(mode in SpendingMode.entries) {
            assertEquals("150.12",limited.allowance(mode)!!.exact())
            assertEquals("500.25",limited.copy(today=limited.today.plusDays(1)).allowance(mode)!!.exact())
        }
    }

    @Test fun budgetFeedbackAndDuePayments() {
        val goal=data.copy(limit=15000.toBigDecimal(),spent=16000.toBigDecimal())
        val answer=goal.limitFeedback(false)
        assertTrue(answer.contains(1000.toBigDecimal().chatRubles()))
        assertTrue(answer.contains(15000.toBigDecimal().chatRubles()))
        assertFalse(goal.limitFeedback(true).any { it.isDigit() })
        assertTrue(goal.copy(spent=goal.limit!!).limitFeedback(false).contains("ровно"))
        assertTrue(goal.copy(spent=31000.toBigDecimal()).limitFeedback(false).contains("постепенно"))
        val scheduled=goal.copy(spent=14500.toBigDecimal(),scheduled=1500.toBigDecimal())
        assertTrue(scheduled.limitFeedback(false).contains("в лимите"))
        assertTrue(scheduled.steps.isEmpty())
        val category=Category(31,Kind.EXPENSE,"Связь","☎")
        val today=LocalDate.of(2028,1,31)
        val bill=Schedule("Связь",category,300.toBigDecimal(),today)
        val rules=listOf(bill,bill.copy(category=category.copy(archived=true)),bill.copy(category=category.copy(kind=Kind.INCOME)),
            bill.copy(title="Год",cycle=Cycle.YEAR),bill.copy(title="Неделя",cycle=Cycle.WEEK))
        val interval=ScheduleForecast(rules,today,today,LocalDate.of(2028,4,1))
        assertEquals("3900",interval.remaining.exact()) // 3 monthly, 1 annual, 9 weekly
        assertTrue(interval.record(LocalDate.of(2028,2,29),31,300.toBigDecimal(),"Связь",""))
        assertTrue(interval.record(LocalDate.of(2028,3,31),31,300.toBigDecimal(),"Связь",""))
        assertFalse(interval.record(LocalDate.of(2028,3,31),31,300.toBigDecimal(),"Связь",""))
        assertEquals("3300",interval.remaining.exact())
    }

    @Test fun gradualPlanUsesActualAndNeverCutsMoreThanTenPercent() {
        val goal=data.copy(limit=15000.toBigDecimal(),spent="28530.14".toBigDecimal())
        assertEquals(listOf("25677.13","23109.42","20798.48"),goal.firstThree().map { it.exact() })
        assertEquals(7,goal.steps.size)
        assertEquals("15000",goal.steps.last().exact())
        val huge=goal.copy(spent=1000000.toBigDecimal())
        assertTrue(huge.steps.size>30)
        for((previous,next) in (listOf(huge.spent)+huge.steps).zipWithNext()) {
            assertTrue(next>=previous*"0.9".toBigDecimal() && next<previous)
        }
        assertEquals(listOf("18000","16200","15000"),goal.copy(spent=20000.toBigDecimal()).firstThree().map { it.exact() })
        assertTrue(goal.copy(bookedAhead=14000.toBigDecimal()).steps.isEmpty())
        assertTrue(goal.copy(limit=null).steps.isEmpty())
        assertTrue(goal.copy(spent=15000.toBigDecimal()).steps.isEmpty())
        assertEquals("month-2027-01",goal.period.after(1).budgetKey)
        assertEquals("year-2027",goal.period.copy(yearMode=true).after(1).budgetKey)
        assertFalse(goal.planPreview(true).contains("677"))
    }

    @Test fun finalDaysIncludeToday() {
        val last=data.copy(today=today.withDayOfMonth(31),balance=BigDecimal("225.51"))
        for(mode in SpendingMode.entries) {
            assertEquals("225.51",last.allowance(mode)!!.exact())
            assertEquals("112.75",last.copy(today=last.today.minusDays(1)).allowance(mode)!!.exact())
        }
        val feb=data.copy(today=LocalDate.of(2028,2,28),period=Period(YearMonth.of(2028,2)))
        assertEquals(2,feb.days)
        assertEquals(308,feb.copy(period=feb.period.copy(yearMode=true)).days)
    }
}
