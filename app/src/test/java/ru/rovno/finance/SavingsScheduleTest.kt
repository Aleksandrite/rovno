package ru.rovno.finance

import java.time.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[32])
class SavingsScheduleTest {
    @Test fun customTileOrderPersistsAcrossUpgradeAndBackup() {
        val key=ByteArray(32) { it.toByte() }
        val old=Ledger(ctx,"old.db").use { db ->
            val expense=db.categories().first { it.kind==Kind.EXPENSE }
            for(i in 1..3) db.saveSchedule(Schedule("Платёж $i",expense,100.toBigDecimal(),LocalDate.now().plusDays(i.toLong())))
            db.writableDatabase.apply {
                execSQL("DROP TABLE tile_order")
                version=15
            }
            db.makeCopy(key,0)
        }
        fun Ledger.orders()=TileSection.entries.associateWith { section -> tileNames(section).map { it.id } }
        val initial=Ledger(ctx,"old.db").use { it.orders() }
        val expected=initial.mapValues { (_,ids) -> ids.moving(0,ids.lastIndex) }
        val snapshot=Ledger(ctx,"old.db").use { db ->
            for((section,ids) in expected) db.saveTileOrder(section,ids)
            assertThrows(UserError::class.java) {
                db.saveTileOrder(TileSection.INCOME,expected.getValue(TileSection.EXPENSE))
            }
            assertEquals(expected,db.orders())
            db.makeCopy(key,0)
        }
        Ledger(ctx,"old.db").use { assertEquals(expected,it.orders()) }
        Ledger(ctx,"restore.db").use { db ->
            readCopy(snapshot,key,db)
            assertEquals(expected,db.orders())
            readCopy(old,key,db)
            assertEquals(initial,db.orders())
        }
    }

    private val ctx get() = RuntimeEnvironment.getApplication()
    @Test fun repeatUsesOriginalDayAndSkipsTransfersAndDebts() {
        Ledger(ctx).use { db ->
            val date=LocalDate.of(2026,1,31)
            val today=LocalDate.of(2026,2,27)
            val entry=Entry(0,db.categories().first(),30.toBigDecimal(),date.atStartOfDay(),subcategory="Аренда")
            db.saveEntry(entry)
            db.saveEntry(entry.copy(time=today.plusDays(2).atStartOfDay()))
            db.saveEntry(entry.copy(category=db.categories().first { it.debt }))
            val g=db.addGoal("Дом","1000")
            db.deposit(g,"20","")
            val draft=db.repeatSources(today=today).single().repeatDraft(today)
            assertEquals("Аренда",draft.title)
            assertEquals("Аренда",draft.subcategory)
            assertEquals(LocalDate.of(2026,2,28),draft.due)
            assertEquals(LocalDate.of(2026,3,31),draft.next())
            assertEquals(LocalDate.of(2026,6,30),entry.repeatDraft(LocalDate.of(2026,6,5)).due)
            assertTrue(db.repeatSources(today=LocalDate.now().plusDays(2)).none { it.category.kind.isTransfer })
        }
    }

    @Test fun separateOperatorsAndRenameInHistoryAndTemplates() {
        Ledger(ctx).use { db ->
            val c=db.categories().single { it.isMobile() }
            val today=LocalDate.now()
            val rule=Schedule("Связь",c,450.toBigDecimal(),today,automatic=true,subcategory="МТС")
            db.saveSchedule(rule)
            db.saveSchedule(rule.copy(subcategory="Билайн"))
            assertThrows(UserError::class.java) { db.saveSchedule(rule.copy(subcategory="мтс")) }
            db.saveEntry(Entry(0,c,rule.amount,today.atTime(8,0),subcategory="МТС"))
            val key=ByteArray(32)
            readCopy(db.makeCopy(key,0),key,db)
            repeat(2) { db.runSchedules(today) }
            assertEquals(2,db.history().size)
            val providers=setOf("МТС","Билайн")
            assertEquals(providers,db.schedules().map { it.subcategory }.toSet())
            assertEquals(providers,db.subcategoryReport(Period()).ranked(Kind.EXPENSE,c.id).map { it.label }.toSet())
            db.saveCategory(c.copy(subcategories=listOf("Мой МТС","Билайн"),customSubs=true),
                renames=listOf("мтс" to "Мой МТС"))
            assertTrue(db.schedules().any { it.fullTitle=="Мой МТС · Связь" })
            assertTrue(db.history().any { it.subcategory=="Мой МТС" })
        }
    }

    @Test fun oldDefaultMobileSpendingStaysInPlace() {
        Ledger(ctx).use { db ->
            val other=db.categories().single { it.kind==Kind.EXPENSE && it.name=="Прочее" }
            db.deleteCategory(db.categories().single { it.isMobile() }.id,true)
            db.saveCategory(other.copy(subcategories=listOf("Связь","Услуги")))
            db.saveEntry(Entry(0,other,450.toBigDecimal(),LocalDateTime.now(),subcategory="Связь"))
            repeat(2) { db.ensureMobileCategory(db.writableDatabase) }
            assertTrue(db.categories().single { it.isMobile() }.subOptions("").isEmpty())
            assertEquals(other.id,db.history().single().category.id)
            assertEquals("Связь",db.history().single().subcategory)
        }
    }

    @Test fun upgradeAndRestoreTemplatesFromVersion14() {
        val key=ByteArray(32)
        val snapshot=Ledger(ctx,"old.db").use { db ->
            val mobile=db.categories().single { it.isMobile() }
            db.saveCategory(mobile.copy(customSubs=true, subcategories=listOf("Tele2","Мой тариф","МТС","Йота")))
            db.saveSchedule(Schedule("Интернет",db.categories().first(),450.toBigDecimal(),LocalDate.now()))
            db.writableDatabase.apply {
                execSQL("DROP TABLE tile_order")
                execSQL("ALTER TABLE schedule RENAME TO temp_schedule")
                execSQL("CREATE TABLE schedule AS SELECT id,category_id,title,amount,due,anchor,cycle,lead,automatic,card,subscription FROM temp_schedule")
                execSQL("DROP TABLE temp_schedule")
                execSQL("CREATE UNIQUE INDEX schedule_id ON schedule(id)")
                version=14
            }
            db.makeCopy(key,0)
        }
        for(name in listOf("old.db","restore.db")) Ledger(ctx,name).use { db ->
            if(name=="restore.db") readCopy(snapshot,key,db)
            val mobile=db.categories().single { it.isMobile() }
            val choices=mobile.subOptions("")
            assertEquals(listOf("Tele2","Мой тариф","МТС","Йота"),choices.take(4))
            assertEquals(4,choices.size)
            assertFalse(choices.contains("T2") || choices.contains("Yota"))
            assertEquals(1,choices.count { it=="МТС" })
            db.saveCategory(mobile.copy(subcategories=choices-"Билайн"))
            readCopy(db.makeCopy(key,0),key,db)
            assertFalse(db.categories().single { it.isMobile() }.subOptions("").contains("Билайн"))
            val template=db.schedules().single()
            assertEquals("Интернет",template.title)
            assertEquals("",template.subcategory)
            db.saveSchedule(template.copy(subcategory="Дом"))
            assertEquals("Дом",db.schedules().single().subcategory)
        }
    }

    @Test fun onlyOpenBorrowedDebtsNotifyThePreviousMorning() {
        Ledger(ctx).use { db ->
            val now=ZonedDateTime.now().withHour(9)
            val deadline=now.toLocalDate().plusDays(1)
            val c=db.categories().first { it.kind==Kind.INCOME && it.debt }
            val other=db.categories().first { it.kind==Kind.EXPENSE && it.debt }
            val entry=Entry(0,c,450.toBigDecimal(),now.toLocalDateTime())
            db.saveDebtMovement(entry.copy(category=other),"Анна",deadline)
            db.saveDebtMovement(entry,"Александр",deadline)
            db.saveDebtMovement(entry,"Егор",deadline.plusDays(2))
            val manager=ctx.getSystemService(android.app.NotificationManager::class.java)
            val debts=db.debts()
            DebtReminders.sync(ctx,debts,now.minusHours(1))
            assertTrue(manager.activeNotifications.isEmpty())
            repeat(2) { DebtReminders.sync(ctx,debts,now) }
            val alert=manager.activeNotifications.single().notification
            assertEquals("Завтра нужно вернуть долг",alert.extras.getString(android.app.Notification.EXTRA_TITLE))
            assertFalse(alert.extras.getString(android.app.Notification.EXTRA_TEXT)!!.contains("Александр"))
            assertNotNull(alert.contentIntent)
            val open=debts.single { it.borrowed && it.due==deadline }
            db.saveDebtMovement(entry.copy(category=other),"",null,open.first.id)
            DebtReminders.sync(ctx,db.debts(),now)
            assertTrue(manager.activeNotifications.isEmpty())
        }
    }

    @Test fun icons() {
        for(name in listOf("Бананы, сыр, кофе","Чай + хлеб","Сок и салат","Молоко; шоколад"))
            assertEquals(ProductKind.ASSORTED,ProductKind.identify(name))
        assertEquals(ProductKind.TOOTHPASTE,ProductKind.identify("Зубная паста мятная"))
        assertEquals(ProductKind.TOOTHPASTE,ProductKind.identify("Паста зубная"))
        assertEquals(ProductKind.PASTA,ProductKind.identify("Паста карбонара"))
        assertEquals(ProductKind.MILK,ProductKind.identify("Молоко 2,5%"))
    }

    @Test fun migrateLinkedOnlyAndRestoreOldSnapshot() {
        val key=ByteArray(32)
        val snapshot=Ledger(ctx,"old.db").use { db ->
            val g=db.addGoal("Дом","1000")
            val c=Category(db.saveCategory(Category(0,Kind.EXPENSE,"Переводы","💸")),Kind.EXPENSE,"Переводы","💸")
            val old=Entry(0,c,100.toBigDecimal(),LocalDateTime.now().withNano(0),"На цель «Дом»")
            val id=db.saveEntry(old)
            db.saveEntry(old.copy(amount=17.toBigDecimal()))
            db.writableDatabase.apply {
                execSQL("INSERT INTO deposit(goal_id,amount,created,movement_id) VALUES(?,?,?,?)",arrayOf(g,"100",old.time.toString(),id))
                execSQL("DROP TABLE tile_order")
                execSQL("DROP TABLE schedule")
                version=13
            }
            db.makeCopy(key,0)
        }
        for(name in listOf("old.db","restore.db")) Ledger(ctx,name).use { db ->
            if(name=="restore.db") readCopy(snapshot,key,db)
            assertEquals(2,db.history().size)
            assertEquals(1,db.history(kind=Kind.EXPENSE).size)
            val report=db.report(Period())
            assertEquals("-117",report.closing.balance.exact())
            assertEquals("17",report.selected.expense.exact())
            assertEquals("-17",report.selected.balance.exact())
            val goal=db.goals().single()
            db.withdraw(goal.id,"42.20")
            assertEquals("-74.8",db.report(Period()).closing.balance.exact())
            assertThrows(UserError::class.java) { db.withdraw(goal.id,"58") }
            assertThrows(UserError::class.java) { db.cancelDeposit(goal.deposits.single().id) }
            val saved=db.makeCopy(key,0)
            readCopy(saved,key,db)
            assertEquals("57.8",db.goals().single().saved.exact())
            db.removeGoal(goal.id)
            assertEquals("-17",db.report(Period()).closing.balance.exact())
            assertEquals("0",db.report(Period()).selected.income.exact())
            assertEquals(4,db.history().size)
            assertEquals(3,db.history(kind=Kind.TRANSFER).size)
        }
    }

    @Test fun mixedWithdrawal() {
        Ledger(ctx).use { db ->
            val g=db.addGoal("Ремонт","1000")
            db.deposit(g,"100")
            db.deposit(g,"20","")
            db.withdraw(g,"50")
            assertEquals("70",db.goals().single().saved.exact())
            assertEquals("0",db.report(Period()).closing.balance.exact())
            db.removeGoal(g)
            assertEquals(2,db.history().size)
        }
    }

    @Test fun subscriptionSuggestionAndAutomaticCatchUp() {
        Ledger(ctx).use { db ->
            val c=db.categories().first()
            val jan=LocalDate.of(2026,1,31)
            for(i in 0L..2L) db.saveEntry(Entry(0,c,150.toBigDecimal(),jan.minusMonths(i).atStartOfDay(),comment="Связь"))
            val rule=db.subscriptionIdeas(jan).single()
            assertEquals(LocalDate.of(2026,2,28),rule.due)
            assertEquals("Подписка продлевается через 3 дня",rule.reminder(rule.due.minusDays(3)))
            assertEquals(3,db.history().size)
            db.saveSchedule(rule.copy(automatic=true))
            val key=ByteArray(32)
            readCopy(db.makeCopy(key,0),key,db)
            assertTrue(db.subscriptionIdeas(jan).isEmpty())
            val march=jan.plusMonths(2)
            repeat(2) { db.runSchedules(march) }
            assertEquals(5,db.history().size)
            assertEquals(march,db.history().first().time.toLocalDate())
            val april=db.schedules().single()
            db.advance(april,true)
            assertEquals(5,db.history().size)
            assertEquals(jan.plusMonths(4),db.schedules().single().due)
        }
    }

    @Test fun confirmedBillUsesPaymentClockAndInternetArt() {
        Ledger(ctx).use { db ->
            val day=LocalDate.of(2026,12,22)
            val c=db.categories().first { it.kind==Kind.EXPENSE && !it.debt }.copy(icon="fin:phone")
            val bill=Schedule("Инет",c,300.toBigDecimal(),day)
            for(name in listOf("Инет","интернет","Домашний ИНТЕРНЕТ","Wi-Fi")) {
                assertEquals("fin:web",bill.copy(title=name).paymentArt)
            }
            assertEquals("fin:web",bill.copy(title="Связь",subcategory="инет").paymentArt)
            assertEquals("fin:phone",bill.copy(title="Кабинет").paymentArt)
            db.saveSchedule(bill)
            val saved=db.schedules().single()
            repeat(2) { db.advance(saved,time=LocalTime.of(15,14,32)) }
            assertEquals(day.atTime(15,14,32),db.history().single().time)
            assertEquals(day.plusMonths(1),db.schedules().single().due)
        }
    }

    @Test fun confirmationDoesNotDuplicateManualPayment() {
        Ledger(ctx).use { db ->
            val today=LocalDate.now()
            val c=db.categories().first()
            db.saveSchedule(Schedule("Аренда",c,200.toBigDecimal(),today))
            val rule=db.runSchedules(today).single()
            assertTrue(db.history().isEmpty())
            db.saveEntry(Entry(0,c,rule.amount,today.atTime(8,0),subcategory="Аренда"))
            repeat(2) { db.advance(rule) }
            assertEquals(1,db.history().size)
            assertEquals(today.plusMonths(1),db.schedules().single().due)
        }
    }
}
