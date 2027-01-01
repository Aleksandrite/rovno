package ru.rovno.finance

import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32])
class LedgerTest {
    @Test fun upgradeFrom17PreservesReceiptAndAllowsProductIcon() {
        val milk = Product("Молоко", 2.toBigDecimal(), 100.toBigDecimal(), "169.98".toBigDecimal())
        val entry = Entry(0, expense, milk.cost, date, "Магнит", products = listOf(milk))
        val id = ledger.saveEntry(entry)
        // Recreate the product table as shipped in 2.2.29, without product_icon.
        ledger.writableDatabase.apply {
            execSQL("ALTER TABLE product RENAME TO product_new")
            execSQL("""CREATE TABLE product (
                id INTEGER PRIMARY KEY, movement_id INTEGER NOT NULL REFERENCES movement(id) ON DELETE CASCADE,
                title TEXT NOT NULL, quantity TEXT NOT NULL, price TEXT NOT NULL, receipt_cost TEXT)""")
            execSQL("INSERT INTO product SELECT id,movement_id,title,quantity,price,receipt_cost FROM product_new")
            execSQL("DROP TABLE product_new")
            execSQL("CREATE INDEX by_movement ON product(movement_id)")
            version = 17
        }
        ledger.close()
        ledger = Ledger(org.robolectric.RuntimeEnvironment.getApplication(), "test.db")
        assertEquals(19, ledger.readableDatabase.version)
        assertEquals(milk, ledger.products(id).single())
        val marked = milk.copy(iconId = "fin:milk")
        ledger.saveEntry(entry.copy(id = id, products = listOf(marked)))
        assertEquals(marked, ledger.products(id).single())
    }

    @Test fun pricesUseReceiptTotalsAndKeepAliasesReversible() {
        val db = ledger.writableDatabase
        db.execSQL("DROP TABLE item_alias")
        db.execSQL("DROP TABLE item")
        ledger.writableDatabase.execSQL("DROP TABLE deposit")
        ledger.writableDatabase.execSQL("DROP TABLE goal")
        db.version = 7
        val title = "Молоко 3,2% 900 мл"
        val alias = "МОЛОКО 3.2% 0,9Л"
        val milk = Product(title, 2.toBigDecimal(), 100.toBigDecimal(), "169.98".toBigDecimal())
        val entry = Entry(0, expense, milk.cost, date, "Магнит", products = listOf(milk))
        val id = ledger.saveEntry(entry)
        ledger.close()
        ledger = Ledger(org.robolectric.RuntimeEnvironment.getApplication(), "test.db")
        assertEquals(19, ledger.readableDatabase.version)
        assertEquals(title.priceKey(), alias.priceKey())
        assertNotEquals(title.priceKey(), "Молоко 2,5% 900 мл".priceKey())
        assertEquals("кг", "Сыр 250 г".packageSize()!!.unit)
        val point = ledger.priceItems().single().points.single()
        assertEquals("84.99", point.price.toPlainString())
        assertEquals("94.43", point.standard!!.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString())
        assertFalse(point.stale(date.toLocalDate().plusDays(60)))
        assertTrue(point.stale(date.toLocalDate().plusDays(61)))
        val other = Product(alias, 1.toBigDecimal(), 80.toBigDecimal())
        ledger.saveEntry(entry.copy(time=date.minusDays(1), amount=other.cost, products=listOf(other)))
        val separate = ledger.priceItems()
        assertEquals(2, separate.size)
        ledger.regroup(separate, listOf(title, alias))
        val group = ledger.priceItems().single()
        assertEquals("80", ledger.previousPrice(title, id, date)?.toPlainString())
        assertNull(ledger.previousPrice(title, id, date.minusDays(2)))
        assertEquals("6.2", group.trendShop()!!.change()!!.toPlainString())
        ledger.saveEntry(entry.copy(id=id, subcategory="Лента"))
        assertNull(ledger.priceItems().single().trendShop())
        ledger.regroup(listOf(group), listOf(title))
        assertEquals(2, ledger.priceItems().size)
        ledger.deleteEntry(id)
        assertEquals(alias, ledger.priceItems().single().title)
    }
    private lateinit var ledger: Ledger
    private val period = Period(YearMonth.of(2026, 12))
    private val date = LocalDateTime.of(2026, 12, 31, 23, 59)
    private lateinit var expense: Category
    private lateinit var income: Category

    @Before fun init() {
        ledger = Ledger(org.robolectric.RuntimeEnvironment.getApplication(), "test.db")
        val categories = ledger.report(period).categories
        expense = categories.first { it.shopping }
        income = categories.first { it.kind == Kind.INCOME }
    }

    @After fun close() { ledger.close() }

    @Test fun exactTotalsAndProductsAcrossYears() {
        val product = Product("Сыр", "0.1245".toBigDecimal(), "10.00000000000001".toBigDecimal())
        val entry = Entry(0, expense, product.cost, date, products = listOf(product))
        val id = ledger.saveEntry(entry)
        ledger.saveEntry(Entry(0, income, "1000.000000000000000001".toBigDecimal(), date))
        assertEquals("998.754999999999998756", ledger.report(period).selected.balance.exact())
        assertEquals(listOf(product), ledger.products(id))
        ledger.saveEntry(entry.copy(id = id, time = date.plusMinutes(1)))
        assertEquals("0", ledger.report(period.copy(yearMode = true)).selected.expense.exact())
        assertEquals(product.cost, ledger.report(period.shift(1)).months[0].expense)
        ledger.deleteEntry(id)
        assertTrue(ledger.products(id).isEmpty())
        assertEquals("0", ledger.report(period).closing.expense.exact())
    }

    @Test fun categoryDeletionOptionsAndPagination() {
        repeat(75) { ledger.saveEntry(Entry(0, expense, "7.6000".toBigDecimal(), date)) }
        ledger.saveEntry(Entry(0, income, "0.01".toBigDecimal(), date))
        val first = ledger.history(expense.id)
        assertEquals(60, first.size)
        val rest = ledger.history(expense.id, before = first.last())
        assertEquals(15, rest.size)
        assertEquals(75, (first + rest).map { it.id }.distinct().size)
        ledger.deleteCategory(expense.id, false)
        assertTrue(ledger.history(kind = Kind.EXPENSE).first().category.archived)
        assertEquals("570", ledger.report(period).selected.expense.exact())
        ledger.deleteCategory(expense.id, true)
        assertEquals(1, ledger.history().size)
        assertEquals("0.01", ledger.report(period).closing.balance.exact())
    }

    @Test fun preferencesAndCardSnapshot() {
        assertTrue(ledger.preferences().requireWord)
        ledger.setRequireWord(false)
        val id = ledger.saveCard(Card(0, "Банк", "0123"), true)
        val label = ledger.preferences().defaultCard!!.label
        ledger.saveEntry(Entry(0, income, 10.toBigDecimal(), date, card = label))
        ledger.deleteCard(id)
        assertEquals("Банк  •• 0123", ledger.history().single().card)
        assertNull(ledger.preferences().defaultCard)
        assertFalse(ledger.preferences().requireWord)
    }
    @Test fun changingASpentAmountOnlyAffectsLaterBalances() {
        val nov = period.shift(-1)
        val oct = period.shift(-2)
        ledger.saveEntry(Entry(0, income, 100.toBigDecimal(), date.minusMonths(2)))
        ledger.saveEntry(Entry(0, expense, 100.toBigDecimal(), date.minusMonths(2)))
        ledger.saveEntry(Entry(0, income, 500.toBigDecimal(), date.minusMonths(1)))
        ledger.saveEntry(Entry(0, expense, 250.toBigDecimal(), date))
        ledger.saveEntry(Entry(0, income, 100.toBigDecimal(), date.plusDays(1)))
        assertEquals("500", ledger.report(nov).closing.balance.exact())
        val retro = Entry(0, expense, "12.12345".toBigDecimal(), date.minusMonths(1))
        val id = ledger.saveEntry(retro)
        assertEquals("487.87655", ledger.report(nov).closing.balance.exact())
        assertEquals("237.87655", ledger.report(period).closing.balance.exact())
        assertEquals("-250", ledger.report(period).selected.balance.exact())
        assertEquals("237.87655", ledger.report(period.copy(yearMode = true)).closing.balance.exact())
        assertEquals("337.87655", ledger.report(period.shift(1)).closing.balance.exact())
        assertEquals("0", ledger.report(oct).closing.balance.exact())
        assertTrue(oct.month in ledger.activeMonths())
        ledger.saveEntry(retro.copy(id = id, time = date))
        assertEquals("500", ledger.report(nov).closing.balance.exact())
        ledger.deleteEntry(id)
        assertEquals("250", ledger.report(period).closing.balance.exact())
    }

    @Test fun migrateMonthlyPlansToIndependentYears() {
        ledger.saveCategory(expense, period.month, 1000.toBigDecimal())
        ledger.writableDatabase.execSQL("DROP TABLE annual_plan")
        ledger.writableDatabase.execSQL("DROP TABLE deposit")
        ledger.writableDatabase.execSQL("DROP TABLE goal")
        ledger.writableDatabase.version = 8
        ledger.close()
        ledger = Ledger(org.robolectric.RuntimeEnvironment.getApplication(), "test.db")
        assertEquals(1000.toBigDecimal(), ledger.report(period).plans[expense.id])
        assertTrue(ledger.report(period.copy(yearMode = true)).plans.isEmpty())
        assertEquals(19, ledger.readableDatabase.version)
    }

    @Test fun planStartsAtSelectionAndCanBeCleared() {
        val nov = period.shift(-1)
        val a = "200.004".toBigDecimal()
        val b = "500.123".toBigDecimal()
        ledger.saveCategory(expense, nov.month, a)
        ledger.saveCategory(expense, period.month, b)
        assertEquals(a, ledger.report(nov).plans[expense.id])
        assertEquals(b, ledger.report(period.shift(1)).plans[expense.id])
        val year = period.copy(yearMode = true)
        assertNull(ledger.report(year).plans[expense.id])
        ledger.saveCategory(expense, period.month, a + b, annual = true)
        assertEquals(a + b, ledger.report(year).plans[expense.id])
        assertEquals(b, ledger.report(period).plans[expense.id])
        assertNull(ledger.report(year.shift(1)).plans[expense.id])
        ledger.saveCategory(expense, period.month, java.math.BigDecimal.ZERO, annual = true)
        assertNull(ledger.report(year).plans[expense.id])
        ledger.saveCategory(expense, period.shift(1).month, java.math.BigDecimal.ZERO)
        assertEquals("0", ledger.report(period.shift(2)).plans.getValue(expense.id).exact())
        assertEquals(b, ledger.report(period).plans[expense.id])
        assertTrue(ledger.activeMonths().isEmpty())
    }

    @Test fun daySummaryDoesNotDependOnPageBoundary() {
        ledger.saveEntry(Entry(0, income, "8.1234".toBigDecimal(), date))
        repeat(72) { ledger.saveEntry(Entry(0, expense, "0.12".toBigDecimal(), date)) }
        ledger.saveEntry(Entry(0, income, 13.toBigDecimal(), date.minusDays(1)))
        val first = ledger.historyPage()
        assertEquals(60, first.entries.size)
        assertEquals("-0.5166", first.days.getValue(date.toLocalDate()).balance.exact())
        assertEquals("-8.64", ledger.historyPage(expense.id).days.values.single().balance.exact())
        val tail = ledger.historyPage(before = first.entries.last())
        assertEquals("13", tail.days.getValue(date.toLocalDate().minusDays(1)).balance.exact())
    }

    private fun previousLocationSchema() {
        val db = ledger.writableDatabase
        db.execSQL("DROP TABLE expense_location")
        db.execSQL("ALTER TABLE preferences RENAME TO new_prefs")
        db.execSQL("CREATE TABLE preferences AS SELECT default_id,require_word,store_icons FROM new_prefs")
        db.execSQL("DROP TABLE new_prefs")
    }

    @Test fun v5UpdateDoesNotAssignCoordinatesToOldPurchases() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val item = Product("Хлеб", 1.toBigDecimal(), "45.33".toBigDecimal())
        val id = ledger.saveEntry(Entry(0, expense, item.cost, date, products = listOf(item)))
        ledger.setStoreIcons(false)
        previousLocationSchema()
        ledger.writableDatabase.execSQL("DROP TABLE deposit")
        ledger.writableDatabase.execSQL("DROP TABLE goal")
        ledger.writableDatabase.version = 5
        ledger.close()
        ledger = Ledger(ctx, "test.db")
        assertEquals(19, ledger.readableDatabase.version)
        assertTrue(ledger.preferences().expenseLocations)
        assertFalse(ledger.preferences().storeIcons)
        assertNull(ledger.history().single().geotag)
        assertEquals(listOf(item), ledger.products(id))
        assertEquals(item.cost, ledger.report(period).selected.expense)
        assertTrue(ledger.expensePoints(period).isEmpty())
    }

    @Test fun geotagsSurviveRestartButNeverEnterCsvAndFollowTheExpense() {
        val tag = Geotag(51.533341, 46.03429, 11.5f, 1798433600000L)
        val entry = Entry(0, expense, "0.123456".toBigDecimal(), date, geotag = tag)
        val id = ledger.saveEntry(entry)
        ledger.saveEntry(entry.copy(geotag = null))
        ledger.setExpenseLocations(false)
        ledger.close()
        ledger = Ledger(org.robolectric.RuntimeEnvironment.getApplication(), "test.db")
        assertFalse(ledger.preferences().expenseLocations)
        val saved = ledger.history().single { it.id == id }
        assertEquals(tag, saved.geotag)
        val output = java.io.StringWriter()
        ledger.exportCsv(output)
        assertFalse(output.toString().contains("51.533341"))
        assertFalse(output.toString().contains("46.03429"))
        assertEquals(2, ledger.previewImport(readCsv(output.toString().reader())).skipped)
        assertEquals(entry.amount, ledger.expensePoints(period).single().amount)
        val updated = saved.copy(amount = "77.345".toBigDecimal(), time = date.minusMonths(1))
        ledger.saveEntry(updated)
        assertTrue(ledger.expensePoints(period).isEmpty())
        val point = ledger.expensePoints(period.copy(yearMode = true)).single()
        assertEquals(ExpensePoint(id, expense.id, updated.time, updated.amount, tag), point)
        ledger.deleteEntry(id)
        assertTrue(ledger.expensePoints(period.copy(yearMode = true)).isEmpty())
        assertTrue(ledger.readableDatabase.rawQuery("SELECT * FROM expense_location", null).use { !it.moveToFirst() })
    }

    @Test fun rejectInvalidLocationsAndIncome() {
        assertThrows(IllegalArgumentException::class.java) { Geotag(Double.NaN, 0.0, 10f, 1) }
        assertThrows(IllegalArgumentException::class.java) { Geotag(55.0, 181.0, 10f, 1) }
        assertThrows(IllegalArgumentException::class.java) { Geotag(55.0, 25.0, -1f, 1) }
        val point = Geotag(55.0, 25.0, 10f, 1)
        assertThrows(IllegalArgumentException::class.java) {
            ledger.saveEntry(Entry(0, income, 10.toBigDecimal(), date, geotag = point))
        }
        assertTrue(ledger.history().isEmpty())
    }

    private fun previousProductSchema() {
        ledger.writableDatabase.execSQL("ALTER TABLE product RENAME TO new_product")
        ledger.writableDatabase.execSQL("""CREATE TABLE product (
            id INTEGER PRIMARY KEY, movement_id INTEGER NOT NULL REFERENCES movement(id) ON DELETE CASCADE,
            title TEXT NOT NULL, quantity TEXT NOT NULL, price TEXT NOT NULL)""")
        ledger.writableDatabase.execSQL("INSERT INTO product SELECT id, movement_id, title, quantity, price FROM new_product")
        ledger.writableDatabase.execSQL("DROP TABLE new_product")
        ledger.writableDatabase.execSQL("CREATE INDEX by_movement ON product(movement_id)")
    }

    @Test fun previousVersionKeepsProductsAndDiscountsRoundTripInCsv() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val market = ledger.categories().single { it.name == "Маркетплейсы" }
        val product = Product("Книга", 1.toBigDecimal(), 250.toBigDecimal())
        val entry = Entry(0, market, product.cost, date, "Ozon", products = listOf(product))
        val id = ledger.saveEntry(entry)
        previousLocationSchema()
        previousProductSchema()
        ledger.writableDatabase.execSQL("DROP TABLE deposit")
        ledger.writableDatabase.execSQL("DROP TABLE goal")
        ledger.writableDatabase.version = 3
        ledger.close()
        ledger = Ledger(ctx, "test.db")
        assertEquals(19, ledger.readableDatabase.version)
        assertEquals(1, ledger.categories().count { it.name.isMarketName() })
        assertEquals(listOf(product), ledger.products(id))
        val line = product.copy(receiptCost = "217.409".toBigDecimal())
        ledger.saveEntry(entry.copy(id = id, amount = line.cost, products = listOf(line)))
        assertEquals(listOf(line), ledger.products(id))
        val output = java.io.StringWriter()
        ledger.exportCsv(output)
        val saved = readCsv(output.toString().reader()).single()
        assertEquals(line, saved.products.single())
        assertEquals(line.cost, saved.amount)
    }

    @Test fun migrationKeepsHistoryCardsAndSettings() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val keep = Entry(0, expense, "0.123456".toBigDecimal(), date)
        ledger.saveEntry(keep)
        val cardId = ledger.saveCard(Card(0, "Банк", "0123"), true)
        ledger.setRequireWord(false)
        // Recreate the schema used by the first release.
        ledger.writableDatabase.execSQL("DROP TABLE category_plan")
        ledger.writableDatabase.execSQL("DROP TABLE expense_location")
        ledger.writableDatabase.execSQL("DROP TABLE preset")
        ledger.writableDatabase.execSQL("ALTER TABLE preferences RENAME TO new_prefs")
        ledger.writableDatabase.execSQL("CREATE TABLE preferences AS SELECT default_id,require_word FROM new_prefs")
        ledger.writableDatabase.execSQL("DROP TABLE new_prefs")
        previousProductSchema()
        ledger.writableDatabase.execSQL("DELETE FROM category WHERE title='Маркетплейсы'")
        ledger.writableDatabase.execSQL("DROP TABLE deposit")
        ledger.writableDatabase.execSQL("DROP TABLE goal")
        ledger.writableDatabase.version = 1
        ledger.close()
        ledger = Ledger(ctx, "test.db")
        assertEquals(keep.amount, ledger.history().single().amount)
        assertEquals(cardId, ledger.preferences().defaultId)
        assertFalse(ledger.preferences().requireWord)
        assertEquals("0.123456", ledger.report(period).closing.expense.exact())
        assertEquals(19, ledger.readableDatabase.version)
        assertTrue(ledger.categories().any { it.name.isMarketName() })
        assertTrue(ledger.preferences().storeIcons)
        assertEquals(listOf("40","50","55"),ledger.presets(ledger.categories().first { it.name=="Транспорт" }.id).map { it.exact() })
    }

    @Test fun v2MigrationAndIndependentPresets() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val plan = "3000.003".toBigDecimal()
        ledger.saveCategory(expense, period.month, plan)
        val imported = ledger.saveCategory(Category(0, Kind.EXPENSE, "Проезд", "🚌"))
        ledger.writableDatabase.execSQL("DROP TABLE expense_location")
        ledger.writableDatabase.execSQL("DROP TABLE preset")
        ledger.writableDatabase.execSQL("ALTER TABLE preferences RENAME TO new_prefs")
        ledger.writableDatabase.execSQL("CREATE TABLE preferences AS SELECT default_id,require_word FROM new_prefs")
        ledger.writableDatabase.execSQL("DROP TABLE new_prefs")
        previousProductSchema()
        ledger.writableDatabase.execSQL("DROP TABLE deposit")
        ledger.writableDatabase.execSQL("DROP TABLE goal")
        ledger.writableDatabase.version = 2
        ledger.close()
        ledger = Ledger(ctx, "test.db")
        assertEquals(plan, ledger.report(period).monthlyPlans[expense.id])
        assertEquals(listOf("40","50","55"), ledger.presets(imported).map { it.exact() })
        ledger.removePreset(imported, "50.0".toBigDecimal())
        val custom = "1234.000000000000005".toBigDecimal()
        ledger.addPreset(income.id, custom)
        ledger.addPreset(income.id, (custom.exact()+"00").toBigDecimal())
        ledger.setStoreIcons(false)
        ledger.close()
        ledger = Ledger(ctx, "test.db")
        assertFalse(ledger.preferences().storeIcons)
        assertEquals(listOf("40","55"), ledger.presets(imported).map { it.exact() })
        assertEquals(listOf(custom), ledger.presets(income.id))
        assertTrue(ledger.presets(expense.id).isEmpty())
        ledger.deleteCategory(imported, true)
        assertTrue(ledger.presets(imported).isEmpty())
    }
}
