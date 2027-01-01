package ru.rovno.finance

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[32])
class BackupTest {
    @Test fun pickerColorsRoundTripAndLegacyDefaults() {
        val ctx = RuntimeEnvironment.getApplication()
        val key = ByteArray(32)
        Ledger(ctx, "picker.db").use { db ->
            val category = db.categories().first { it.name == "Продукты" }
            db.saveCategory(category.copy(letterColors = mapOf("магазин" to 6)))
            db.saveCard(Card(0, "Банк", "0123", 1), true)
            val item = Product("Сыр", 1.toBigDecimal(), 100.toBigDecimal(), iconId = "fin:milk")
            val id = db.saveEntry(Entry(0, category, item.cost, LocalDateTime.now(), products = listOf(item)))
            val snapshot = db.makeCopy(key, 0)
            Ledger(ctx, "restored.db").use { copy ->
                readCopy(snapshot, key, copy)
                assertEquals(1, copy.preferences().defaultCard!!.color)
                assertEquals(item, copy.products(id).single())
                assertEquals(6, copy.categories().first { it.id == category.id }.letterColors["магазин"])
                db.writableDatabase.version = 16
                readCopy(db.makeCopy(key, 0), key, copy)
                assertEquals(0, copy.preferences().defaultCard!!.color)
                assertNull(copy.products(id).single().iconId)
                assertTrue(copy.categories().first { it.id == category.id }.letterColors.isEmpty())
            }
        }
    }

    @Test fun linkedDepositRoundTripAndCancellation() {
        val ctx=RuntimeEnvironment.getApplication()
        val key=ByteArray(32)
        Ledger(ctx,"linked.db").use { db ->
            val g=db.addGoal("Дом","1000")
            db.saveGoal(g,"Дом","1000",Design.PIG,"Первый взнос")
            db.deposit(g,"70")
            assertTrue(db.history().isEmpty())
            val dep=db.deposit(g,"100.25","Тинькофф")
            val entry=db.history().single()
            assertEquals("Переводы",entry.category.name)
            assertEquals("На цель «Дом»",entry.subcategory)
            assertEquals("Тинькофф",entry.card)
            assertEquals("-100.25",db.report(Period()).closing.balance.toPlainString())
            db.saveEntry(entry.copy(amount=150.toBigDecimal()))
            assertEquals(220.toBigDecimal(),db.goals().single().saved)
            val snapshot=db.makeCopy(key,0)
            readCopy(snapshot,key,db)
            readCopy(snapshot,key,db)
            assertEquals(1,db.history().size)
            assertEquals("Первый взнос",db.goals().single().comment)
            db.cancelDeposit(dep)
            assertTrue(db.history().isEmpty())
            assertEquals(0,db.report(Period()).closing.balance.signum())
            assertEquals(70.toBigDecimal(),db.goals().single().saved)
            db.deposit(g,"200","")
            db.deleteEntry(db.history().single().id)
            assertEquals(70.toBigDecimal(),db.goals().single().saved)
            db.deposit(g,"300","")
            db.removeGoal(g)
            assertEquals(2,db.history().size)
            assertEquals(Kind.RETURN,db.history().first().category.kind)
            assertEquals(0,db.report(Period()).closing.balance.signum())
        }
    }

    @Test fun stableScatter() {
        val all=scatterCoins(45L,40)
        assertEquals(40,all.size)
        assertEquals(all.take(8),scatterCoins(45L,8))
        assertNotEquals(all,scatterCoins(46L,40))
        assertTrue(all.take(8).all { it.x !in 22f..112f || it.y !in 14f..90f })
        assertTrue(all.drop(8).all { it.y>=54 })
        assertTrue(all.last().y<65)
    }

    @Test fun pinnedSlotsAndExtraCoins() {
        Ledger(RuntimeEnvironment.getApplication(),"goals.db").use { db ->
            val id=db.addGoal("Дом","100")
            db.addGoal("Книга","200")
            db.togglePin(id)
            val top=db.addGoal("Море","500")
            db.togglePin(top)
            db.addGoal("Авто","200")
            assertEquals(listOf("Море","Дом","Авто","Книга"),db.goals().map { it.title })
            for((n,coins) in listOf(100 to 0,104 to 0,105 to 1,200 to 20,300 to 40,325 to 45)) {
                db.deposit(id,(n-db.goals()[1].percent).toString())
                assertEquals(coins.toBigInteger(),db.goals()[1].coins)
            }
            db.reorderPins(listOf(id,top))
            assertEquals(listOf("Дом","Море","Авто","Книга"),db.goals().map { it.title })
            assertTrue(runCatching { db.reorderPins(listOf(id)) }.isFailure)
            db.togglePin(id)
            assertEquals(id,db.goals().last().id)
        }
    }

    @Test fun upgradeFrom204PreservesManualHistoryAndPins() {
        val ctx=RuntimeEnvironment.getApplication()
        Ledger(ctx,"v12.db").use { db ->
            db.writableDatabase.apply {
                execSQL("DROP TABLE deposit")
                execSQL("DROP TABLE goal")
                execSQL("CREATE TABLE goal(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, target TEXT NOT NULL,design TEXT NOT NULL DEFAULT 'PIG',slot INTEGER NOT NULL DEFAULT -1)")
                execSQL("CREATE TABLE deposit(id INTEGER PRIMARY KEY AUTOINCREMENT, goal_id INTEGER NOT NULL REFERENCES goal(id) ON DELETE CASCADE, amount TEXT NOT NULL, created TEXT NOT NULL)")
                execSQL("INSERT INTO goal VALUES(1,'Дом','1000','CHEST',1),(2,'Тест','800','PIG',-1)")
                execSQL("INSERT INTO deposit VALUES(1,1,'300','2026-12-01T10:00')")
                version=12
            }
            val key=ByteArray(32)
            val bytes=db.makeCopy(key,0)
            Ledger(ctx,"restored12.db").use { target ->
                readCopy(bytes,key,target)
                assertEquals(30,target.goals().first().percent)
                assertEquals("",target.goals().first().comment)
            }
        }
        Ledger(ctx,"v12.db").use { db ->
            assertTrue(db.history().isEmpty())
            assertEquals("Дом",db.goals().first().title)
            db.deposit(1,"10","")
            assertEquals(31,db.goals().first().percent)
            assertEquals(1,db.history().size)
        }
    }

    @Test fun upgradeFrom200PreservesDeposits() {
        val ctx=RuntimeEnvironment.getApplication()
        Ledger(ctx,"v10.db").use { db ->
            db.writableDatabase.apply {
                execSQL("DROP TABLE deposit")
                execSQL("DROP TABLE goal")
                execSQL("CREATE TABLE goal(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, target TEXT NOT NULL)")
                execSQL("CREATE TABLE deposit(id INTEGER PRIMARY KEY AUTOINCREMENT, goal_id INTEGER NOT NULL REFERENCES goal(id) ON DELETE CASCADE, amount TEXT NOT NULL, created TEXT NOT NULL)")
                execSQL("INSERT INTO goal VALUES(1,'Дом','1000')")
                execSQL("INSERT INTO deposit VALUES(1,1,'300','2026-12-01T10:00')")
                version=10
            }
            val key=ByteArray(32){it.toByte()}
            val bytes=db.makeCopy(key,0)
            Ledger(ctx,"restored.db").use { target ->
                readCopy(bytes,key,target)
                assertEquals(Design.PIG,target.goals().single().design)
                assertEquals(30,target.goals().single().percent)
            }
        }
        Ledger(ctx,"v10.db").use { db ->
            assertEquals(Design.PIG,db.goals().single().design)
            db.saveGoal(1,"Дом","200",Design.BAG)
            assertEquals(150,db.goals().single().percent)
            db.saveGoal(1,"Дом","1000",Design.CIRCLE)
            assertEquals(Design.CIRCLE,db.goals().single().design)
            assertEquals(30,db.goals().single().percent)
        }
    }

    @Test fun upgradeFrom1911PreservesLedger() {
        val ctx=RuntimeEnvironment.getApplication()
        Ledger(ctx,"v9.db").use { db ->
            db.saveEntry(Entry(0,db.categories().first(),123.toBigDecimal(),LocalDateTime.now()))
            db.writableDatabase.apply {
                execSQL("DROP TABLE deposit")
                execSQL("DROP TABLE goal")
                version=9
            }
        }
        Ledger(ctx,"v9.db").use { db ->
            assertTrue(db.goals().isEmpty())
            db.deposit(db.addGoal("Книга","200"),"50")
            assertEquals(25,db.goals().single().percent)
            assertEquals(123.toBigDecimal(),db.history().single().amount)
        }
    }

    @Test fun encryptedSnapshotReplacesAndPreservesRelations() {
        val ctx=RuntimeEnvironment.getApplication()
        val key=ByteArray(32){ it.toByte() }
        val now=LocalDateTime.now()
        assertArrayEquals(key,parseKey(keyText(key)))
        Ledger(ctx,"from.db").use { db ->
            val cats=db.categories()
            val cat=cats.first()
            db.saveCategory(cat,YearMonth.now(),500.toBigDecimal())
            db.saveCategory(cat,YearMonth.now(),6000.toBigDecimal(),annual=true)
            db.saveCard(Card(0,"Сбер","1234"),true)
            db.saveEntry(Entry(0,cat,"31.25".toBigDecimal(),now,"Магнит",products=listOf(
                Product("Хлеб",1.toBigDecimal(),"31.25".toBigDecimal())),geotag=Geotag(51.5,46.6,5f,12345)))
            val out=cats.first { it.debt && it.kind==Kind.EXPENSE }
            val inc=cats.first { it.debt && it.kind==Kind.INCOME }
            val id=db.saveDebtMovement(Entry(0,out,300.toBigDecimal(),now),"Анна",now.toLocalDate())
            db.saveDebtMovement(Entry(0,inc,100.toBigDecimal(),now),"",null,id)
            val goal=db.addGoal("Дом","1000",Design.CHEST)
            db.deposit(goal,"150.25")
            db.deposit(goal,"49.75")
            assertEquals(20,db.goals().single().percent)
            db.deposit(goal,"3050")
            db.togglePin(goal)
            assertEquals(325,db.goals().single().percent)
            val bytes=db.makeCopy(key,7)
            assertFalse(bytes.contentEquals(db.makeCopy(key,7)))
            assertTrue(runCatching { readCopy(bytes,ByteArray(32)) }.isFailure)
            Ledger(ctx,"to.db").use { target ->
                target.saveEntry(Entry(0,cat,999.toBigDecimal(),now))
                val damaged=bytes.clone()
                damaged[41] = (damaged[41].toInt() xor 1).toByte()
                assertTrue(runCatching { readCopy(damaged,key,target) }.isFailure)
                assertEquals(999.toBigDecimal(),target.history().single().amount)
                repeat(2) {
                    val info=readCopy(bytes,key,target)
                    assertEquals(7,info.flags)
                    assertEquals("-231.25",info.balance.toPlainString())
                    assertEquals(db.goals(),target.goals())
                    assertEquals(db.history(),target.history())
                    assertEquals(db.debts(),target.debts())
                    assertEquals(db.priceItems(),target.priceItems())
                    assertEquals(db.preferences(),target.preferences())
                    assertEquals(db.report(Period()).plans,target.report(Period()).plans)
                    assertEquals(db.report(Period(yearMode=true)).plans,target.report(Period(yearMode=true)).plans)
                }
            }
        }
    }
}
