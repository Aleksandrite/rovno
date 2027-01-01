package ru.rovno.finance

import java.io.StringWriter
import java.time.LocalDateTime
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[32])
class FundedPurchaseTest {
    private val now=LocalDateTime.of(2026,4,12,10,5)
    private val period=Period(YearMonth.from(now))
    private fun db(name:String="fund.db")=Ledger(RuntimeEnvironment.getApplication(),name)
    private fun Ledger.purchase(price:String="90",received:String="100"):Entry {
        val category=categories().first { it.name=="Продукты" }
        val product=Product("Молоко 2,5% 1 л",1.toBigDecimal(),price.toBigDecimal())
        return Entry(0,category,product.cost,now,"Лента",products=listOf(product),received=received.toBigDecimal())
    }

    @Test fun noPersonalExpenseOrForecastButPricesAndProductsRemain() {
        db().use { ledger ->
            val bill=ledger.purchase(received="90")
            val salary=ledger.categories().first { it.name=="Зарплата" }
            ledger.saveEntry(Entry(0,salary,30000.toBigDecimal(),now.minusDays(1)))
            fun forecast()=ledger.forecast(period,ledger.report(period),15000.toBigDecimal(),now.toLocalDate())!!
            val before=forecast()
            repeat(7) { ledger.saveEntry(bill) }
            val after=forecast()
            assertFalse(after.historyReady)
            assertEquals(before.dailyGuide,after.dailyGuide)
            assertEquals(before.expensesByDay,after.expensesByDay)
            assertEquals("30000",after.balance.exact())
            assertEquals("0",ledger.report(period).selected.expense.exact())
            assertEquals("0",ledger.historyPage().days.getValue(now.toLocalDate()).expense.exact())
            assertEquals(7,ledger.historyPage(query="за чужой счёт").entries.size)
            assertTrue(ledger.subcategoryReport(period).ranked(Kind.EXPENSE).isEmpty())
            assertEquals(7,ledger.priceItems().single().points.size)
            val item=ledger.shoppingInsight(now.toLocalDate()).followUps.single()
            assertTrue(item.answer.contains("Лента (за чужой счёт)"))
            assertTrue(item.followUps.isEmpty())
            assertTrue(ledger.repeatSources(today=now.toLocalDate()).none { it.received!=null })
        }
    }

    @Test fun changeIsLinkedAndCanBeReversed() {
        db().use { ledger ->
            val entry=ledger.purchase()
            val id=ledger.saveEntry(entry.copy(received=null))
            fun checkTotals(cost:String,income:String) {
                val totals=ledger.report(period).selected
                assertEquals(cost,totals.expense.exact())
                assertEquals(income,totals.income.exact())
                assertEquals(totals,ledger.historyPage().days.getValue(now.toLocalDate()))
            }
            checkTotals("90","0")
            repeat(2) { ledger.saveEntry(entry.copy(id=id)) }
            checkTotals("0","10")
            val change=ledger.history(kind=Kind.INCOME).single()
            assertEquals(id,change.purchaseId)
            assertEquals(CHANGE_TITLE,change.subcategory)
            assertTrue(runCatching { ledger.deleteEntry(change.id) }.isFailure)
            assertTrue(runCatching { ledger.saveEntry(entry.copy(id=id,received=80.toBigDecimal())) }.isFailure)
            checkTotals("0","10")
            val revised=ledger.purchase("145.99","146").copy(id=id)
            ledger.saveEntry(revised)
            checkTotals("0","0.01")
            val forecast=ledger.forecast(period,ledger.report(period),15000.toBigDecimal(),now.toLocalDate())!!
            assertTrue(forecast.balanceKnown)
            assertEquals("0.01",forecast.balance.exact())
            ledger.saveEntry(revised.copy(received=null))
            checkTotals("145.99","0")
            ledger.saveEntry(revised.copy(time=now.plusMonths(1)))
            assertEquals("0",ledger.report(period).selected.balance.exact())
            assertEquals("0.01",ledger.report(period.after(1)).selected.balance.exact())
            ledger.deleteEntry(id)
            assertTrue(ledger.history().isEmpty())
            assertTrue(ledger.priceItems().isEmpty())
            assertEquals("0",ledger.report(period.after(1)).closing.balance.exact())
        }
    }

    @Test fun copiesAndCsvDoNotDuplicateChange() {
        db().use { ledger ->
            val id=ledger.saveEntry(ledger.purchase("145.99","146"))
            val key=ByteArray(32)
            val copy=ledger.makeCopy(key,0)
            val writer=StringWriter()
            assertEquals(1,ledger.exportCsv(writer))
            val rows=readCsv(writer.toString().reader())
            db("restore.db").use { other ->
                assertEquals("0.01",other.previewImport(rows).totals.balance.exact())
                other.importCsv(rows)
                assertEquals(2,other.history().size)
                assertEquals(1,other.importCsv(rows).skipped)
                assertEquals("0.01",other.report(period).closing.balance.exact())
                assertEquals("146",other.history(kind=Kind.EXPENSE).single().received?.exact())
                readCopy(copy,key,other)
                assertEquals(ledger.products(id),other.products(id))
                assertEquals(id,other.history(kind=Kind.INCOME).single().purchaseId)
                assertEquals(1,other.importCsv(rows).skipped)
                other.deleteCategory(ledger.purchase().category.id,true)
                assertEquals("0",other.report(period).closing.balance.exact())
                assertTrue(other.history().isEmpty())
            }
        }
    }

    @Test fun upgrade18AndRestoreOldSnapshot() {
        val key=ByteArray(32)
        val snapshot=db().use { ledger ->
            ledger.saveEntry(ledger.purchase().copy(received=null))
            ledger.writableDatabase.version=18
            ledger.makeCopy(key,0).also {
                ledger.writableDatabase.execSQL("DROP VIEW accounted_movement")
                ledger.writableDatabase.execSQL("DROP TABLE purchase_funding")
            }
        }
        db().use { ledger ->
            assertEquals(19,ledger.readableDatabase.version)
            assertNull(ledger.history().single().received)
            ledger.saveEntry(ledger.purchase())
            readCopy(snapshot,key,ledger)
            assertNull(ledger.history().single().received)
            assertEquals("90",ledger.report(period).selected.expense.exact())
        }
    }
}
