package ru.rovno.finance

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class ForecastTest {
    @Test fun warningUsesWholeMonthAndQuickPlanUsesRemainingDays() {
        val date=LocalDate.of(2026,4,14)
        val f=Forecast(Period(YearMonth.from(date)),date,2000.toBigDecimal(),0.toBigDecimal(),
            4000.toBigDecimal(),emptyList(),emptyList(),simpleBudget=true)
        for (mode in SpendingMode.entries) {
            val review=LowReview(1000.toBigDecimal(),mode,false)
            val warning=review.question(f,false)
            assertTrue(warning.contains("30 дней"))
            assertTrue(warning.contains("33.33"))
            assertTrue(warning.contains("округлено"))
            assertFalse(review.question(f,true).any(Char::isDigit))
            assertTrue(review.copy(next=true).question(f,false).contains("31 день"))
        }
        val quick=f.quickResult(false)
        assertTrue(quick.contains("17 дней"))
        assertTrue(quick.contains("117.64"))
        assertTrue(quick.contains("вниз"))
    }

    private val today=LocalDate.of(2026,12,22)
    private val data=Forecast(Period(YearMonth.from(today)),today,44000.toBigDecimal(),
        28000.toBigDecimal(),32730.toBigDecimal(),List(8) { 2000.toBigDecimal() },emptyList())
    @Test fun breakdownReconcilesPaymentsCashAndReserve() {
        val forecast=data.copy(spent=29000.toBigDecimal(),bookedAhead=1000.toBigDecimal(),
            balance=11000.toBigDecimal(),scheduled=2000.toBigDecimal(),savings=1000.toBigDecimal(),
            upcoming=900.toBigDecimal(),cushion=100.toBigDecimal())
        val result=LimitBreakdown(forecast,SpendingMode.BALANCED)
        assertEquals("28000",forecast.actual.exact())
        assertEquals("5350",result.held.exact())
        assertEquals("6650",result.free.exact())
        assertEquals("4000",result.unfunded.exact())
        assertEquals("665",result.advice?.exact())
        for(mode in SpendingMode.entries) {
            for(input in listOf(forecast,forecast.copy(balanceKnown=false,history=emptyList()),
                forecast.copy(today=today.withDayOfMonth(30)),forecast.copy(limit=23000.toBigDecimal()),
                forecast.copy(limit=28000.toBigDecimal()),forecast.copy(balance=200.toBigDecimal()),
                forecast.copy(scheduled=20000.toBigDecimal()),forecast.copy(history=List(12){50.toBigDecimal()}))) {
                val parts=LimitBreakdown(input,mode)
                assertTrue(parts.segments.all { it.signum()>=0 })
                assertEquals(input.actual.max(input.limit!!).exact(),parts.segments.sumOf { it }.exact())
                if(input.days<=2 || input.planning || !input.canShowGuide || input.exhausted)
                    assertEquals(0,parts.buffer.signum())
                if(input.canShowGuide && !input.exhausted)
                    assertEquals(input.allowance(mode),parts.advice)
            }
        }
    }

    @Test fun sparsePlanAndTwoWayCarry() {
        val first=LocalDate.of(2026,4,13)
        val empty=Forecast(Period(YearMonth.from(first)),first,15000.toBigDecimal(),
            BigDecimal.ZERO,50000.toBigDecimal(),emptyList(),emptyList())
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
        assertEquals("491.17",dayAfter(650).dailyGuide.exact())
        assertEquals("464.7",dayAfter(1100).dailyGuide.exact())
        assertEquals("489.06",dayAfter(1100).copy(today=first.plusDays(2)).dailyGuide.exact())
        assertEquals("1000",dayAfter(0).dailyGuide.exact())
        assertEquals("600",dayAfter(400).copy(history=data.history,balance=50000.toBigDecimal()).dailyGuide.exact())
        assertNull(dayAfter(400).copy(planStart=first.minusMonths(1)).carry)
    }

    @Test fun largePurchaseSpreadsOnlyTheOverrunAcrossRemainingDays() {
        val first=LocalDate.of(2026,4,1)
        val purchase=8000.toBigDecimal()
        val next=Forecast(Period(YearMonth.from(first)),first.plusDays(1),15000.toBigDecimal(),
            purchase,22000.toBigDecimal(),emptyList(),emptyList(),planStart=first,planRate=500.toBigDecimal(),
            expensesByDay=mapOf(first to purchase))
        assertEquals("241.37",next.dailyGuide.exact())
        for(mode in SpendingMode.entries) {
            assertEquals("241.37",next.allowance(mode)?.exact())
            assertEquals("Перерасход 7 500 ₽ разделён на 29 дней: 500 − 258,63 = 241,37 ₽.",
                next.carryExplanation(mode))
        }
        assertFalse(next.reserveSummary(true).any(Char::isDigit))
        for(day in 2..30) {
            val row=next.copy(today=first.withDayOfMonth(day))
            assertTrue("День $day",row.dailyGuide.signum()>0)
            assertTrue("День $day",row.dailyGuide<=requireNotNull(row.remainingLimit))
        }
        assertEquals("7000",next.copy(today=next.end).dailyGuide.exact())
        assertEquals("10",next.copy(balance=290.toBigDecimal()).dailyGuide.exact())
        assertEquals("0",next.copy(balance=BigDecimal.ZERO).dailyGuide.exact())
        assertEquals("0",next.copy(scheduled=7000.toBigDecimal()).dailyGuide.exact())
        assertNull(next.copy(spent=15000.toBigDecimal()).carry)
        val saved=next.copy(today=first.plusDays(10),spent=BigDecimal.ZERO,expensesByDay=emptyMap(),
            balance=150000.toBigDecimal())
        assertEquals("5500",saved.dailyGuide.exact())
        assertEquals("750",saved.commonAdvice()?.exact())
        for (mode in SpendingMode.entries) {
            val text=requireNotNull(saved.carryExplanation(mode))
            assertTrue(text.startsWith("На сегодня советую 750 ₽"))
            assertTrue(text.contains("5 500 ₽"))
        }
        assertFalse(saved.reserveSummary(true).any(Char::isDigit))
    }

    @Test fun carryEndsAtThePeriodBoundary() {
        val last=LocalDate.of(2026,12,31)
        val yesterday=last.minusDays(1)
        for(yearMode in listOf(false,true)) {
            val period=Period(YearMonth.from(last),yearMode=yearMode)
            val row=Forecast(period,last,15000.toBigDecimal(),650.toBigDecimal(),50000.toBigDecimal(),
                emptyList(),emptyList(),planStart=yesterday,planRate=500.toBigDecimal(),
                expensesByDay=mapOf(yesterday to 650.toBigDecimal()))
            assertEquals("350",row.dailyGuide.exact())
            assertTrue(row.carryExplanation(SpendingMode.BALANCED)!!.contains("на 1 день"))
            assertNull(row.copy(period=period.after(1),today=last.plusDays(1),spent=BigDecimal.ZERO).carry)
        }
    }

    @Test fun firstIncomeActivatesTheDailyCashCap() {
        val first=LocalDate.of(2026,4,1)
        val plan=Forecast(Period(YearMonth.from(first)),first,15000.toBigDecimal(),
            BigDecimal.ZERO,BigDecimal.ZERO,emptyList(),emptyList(),balanceKnown=false)
        assertTrue(plan.planOnly)
        assertTrue(plan.blockText(LimitBindings.caption).contains(PLAN_NOTE))
        assertEquals("500",plan.dailyGuide.exact())
        for(mode in SpendingMode.entries) assertEquals("500",plan.allowance(mode)?.exact())
        val known=plan.copy(balanceKnown=true)
        for(value in listOf("0.01","0","-100")) {
            val row=known.copy(balance=value.toBigDecimal())
            assertFalse(row.canShowGuide)
            assertEquals(value=="0.01",row.almostNoCash)
            assertEquals(0,row.dailyGuide.signum())
            for(mode in SpendingMode.entries) assertNull(row.allowance(mode))
        }
        assertEquals("500",known.copy(balance=30000.toBigDecimal()).dailyGuide.exact())
        assertEquals("10",known.copy(balance=300.toBigDecimal()).dailyGuide.exact())
        val next=plan.copy(planStart=first,planRate=plan.dailyGuide,today=first.plusDays(1),
            spent=400.toBigDecimal(),balance=(-400).toBigDecimal(),expensesByDay=mapOf(first to 400.toBigDecimal()))
        for(row in listOf(next,next.copy(simpleBudget=true),next.copy(historyReady=true),
            next.copy(limit=400.toBigDecimal()),next.copy(scheduled=15000.toBigDecimal()))) {
            assertFalse(row.planOnly)
            assertFalse(row.canShowGuide)
            assertTrue(BudgetDialogue(row).needsBalance)
            assertNull(row.carry)
            assertEquals("0",row.dailyGuide.exact())
            for(mode in SpendingMode.entries) assertNull(row.allowance(mode))
        }
        assertTrue(plan.copy(spent=400.toBigDecimal(),balance=(-400).toBigDecimal(),
            bookedAhead=400.toBigDecimal()).planOnly)
        assertFalse(BudgetDialogue(next.copy(balanceKnown=true)).needsBalance)
        assertEquals("600",next.copy(balanceKnown=true,balance=30000.toBigDecimal()).dailyGuide.exact())
        assertEquals("10",next.copy(balanceKnown=true,balance=290.toBigDecimal()).dailyGuide.exact())
    }

    @Test fun mandatoryPaymentsTakePriorityOverAllGuides() {
        val loan=Debt(Entry(4,Category(1,Kind.INCOME,"Долг","",debt=true),
            3000.toBigDecimal(),today.atStartOfDay()),"Лена",today.plusDays(1),emptyList())
        val row=data.copy(limit=15000.toBigDecimal(),spent=1000.toBigDecimal(),balance=4000.toBigDecimal(),
            debts=listOf(loan),scheduled=2000.toBigDecimal(),reservedDebtIds=setOf(4L))
        val warning=PaymentWarning(5000.toBigDecimal(),1000.toBigDecimal(),true)
        assertEquals(warning,row.paymentWarning)
        assertEquals(warning,row.copy(reservedDebtIds=emptySet()).paymentWarning)
        assertNull(row.copy(debts=listOf(loan.copy(due=today.plusMonths(1))),reservedDebtIds=emptySet()).paymentWarning)
        assertEquals(warning,row.copy(scheduled=0.toBigDecimal(),spent=3000.toBigDecimal(),
            balance=2000.toBigDecimal(),bookedAhead=2000.toBigDecimal()).paymentWarning)
        assertEquals(warning.copy(byBalance=false),row.copy(limit=5000.toBigDecimal(),balance=9000.toBigDecimal()).paymentWarning)
        assertEquals(warning.copy(byBalance=false),row.copy(limit=5000.toBigDecimal(),balanceKnown=false).paymentWarning)
        assertNull(row.copy(balance=7000.toBigDecimal(),savings=3000.toBigDecimal()).paymentWarning)
        for(blocked in listOf(row,row.copy(limit=null),row.copy(balance=5000.toBigDecimal()),row.copy(history=emptyList()),
            row.copy(spent=17000.toBigDecimal()),row.copy(planStart=today.minusDays(1),planRate=500.toBigDecimal()))) {
            assertFalse(blocked.canShowGuide)
            assertEquals(0,blocked.dailyGuide.signum())
            for(mode in SpendingMode.entries) assertNull(blocked.allowance(mode))
            assertFalse(blocked.reserveSummary(true).any { it.isDigit() })
        }
    }

    @Test fun shortfallsDistinguishMandatoryBillsFromOptionalSavings() {
        val loan=Debt(Entry(4,Category(1,Kind.INCOME,"Долг","",debt=true),
            5000.toBigDecimal(),today.atStartOfDay()),"Лена",today.plusDays(1),emptyList())
        val row=data.copy(balance=3000.toBigDecimal(),debts=listOf(loan),scheduled=300.toBigDecimal())
        val gap=2300.toBigDecimal()
        for(input in listOf(row,row.copy(reservedDebtIds=setOf(4L)),row.copy(limit=null),
            row.copy(spent=50000.toBigDecimal()),row.copy(bookedAhead=300.toBigDecimal(),scheduled=BigDecimal.ZERO,balance=2700.toBigDecimal()))) {
            assertEquals(PaymentWarning(5300.toBigDecimal(),gap,true),input.paymentWarning)
            for(mode in SpendingMode.entries) {
                assertTrue(input.cashMessage(mode,false).contains(gap.limitText()))
                assertFalse(input.cashMessage(mode,true).any { it.isDigit() })
            }
            assertTrue(BudgetDialogue(input).question(BudgetStep.LIMIT,false,false).contains(gap.limitText()))
        }
        val optional=row.copy(debts=emptyList(),savings=5000.toBigDecimal())
        assertNull(optional.paymentWarning)
        assertEquals(gap,optional.reserveGap)
        assertTrue(optional.reserveSummary(false).contains(gap.limitText()))
        assertFalse(optional.reserveSummary(true).any { it.isDigit() })
        assertEquals(BigDecimal.ZERO,optional.copy(balance=5300.toBigDecimal()).reserveGap)
    }

    @Test fun noCashOverridesSparseBudgetCarryAndExcess() {
        for(history in listOf(emptyList(),data.history)) for(balance in listOf(-500,0)) {
            for(limit in listOf(null,15000.toBigDecimal(),44000.toBigDecimal())) {
                val row=data.copy(history=history,balance=balance.toBigDecimal(),limit=limit,
                    planStart=today.minusDays(1),planRate=500.toBigDecimal())
                assertFalse(row.hasCash)
                assertEquals(0,row.dailyGuide.signum())
                assertNull(row.overrunRemaining)
                assertNull(row.carry)
                assertFalse(row.reserveSummary(false).contains("в день"))
                for(mode in SpendingMode.entries) {
                    assertNull(row.allowance(mode))
                    val text=row.cashMessage(mode,false)
                    assertEquals(balance<0,text.contains("500"))
                    assertEquals(balance<0 && mode==SpendingMode.SAVE,text.contains("−"))
                    assertFalse(row.cashMessage(mode,true).any { it.isDigit() })
                }
                if(row.exhausted) assertFalse(row.limitFeedback(false).contains("Базовая норма"))
            }
        }
        val sparse=data.copy(history=emptyList(),balance=100.toBigDecimal())
        assertEquals("10",sparse.dailyGuide.exact())
        assertEquals("10",sparse.copy(planStart=today.minusDays(1),planRate=500.toBigDecimal()).dailyGuide.exact())
    }

    @Test fun exhaustedSpendingResetsEachDayAndIsCappedAfterDebits() {
        val day=LocalDate.of(2026,4,10)
        val over=data.copy(period=Period(YearMonth.from(day)),today=day,limit=15000.toBigDecimal(),
            planStart=day.minusDays(3),planRate=700.toBigDecimal(),spent=15500.toBigDecimal())
        for(history in listOf(emptyList(),data.history)) {
            for((spent,expected) in listOf(0 to "500",100 to "400",500 to "0",800 to "0")) {
                val row=over.copy(history=history,expensesByDay=mapOf(day to spent.toBigDecimal()))
                assertEquals(expected,row.overrunRemaining?.exact())
                assertEquals("500",row.copy(today=day.plusDays(1)).overrunRemaining?.exact())
                assertNull(row.carry)
                assertEquals(expected,row.dailyGuide.exact())
                assertEquals("Лимит превышен",row.guideTitle(false))
                assertEquals("500",row.copy(today=day.plusDays(1)).dailyGuide.exact())
            }
        }
        val after=over.copy(expensesByDay=mapOf(day to 100.toBigDecimal()))
        assertEquals("400",after.copy(spent=15000.toBigDecimal()).dailyGuide.exact())
        assertEquals("20",after.copy(balance=420.toBigDecimal()).dailyGuide.exact())
        assertTrue(after.exhaustedAdvice().contains(400.toBigDecimal().chatRubles()))
        val year=after.copy(period=over.period.copy(yearMode=true),spent=182600.toBigDecimal(),
            limit=182500.toBigDecimal(),balance=300000.toBigDecimal())
        assertEquals("400",year.dailyGuide.exact())
        assertEquals("400",year.overrunRemaining?.exact())
        assertEquals("0",after.copy(expensesByDay=mapOf(day to 850.toBigDecimal())).overrunRemaining?.exact())
        assertNull(after.copy(spent=15000.toBigDecimal()).overrunRemaining)
        assertNull(after.copy(balance=(-1).toBigDecimal()).overrunRemaining)
        assertNull(after.copy(limit=1000.toBigDecimal()).overrunRemaining)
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
        assertTrue(scheduled.limitFeedback(false).contains("В лимите не хватает 1 000 ₽"))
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

    @Test fun simpleLimitAndCarryAreExplainedWithActualFigures() {
        val first=LocalDate.of(2026,4,1)
        val sparse=Forecast(Period(YearMonth.from(first)),first,null,BigDecimal.ZERO,20000.toBigDecimal(),emptyList(),emptyList())
        val chat=BudgetDialogue(sparse)
        assertTrue(chat.quick)
        assertEquals("19000",chat.proposedLimit.exact())
        chat.answer(15000.toBigDecimal())
        val result=chat.forecast()
        assertTrue(result.quickResult(false).replace('\u00a0',' ').contains("15 000 ₽ на 30 дней — это 500 ₽ в день"))
        assertFalse(result.quickResult(true).any(Char::isDigit))
        assertEquals("400",result.copy(scheduled=3000.toBigDecimal()).dailyGuide.exact())
        val day=first.plusDays(1)
        val row=sparse.copy(today=day,limit=15000.toBigDecimal(),spent=400.toBigDecimal(),
            planStart=first,planRate=500.toBigDecimal(),expensesByDay=mapOf(first to 400.toBigDecimal()))
        for(mode in SpendingMode.entries) {
            assertEquals("600",row.dailyGuide.exact())
            assertEquals("503.44",row.allowance(mode)?.exact())
            val why=requireNotNull(row.carryExplanation(mode))
            assertTrue(why.contains("500 ₽ + 100 ₽ = 600 ₽"))
            assertTrue(why.contains("14 600 ₽ ÷ 29 дней = 503.44 ₽"))
        }
        assertFalse(row.reserveSummary(true).any(Char::isDigit))
    }

    @Test fun equalOffersDependOnActualAmounts() {
        assertNull(data.commonAdvice())
        for (recent in listOf(emptyList(),listOf(500.toBigDecimal()))) {
            val sparse=data.copy(historyReady=true,history=recent)
            assertFalse(BudgetDialogue(sparse).quick)
            assertTrue(sparse.commonAdvice() != null)
        }
        for (day in 30..31) assertNotNull(data.copy(today=today.withDayOfMonth(day)).commonAdvice())
        assertNull(data.copy(balance=BigDecimal.ZERO).commonAdvice())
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
