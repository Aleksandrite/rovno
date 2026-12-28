package ru.rovno.finance

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class ForecastTest {
    private val today=LocalDate.of(2026,12,22)
    private val data=Forecast(Period(YearMonth.from(today)),today,44000.toBigDecimal(),
        28000.toBigDecimal(),32730.toBigDecimal(),List(8) { 2000.toBigDecimal() },emptyList())
    @Test fun sparsePlanAndTwoWayCarry() {
        val first=LocalDate.of(2026,4,13)
        val empty=Forecast(Period(YearMonth.from(first)),first,15000.toBigDecimal(),
            BigDecimal.ZERO,BigDecimal.ZERO,emptyList(),emptyList())
        for(n in 0..6) {
            val sparse=empty.copy(history=List(n) { 20.toBigDecimal() })
            assertFalse(sparse.enough)
            assertEquals("500",sparse.dailyGuide.exact())
            assertEquals("0",sparse.averageSpend.exact())
            assertNull(sparse.runway)
            assertNull(sparse.carry)
            for(mode in SpendingMode.entries) assertEquals("500",sparse.allowance(mode)?.exact())
        }
        fun dayAfter(debit:Int)=empty.copy(planStart=first,planRate=empty.dailyGuide,
            today=first.plusDays(1),spent=debit.toBigDecimal(),
            expensesByDay=mapOf(first to debit.toBigDecimal(),first.minusDays(1) to 5000.toBigDecimal(),
                first.plusDays(1) to 75.toBigDecimal()))
        assertEquals("600",dayAfter(400).dailyGuide.exact())
        assertEquals("350",dayAfter(650).dailyGuide.exact())
        assertEquals("0",dayAfter(1100).dailyGuide.exact())
        assertEquals("325",dayAfter(1100).copy(today=first.plusDays(2)).dailyGuide.exact())
        assertEquals("1000",dayAfter(0).dailyGuide.exact())
        assertEquals("600",dayAfter(400).copy(history=data.history,balance=50000.toBigDecimal()).dailyGuide.exact())
        assertNull(dayAfter(400).copy(planStart=first.minusMonths(1)).carry)
    }
    @Test fun budgetCeilingWithHistory() {
        assertEquals(10,data.days)
        assertTrue(data.enough)
        assertEquals(listOf("1280","1520","1600"),SpendingMode.entries.map { data.allowance(it)!!.exact() })
        assertEquals("10",data.copy(balance=100.toBigDecimal()).allowance(SpendingMode.FREE)!!.exact())
        for(d in listOf(data.copy(limit=null),data.copy(balance=BigDecimal.ONE.negate()),
            data.copy(spent=data.limit!!),data.copy(spent=50000.toBigDecimal()))) {
            assertNull(d.allowance(SpendingMode.FREE))
        }
    }

    @Test fun forecastGuidesRespectLimitAndBalance() {
        val form=data.copy(today=today.withDayOfMonth(28),limit=15000.toBigDecimal(),
            balance="60730.76".toBigDecimal(),spent="28530.14".toBigDecimal())
        assertEquals(4,form.days)
        assertEquals("15182.69",form.copy(limit=null).dailyGuide.exact())
        assertEquals("10",form.copy(spent=14960.toBigDecimal()).dailyGuide.exact())
        assertEquals("483.87",form.copy(spent=15000.toBigDecimal()).dailyGuide.exact())
        assertEquals("483.87",form.dailyGuide.exact())
        assertEquals("483.87",form.copy(spent=300000.toBigDecimal()).dailyGuide.exact())
        assertEquals("25",form.copy(balance=100.toBigDecimal()).dailyGuide.exact())
        assertEquals("0",form.copy(balance=(-1).toBigDecimal()).dailyGuide.exact())
        assertEquals("483.87",form.copy(today=today.withDayOfMonth(30)).dailyGuide.exact())
        assertEquals("483.87",form.copy(today=today.withDayOfMonth(31)).dailyGuide.exact())
        assertEquals("41.09",form.copy(period=form.period.copy(yearMode=true)).dailyGuide.exact())
        val leap=form.copy(period=Period(YearMonth.of(2028,2),true),today=LocalDate.of(2028,2,29))
        assertEquals(366,leap.periodDays)
        assertEquals("40.98",leap.dailyGuide.exact())
        assertEquals("517.24",leap.copy(period=leap.period.copy(yearMode=false)).dailyGuide.exact())
        assertFalse(form.copy(bookedAhead=14000.toBigDecimal()).exhausted)
        for(limit in listOf(null,form.limit,50000.toBigDecimal())) for(day in 1..31) {
            val row=form.copy(limit=limit,today=today.withDayOfMonth(day),balance="49.99".toBigDecimal())
            assertTrue(row.dailyGuide*row.days.toBigDecimal()<=row.balance)
            for(mode in SpendingMode.entries) row.allowance(mode)?.let { assertTrue(it<=row.dailyGuide) }
        }
    }

    @Test fun spikesAndRunway() {
        val history=(1..30).map { (it*100).toBigDecimal() }
        val fast=data.copy(week=List(7){2600.toBigDecimal()},history=history)
        assertEquals(6,fast.runway)
        assertNull(data.copy(week=List(7){500.toBigDecimal()}).runway)
        val amounts=SpendingMode.entries.map { fast.allowance(it)!! }
        assertTrue(amounts[0]<amounts[1] && amounts[1]<amounts[2])
        for(mode in SpendingMode.entries) {
            assertEquals(fast.allowance(mode),fast.copy(history=history.dropLast(1)+999999.toBigDecimal()).allowance(mode))
            assertTrue(fast.allowance(mode)!!*10.toBigDecimal()<=fast.left)
            assertTrue(fast.allowance(mode)!!<=fast.dailyGuide)
        }
    }

    @Test fun todaysPurchasesReduceOnlyTodaysRemainingAllowance() {
        val morning=data.copy(limit=38000.toBigDecimal())
        val after=morning.copy(spent=28350.toBigDecimal(),balance=32380.toBigDecimal(),
            week=listOf(190.toBigDecimal(),350.toBigDecimal()))
        assertEquals("1000",morning.dailyGuide.exact())
        assertEquals("965",after.dailyGuide.exact())
        assertEquals("965",after.allowance(SpendingMode.FREE)!!.exact())
        assertEquals("772",after.allowance(SpendingMode.SAVE)!!.exact())
        val overspent=after.copy(spent=29300.toBigDecimal(),week=listOf(1300.toBigDecimal()))
        assertEquals("870",overspent.allowance(SpendingMode.FREE)!!.exact())
        val tomorrow=overspent.copy(today=today.plusDays(1),week=overspent.week+0.toBigDecimal())
        assertEquals("966.66",tomorrow.allowance(SpendingMode.FREE)!!.exact())
    }

    @Test fun shortPeriodsAndCashCeilingIncludeTodaysDebitOnce() {
        val limited=data.copy(balance="600.25".toBigDecimal(),savings=100.toBigDecimal(),
            week=listOf(200.toBigDecimal()),today=today.withDayOfMonth(30))
        for(mode in SpendingMode.entries) {
            assertEquals("250.12",limited.allowance(mode)!!.exact())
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

    @Test fun forecastChatExplainsCurrentCashAndPages() {
        val goal=data.copy(today=today.withDayOfMonth(28),limit=15000.toBigDecimal(),
            balance="60730.76".toBigDecimal(),spent="28530.14".toBigDecimal())
        val answer=goal.limitFeedback(false)
        for(value in listOf("483.87","15000","2853.01","25677.13","13530.14"))
            assertTrue(answer,answer.contains(value.toBigDecimal().chatRubles()))
        assertTrue(answer.contains("около 10%"))
        val pages=(0..2).map { goal.planPreview(false,it) }
        assertTrue(pages[0].contains("1–3 из 7"))
        assertTrue(pages[1].contains("4–6 из 7"))
        assertTrue(pages[1].contains("Июль 2027"))
        assertTrue(pages[2].contains("последний, 7-й шаг"))
        assertEquals(1,pages.count { it.contains("Цель —") })
        assertFalse(goal.planPreview(true).contains("677"))
        assertFalse(goal.copy(spent=15100.toBigDecimal()).limitFeedback(false).contains("около 10%"))
        val budget=goal.copy(limit="89260.90".toBigDecimal(),savings="12146.15".toBigDecimal(),
            upcoming="9716.92".toBigDecimal())
        val summary=budget.reserveSummary(false)
        for(value in listOf("12146.15","9716.92","21863.07","38867.69"))
            assertTrue(summary,summary.contains(value.toBigDecimal().chatRubles()))
        assertFalse(budget.reserveSummary(true).any { it.isDigit() })
        assertEquals(SpendingMode.FREE,BudgetStep.PURCHASE_AMOUNT.speaker)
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
