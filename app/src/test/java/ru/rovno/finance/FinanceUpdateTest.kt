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
@Config(sdk=[32])
class FinanceUpdateTest {
    private val now = LocalDateTime.of(2026,1,16,11,45)
    private val period = Period(YearMonth.from(now))

    @Test fun salaryAndShoppingScenariosAreReadOnly() {
        Ledger(RuntimeEnvironment.getApplication(),"insights.db").use { db ->
            val cats=db.categories()
            val salary=cats.single { it.name=="Зарплата" }
            val food=cats.single { it.name=="Продукты" }
            val forecast=Forecast(period,now.toLocalDate(),15000.toBigDecimal(),0.toBigDecimal(),
                50000.toBigDecimal(),emptyList(),emptyList())
            fun row(month:Long, category:Category, amount:Int, sub:String) =
                db.saveEntry(Entry(0,category,amount.toBigDecimal(),now.minusMonths(month),sub))
            for (m in 1L..3L) {
                row(m,salary,30000,"Оклад")
                row(m,salary,10000,"Аванс")
                row(m,salary,5000,"Премия")
                row(m,food,25000,"")
            }
            row(-1,salary,80000,"Оклад")
            db.addGoal("Ноутбук","90001")
            val before=db.report(period).closing
            fun clean(text:String)=text.replace('\u00a0',' ')
            val analysis=db.salaryInsight(forecast)
            assertTrue(clean(analysis.answer).contains("40 000 ₽"))
            assertTrue(clean(analysis.answer).contains("15 000 ₽"))
            val goal=analysis.followUps.single()
            assertTrue(goal.answer.contains("7 мес."))
            assertTrue(clean(goal.followUps.first().answer).contains("15 000.17 ₽"))
            assertEquals(before,db.report(period).closing)
            fun item(day:Long,name:String,cost:Int,shop:String,qty:Int=1) {
                val p=Product(name,qty.toBigDecimal(),cost.toBigDecimal())
                db.saveEntry(Entry(0,food,p.cost,now.minusDays(day),shop,products=listOf(p)))
            }
            item(3,"Молоко Б 2,5% 900 мл",72,"Лента")
            item(2,"Молоко А 2,5% 1 л",100,"Магнит")
            item(1,"Молоко В 3,2% 1 л",60,"Дикси")
            item(0,"Молоко А 2,5% 1 л",105,"Магнит",2)
            item(0,UNKNOWN_PRODUCT,900,"Магнит")
            item(65,"Молоко Г 2,5% 1 л",55,"Старый")
            val shop=db.shoppingInsight(now.toLocalDate())
            val milk=shop.followUps.first()
            assertEquals(3,shop.followUps.size)
            assertTrue(milk.answer.contains("количество 3"))
            assertTrue(clean(milk.answer).contains("80 ₽ за л"))
            assertTrue(milk.answer.contains("Лента"))
            assertFalse(milk.answer.contains("Дикси"))
            assertTrue(clean(milk.followUps.last().answer).contains("155 ₽"))
        }
    }

    @Test fun specificFoods() {
        for ((name, kind) in mapOf("Салат Цезарь" to ProductKind.SALAD, "Бананы" to ProductKind.BANANA, "Пицца" to ProductKind.PIZZA,
            "Пирожное «Картошка»" to ProductKind.CAKE, "Пироженное картошка" to ProductKind.CAKE,
            "Картошка пирожное 80 г" to ProductKind.CAKE, "Картошка" to ProductKind.POTATO,
            "Картошка фри" to ProductKind.FRIES, "Шампанское" to ProductKind.CHAMPAGNE, "Вино" to ProductKind.WINE, "Виски" to ProductKind.WHISKY,
            "Соки" to ProductKind.JUICE, "Сок яблочный" to ProductKind.JUICE, "Виноград" to ProductKind.GRAPE, "Огурцы" to ProductKind.CUCUMBER,
            "Картофель" to ProductKind.POTATO, "Чеснок" to ProductKind.GARLIC, "Салат с курицей" to ProductKind.SALAD)) {
            assertEquals(name, kind, ProductKind.identify(name))
        }
    }

    @Test fun adultProductsHaveTheirOwnIcon() {
        for (name in listOf("Презервативы", "Презерватив 3 шт", "Секс игрушки", "Секс-игрушка",
                "Сексигрушка", "Интимная игрушка", "Вибратор", "Игрушки для взрослых")) {
            val expected=if(name.startsWith("Презерватив")) R.drawable.fin_condom else R.drawable.fin_sex
            assertEquals(expected, ProductKind.identify(name).icon)
            assertEquals(ProductType.OTHER, ProductKind.identify(name).type)
        }
        assertEquals(R.drawable.fin_bear, ProductKind.identify("Мягкая игрушка").icon)
        assertEquals(ProductKind.HEALTH, ProductKind.identify("Витамины"))
    }

    @Test fun yogurtAndCurdSnacksUseMilkWithoutChangingFilters() {
        for (name in listOf("Творожок Простоквашино", "Творожки", "Йогурт", "Йогурты", "Данон йогурт клубника")) {
            assertEquals(R.drawable.fin_milk, ProductKind.identify(name).icon)
            assertEquals(ProductType.FOOD, ProductKind.identify(name).type)
        }
        assertEquals(R.drawable.fin_milk, ProductKind.identify("Питьевой йогурт").icon)
        assertEquals(ProductType.DRINK, ProductKind.identify("Йогурт питьевой").type)
        assertEquals(R.drawable.fin_cheese, ProductKind.identify("Творожный сыр").icon)
    }

    @Test fun productVectorsDistinguishBeerAndChocolate() {
        for (name in listOf("Пиво", "ПИВО безалкогольное", "Светлое пиво 0,5 л")) {
            assertEquals(R.drawable.fin_beer, ProductKind.identify(name).icon)
            assertEquals(ProductType.DRINK, ProductKind.identify(name).type)
        }
        for (name in listOf("Шоколад", "Шоколад Россия молочный 75г", "Шоколадка", "Шоколадный батончик")) {
            assertEquals(R.drawable.fin_chocolate, ProductKind.identify(name).icon)
            assertEquals(ProductType.FOOD, ProductKind.identify(name).type)
        }
        assertEquals(R.drawable.fin_cake, ProductKind.identify("Торт шоколадный").icon)
        assertEquals(R.drawable.fin_juice, ProductKind.identify("Газировка").icon)
    }

    @Test fun partialPaymentsAndEditsAreAtomic() {
        val ctx=RuntimeEnvironment.getApplication()
        Ledger(ctx,"debts.db").use { db ->
            val expense=db.categories().first { it.debt && it.kind == Kind.EXPENSE }
            val income=db.categories().first { it.debt && it.kind == Kind.INCOME }
            val amount="510.012345678901234".toBigDecimal()
            val due=now.toLocalDate().plusDays(7)
            val loan=db.saveDebtMovement(Entry(0,expense,amount,now),"Анна",due)
            val first=Entry(0,income,"100.012345678901234".toBigDecimal(),now.plusDays(2))
            val payment=db.saveDebtMovement(first,"",null,loan)
            var debt=db.debts(loan).single()
            assertEquals("410",debt.remaining.exact())
            assertEquals("-410",db.report(period).closing.balance.exact())
            assertTrue(db.history().all { it.debtId == loan })
            assertEquals(due,debt.due)
            assertThrows(UserError::class.java) { db.deleteEntry(loan) }
            assertThrows(UserError::class.java) { db.deleteCategory(expense.id,true) }
            val last=db.saveDebtMovement(first.copy(amount=411.toBigDecimal()),"",null,loan)
            val repaid=db.debts(loan).single()
            assertTrue(repaid.closed)
            assertEquals("0",repaid.remaining.exact())
            assertEquals("1",repaid.overpaid.exact())
            assertEquals("1",db.report(period).closing.balance.exact())
            db.deleteEntry(last)
            assertThrows(UserError::class.java) { db.saveDebtMovement(first.copy(time=now.minusDays(1)),"",null,loan) }
            db.saveDebtMovement(debt.first.copy(amount=10.toBigDecimal()),"Анна",null)
            assertTrue(db.debts(loan).single().closed)
            assertEquals(2,db.history().size)
            db.saveDebtMovement(debt.first,"Анна К.",null)
            assertEquals("Возврат · Анна К.",db.history().first().subcategory)
            db.saveDebtMovement(first.copy(id=payment,amount=amount),"",null,loan)
            assertTrue(db.debts().single().closed)
            assertEquals(0,db.report(period).closing.balance.signum())
            db.deleteEntry(payment)
            debt=db.debts().single()
            assertFalse(debt.closed)
            assertEquals(amount,debt.remaining)
            db.deleteEntry(loan)
            assertTrue(db.debts().isEmpty())
            assertTrue(db.history().isEmpty())
        }
    }

    @Test fun overpaidBorrowingDoesNotOffsetAnotherDebt() {
        Ledger(RuntimeEnvironment.getApplication(),"extra.db").use { db ->
            val expense=db.categories().first { it.debt && it.kind==Kind.EXPENSE }
            val income=db.categories().first { it.debt && it.kind==Kind.INCOME }
            val day=now.toLocalDate()
            val loan=db.saveDebtMovement(Entry(0,income,1000.toBigDecimal(),now),"Анна",day)
            db.saveDebtMovement(Entry(0,income,400.toBigDecimal(),now),"Анна",day)
            val row=Entry(0,expense,1200.toBigDecimal(),now)
            val payment=db.saveDebtMovement(row,"",null,loan)
            val closed=db.debts(loan).single()
            assertTrue(closed.closed)
            assertEquals("200",closed.overpaid.exact())
            assertEquals("1200",listOf(closed).groupDebts().single().paid.exact())
            assertEquals("200",db.report(period).closing.balance.exact())
            assertEquals("400",db.forecast(period,db.report(period),15000.toBigDecimal(),day)!!.unreservedDue.exact())
            db.saveDebtMovement(row.copy(id=payment,amount=800.toBigDecimal()),"",null,loan)
            assertEquals("200",db.debts(loan).single().remaining.exact())
        }
    }

    @Test fun spendingHistoryThreshold() {
        Ledger(RuntimeEnvironment.getApplication(),"sparse.db").use { db ->
            val c=db.categories().first { !it.debt && it.kind==Kind.EXPENSE }
            fun quick()=BudgetDialogue(db.forecast(period,db.report(period),null,now.toLocalDate())!!).quick
            val row=Entry(0,c,10.toBigDecimal(),now)
            repeat(6) { db.saveEntry(row) }
            assertTrue(quick())
            val earlier=db.saveEntry(row.copy(time=now.minusMonths(1)))
            assertFalse(quick())
            db.deleteEntry(earlier)
            db.saveEntry(row)
            assertFalse(quick())
        }
    }

    @Test fun migrateRealV4CategoryColumnsAndRetainSettings() {
        val ctx=RuntimeEnvironment.getApplication()
        ctx.openOrCreateDatabase("older.db",0,null).use { sql ->
            sql.execSQL("""CREATE TABLE category (id INTEGER PRIMARY KEY AUTOINCREMENT,kind TEXT NOT NULL,
                title TEXT NOT NULL,icon TEXT NOT NULL,subs TEXT NOT NULL,shopping INTEGER NOT NULL,archived INTEGER NOT NULL DEFAULT 0)""")
            sql.execSQL("INSERT INTO category VALUES(41,'INCOME','Долги','💰','Займ',0,0)")
            sql.execSQL("CREATE TABLE movement(id INTEGER PRIMARY KEY)")
            sql.execSQL("CREATE TABLE preferences(default_id INTEGER,require_word INTEGER,store_icons INTEGER)")
            sql.execSQL("CREATE TABLE card(id INTEGER PRIMARY KEY,bank TEXT,digits TEXT)")
            sql.execSQL("INSERT INTO card VALUES(1,'Сбер','0042')")
            sql.execSQL("INSERT INTO preferences VALUES(1,1,1)")
            sql.version=4
        }
        Ledger(ctx,"older.db").use { db ->
            assertEquals(18, db.readableDatabase.version)
            assertEquals("0042",db.preferences().defaultCard?.digits)
            assertEquals(2,db.categories().count { it.debt })
            assertEquals(listOf("Займ"),db.categories().single { it.id==41L }.subcategories)
        }
    }

    @Test fun defaultAndPersonalSubcategoriesStaySeparate() {
        val ctx=RuntimeEnvironment.getApplication()
        Ledger(ctx,"shops.db").use { db ->
            val cat=db.categories().single { it.name=="Продукты" }
            assertEquals(listOf("Супермаркет","Рынок"),cat.subOptions(""))
            assertTrue(db.categories().single { it.isMobile() }.subOptions("").isEmpty())
            assertEquals(listOf("Кофе","Ресторан","Доставка"),db.categories().single { it.isDining() }.subOptions(""))
            db.saveCategory(cat.copy(subcategories=listOf("Пятёрочка","Продукты у дома"),customSubs=true))
            val market=db.categories().single { it.name.isMarketName() }
            val old=listOf("Мой заказ","Ozon","Wildberries")
            db.saveCategory(market.copy(subcategories=old,customSubs=true))
            db.writableDatabase.execSQL("UPDATE category SET custom_subs=1 WHERE id=?",arrayOf(market.id))
            db.saveEntry(Entry(0,market,42.toBigDecimal(),now,"Ozon"))
        }
        Ledger(ctx,"shops.db").use { db ->
            assertEquals(listOf("Пятёрочка","Продукты у дома"),db.categories().single { it.name=="Продукты" }.subOptions(""))
            val m=db.categories().single { it.name.isMarketName() }
            assertEquals(listOf("Мой заказ"),m.subOptions(""))
            assertEquals(listOf("Мой заказ","Ozon"),m.subOptions(db.history().single().subcategory))
            db.saveCategory(m.copy(subcategories=listOf("Ozon","Wildberries"),customSubs=true))
            assertEquals(listOf("Ozon","Wildberries"),db.categories().single { it.name.isMarketName() }.subOptions(""))
        }
    }

    @Test fun fiscalJsonKeepsQuantitiesAndRejectsBadTotalsAndRefunds() {
        val json="""{"ticket":{"document":{"receipt":{"operationType":1,"totalSum":15045,"items":[
            {"name":"Сыр","price":15000,"quantity":0.337,"sum":5055},
            {"name":"Молоко","price":11000,"quantity":1,"sum":9990}]}}}}"""
        val r=ElectronicReceipt.read(json)
        assertEquals("150.45",r.total?.exact())
        assertEquals("0.337",r.items.first().quantity.exact())
        assertEquals("99.9",r.items.last().receiptCost?.exact())
        for (invalid in listOf(json.replace("15045","15046"),json.replace("Type\":1","Type\":2"),"[$json,$json]"))
            assertThrows(Exception::class.java) { ElectronicReceipt.read(invalid) }
    }
}
