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

    @Test fun specificFoods() {
        for ((name, symbol) in mapOf("Салат Цезарь" to "🥗", "Бананы" to "🍌", "Пицца" to "🍕",
            "Пирожное «Картошка»" to "🍰", "Пироженное картошка" to "🍰",
            "Картошка пирожное 80 г" to "🍰", "Картошка" to "🥔",
            "Картошка фри" to "🍟", "Шампанское" to "🍾", "Вино" to "🍷", "Виски" to "🥃",
            "Соки" to "🧃", "Сок яблочный" to "🧃", "Виноград" to "🍇", "Огурцы" to "🥒",
            "Картофель" to "🥔", "Чеснок" to "🧄", "Салат с курицей" to "🥗")) {
            assertEquals(name, symbol, ProductKind.identify(name).icon)
        }
    }

    @Test fun adultProductsHaveTheirOwnIcon() {
        for (name in listOf("Презервативы", "Презерватив 3 шт", "Секс игрушки", "Секс-игрушка",
                "Сексигрушка", "Интимная игрушка", "Вибратор", "Игрушки для взрослых")) {
            assertEquals("🔞", ProductKind.identify(name).icon)
            assertEquals(ProductType.OTHER, ProductKind.identify(name).type)
        }
        assertNotEquals("🔞", ProductKind.identify("Мягкая игрушка").icon)
        assertEquals("💊", ProductKind.identify("Витамины").icon)
    }

    @Test fun yogurtAndCurdSnacksUseMilkWithoutChangingFilters() {
        for (name in listOf("Творожок Простоквашино", "Творожки", "Йогурт", "Йогурты", "Данон йогурт клубника")) {
            assertEquals("🥛", ProductKind.identify(name).icon)
            assertEquals(ProductType.FOOD, ProductKind.identify(name).type)
        }
        assertEquals("🥛", ProductKind.identify("Питьевой йогурт").icon)
        assertEquals(ProductType.DRINK, ProductKind.identify("Йогурт питьевой").type)
        assertEquals("🧀", ProductKind.identify("Творожный сыр").icon)
    }

    @Test fun productEmojiDistinguishBeerAndChocolate() {
        for (name in listOf("Пиво", "ПИВО безалкогольное", "Светлое пиво 0,5 л")) {
            assertEquals("🍺", ProductKind.identify(name).icon)
            assertEquals(ProductType.DRINK, ProductKind.identify(name).type)
        }
        for (name in listOf("Шоколад", "Шоколад Россия молочный 75г", "Шоколадка", "Шоколадный батончик")) {
            assertEquals("🍫", ProductKind.identify(name).icon)
            assertEquals(ProductType.FOOD, ProductKind.identify(name).type)
        }
        assertEquals("🍰", ProductKind.identify("Торт шоколадный").icon)
        assertEquals("🥤", ProductKind.identify("Газировка").icon)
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
            assertThrows(UserError::class.java) { db.saveDebtMovement(first.copy(amount=411.toBigDecimal()),"",null,loan) }
            assertThrows(UserError::class.java) { db.saveDebtMovement(first.copy(time=now.minusDays(1)),"",null,loan) }
            assertThrows(UserError::class.java) { db.saveDebtMovement(debt.first.copy(amount=10.toBigDecimal()),"Анна",null) }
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
            assertEquals(13, db.readableDatabase.version)
            assertEquals("0042",db.preferences().defaultCard?.digits)
            assertEquals(2,db.categories().count { it.debt })
            assertEquals(listOf("Займ"),db.categories().single { it.id==41L }.subcategories)
        }
    }

    @Test fun defaultShopCanBeRemovedAndRemainsHiddenAfterRestart() {
        val ctx=RuntimeEnvironment.getApplication()
        Ledger(ctx,"shops.db").use { db ->
            val cat=db.categories().single { it.name=="Продукты" }
            db.saveCategory(cat.copy(subcategories=cat.subOptions("")-"Лента",customSubs=true))
        }
        Ledger(ctx,"shops.db").use { db ->
            val cat=db.categories().single { it.name=="Продукты" }
            assertFalse(cat.subOptions("").contains("Лента"))
            assertTrue(cat.subOptions("").contains("Пятёрочка"))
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
