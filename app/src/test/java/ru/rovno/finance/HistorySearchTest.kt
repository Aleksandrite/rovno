package ru.rovno.finance

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32])
class HistorySearchTest {
    private val now = LocalDateTime.of(2026, 12, 12, 18, 30)
    private val period = Period(YearMonth.from(now))

    @Test fun wordsCrossFieldsAndInitialsMatchWordStarts() {
        Ledger(RuntimeEnvironment.getApplication(), "terms.db").use { db ->
            val debt = db.categories().first { it.kind == Kind.EXPENSE && it.debt }
            val entry = Entry(0, debt, 1000.toBigDecimal(), now)
            val loan = db.saveDebtMovement(entry, "Максим Смирнов", null)
            db.saveDebtMovement(entry.copy(amount = 500.toBigDecimal()), "Максим Иванов", null)
            assertEquals(loan, db.historyPage(query=" ДОЛГ  макс с ").entries.single().id)
            assertEquals(loan, db.historyPage(query="Смир. Дол Мак").entries.single().id)
            assertTrue(db.historyPage(kind=Kind.INCOME, query="долг").entries.isEmpty())
            val shop = db.categories().first { it.name == "Продукты" }
            val id = db.saveEntry(Entry(0, shop, 3.toBigDecimal(), now, "Пятёрочка",
                "Чай, мёд и кофе", "Сбербанк"))
            assertEquals(id, db.historyPage(query="МЕД пяте прод").entries.single().id)
            assertTrue(db.historyPage(query="Сбербанк").entries.isEmpty())
            assertTrue(db.historyPage(query="ПЯТЕ Сахар").entries.isEmpty())
            assertTrue(db.historyPage(query="%").entries.isEmpty())
            assertEquals(3,db.historyPage(query="   ").entries.size)
            val saved = db.history().first()
            db.saveEntry(saved.copy(comment = "Хлеб"))
            assertTrue(db.historyPage(query="мед").entries.isEmpty())
            db.saveCategory(shop.copy(name = "Магазины"))
            assertEquals(id, db.historyPage(query="маг ХЛЕБ").entries.single().id)
        }
    }

    @Test fun searchPrecedesPagingAndDailyTotalsOnlyIncludeMatches() {
        Ledger(RuntimeEnvironment.getApplication(), "pages.db").use { db ->
            val shop = db.categories().first { it.name == "Продукты" }
            val income = db.categories().first { it.kind == Kind.INCOME }
            val item = Entry(0, shop, "1.25".toBigDecimal(), now, "Магнит", "Чай")
            db.writableDatabase.atomic {
                db.saveEntry(item.copy(time = now.minusDays(1)))
                repeat(72) { db.saveEntry(item) }
                db.saveEntry(Entry(0, income, "100.05".toBigDecimal(), now, comment = "Чай"))
                repeat(220) { db.saveEntry(item.copy(comment = "Сыр")) }
            }
            val first = db.historyPage(query = "чай")
            assertEquals(60, first.entries.size)
            assertEquals("10.05", first.days.getValue(now.toLocalDate()).balance.exact())
            val rest = db.historyPage(query = "чай", before = first.entries.last())
            assertEquals(14, rest.entries.size)
            assertEquals(74, (first.entries + rest.entries).map { it.id }.toSet().size)
            assertEquals("-1.25", rest.days.getValue(now.toLocalDate().minusDays(1)).balance.exact())
            assertEquals("-90", db.historyPage(shop.id, query = "чай").days.getValue(now.toLocalDate()).balance.exact())
            assertEquals("100.05", db.historyPage(kind=Kind.INCOME,query="чай").days.values.single().balance.exact())
        }
    }

    @Test fun rankStoresByExactTotalsAndOpenOnlyTheirTransactions() {
        Ledger(RuntimeEnvironment.getApplication(), "comparison.db").use { db ->
            val shop = db.categories().first { it.name == "Продукты" }
            val other = db.categories().first { it.name == "Покупки" }
            val income = db.categories().first { it.kind == Kind.INCOME }
            val item = Entry(0, shop, "30.123456789012345".toBigDecimal(), now, "Пятёрочка")
            val id = db.saveEntry(item)
            db.saveEntry(item.copy(subcategory="  ПЯТЕРОЧКА ", amount=10.toBigDecimal()))
            db.saveEntry(item.copy(category=other, amount=5.toBigDecimal()))
            db.saveEntry(item.copy(category=income, amount=400.toBigDecimal()))
            db.saveEntry(item.copy(subcategory="Магнит", amount=41.toBigDecimal()))
            db.saveEntry(item.copy(subcategory="", amount=12.toBigDecimal()))
            db.saveEntry(item.copy(subcategory="Магнит", amount=90.toBigDecimal(), time=now.minusMonths(1)))
            db.saveEntry(item.copy(subcategory="Магнит", amount=130.toBigDecimal(), time=now.plusYears(1)))
            val report = db.subcategoryReport(period)
            val all = report.ranked(Kind.EXPENSE)
            assertEquals(listOf("пятерочка", "магнит", ""), all.map { it.title.subKey() })
            assertEquals("45.123456789012345",all.first().amount.exact())
            assertEquals(3,all.first().count)
            assertEquals(db.report(period).selected.expense, all.sumOf { it.amount })
            val products = report.ranked(Kind.EXPENSE, shop.id)
            assertEquals("Магнит",products.first().title)
            assertEquals(2,products[1].count)
            assertEquals("400",report.ranked(Kind.INCOME).single().amount.exact())
            val selected = HistoryFilter(shop,Kind.EXPENSE,period=period,subcategory="Пятёрочка").read(db)
            assertEquals(products[1].amount, selected.days.values.single().expense)
            assertEquals(1,db.historyPage(period=period,subcategory="").entries.size)
            val year = period.copy(yearMode=true)
            assertEquals("131",db.subcategoryReport(year).ranked(Kind.EXPENSE).first().amount.exact())
            assertEquals(2,db.historyPage(period=year,subcategory="Магнит").entries.size)
            db.deleteEntry(id)
            assertEquals("Магнит",db.subcategoryReport(period).ranked(Kind.EXPENSE).first().title)
        }
    }
}
