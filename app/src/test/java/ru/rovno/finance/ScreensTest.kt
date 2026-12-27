package ru.rovno.finance

import android.app.Dialog
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.location.Location
import android.location.LocationManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.ScrollView
import android.net.Uri
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.Duration
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [32], qualifiers = "ru-rRU-w393dp-h852dp-port-xxhdpi")
class ScreensTest {
    @Test @Config(qualifiers="ru-rRU-w320dp-h760dp-port-xhdpi")
    fun forecastNarrowChat() {
        val today=java.time.LocalDate.now()
        val data=Forecast(Period(),today,null,"28530.14".toBigDecimal(),"60730.76".toBigDecimal(),
            List(25) { "4343.85".toBigDecimal() },listOf(5000.toBigDecimal()),previousWeek="7703.97".toBigDecimal())
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Задать лимит")!=null }
            host.forecastChat(data)
            fun waitForReply()=repeat(108) { ui.idleFor(Duration.ofMillis(40)) }
            fun send(text:String) {
                dialogRoot.click("Отправить · "+text)
                waitForReply()
            }
            assertNull(dialogRoot.find("Отправить · Своя сумма"))
            // Robolectric can advance past the entire typing pause during the opening animation.
            // Observe the actual child order instead of sampling one instant on its virtual clock.
            val body=host.access.sheets.last().body
            val events=mutableListOf<String>()
            body.setOnHierarchyChangeListener(object:ViewGroup.OnHierarchyChangeListener {
                override fun onChildViewAdded(parent:View,child:View) {
                    when(child.contentDescription?.toString()) {
                        "Балансирующий печатает" -> events.add("typing")
                        "Отправить · Своя сумма" -> events.add("controls")
                    }
                }
                override fun onChildViewRemoved(parent:View,child:View) {
                    if(child.contentDescription=="Балансирующий печатает") events.add("done")
                }
            })
            waitForReply()
            body.setOnHierarchyChangeListener(null)
            assertEquals(listOf("typing","done","controls"),events)
            assertTrue(dialogRoot.all().filterIsInstance<TextView>().any { it.text.contains("4\u00a0343.85\u00a0₽") })
            capture(dialogRoot,"budget-narrow",320,760)
            send("Лимит — 89 260.9 ₽")
            assertNotNull(dialogRoot.find("Хранитель"))
            assertNull(dialogRoot.find("Назад"))
            assertNull(dialogRoot.find("Дальше"))
            capture(dialogRoot,"budget-keeper",320,760)
            val keeper=dialogRoot.all().filterIsInstance<TextView>().single { it.text.contains("В пределах установленного лимита") }
            assertTrue(keeper.text.endsWith("Какую сумму фиксируем?"))
            for(amount in listOf("60\u00a0730.76\u00a0₽","12\u00a0146.15\u00a0₽")) {
                val pos=keeper.text.indexOf(amount)
                assertTrue(pos>=0)
                assertEquals(keeper.layout.getLineForOffset(pos),keeper.layout.getLineForOffset(pos+amount.lastIndex))
            }
            send("Отложу 12 146.15 ₽")
            assertNotNull(dialogRoot.find("Ого, за неделю на 2\u00a0703.97\u00a0₽ меньше, чем за прошлую"))
            assertNotNull(dialogRoot.find("Красиво сэкономили 👏"))
            assertNotNull(dialogRoot.find("Планируете крупную покупку, которую ещё не учли?"))
            val scroll=dialogRoot.all().filterIsInstance<ScrollView>().first()
            // ScrollView normally advances the scroller in the draw pass.
            repeat(20) { ui.idleFor(Duration.ofMillis(20)); scroll.computeScroll() }
            assertTrue("Scroll ${scroll.scrollY} height ${scroll.height} content ${scroll.getChildAt(0).height}", scroll.scrollY+scroll.height>=scroll.getChildAt(0).height)
            capture(dialogRoot,"budget-week",320,760)
            send("Да, планирую")
            assertNotNull(dialogRoot.find("Отправить · Оставлю 9 716.92 ₽"))
            assertNotNull(dialogRoot.find("Отправить · Оставлю 4 858.46 ₽"))
            capture(dialogRoot,"budget-sums",320,760)
            val year=BudgetDialogue(data.copy(period=Period(yearMode=true)))
            year.restore(host)
            assertEquals(BudgetStep.LIMIT,year.step)
            val growth=BudgetDialogue(data.copy(week=listOf("10407.94".toBigDecimal())))
            assertTrue(growth.question(BudgetStep.PURCHASE,false,false).contains("2\u00a0703.97\u00a0₽ больше"))
            assertFalse(growth.question(BudgetStep.PURCHASE,false,true).contains("703"))
            dialogRoot.click("Закрыть")
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun forecastLoanChat() {
        val today=java.time.LocalDate.now()
        val inc=Category(17,Kind.INCOME,"Долг","🤝",debt=true)
        val out=inc.copy(id=18,kind=Kind.EXPENSE)
        val entry=Entry(9,inc,3500.toBigDecimal(),today.minusDays(4).atStartOfDay())
        val payment=entry.copy(id=10,category=out,amount=500.toBigDecimal(),time=today.minusDays(1).atStartOfDay())
        val alex=Debt(entry,"Александр",today.plusDays(2),listOf(payment))
        val anna=Debt(entry.copy(id=11),"Анна",null,emptyList())
        val data=Forecast(Period(),today,null,5000.toBigDecimal(),15000.toBigDecimal(),
            List(12) { 900.toBigDecimal() },emptyList(),scheduled=2000.toBigDecimal(),
            debts=listOf(alex,anna,Debt(entry.copy(id=12,category=out),"Иван",null,emptyList()),
                Debt(entry.copy(id=13),"Егор",null,listOf(payment.copy(amount=entry.amount)))))
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Задать лимит")!=null }
            fun frames(n:Int=108)=repeat(n) { ui.idleFor(Duration.ofMillis(40)) }
            fun send(text:String) {
                dialogRoot.click("Отправить · "+text)
                frames()
            }
            fun contains(text:String)=dialogRoot.all().filterIsInstance<TextView>().any { it.text.contains(text) }
            host.forecastChat(data)
            frames()
            assertTrue(contains("регулярные платежи"))
            send("Лимит — 20 000 ₽")
            assertTrue(contains("Александр"))
            assertTrue(contains(3000.toBigDecimal().chatRubles()))
            capture(dialogRoot,"budget-loan",393,852)
            val timeline=dialogRoot.all().filterIsInstance<ScrollView>().first().getChildAt(0) as ViewGroup
            val reply=timeline.getChildAt(1)
            assertEquals(10.dp,reply.top-timeline.getChildAt(0).bottom)
            assertEquals(10.dp,timeline.getChildAt(2).top-reply.bottom)
            assertEquals(16.dp,timeline.getChildAt(3).top-timeline.getChildAt(2).bottom)
            dialogRoot.click("Скрыть суммы")
            frames()
            assertFalse(contains(3000.toBigDecimal().chatRubles()))
            dialogRoot.click("Показать суммы")
            frames()
            send("Да, отложим")
            assertTrue(contains("Анна"))
            dialogRoot.click("Закрыть")
            frames()
            host.forecastChat(data)
            frames()
            send("Пока нет")
            assertFalse(contains("Егор") || contains("Иван"))
            assertTrue(contains(10000.toBigDecimal().chatRubles()))
            send("Не откладывать — 0 ₽")
            send("Не планирую")
            frames(44)
            assertTrue(dialogRoot.all().first { it.contentDescription?.startsWith("Выбрать · Балансирующий")==true }.performClick())
            frames()
            val active=host.forecastSettings(data.copy(limit=20000.toBigDecimal()))
            assertEquals(setOf(9L),active.reservedDebtIds)
            assertEquals("3000",active.debtReserve.exact())
            val repayment=payment.copy(id=15,amount=800.toBigDecimal(),time=today.atStartOfDay())
            val changed=active.copy(spent=5800.toBigDecimal(),balance=14200.toBigDecimal(),week=listOf(repayment.amount),
                debts=listOf(alex.copy(payments=alex.payments+repayment)))
            assertEquals("2200",changed.debtReserve.exact())
            assertEquals(active.allowance(SpendingMode.BALANCED),changed.allowance(SpendingMode.BALANCED))
            val paid=changed.copy(debts=listOf(alex.copy(payments=listOf(payment.copy(amount=entry.amount)))))
            assertEquals("0",paid.debtReserve.exact())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun forecastPostedAndScheduledDoNotOverlap() {
        val today=java.time.LocalDate.of(2026,12,22)
        val period=Period(java.time.YearMonth.from(today))
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val expense=db.categories().first { it.kind==Kind.EXPENSE && !it.debt }
            val salary=db.categories().first { it.kind==Kind.INCOME && !it.debt }
            db.saveEntry(Entry(0,salary,20000.toBigDecimal(),today.atStartOfDay()))
            val bill=Schedule("МТС",expense,1000.toBigDecimal(),today,automatic=true,subcategory="МТС")
            db.saveSchedule(bill)
            db.saveSchedule(bill.copy(title="Интернет",due=today.plusDays(2),automatic=false,subcategory=""))
            db.saveSchedule(bill.copy(title="Зарплата",category=salary,due=today.plusDays(1)))
            fun forecast()=db.forecast(period,db.report(period),12000.toBigDecimal(),today)!!
            val pending=forecast()
            assertEquals("2000",pending.scheduled.exact())
            assertEquals("1000",pending.allowance(SpendingMode.FREE)!!.exact())
            db.runSchedules(today)
            val booked=forecast()
            assertEquals("1000",booked.scheduled.exact())
            assertEquals("1000",booked.regularToday.exact())
            assertEquals("1000",booked.allowance(SpendingMode.FREE)!!.exact())
            db.saveEntry(Entry(0,expense,1000.toBigDecimal(),today.plusDays(2).atStartOfDay(),comment="Интернет"))
            db.saveEntry(Entry(0,expense,350.toBigDecimal(),today.atTime(12,0)))
            val manual=forecast()
            assertEquals("0",manual.scheduled.exact())
            assertEquals("1000",manual.bookedAhead.exact())
            assertEquals("650",manual.allowance(SpendingMode.FREE)!!.exact())
        }
    }

    @Test fun forecastSwipesAndPrivacy() {
        val ctx=RuntimeEnvironment.getApplication()
        val now=LocalDateTime.now()
        Ledger(ctx).use { db ->
            val expense=db.categories().first { it.kind==Kind.EXPENSE && !it.debt }
            val salary=db.categories().first { it.kind==Kind.INCOME && !it.debt }
            db.saveEntry(Entry(0,salary,60730.toBigDecimal(),now.minusDays(6)))
            listOf(980,1210,680,870,1350,420,740).forEachIndexed { i,n ->
                db.saveEntry(Entry(0,expense,n.toBigDecimal(),now.minusDays(minOf(6L-i,now.dayOfMonth-1L))))
            }
            db.saveSchedule(Schedule("Перевод другому",expense,750.toBigDecimal(),now.toLocalDate().withDayOfMonth(1).plusMonths(1).plusDays(2)))
            db.saveSchedule(Schedule("Интернет",expense,650.toBigDecimal(),now.toLocalDate().withDayOfMonth(1).plusMonths(1).plusDays(3)))
            db.saveSchedule(Schedule("Аренда",expense,11000.toBigDecimal(),now.toLocalDate().withDayOfMonth(1).plusMonths(1).plusDays(4)))
            val p=Period()
            val future=now.withDayOfMonth(1).plusMonths(1)
            db.saveEntry(Entry(0,salary,100000.toBigDecimal(),future))
            val year=p.copy(yearMode=true)
            val snapshot=db.forecast(year,db.report(year),200000.toBigDecimal())!!
            assertEquals("54480",snapshot.balance.exact())
            assertNull(db.forecast(p.shift(-1),db.report(p),null))
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val host=controller.get()
        val root=host.findViewById<ViewGroup>(android.R.id.content)
        await { root.find("Задать лимит")!=null }
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
        try {
            fun frames(count:Int=108)=repeat(count) { ui.idleFor(Duration.ofMillis(40)) }
            fun open() {
                root.click("Обсудить прогноз")
                assertNotNull(dialogRoot.find("Строим бюджет 🧱"))
                assertNotNull(dialogRoot.find("4 участника"))
                assertEquals(fill,dialog.window!!.attributes.height)
                frames()
            }
            fun send(text:String) {
                dialogRoot.click("Отправить · "+text)
                frames()
            }
            fun choose() {
                frames(45)
                assertNotNull(dialogRoot.find("Щедрый"))
                val offer=dialogRoot.all().first { it.contentDescription?.startsWith("Выбрать · Балансирующий")==true }
                assertTrue(offer.performClick())
                frames(12)
            }
            open()
            capture(dialogRoot,"budget-start")
            send("Своя сумма")
            val limitForm=dialogRoot
            limitForm.all().filterIsInstance<EditText>().first().setText("14000")
            limitForm.click("Калькулятор")
            "+250".forEach { dialogRoot.click("Клавиша $it") }
            dialogRoot.click("Готово")
            frames(3)
            assertEquals("14 250",limitForm.all().filterIsInstance<EditText>().first().value)
            assertNull(ctx.forecastPrefs.getString(Period().budgetKey,null))
            dialogRoot.click("Закрыть")
            frames(12)
            open()
            assertEquals("14250",parseAmount(dialogRoot.all().filterIsInstance<EditText>().first().value)?.exact())
            dialogRoot.click("Ответить")
            frames(5)
            val indicator=dialogRoot.find("Хранитель печатает") as ViewGroup
            capture(dialogRoot,"budget-typing")
            fun highestDot()=(2..4).minBy { indicator.getChildAt(it).translationY }
            assertEquals(2,highestDot())
            frames(4)
            assertEquals(3,highestDot())
            frames(3)
            assertEquals(4,highestDot())
            frames(17)
            assertNull(dialogRoot.find("Хранитель печатает"))
            assertNotNull(dialogRoot.find("Отправить · Отложу 1 600 ₽"))
            assertNotNull(dialogRoot.find("Отправить · Не откладывать — 0 ₽"))
            assertEquals(4,dialogRoot.all().count { it.contentDescription?.startsWith("Отправить · ")==true })
            val options=dialogRoot.all().filter { it.contentDescription?.startsWith("Отправить · ")==true }.toList()
            assertTrue(options.zipWithNext().all { (a,b) -> b.top-a.bottom in 1.dp..4.dp })
            capture(dialogRoot,"budget-reserve")
            send("Давай поподробнее")
            val replies=dialogRoot.all().mapNotNull { it.contentDescription?.toString() }
                .filter { it.startsWith("Отправить · ") }.toList()
            assertEquals(listOf("Отправить · Отложу 1 600 ₽","Отправить · Своя сумма","Отправить · Не откладывать"),replies)
            dialogRoot.click("Закрыть")
            frames(12)
            assertNull(ctx.forecastPrefs.getString(Period().budgetKey,null))
            open()
            assertNull(dialogRoot.find("Отложу меньше"))
            send("Своя сумма")
            val input=dialogRoot.all().filterIsInstance<EditText>().first()
            input.setText("8001")
            dialogRoot.click("Ответить")
            assertNotNull(input.error)
            input.setText("1200")
            dialogRoot.click("Ответить")
            dialogRoot.click("Закрыть")
            frames()
            open()
            assertNotNull(dialogRoot.find("Отложу 1\u00a0200\u00a0₽"))
            assertNotNull(dialogRoot.find("Да, планирую"))
            send("Давай поподробнее")
            send("Да, планирую")
            assertNotNull(dialogRoot.find("Отправить · Оставлю 1 360 ₽"))
            assertNotNull(dialogRoot.find("Отправить · Оставлю 680 ₽"))
            send("Давай поподробнее")
            capture(dialogRoot,"budget-purchase")
            dialogRoot.click("Скрыть суммы")
            frames()
            assertTrue(dialogRoot.all().filterIsInstance<TextView>().none { it.text.contains("1\u00a0360") || it.text.contains("14\u00a0250") })
            assertNull(dialogRoot.find("Отправить · Оставлю 680 ₽"))
            dialogRoot.click("Показать суммы")
            frames()
            send("Оставлю 680 ₽")
            send("Без запаса")
            choose()
            await { frames(1); root.find("Режим расходов · Балансирующий")!=null }
            val key=Period().budgetKey
            assertEquals("14250",ctx.forecastPrefs.getString(key,null))
            assertEquals("1200",ctx.forecastPrefs.getString(key+".savings",null))
            assertEquals("680",ctx.forecastPrefs.getString(key+".upcoming",null))
            capture(root,"daily-budget")
            val picker=root.find("Режим расходов · Балансирующий")!!
            Touch(root,picker).apply {
                send(MotionEvent.ACTION_DOWN)
                send(MotionEvent.ACTION_MOVE,dx=-100.dp)
                send(MotionEvent.ACTION_UP,dx=-100.dp)
                finish()
            }
            assertNotNull(root.find("Режим расходов · Щедрый"))
            assertEquals("FREE",ctx.forecastPrefs.getString("mode",null))
            host.privacy.setHidden(true)
            await { frames(1); root.find("Показать суммы")!=null }
            capture(root,"daily-budget-hidden")
            host.privacy.setHidden(false)
            await { frames(1); root.find("Скрыть суммы")!=null }
            open()
            fun checkActions() {
                val actions=dialogRoot.all().mapNotNull { it.contentDescription?.toString() }
                    .filter { it.startsWith("Отправить · ") }.toList()
                assertEquals(listOf("Отправить · Убрать","Отправить · Изменить"),actions)
                assertNull(dialogRoot.find("Назад"))
                assertNull(dialogRoot.find("Дальше"))
            }
            checkActions()
            capture(dialogRoot,"budget-manage")
            send("Изменить")
            send("Давай поподробнее")
            assertNotNull(dialogRoot.find("Отправить · Понятно, берём 60 730 ₽"))
            send("Понятно, берём 60 730 ₽")
            dialogRoot.click("Закрыть")
            frames(12)
            assertEquals("14250",ctx.forecastPrefs.getString(key,null))
            open()
            checkActions()
            send("Изменить")
            send("Не откладывать — 0 ₽")
            send("Не планирую")
            send("Без запаса")
            frames(45)
            capture(dialogRoot,"budget-offers")
            send("Начать заново")
            send("Своя сумма")
            dialogRoot.all().filterIsInstance<EditText>().first().setText("5250")
            dialogRoot.click("Ответить")
            frames()
            assertNull(dialogRoot.find("Отправить · Не откладывать — 0 ₽"))
            assertNotNull(dialogRoot.find("Отправить · Беру 5 625 ₽"))
            capture(dialogRoot,"budget-over")
            send("Давай план на 3 месяца")
            frames(30)
            val future=Period().after(1).budgetKey
            assertNull(ctx.forecastPrefs.getString(future,null))
            send("Оставить прежний лимит")
            assertEquals("14250",ctx.forecastPrefs.getString(key,null))
            assertNull(ctx.forecastPrefs.getString(future,null))
            send("Обсудить ещё раз")
            send("Своя сумма")
            assertNotNull(dialogRoot.find("Калькулятор"))
            send("Выбрать готовый ответ")
            send("Давай план на 3 месяца")
            frames(30)
            send("Принять план")
            assertEquals("5625",ctx.forecastPrefs.getString(future,null))
            assertEquals("5250",ctx.forecastPrefs.getString(Period().after(3).budgetKey,null))
            dialogRoot.click("Лимит — 5\u00a0250\u00a0₽")
            frames()
            dialogRoot.all().filterIsInstance<EditText>().first().setText("6250")
            dialogRoot.click("Ответить")
            frames()
            assertTrue(dialogRoot.all().filterIsInstance<TextView>().any { it.text.contains("ровно ваш лимит") })
            send("Оставить лимит")
            await { frames(1); root.find("Бюджет на период")!=null }
            open()
            checkActions()
            send("Убрать")
            assertNull(ctx.forecastPrefs.getString(key,null))
            await { frames(1); root.find("Задать лимит")!=null }
        } finally {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            controller.pause().stop().destroy()
        }
    }

    private inner class Touch(val root:View,val source:View) {
        private val down=SystemClock.uptimeMillis()
        fun send(action:Int,at:View=source,dx:Int=0,dy:Int=0) {
            val pos=IntArray(2)
            val origin=IntArray(2)
            at.getLocationOnScreen(pos)
            root.getLocationOnScreen(origin)
            val e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,
                pos[0]-origin[0]+at.width/2f+dx,pos[1]-origin[1]+at.height/2f+dy,0)
            root.dispatchTouchEvent(e)
            e.recycle()
        }
        fun hold() {
            send(MotionEvent.ACTION_DOWN)
            ui.idleFor(Duration.ofMillis(810))
        }
        fun finish() { ui.idleFor(Duration.ofMillis(360)) }
    }

    @Test fun categoryTileMenuAndDrag() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val host=controller.get()
        val root=host.findViewById<ViewGroup>(android.R.id.content)
        await { root.find("Покупки")?.width ?: 0 > 0 }
        val scroll=host.content.getChildAt(0) as ScrollView
        scroll.scrollTo(0,320.dp)
        val source=root.find("Покупки")!!.parent as View
        val first=source.parent as ViewGroup
        val second=root.find("Дом")!!.parent.parent as ViewGroup
        val dest=second.getChildAt(1)
        val dx=dest.left-source.left
        val dy=second.top-first.top
        Touch(root,source).apply {
            hold()
            assertNotNull(host.tileFocus)
            send(MotionEvent.ACTION_UP)
            finish()
            assertNull(root.find("Переместить"))
            assertTrue(root.find("Редактировать")!!.isShown)
            assertNull(dialogRootOrNull())
            capture(root,"tile-menu")
            send(MotionEvent.ACTION_DOWN,dx=180.dp)
            send(MotionEvent.ACTION_UP,dx=180.dp)
            finish()
            assertNull(host.tileFocus)
        }
        Touch(root,source).apply {
            hold()
            send(MotionEvent.ACTION_MOVE,dx=dx,dy=dy)
            ui.idleFor(Duration.ofMillis(240))
            assertFalse(root.find("Редактировать")!!.isShown)
            assertTrue(dest.translationX<0f)
            capture(root,"tile-drag")
            send(MotionEvent.ACTION_UP,dy=-700.dp)
            finish()
            assertSame(source,first.getChildAt(0))
            assertEquals(0f,dest.translationX,0f)
        }
        Touch(root,source).apply {
            hold()
            send(MotionEvent.ACTION_MOVE,dx=dx,dy=dy)
            send(MotionEvent.ACTION_UP,dx=dx,dy=dy)
            finish()
            assertNull(host.tileFocus)
            assertSame(source,second.getChildAt(1))
            assertNull(dialogRootOrNull())
        }
        host.selectPeriod(host.period.shift(-1))
        await { root.find("Покупки")?.parent!==source && root.find("Покупки")!=null }
        val moved=root.find("Покупки")!!.parent as View
        assertSame(moved,(root.find("Здоровье")!!.parent.parent as ViewGroup).getChildAt(1))
        controller.pause().stop().destroy()
    }

    @Test fun paymentTileSwipeAndGrid() {
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val expense=db.categories().first()
            listOf("Интернет","Аренда","Музыка","Фитнес").forEachIndexed { i,title ->
                db.saveSchedule(Schedule(title,expense,(500+i*100).toBigDecimal(),java.time.LocalDate.now().plusDays(i+1L)))
            }
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val host=controller.get()
        val root=host.findViewById<ViewGroup>(android.R.id.content)
        await { (root.find("Аренда")?.width ?: 0)>0 }
        val deck=root.all().filterIsInstance<ScheduleDeck>().single()
        val scroller=deck.getChildAt(0) as android.widget.HorizontalScrollView
        val rail=scroller.getChildAt(0) as ViewGroup
        val first=rail.getChildAt(0)
        val width=rail.getChildAt(1).left-first.left
        Touch(root,rail.getChildAt(1)).apply {
            send(MotionEvent.ACTION_DOWN)
            send(MotionEvent.ACTION_MOVE,dx=-45.dp)
            send(MotionEvent.ACTION_MOVE,dx=-90.dp)
            ui.idleFor(Duration.ofMillis(800))
            assertNull(host.tileFocus)
            assertTrue(scroller.scrollX>0)
            send(MotionEvent.ACTION_UP,dx=-90.dp)
            finish()
        }
        scroller.scrollTo(0,0)
        Touch(root,first).apply {
            hold()
            assertSame(first,host.tileFocus?.source)
            assertNull(root.find("Переместить"))
            capture(root,"payment-menu")
            send(MotionEvent.ACTION_MOVE,dx=width)
            send(MotionEvent.ACTION_UP,dx=width)
            finish()
            assertSame(first,rail.getChildAt(1))
            assertEquals(0,scroller.scrollX)
        }
        root.click("Развернуть регулярные операции")
        ui.idleFor(Duration.ofMillis(330))
        val grid=deck.getChildAt(1) as ViewGroup
        val row=grid.getChildAt(1) as ViewGroup
        val picked=grid.find("Интернет")!!.parent as View
        Touch(root,picked).apply {
            hold()
            val dy=row.top-grid.getChildAt(0).top
            send(MotionEvent.ACTION_MOVE,dy=dy)
            send(MotionEvent.ACTION_UP,dy=dy)
            finish()
            assertSame(picked,row.getChildAt(1))
            assertSame(first,rail.getChildAt(3))
        }
        controller.pause().stop().destroy()
    }

    @Test fun singleTileAndAccessibleOrder() {
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            db.saveSchedule(Schedule("Интернет",db.categories().first(),450.toBigDecimal(),java.time.LocalDate.now()))
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val host=controller.get()
        val root=host.findViewById<ViewGroup>(android.R.id.content)
        await { (root.find("Интернет")?.width ?: 0)>0 }
        Touch(root,root.find("Интернет")!!.parent as View).apply {
            hold()
            send(MotionEvent.ACTION_MOVE,dx=70.dp)
            send(MotionEvent.ACTION_UP,dx=70.dp)
            finish()
            assertNull(root.find("Переместить"))
            assertTrue(root.find("Удалить шаблон")!!.isShown)
        }
        host.onBackPressed()
        assertNull(host.tileFocus)
        root.click("Настройки")
        await { root.find("Внешний вид")!=null }
        ui.idleFor(Duration.ofMillis(200))
        assertNull(root.find("Порядок плиток"))
        assertEquals(1f,host.content.getChildAt(0).alpha)
        assertEquals(0f,host.content.getChildAt(0).translationX)
        controller.pause().stop().destroy()
    }

    @Test fun recoveryKeyConfirmation() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val host=controller.get()
        val key=keyText(ByteArray(32){ it.toByte() })
        var done=false
        host.recoveryDialog(key) { done=true }
        val confirm=dialogRoot.find("Я сохранил ключ")!!
        assertFalse(confirm.isEnabled)
        assertNotNull(dialogRoot.find(key.takeLast(6)))
        dialogRoot.click("Скопировать ключ")
        assertEquals(key,host.getSystemService(android.content.ClipboardManager::class.java)
            .primaryClip!!.getItemAt(0).text.toString())
        val field=dialogRoot.all().filterIsInstance<EditText>().first()
        field.setText("000000")
        assertFalse(confirm.isEnabled)
        field.setText(key.takeLast(6))
        assertTrue(confirm.isEnabled)
        dialogRoot.click("Я сохранил ключ")
        assertTrue(done)
        controller.pause().stop().destroy()
    }

    @Test fun balanceDecorations() {
        for((amount,expected) in listOf("-1" to Decoration.WEB, "9999.99" to Decoration.WEB,
            "10000" to Decoration.COINS,"49999.99" to Decoration.COINS,"50000" to Decoration.CROWN,
            "59999.99" to Decoration.CROWN,"60000" to Decoration.DIAMONDS)) {
            assertEquals(expected,decoration(amount.toBigDecimal(),true,false))
            assertEquals(Decoration.NONE,decoration(amount.toBigDecimal(),true,true))
            assertEquals(Decoration.NONE,decoration(amount.toBigDecimal(),false,false))
        }
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            db.saveCard(Card(0,"Тинькофф","6170"),true)
            val cat=db.categories().first { it.kind==Kind.INCOME }
            db.saveEntry(Entry(0,cat,"160730.76".toBigDecimal(),LocalDateTime.now()))
            for((n,style) in listOf(115 to Design.BAG,110 to Design.CHEST,105 to Design.PIG)) {
                db.deposit(db.addGoal(style.title,"100",style),n.toString())
            }
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val root=controller.get().findViewById<View>(android.R.id.content)
        fun level()=root.all().filterIsInstance<BalanceFrame>().firstOrNull()?.level
        await { level()==Decoration.DIAMONDS }
        capture(root,"wealth")
        Appearance.apple=true
        root.invalidate()
        capture(root,"wealth-apple")
        Appearance.apple=false
        root.click("Скрыть суммы")
        await { level()==Decoration.NONE }
        root.click("Показать суммы")
        await { level()==Decoration.DIAMONDS }
        root.click("Настройки")
        await { root.find("Визуализация накоплений")!=null }
        val toggle=root.find("Визуализация накоплений") as android.widget.Switch
        assertTrue(toggle.isChecked)
        toggle.performClick()
        assertFalse(toggle.isChecked)
        assertFalse(controller.get().showDecor)
        root.click("Финансы")
        await { level()==Decoration.NONE }
        root.click("Цели")
        await { root.find("105%")!=null }
        capture(root,"coin-order")
        controller.pause().stop().destroy()
    }

    @Test fun noSeamAtTwelve() {
        for(ratio in listOf(2.6f,8234.56f/3000f)) {
            val bitmap=Bitmap.createBitmap(240,240,Bitmap.Config.ARGB_8888)
            val brush=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                style=android.graphics.Paint.Style.STROKE
                strokeWidth=24f
                strokeCap=android.graphics.Paint.Cap.ROUND
            }
            Canvas(bitmap).progressLaps(android.graphics.RectF(30f,30f,210f,210f),brush,ratio,
                0xff888888.toInt(),0xffeeeeee.toInt(),0xff333333.toInt())
            val before=android.graphics.Color.red(bitmap.getPixel(116,30))
            val after=android.graphics.Color.red(bitmap.getPixel(124,30))
            assertTrue(before>220 && kotlin.math.abs(after-before)<10)
            assertTrue(android.graphics.Color.red(bitmap.getPixel(120,210))<130)
        }
    }

    @Test fun extraLaps() {
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            for(n in listOf(325,150,260)) {
                db.deposit(db.addGoal("Цель $n","100",Design.CIRCLE),n.toString())
            }
            val cat=db.categories().first { it.name=="Кафе" }
            db.saveCategory(cat,java.time.YearMonth.now(),3000.toBigDecimal())
            db.saveEntry(Entry(0,cat,"8234.56".toBigDecimal(),LocalDateTime.now()))
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val root=controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Покупки")!=null }
        capture(root,"extra-limit")
        root.click("Цели")
        await { root.find("325%")!=null }
        capture(root,"extra-laps")
        controller.pause().stop().destroy()
    }

    @Test fun statusBarMatchesDrawerAfterScrollingBack() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val host=controller.get()
        val root=host.content.parent as ViewGroup
        await { root.find("Уведомления")!=null }
        root.setPadding(0,32.dp,0,0)
        val exact=View.MeasureSpec.EXACTLY
        root.measure(View.MeasureSpec.makeMeasureSpec(393.dp,exact),View.MeasureSpec.makeMeasureSpec(480.dp,exact))
        root.layout(0,0,393.dp,480.dp)
        val scroll=host.content.getChildAt(0) as ScrollView
        val image=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(image)
        repeat(2) {
            scroll.scrollTo(0,200.dp)
            assertTrue(scroll.scrollY>48.dp)
            root.draw(canvas)
            assertNotEquals(noticeTint,image.getPixel(60.dp,15.dp))
            scroll.scrollTo(0,0)
            root.draw(canvas)
            assertEquals(noticeTint,image.getPixel(60.dp,15.dp))
            assertEquals(noticeTint,image.getPixel(60.dp,48.dp))
        }
        image.recycle()
        controller.pause().stop().destroy()
    }

    private fun View.pull(action:Int,y:Int) {
        val now=SystemClock.uptimeMillis()
        val e=MotionEvent.obtain(now,now,action,80f,y.dp.toFloat(),0)
        dispatchTouchEvent(e)
        e.recycle()
    }

    @Test fun curtainTracksTheHandleAndClosesOverTheSamePage() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val host=controller.get()
        val root=host.findViewById<View>(android.R.id.content)
        await { root.find("Уведомления")!=null }
        val home=host.content.getChildAt(0)
        val strip=host.noticeDrawer!!.strip
        strip.pull(MotionEvent.ACTION_DOWN,10)
        strip.pull(MotionEvent.ACTION_MOVE,188)
        capture(root,"curtain-drag")
        val layer=host.content.getChildAt(1) as ViewGroup
        assertEquals(226.dp.toFloat(),layer.height+layer.translationY,1f)
        assertEquals(0f,layer.translationY+layer.getChildAt(0).translationY,.1f)
        assertEquals(0,home.scrollY)
        strip.pull(MotionEvent.ACTION_CANCEL,188)
        ui.idleFor(Duration.ofMillis(320))
        assertEquals(1,host.content.childCount)
        root.click("Уведомления")
        ui.idleFor(Duration.ofMillis(320))
        val close=root.find("Закрыть")!!.parent as View
        close.pull(MotionEvent.ACTION_DOWN,200)
        close.pull(MotionEvent.ACTION_MOVE,135)
        assertEquals(-65.dp.toFloat(),host.content.getChildAt(1).translationY,1f)
        close.pull(MotionEvent.ACTION_UP,135)
        ui.idleFor(Duration.ofMillis(320))
        assertFalse(host.noticesOpen)
        assertSame(home,host.content.getChildAt(0))
        assertEquals(1,host.content.childCount)
        root.click("Уведомления")
        ui.idleFor(Duration.ofMillis(320))
        host.onBackPressed()
        ui.idleFor(Duration.ofMillis(320))
        assertEquals(1,host.content.childCount)
        controller.pause().stop().destroy()
    }

    @Test fun paymentsScrollAndExpand() {
        val ctx=RuntimeEnvironment.getApplication()
        Ledger(ctx).use { db ->
            val expense=db.categories().first()
            val today=java.time.LocalDate.now()
            for((i,pair) in listOf("Интернет" to 650,"Аренда" to 25000,"Музыка" to 299,"Фитнес" to 1900,
                "Связь" to 450,"Квартира" to 5200).withIndex()) {
                db.saveSchedule(Schedule(pair.first,expense,pair.second.toBigDecimal(),today.plusDays(i+1L)))
            }
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val host=controller.get()
        val root=host.findViewById<View>(android.R.id.content)
        await { root.find("Развернуть регулярные операции")!=null }
        assertNull(root.find("Все"))
        capture(root,"payments-rail")
        val deck=root.all().filterIsInstance<ScheduleDeck>().single()
        val initial=deck.height
        val scroller=deck.getChildAt(0) as android.widget.HorizontalScrollView
        val tiles=scroller.getChildAt(0) as ViewGroup
        assertEquals(6,tiles.childCount)
        assertTrue(initial>=90.dp)
        assertTrue(tiles.getChildAt(1).right<deck.width)
        assertTrue(tiles.getChildAt(2).left<deck.width && tiles.getChildAt(2).right>deck.width)
        assertTrue(scroller.canScrollHorizontally(1))
        scroller.scrollTo(120.dp,0)
        assertTrue(scroller.canScrollHorizontally(-1))
        val grip=deck.handle
        grip.pull(MotionEvent.ACTION_DOWN,12)
        grip.pull(MotionEvent.ACTION_MOVE,62)
        capture(root,"payments-partial")
        assertEquals(initial+50.dp,deck.height)
        grip.pull(MotionEvent.ACTION_UP,62)
        ui.idleFor(Duration.ofMillis(320))
        assertNull(root.find("Свернуть"))
        capture(root,"payments-grid")
        assertTrue(deck.height>=initial*3)
        assertEquals(3,(deck.getChildAt(1) as ViewGroup).childCount)
        assertEquals(0,(host.content.getChildAt(0) as ScrollView).scrollY)
        grip.pull(MotionEvent.ACTION_DOWN,80)
        grip.pull(MotionEvent.ACTION_MOVE,12)
        grip.pull(MotionEvent.ACTION_UP,12)
        ui.idleFor(Duration.ofMillis(320))
        assertEquals(initial,deck.height)
        assertEquals(120.dp,scroller.scrollX)
        root.click("Развернуть регулярные операции")
        ui.idleFor(Duration.ofMillis(320))
        assertTrue(deck.height>initial)
        root.click("Свернуть регулярные операции")
        ui.idleFor(Duration.ofMillis(320))
        assertEquals(initial,deck.height)
        controller.pause().stop().destroy()
    }

    @Test fun thirdPaymentHintRevealsOneRowAndReturns() {
        val ctx=RuntimeEnvironment.getApplication()
        Ledger(ctx).use { db ->
            val expense=db.categories().first()
            listOf("Интернет","Аренда","Музыка").forEachIndexed { index,title ->
                db.saveSchedule(Schedule(title,expense,650.toBigDecimal(),
                    java.time.LocalDate.now().plusDays(index+1L)))
            }
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val host=controller.get()
        val root=host.findViewById<View>(android.R.id.content)
        await { root.find("Развернуть регулярные операции")!=null }
        val original=root.all().filterIsInstance<ScheduleDeck>().single()
        assertEquals(1,original.childCount)
        // Advance the frame clock explicitly to observe both halves of the hint.
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
        try {
            host.scheduleHint=true
            host.refresh(true)
            await { root.all().filterIsInstance<ScheduleDeck>().singleOrNull()?.let { it!==original }==true }
            val deck=root.all().filterIsInstance<ScheduleDeck>().single()
            ui.idleFor(Duration.ofMillis(30))
            val rail=deck.getChildAt(0) as android.widget.HorizontalScrollView
            val base=rail.height
            assertTrue(base>0)
            repeat(30) { ui.idleFor(Duration.ofMillis(25)) }
            val halfway=deck.height
            assertTrue("base=$base, halfway=$halfway",halfway in (base+25.dp)..(base+75.dp))
            repeat(30) { ui.idleFor(Duration.ofMillis(25)) }
            val grid=deck.getChildAt(1) as ViewGroup
            assertEquals(2,grid.childCount)
            assertTrue(grid.find("Музыка")!!.isShown)
            assertEquals(grid.height.toFloat(),deck.height.toFloat(),2f)
            assertNull(root.find("Свернуть"))
            repeat(30) { ui.idleFor(Duration.ofMillis(25)) }
            assertEquals(halfway.toFloat(),deck.height.toFloat(),10.dp.toFloat())
            ui.idleFor(Duration.ofMillis(830))
            assertEquals(base,deck.height)
            assertFalse(grid.isShown)
            assertTrue(rail.canScrollHorizontally(1))
            assertFalse(host.scheduleHint)
        } finally {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            controller.pause().stop().destroy()
        }
    }

    @Test fun financeScheduleFromHistory() {
        val ctx=RuntimeEnvironment.getApplication()
        val now=LocalDateTime.now()
        Ledger(ctx).use { db ->
            val expense=db.categories().first()
            val salary=db.categories().first { it.kind==Kind.INCOME && !it.debt }
            db.saveEntry(Entry(0,salary,96000.toBigDecimal(),now.minusDays(4),comment="Зарплата"))
            listOf("Интернет" to 650,"Аренда" to 25000,"Фитнес" to 1900).forEachIndexed { index,(title,value) ->
                db.saveEntry(Entry(0,expense,value.toBigDecimal(),now.minusDays(index+1L),comment=title,card="Основная"))
            }
            db.saveSchedule(Schedule("Связь",expense,450.toBigDecimal(),now.toLocalDate().plusDays(2)))
            db.saveSchedule(Schedule("Музыка",expense,299.toBigDecimal(),now.toLocalDate().plusDays(7)))
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val host=controller.get()
        val root=host.findViewById<View>(android.R.id.content)
        await { root.find("Музыка")!=null }
        capture(root,"finance-repeats")
        root.click("Добавить регулярную операцию")
        await { dialogRootOrNull()!=null && dialogRoot.find("Интернет")!=null }
        capture(dialogRoot,"repeat-history")
        dialogRoot.click("Аренда")
        assertNotNull(dialogRoot.find("Повторять платёж · 25 000 ₽"))
        dialogRoot.click("Вручную")
        capture(dialogRoot,"repeat-manual")
        dialogRoot.click("Из истории")
        assertNotNull(dialogRoot.find("Повторять платёж · 25 000 ₽"))
        dialogRoot.click("Найти операцию")
        dialogRoot.all().filterIsInstance<EditText>().first().setText("зарп")
        ui.idleFor(Duration.ofMillis(240))
        await { dialogRoot.find("Зарплата")!=null }
        dialogRoot.click("Зарплата")
        assertNotNull(dialogRoot.find("Повторять платёж · 96 000 ₽"))
        dialogRoot.click("Интернет")
        dialogRoot.click("Повторять платёж · 650 ₽")
        await { dialogRootOrNull()==null && root.find("Развернуть регулярные операции")!=null }
        assertNull(root.find("Все"))
        assertFalse(root.find("Регулярные операции")!!.performClick())
        assertNull(dialogRootOrNull())
        Ledger(ctx).use { db ->
            val added=db.schedules().single { it.title=="Интернет" }
            assertEquals("Основная",added.card)
            assertFalse(added.automatic)
            assertEquals(4,db.history().size)
            assertEquals(now.minusDays(1).toLocalDate().plusMonths(1),added.due)
        }
        host.privacy.setHidden(true)
        await { root.find("450 ₽")==null && root.find("Музыка")!=null }
        root.click("Добавить регулярную операцию")
        await { dialogRootOrNull()!=null }
        assertNotNull(dialogRoot.find("Создать повтор"))
        assertNull(dialogRoot.find("650 ₽"))
        dialogRoot.click("Закрыть")
        controller.pause().stop().destroy()
    }

    @Test fun financeScheduleSubcategories() {
        val ctx=RuntimeEnvironment.getApplication()
        Ledger(ctx).use { db ->
            val mobile=db.categories().single { it.isMobile() }
            db.saveSchedule(Schedule("Связь",mobile,450.toBigDecimal(),LocalDateTime.now().toLocalDate().plusDays(1),subcategory="Билайн"))
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val root=controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Билайн")!=null }
        root.click("Добавить регулярную операцию")
        await { dialogRootOrNull()!=null }
        val fields=dialogRoot.all().filterIsInstance<EditText>().toList()
        fields[0].setText("450")
        fields[1].setText("Связь")
        dialogRoot.click("Категория")
        dialogRoot.click("Расход · Связь")
        dialogRoot.click("Дополнительно")
        dialogRoot.click("Подкатегория")
        await { dialogRoot.find("МТС")!=null }
        for(operator in listOf("Билайн","МегаФон","T2","Yota","Т-Мобайл","СберМобайл","Ростелеком"))
            assertNotNull(dialogRoot.find(operator))
        capture(dialogRoot,"repeat-picker")
        dialogRoot.click("МТС")
        capture(dialogRoot,"repeat-sub")
        dialogRoot.click("Создать платёж")
        await { root.find("МТС")!=null && root.find("Билайн")!=null }
        capture(root,"repeat-providers")
        assertNull(root.find("Развернуть регулярные операции"))
        root.click("МТС")
        await { dialogRootOrNull()!=null && dialogRoot.find("Сохранить шаблон")!=null }
        dialogRoot.click("Дополнительно")
        assertNotNull(dialogRoot.find("МТС"))
        dialogRoot.click("Категория")
        dialogRoot.click("Расход · Прочее")
        assertNotNull(dialogRoot.find("Без подкатегории"))
        dialogRoot.click("Закрыть")
        root.click("МТС")
        await { dialogRootOrNull()!=null && dialogRoot.find("Удалить шаблон")!=null }
        dialogRoot.click("Удалить шаблон")
        dialogRoot.click("Удалить")
        await { root.find("МТС")==null && root.find("Билайн")!=null }
        ui.idleFor(Duration.ofMillis(300))
        assertNull(dialogRootOrNull())
        controller.pause().stop().destroy()
    }

    @Test fun financeScheduleEmptyAndManual() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val root=controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Добавить регулярную операцию")!=null }
        capture(root,"repeat-empty")
        root.click("Добавить регулярную операцию")
        await { dialogRootOrNull()!=null }
        assertNull(dialogRoot.find("Из истории"))
        val fields=dialogRoot.all().filterIsInstance<EditText>().toList()
        fields[0].setText("550")
        fields[1].setText("Интернет")
        dialogRoot.click("Каждый месяц")
        dialogRoot.click("Каждую неделю")
        dialogRoot.click("Создать платёж")
        await { root.find("Интернет")!=null }
        root.click("Интернет")
        await { dialogRootOrNull()!=null && dialogRoot.find("Сохранить шаблон")!=null }
        assertNotNull(dialogRoot.find("Каждую неделю"))
        dialogRoot.click("Закрыть")
        root.click("Настройки")
        await { root.find("Безопасность")!=null }
        assertNull(root.find("Регулярные операции"))
        controller.pause().stop().destroy()
    }

    @Test fun manageScheduleFromNotice() {
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            db.saveSchedule(Schedule("Интернет",db.categories().first(),450.toBigDecimal(),
                java.time.LocalDate.now().plusDays(3),subscription=true))
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val root=controller.get().findViewById<View>(android.R.id.content)
        await { root.find("1 новое уведомление")!=null }
        root.click("1 новое уведомление")
        ui.idleFor(Duration.ofMillis(320))
        capture(root,"schedule-notice")
        root.click("Интернет")
        await { dialogRootOrNull()!=null && dialogRoot.find("Сохранить шаблон")!=null }
        capture(dialogRoot,"schedule-edit")
        dialogRoot.click("Сохранить шаблон")
        await { dialogRootOrNull()==null && root.find("Интернет")!=null }
        ui.idleFor(Duration.ofMillis(300))
        assertNull(dialogRootOrNull())
        controller.pause().stop().destroy()
    }

    @Test fun emptyInboxAndAccountDeposit() {
        val ctx=RuntimeEnvironment.getApplication()
        Ledger(ctx).use { db ->
            val g=db.addGoal("Дом","100")
            db.deposit(g,"280")
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val root=controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Уведомления")!=null }
        root.click("Уведомления")
        ui.idleFor(Duration.ofMillis(320))
        assertNotNull(root.find("Здесь пока ничего нет"))
        capture(root,"empty-notices")
        root.click("Закрыть")
        await { root.find("Покупки")!=null }
        root.click("Цели")
        await { root.find("Пополнить")!=null }
        capture(root,"pile")
        assertEquals(root.find("Пополнить")!!.top,root.find("Снять")!!.top)
        assertTrue(kotlin.math.abs(root.find("Пополнить")!!.width-root.find("Снять")!!.width)<=1)
        root.click("Пополнить")
        dialogRoot.click("Со счёта")
        dialogRoot.all().filterIsInstance<EditText>().first().setText("20")
        capture(dialogRoot,"transfer-goal")
        dialogRoot.click("Перевести на цель")
        await { root.find("300%")!=null }
        root.openHistoryCard()
        await { root.find("На цель «Дом»")!=null }
        capture(root,"transfer-entry")
        root.click("Цели")
        await { root.find("Снять")!=null }
        root.click("Снять")
        dialogRoot.all().filterIsInstance<EditText>().first().setText("10")
        capture(dialogRoot,"withdraw")
        dialogRoot.click("Забрать")
        await { root.find("290%")!=null }
        controller.pause().stop().destroy()
    }

    @Test fun dragPinnedGoals() {
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            db.togglePin(db.addGoal("Дом","100"))
            db.togglePin(db.addGoal("Море","100"))
            db.addGoal("Авто","100")
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val root=controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Покупки")!=null }
        root.click("Цели")
        await { root.find("Море")!=null }
        capture(root,"pinned")
        val box=root.find("Море")!!.parent.parent as View
        val list=box.parent as ViewGroup
        assertSame(box,list.getChildAt(0))
        val now=SystemClock.uptimeMillis()
        fun touch(action:Int,y:Float) {
            val event=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,30f,y,0)
            box.dispatchTouchEvent(event)
            event.recycle()
        }
        touch(MotionEvent.ACTION_DOWN,30f)
        assertTrue(box.performLongClick())
        touch(MotionEvent.ACTION_MOVE,box.height+35f)
        touch(MotionEvent.ACTION_UP,box.height+35f)
        ui.idleFor(Duration.ofMillis(320))
        assertSame(box,list.getChildAt(1))
        root.click("Финансы")
        await { root.find("Покупки")!=null }
        root.click("Цели")
        await { root.all().any { it is GoalOrder } }
        val order=root.all().filterIsInstance<GoalOrder>().single()
        assertNotNull(order.getChildAt(0).find("Дом"))
        assertNotNull(order.getChildAt(2).find("Авто"))
        controller.pause().stop().destroy()
    }

    @Test fun goalFlow() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val root=controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Покупки")!=null }
        root.click("Цели")
        await { root.find("Добавить цель")!=null }
        assertNull(root.find("История"))
        root.click("Добавить цель")
        val fields=dialogRoot.all().filterIsInstance<EditText>().toList()
        fields[0].setText("Путешествие")
        fields[1].setText("50000")
        fields[2].setText("На билеты и жильё")
        assertNotNull(dialogRoot.find("Калькулятор"))
        capture(dialogRoot,"picker-first")
        fun swipePicker() {
            assertNull(dialogRoot.find("Следующий дизайн"))
            assertNull(dialogRoot.find("Предыдущий дизайн"))
            val track=dialogRoot.find("Свинка")!!.parent.parent as View
            val now=SystemClock.uptimeMillis()
            for((action,x) in listOf(MotionEvent.ACTION_DOWN to 130, MotionEvent.ACTION_MOVE to 30, MotionEvent.ACTION_UP to 30)) {
                val event=MotionEvent.obtain(now,now,action,x.dp.toFloat(),30f,0)
                track.dispatchTouchEvent(event)
                event.recycle()
            }
            ui.idleFor(Duration.ofMillis(250))
        }
        swipePicker()
        capture(dialogRoot,"goal-design")
        dialogRoot.click("Создать цель")
        await { root.find("Путешествие")!=null }
        root.click("Пополнить")
        dialogRoot.all().filterIsInstance<EditText>().first().setText("30000")
        dialogRoot.click("Отложить")
        await { root.find("60%")!=null }
        assertNotNull(root.find("На билеты и жильё"))
        assertNotNull(root.find("Сундук"))
        capture(root,"goals")
        for(style in listOf("Мешок","Круг","Свинка")) {
            root.click("Изменить цель · Путешествие")
            val note=dialogRoot.all().filterIsInstance<EditText>().first { it.hint=="Комментарий" }
            note.setText("Поездка летом")
            capture(dialogRoot,"edit-picker")
            val picker=dialogRoot.find("Свинка")!!.parent.parent as View
            val now=SystemClock.uptimeMillis()
            for(action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event=MotionEvent.obtain(now,now,action,picker.width*.92f,30f,0)
                picker.dispatchTouchEvent(event)
                event.recycle()
            }
            ui.idleFor(Duration.ofMillis(250))
            dialogRoot.click("Сохранить")
            await { dialogRootOrNull()==null && root.find(style)!=null }
            assertNotNull(root.find("60%"))
            assertNotNull(root.find("Поездка летом"))
            capture(root,"goal-"+Design.entries.first { it.title==style }.name)
        }
        root.click("Закрепить · Путешествие")
        await { root.find("Открепить · Путешествие")!=null }
        root.click("Пополнить")
        assertNotNull(dialogRoot.find("Калькулятор"))
        dialogRoot.all().filterIsInstance<EditText>().first().setText("40000")
        dialogRoot.click("Отложить")
        await { root.find("140%")!=null }
        capture(root,"extra-coins")
        root.click("Пополнения · Путешествие")
        assertNotNull(dialogRoot.find("30 000 ₽"))
        dialogRoot.click("Закрыть")
        root.click("Настройки")
        await { root.find("Ровно · Версия 2.1.9")!=null }
        controller.pause().stop().destroy()
    }

    @Test fun noticeKeepsAmountTogether() {
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val cat=db.categories().first { it.debt && it.kind==Kind.EXPENSE }
            db.saveDebtMovement(Entry(0,cat,1000.toBigDecimal(),LocalDateTime.now()),"Александр Спирин",java.time.LocalDate.now().plusDays(1))
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val root=controller.get().findViewById<View>(android.R.id.content)
        await { root.find("1 новое уведомление")!=null }
        root.click("1 новое уведомление")
        ui.idleFor(Duration.ofMillis(320))
        capture(root,"notice-amount")
        val detail=root.all().filterIsInstance<TextView>().first { it.text.contains("Спирин") }
        assertEquals(1,detail.lineCount)
        assertTrue(detail.text.endsWith("1\u00a0000\u00a0₽"))
        controller.pause().stop().destroy()
    }

    @Test fun inboxRoutesToBackupAndDebt() {
        val ctx=RuntimeEnvironment.getApplication()
        ctx.copies.edit().putLong("since",System.currentTimeMillis()-DAY_MS-500).commit()
        Ledger(ctx).use { db ->
            val cat=db.categories().first { it.debt && it.kind==Kind.EXPENSE }
            db.saveDebtMovement(Entry(0,cat,300.toBigDecimal(),LocalDateTime.now()),"Анна",java.time.LocalDate.now())
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val root=controller.get().findViewById<View>(android.R.id.content)
        await { root.find("2 новых уведомления")!=null }
        capture(root,"inbox-strip")
        root.click("2 новых уведомления")
        await { root.find("Сохраните данные")!=null }
        ui.idleFor(Duration.ofMillis(300))
        capture(root,"inbox")
        root.click("Сохраните данные")
        await { root.find("Создать копию")!=null }
        capture(root,"backup")
        root.click("Финансы")
        await { root.find("Уведомления")!=null }
        val strip=root.find("Уведомления")!!.parent as View
        val start=SystemClock.uptimeMillis()
        fun drag(action:Int,y:Int) {
            val event=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,40f,y.dp.toFloat(),0)
            strip.dispatchTouchEvent(event)
            event.recycle()
        }
        drag(MotionEvent.ACTION_DOWN,8)
        drag(MotionEvent.ACTION_MOVE,60)
        val layer=controller.get().content.getChildAt(1)
        assertTrue(layer.translationY<0 && layer.translationY > -controller.get().content.height)
        drag(MotionEvent.ACTION_UP,70)
        ui.idleFor(Duration.ofMillis(320))
        assertTrue(controller.get().noticesOpen)
        await { root.find("Забрать долг")!=null }
        root.click("Забрать долг")
        await { dialogRootOrNull()!=null && dialogRoot.find("Анна")!=null }
        dialogRoot.click("Закрыть")
        controller.pause().stop().destroy()
    }

    @Test fun switchAppearanceAndShowRing() {
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val cats = db.categories()
            for ((i, value) in listOf(9296,6967,3558,2669,1940,1100).withIndex()) {
                db.saveEntry(Entry(0,cats[listOf(0,1,5,3,2,4)[i]],value.toBigDecimal(),LocalDateTime.now()))
            }
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        assertFalse(bankTheme)
        assertNull(root.find("История операций"))
        root.click("Настройки")
        await { root.find("Тёмная") != null }
        val settingsScroll = root.all().filterIsInstance<ScrollView>().first()
        settingsScroll.scrollTo(0, 360.dp)
        val position = settingsScroll.scrollY
        assertTrue(position > 0)
        repeat(3) {
            (root.find("Значки магазинов") as android.widget.Switch).performClick()
            assertFalse(host.preferences.storeIcons)
            root.click("Тёмная")
            (root.find("Значки магазинов") as android.widget.Switch).performClick()
            assertTrue(host.preferences.storeIcons)
            root.click("Ровно")
        }
        ui.idle()
        assertSame(settingsScroll, root.all().filterIsInstance<ScrollView>().first())
        assertEquals(position, settingsScroll.scrollY)
        val apple = root.find("Apple")
        if (apple != null) {
            root.click("Apple")
            assertTrue((apple.parent as View).isSelected)
            root.click("Система")
            assertFalse(Appearance.apple)
            root.click("Apple")
            assertTrue(host.styledEmoji("🛒", 32f) is android.text.Spanned)
        }
        val old = root.find("Тёмная")
        root.click("Тёмная")
        await { root.find("Тёмная") !== old && root.find("Тёмная")?.isSelected == true }
        root.all().filterIsInstance<ScrollView>().first().scrollTo(0, 360.dp)
        capture(root,"bank-theme")
        root.click("Финансы")
        await { root.find("Покупки") != null }
        capture(root,"bank-home")
        root.click("Аналитика")
        await { root.all().any { it is Ring } }
        assertNull(root.find("История операций"))
        capture(root,"bank-analytics")
        val scroll = root.all().filterIsInstance<ScrollView>().first()
        scroll.scrollTo(0, 330.dp)
        capture(root,"bank-ring")
        root.openHistoryCard()
        await { root.find("Поиск в истории") != null }
        capture(root,"bank-history")
        controller.pause().stop().destroy()
        val next = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertTrue(bankTheme)
        assertEquals(apple != null, Appearance.apple)
        next.get().applyAppearance(false)
        assertFalse(bankTheme)
        next.pause().stop().destroy()
    }

    private fun accelerometer(): org.robolectric.shadows.ShadowSensorManager {
        val manager = RuntimeEnvironment.getApplication().getSystemService(android.hardware.SensorManager::class.java)
        return shadowOf(manager).apply {
            addSensor(org.robolectric.shadows.ShadowSensor.newInstance(android.hardware.Sensor.TYPE_ACCELEROMETER))
        }
    }

    @Test fun loginSetupLockAndDisable() {
        accelerometer()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        val prefs = host.getSharedPreferences("access", 0)
        val key = javax.crypto.spec.SecretKeySpec(ByteArray(32) { it.toByte() }, "HmacSHA256")
        var now = 100000L
        host.access.store = PinStore(prefs, { key }, { now })
        fun pin(digits: String) = digits.forEach { root.click(it.toString()) }
        await { root.find("Покупки") != null }
        root.click("Настройки")
        await { root.find("Установить PIN-код") != null }
        capture(root, "privacy-settings")
        root.click("Установить PIN-код")
        pin("102039")
        pin("102038")
        assertFalse(host.access.store.enabled)
        pin("102039")
        pin("102039")
        await { root.find("Изменить PIN-код") != null }
        assertFalse(prefs.all.values.any { it.toString().contains("102039") })
        root.click("Изменить PIN-код")
        pin("102039")
        pin("222333")
        pin("222333")
        root.click("Добавить карту")
        val bank = dialogRoot.all().filterIsInstance<EditText>().first()
        bank.setText("Тест")
        controller.pause().stop()
        assertTrue(host.access.blocking)
        assertFalse(bank.isShown)
        controller.restart().start().resume().visible()
        capture(root, "pin-entry")
        repeat(5) { pin("102039") }
        assertEquals(30L, host.access.store.remaining)
        pin("222333")
        assertTrue(host.access.blocking)
        now += 31000
        pin("222333")
        assertFalse(host.access.blocking)
        assertEquals("Тест",bank.value)
        assertTrue(bank.isShown)
        dialogRoot.click("Закрыть")
        controller.pause().stop().destroy()
        val fresh = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = fresh.get()
        activity.access.store = PinStore(prefs, { key }, { now })
        val next = activity.findViewById<View>(android.R.id.content)
        assertNull(next.find("Покупки"))
        assertTrue(activity.access.blocking)
        "222333".forEach { next.click(it.toString()) }
        await { next.find("Покупки") != null }
        next.click("Настройки")
        await { next.find("Отключить PIN-код") != null }
        next.click("Отключить PIN-код")
        "222333".forEach { next.click(it.toString()) }
        await { next.find("Установить PIN-код") != null }
        assertFalse(activity.access.store.enabled)
        fresh.pause().stop().destroy()
    }

    @Test fun accelerometerTogglesOncePerFlip() {
        val sensors = accelerometer()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        assertFalse(sensors.hasListener(host.privacy))
        host.privacy.configure(true)
        assertTrue(sensors.hasListener(host.privacy))
        fun move(at: Long, z: Float) {
            val event = org.robolectric.shadows.ShadowSensorManager.createSensorEvent(3)
            event.values[2] = z
            event.timestamp = at
            sensors.sendSensorEventToListeners(event)
        }
        move(10L, -9.81f)
        assertFalse(host.privacy.hidden)
        move(500000020L, -9.81f)
        await { root.find("Показать суммы") != null }
        move(1100000020L, -9.81f)
        move(1700000020L, -9.81f)
        assertTrue(host.privacy.hidden)
        move(1800000020L, 9.81f)
        assertTrue(host.privacy.hidden)
        move(2000000020L, -9.81f)
        move(2500000020L, -9.81f)
        await { root.find("Скрыть суммы") != null }
        assertFalse(host.privacy.hidden)
        assertTrue(sensors.hasListener(host.privacy))
        controller.pause().stop()
        assertFalse(sensors.hasListener(host.privacy))
        controller.destroy()
    }

    @Test fun balanceConcealAndFlip() {
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            db.saveEntry(Entry(0,db.categories().first(),355.toBigDecimal(),LocalDateTime.now()))
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("355 ₽") != null }
        val privacy = host.privacy
        val down = floatArrayOf(0f,0f,-9.8f)
        assertFalse(privacy.faceDown(down, 0))
        assertFalse(privacy.faceDown(floatArrayOf(0f,0f,9.8f), 500000000L))
        assertFalse(privacy.faceDown(down, 600000000L))
        assertTrue(privacy.faceDown(down, 1100000000L))
        root.click("Скрыть суммы")
        await { root.find("Показать суммы") != null }
        capture(root,"hidden-balance")
        assertNull(root.find("355 ₽"))
        assertNotNull(root.find("•••• ₽"))
        root.openHistoryCard()
        await { root.find("Поиск в истории") != null }
        assertNotNull(root.find("Показать суммы"))
        root.click("Аналитика")
        await { root.find("Категории") != null }
        assertNull(root.find("355 ₽"))
        root.click("Показать суммы")
        await { root.find("355 ₽") != null }
        controller.pause().stop().destroy()
    }

    @Test fun oldConsentNeverQueuesExistingImages() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("receipt_consent",0).edit().putString("manual_share_v1","prior").commit()
        val old = File(File(ctx.noBackupFilesDir,"samples").apply { mkdirs() },
            "sample-${java.util.UUID.randomUUID()}.jpg").apply { writeText("old") }
        val collection = TrainingPhotos(ctx)
        assertFalse(collection.enabled)
        assertTrue(collection.legacy)
        collection.allow()
        collection.resumeUploads()
        assertEquals(Delivery.LOCAL, collection.status(old))
        assertTrue(ctx.getSystemService(android.app.job.JobScheduler::class.java).allPendingJobs.isEmpty())
        collection.revoke()
    }

    @Test fun singleLineTBankAndParticles() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        val balance = "161480.76".toBigDecimal()
        val panel = host.balancePanel(Totals(balance, java.math.BigDecimal.ZERO),balance,"Баланс на конец месяца",Card(1,"Тинькофф","6170"))
        for (dp in listOf(320,360,393)) {
            panel.measure(View.MeasureSpec.makeMeasureSpec((dp-32).dp,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
            panel.layout(0,0,panel.measuredWidth,panel.measuredHeight)
            val value = panel.find(balance.rubles()) as TextView
            assertEquals(1,value.lineCount)
            assertTrue(value.paint.measureText(value.text.toString()) <= value.width)
            assertNotNull(panel.find("История"))
            assertNotNull(panel.find("Скрыть суммы"))
        }
        root.click("Скрыть суммы")
        await { root.find("Показать суммы") != null }
        capture(root,"particles")
        val mask = root.find(HIDDEN_AMOUNT) as Figure
        fun frame(): Bitmap = Bitmap.createBitmap(mask.width,mask.height,Bitmap.Config.ARGB_8888).also { mask.draw(Canvas(it)) }
        val a = frame()
        ui.idleFor(Duration.ofMillis(230))
        assertFalse(a.sameAs(frame()))
        controller.pause().stop().destroy()
    }

    @Test fun consentRetentionAndReceiver() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.click("Настройки")
        val opt = "Использовать фотографии чеков для обучения"
        await { root.find(opt) != null }
        val photos = host.samples
        val image = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        photos.add(null, image)
        assertTrue(photos.files().isEmpty())
        (root.find(opt) as android.widget.Switch).performClick()
        ui.idle()
        assertFalse(dialogRoot.all().filterIsInstance<TextView>().any { it.text.contains("ts.net") })
        capture(dialogRoot, "consent")
        dialogRoot.click("Отмена")
        assertFalse(photos.enabled)
        (root.find(opt) as android.widget.Switch).performClick()
        ui.idle()
        dialogRoot.click("Разрешаю")
        await { root.find("Посмотреть снимки") != null }
        val token = photos.token
        repeat(32) { photos.add(token,image) }
        assertEquals(30, photos.files().size)
        val file = photos.files().first()
        val scheduler = host.getSystemService(android.app.job.JobScheduler::class.java)
        assertEquals(30, scheduler.allPendingJobs.size)
        assertEquals(file, photos.resolve(file.name))
        assertNull(photos.resolve("../"+file.name))
        assertTrue(photos.pending(file, token!!))
        root.click("Посмотреть снимки")
        assertNotNull(dialogRoot.find(Delivery.WAITING.label))
        assertTrue(photos.record(file,token,Delivery.RETRY))
        ui.idle()
        assertNotNull(dialogRoot.find(Delivery.RETRY.label))
        assertTrue(photos.record(file,token,Delivery.SENT))
        ui.idle()
        assertNotNull(dialogRoot.find(Delivery.SENT.label))
        assertFalse(photos.pending(file,token))
        assertFalse(photos.record(file,token,Delivery.RETRY))
        dialogRoot.click("Закрыть")
        (root.find(opt) as android.widget.Switch).performClick()
        ui.idle()
        await { root.find("Посмотреть снимки") == null }
        assertFalse(photos.enabled)
        assertFalse(file.exists())
        assertTrue(scheduler.allPendingJobs.isEmpty())
        assertFalse(photos.record(file,token,Delivery.SENT))
        assertNull(photos.resolve(file.name))
        photos.allow()
        photos.add(token,image)
        assertTrue(photos.files().isEmpty())
        photos.revoke()
        image.recycle()
        controller.pause().stop().destroy()
    }

    @Test @Config(sdk = [32], qualifiers = "ru-rRU-w320dp-h760dp-port-xhdpi")
    fun narrowAnalyticsLabels() {
        val ctx = RuntimeEnvironment.getApplication()
        Ledger(ctx).use { db ->
            db.saveEntry(Entry(0, db.categories().first(), 200.toBigDecimal(), LocalDateTime.now()))
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        val config = android.content.res.Configuration(host.resources.configuration).apply { fontScale = 1.3f }
        @Suppress("DEPRECATION")
        host.resources.updateConfiguration(config, host.resources.displayMetrics)
        root.click("Аналитика")
        await { root.find("Подкатегории") != null }
        val bar = (root.find("Подкатегории")!!.parent as View).parent as View
        bar.measure(View.MeasureSpec.makeMeasureSpec(256.dp, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        bar.layout(0, 0, bar.measuredWidth, bar.measuredHeight)
        for (text in listOf("Категории", "Подкатегории", "Товары")) {
            val label = root.find(text) as TextView
            assertEquals(1, label.lineCount)
            assertTrue(label.paint.measureText(text) <= label.width)
        }
        controller.pause().stop().destroy()
    }

    @Test fun productSymbolsInBothScreens() {
        val items = listOf("Пиво светлое", "Шоколад молочный", "Творожок", "Йогурт", "Презервативы").map {
            Product(it, 1.toBigDecimal(), 50.toBigDecimal())
        }
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val category = db.categories().first { it.name == "Продукты" }
            db.saveEntry(Entry(0, category, 250.toBigDecimal(), LocalDateTime.now(), "Магнит", products = items))
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        fun checkIcons(screen: View) {
            assertNotNull(screen.find("🍺"))
            assertNotNull(screen.find("🍫"))
            assertNotNull(screen.find("🔞"))
            assertEquals(2, screen.all().filterIsInstance<TextView>().count { it.text.toString() == "🥛" })
        }
        await { root.find("Покупки") != null }
        root.click("Аналитика")
        await { root.find("Товары") != null }
        root.click("Товары")
        await { root.find("Творожок") != null }
        checkIcons(root)
        capture(root, "product-symbols")
        root.click("Творожок")
        dialogRoot.click("Перейти к чеку")
        await { dialogRootOrNull() != null && dialogRoot.find("Йогурт") != null }
        checkIcons(dialogRoot)
        dialogRoot.click("Закрыть")
        root.openHistoryCard()
        await { root.find("Поиск в истории") != null && root.find("Магнит") != null }
        root.click("Магнит")
        await { dialogRootOrNull() != null && dialogRoot.find("Творожок") != null }
        checkIcons(dialogRoot)
        capture(dialogRoot, "receipt-symbols")
        dialogRoot.click("Закрыть")
        controller.pause().stop().destroy()
    }

    @Test fun productPricesInAnalyticsAndHistory() {
        val now = LocalDateTime.now()
        val milk = "Молоко 3,2% 900 мл"
        val alias = "Молоко 3,2% 0,9Л"
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val category = db.categories().first { it.name == "Продукты" }
            fun buy(name: String, shop: String, days: Long, price: String) {
                val product = Product(name, 1.toBigDecimal(), price.toBigDecimal())
                db.saveEntry(Entry(0, category, product.cost, now.minusDays(days), shop, products = listOf(product)))
            }
            buy(milk, "Пятёрочка", 95, "79.99")
            buy(milk, "Пятёрочка", 65, "82.99")
            buy(milk, "Пятёрочка", 32, "89.99")
            buy(milk, "Лента", 80, "94.90")
            buy(milk, "Магнит", 5, "84.99")
            buy(alias, "Магнит", 15, "85.99")
            buy("Хлеб ржаной", "Лента", 2, "52.40")
            buy(milk, "Пятёрочка", 0, "89.99")
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.click("Аналитика")
        await { root.find("Товары") != null }
        root.click("Товары")
        await { root.find(milk) != null }
        root.click("Найти товар")
        val input = dialogRoot.all().filterIsInstance<EditText>().first { it.hint == "Найти товар" }
        input.setText("0,9л")
        assertNull(dialogRoot.find("Хлеб ржаной"))
        assertNotNull(dialogRoot.find(milk))
        input.setText("")
        dialogRoot.click("Еда")
        assertNotNull(dialogRoot.find("Хлеб ржаной"))
        assertNull(dialogRoot.find(milk))
        dialogRoot.click("Напитки")
        dialogRoot.click("Рестораны")
        assertNull(dialogRoot.find(milk))
        dialogRoot.click("Магазины")
        assertNotNull(dialogRoot.find(milk))
        capture(dialogRoot, "product-filter")
        dialogRoot.click(milk)
        assertNotNull(dialogRoot.find("+12,5%"))
        dialogRoot.click("Закрыть")
        root.click("Магазины · Напитки")
        dialogRoot.click("Сбросить")
        capture(root, "price-list")
        val tabs = listOf("Категории", "Подкатегории", "Товары").map { root.find(it)!!.parent as View }
        val bar = tabs.first().parent as View
        for (width in listOf(320.dp, 360.dp + 1, 393.dp + 2, 430.dp)) {
            bar.measure(View.MeasureSpec.makeMeasureSpec(width - 64.dp, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            val middle = root.find("Подкатегории") as TextView
            assertTrue(middle.paint.measureText(middle.text.toString()) <= middle.measuredWidth)
            assertEquals(1, tabs.map { it.measuredWidth }.distinct().size)
            assertTrue(tabs.all { it.measuredHeight == 48.dp })
        }
        root.click(milk)
        assertNotNull(dialogRoot.find("+12,5%"))
        capture(dialogRoot, "price-details")
        dialogRoot.click("Перейти к чеку")
        assertNotNull(dialogRoot.find("Выберите чек"))
        capture(dialogRoot, "choose-receipt")
        dialogRoot.click("Магнит")
        await { dialogRootOrNull() != null && dialogRoot.find(milk) != null }
        assertNotNull(dialogRoot.find("84.99 ₽"))
        dialogRoot.click("Закрыть")
        root.click(milk)
        dialogRoot.click("Похожий товар · $alias")
        dialogRoot.click("Объединить")
        await { dialogRootOrNull() != null && dialogRoot.find("Отделить · $alias") != null }
        dialogRoot.click("Отделить · $alias")
        dialogRoot.click("Отделить")
        await { dialogRootOrNull() != null && dialogRoot.find("Похожий товар · $alias") != null }
        dialogRoot.click("Закрыть")
        root.openHistoryCard()
        await { root.find("Пятёрочка") != null }
        root.click("Пятёрочка")
        await { dialogRootOrNull() != null && dialogRoot.find(milk) != null }
        dialogRoot.click(milk)
        await { dialogRootOrNull() != null && dialogRoot.find("+12,5%") != null }
        controller.pause().stop().destroy()
    }
    @Test fun historyCardWidths() {
        val now = LocalDateTime.now().withHour(14)
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val cats = db.categories()
            db.saveEntry(Entry(0, cats.first { it.name == "Продукты" }, "280.97".toBigDecimal(), now, "Пятёрочка"))
            db.saveEntry(Entry(0, cats.first { it.name == "Транспорт" }, 54.toBigDecimal(), now.minusMinutes(8),
                "Троллейбусы", "За двоих", trip = Trip("109", "Саратов", "Энгельс")))
            db.saveEntry(Entry(0, cats.first { it.name == "Кафе" }, 424.toBigDecimal(), now.minusMinutes(20), "Яблонька"))
            db.saveEntry(Entry(0, cats.first { it.kind == Kind.INCOME }, 750.toBigDecimal(), now.minusHours(1)))
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Кафе") != null }
        root.openHistoryCard()
        await { root.find("Яблонька") != null }
        capture(root, "history-width")
        val list = root.all().filterIsInstance<ListView>().single()
        for (size in listOf(320, 360, 393, 430)) {
            list.measure(View.MeasureSpec.makeMeasureSpec(size.dp, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640.dp, View.MeasureSpec.EXACTLY))
            list.layout(0, 0, size.dp, 640.dp)
            val rows = list.all().filterIsInstance<SwipeRow>().toList()
            assertEquals(4, rows.size)
            assertEquals(1, rows.map { it.card.height }.distinct().size)
            for (row in rows) {
                val pos = IntArray(2)
                row.card.getLocationInWindow(pos)
                val origin = IntArray(2)
                list.getLocationInWindow(origin)
                assertEquals(16.dp, pos[0] - origin[0])
                assertEquals(size.dp - 2 * 16.dp, row.card.width)
            }
        }
        controller.pause().stop().destroy()
    }

    private val ui get() = shadowOf(Looper.getMainLooper())
    private val dialog: Dialog get() = ShadowDialog.getShownDialogs().last { it.isShowing }
    private val dialogRoot: View get() = dialog.findViewById(android.R.id.content)
    private fun dialogRootOrNull(): Dialog? = ShadowDialog.getShownDialogs().lastOrNull { it.isShowing }
    private fun View.all(): Sequence<View> = sequence {
        yield(this@all)
        if (this@all is ViewGroup) for (i in 0 until childCount) yieldAll(getChildAt(i).all())
    }
    private fun View.find(text: String): View? = all().firstOrNull {
        (it is TextView && it.text.toString() == text) || it.contentDescription == text
    }
    private fun View.openHistoryCard() {
        if(find("История")==null) {
            click("Финансы")
            await { find("История")!=null }
        }
        click("История")
    }
    private fun View.click(text: String) {
        var v = checkNotNull(find(text)) { "No '$text'" }
        while (!v.isClickable) v = v.parent as View
        assertTrue(v.performClick())
        ui.idle()
    }

    private fun await(attempts: Int = 300, condition: () -> Boolean) {
        repeat(attempts) {
            ui.idle()
            if (condition()) return
            Thread.sleep(10)
        }
        fail("UI timeout")
    }

    private fun capture(view: View, name: String, widthDp:Int=393, heightDp:Int=812) {
        ui.idle()
        val w = widthDp.dp
        val h = heightDp.dp
        val mode = if (dialogRootOrNull() != null && dialog.window!!.attributes.height!=fill) View.MeasureSpec.AT_MOST else View.MeasureSpec.EXACTLY
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, mode))
        val height = view.measuredHeight
        view.layout(0, 0, w, height)
        val image = Bitmap.createBitmap(w, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(image))
        val file = File("build/screens/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }

    @Test fun calculatorTransfersOnlyOnDone() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Кафе") != null }
        root.click("Кафе")
        val form = dialogRoot
        val amount = form.all().filterIsInstance<EditText>().first()
        amount.requestFocus()
        amount.setText("1000")
        fun keys(value: String) = value.forEach { dialogRoot.click("Клавиша $it") }
        form.click("Калькулятор")
        keys("÷0")
        dialogRoot.click("Готово")
        assertNotNull(dialogRoot.find("На ноль делить нельзя"))
        dialogRoot.click("Стереть символ")
        keys("4=")
        assertNotNull(dialogRoot.find("= 250 ₽"))
        dialogRoot.click("Закрыть")
        assertEquals("1 000", amount.value)
        form.click("Калькулятор")
        keys("+25×2")
        assertNotNull(dialogRoot.find("= 1 050 ₽"))
        capture(dialogRoot, "calculator")
        dialogRoot.click("Готово")
        assertEquals("1 050", amount.value)
        assertEquals(amount.length(), amount.selectionStart)
        capture(form, "calculated-amount")
        form.click("Добавить расход")
        await { root.find("1 050 ₽") != null && dialogRootOrNull() == null }
        controller.pause().stop().destroy()
    }

    @Test fun liveGroupingKeepsDecimalsAndCaret() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Зарплата") != null }
        root.click("Зарплата")
        val amount = dialogRoot.all().filterIsInstance<EditText>().first()
        amount.requestFocus()
        fun type(value: String) {
            amount.text.replace(amount.selectionStart, amount.selectionEnd, value)
        }
        for (c in "10000000000") {
            type(c.toString())
            assertEquals(amount.length(), amount.selectionStart)
        }
        assertEquals("10 000 000 000", amount.value)
        capture(dialogRoot, "amount")
        type(",")
        assertEquals("10 000 000 000,", amount.value)
        type("1234567890123456789000")
        assertEquals("10 000 000 000,1234567890123456789000", amount.value)
        amount.selectAll()
        type("1234567.8900")
        assertEquals("1 234 567.8900", amount.value)
        amount.setSelection(4)
        type("1")
        assertEquals("12 314 567.8900", amount.value)
        assertEquals(5, amount.selectionStart)
        amount.setSelection(3)
        amount.text.delete(2, 3) // Backspace immediately after a space
        assertEquals("1 314 567.8900", amount.value)
        assertEquals(1, amount.selectionStart)
        amount.text.delete(1, 2) // Forward delete immediately before a space
        assertEquals("114 567.8900", amount.value)
        assertEquals(1, amount.selectionStart)
        amount.selectAll()
        type("1 234 567,00000008900")
        dialogRoot.click("Добавить доход")
        await { root.find("1 234 567.000000089 ₽") != null }
        controller.pause().stop().destroy()
    }

    private fun ListView.gesture(target: View, dx: Int = 0, dy: Int = 0, hold: Boolean = false,
                                 during: () -> Unit = {}) {
        val start = SystemClock.uptimeMillis()
        val a = IntArray(2)
        val b = IntArray(2)
        getLocationInWindow(a)
        target.getLocationInWindow(b)
        val x = b[0] - a[0] + target.width / 2f
        val y = b[1] - a[1] + target.height / 2f
        fun event(action: Int, progress: Float) {
            val e = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action,
                x + progress * dx.dp, y + progress * dy.dp, 0)
            dispatchTouchEvent(e)
            e.recycle()
        }
        event(MotionEvent.ACTION_DOWN, 0f)
        if (hold) ui.idleFor(Duration.ofMillis(800))
        if (dx != 0 || dy != 0) for (step in 1..5) {
            ui.idleFor(Duration.ofMillis(20))
            event(MotionEvent.ACTION_MOVE, step / 5f)
        }
        during()
        event(MotionEvent.ACTION_UP, 1f)
        ui.idleFor(Duration.ofMillis(300))
    }

    @Test fun scrollingClosesActionsAndPreservesPositionAfterDeletion() {
        val now = LocalDateTime.now().withHour(17).withMinute(18)
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val cat = db.categories().first { it.name == "Кафе" }
            for (i in 1..100) db.saveEntry(Entry(0, cat, i.toBigDecimal(), now.minusMinutes(i.toLong())))
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.openHistoryCard()
        await { root.find("Сегодня") != null }
        fun current() = root.findViewById<ListView>(android.R.id.list)
        val list = current()
        fun row(index: Int) = list.getChildAt(index).all().filterIsInstance<SwipeRow>().single()
        list.gesture(row(0), dx = -32)
        assertNull(dialogRootOrNull())
        assertEquals(0f, row(0).card.translationX, 0f)
        list.gesture(row(3), dx = 5, dy = -165)
        assertTrue(list.firstVisiblePosition > 0)
        assertNull(dialogRootOrNull())
        list.setSelection(55)
        await { list.count == 100 }
        list.setSelectionFromTop(68, -12.dp)
        await { list.firstVisiblePosition == 68 }
        val top = list.getChildAt(0).top
        assertTrue(list.all().filterIsInstance<SwipeRow>().all {
            it.card.translationX == 0f && it.find("Изменить операцию")!!.alpha == 0f && it.find("Удалить операцию")!!.alpha == 0f
        })
        list.gesture(row(2), dx = -90, dy = 4)
        assertNotNull(dialogRoot.find("Кафе · 71 ₽"))
        dialogRoot.click("Да")
        await { current() != list && current().childCount > 0 }
        assertEquals(68, current().firstVisiblePosition)
        assertEquals(top, current().getChildAt(0).top)
        assertNotNull(current().getChildAt(2).find("−72 ₽"))
        controller.pause().stop().destroy()
    }

    @Test fun swipeOneEntryAndKeepTheDateSeparate() {
        val now = LocalDateTime.now().withHour(17).withMinute(58)
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val cats = db.categories()
            val groceries = cats.first { it.name == "Продукты" }
            val apples = Product("Яблоки", 1.toBigDecimal(), 50.toBigDecimal())
            db.saveEntry(Entry(0, groceries, apples.cost, now, "Супермаркет", card = "Тинькофф",
                products = listOf(apples)))
            db.saveEntry(Entry(0, groceries, 292.toBigDecimal(), now.minusMinutes(22)))
            db.saveEntry(Entry(0, cats[2], 5000.toBigDecimal(), now.minusMinutes(40), card = "Тинькофф"))
            db.saveEntry(Entry(0, cats.single { it.name=="Подработка" }, 5000.toBigDecimal(), now.minusMinutes(45), "Проект"))
            db.saveEntry(Entry(0, cats[3], 40.toBigDecimal(), now.minusDays(1), "Проезд"))
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.openHistoryCard()
        await { root.find("Сегодня") != null }
        val list = root.all().filterIsInstance<ListView>().single()
        fun row(index: Int) = list.getChildAt(index).all().filterIsInstance<SwipeRow>().single()
        fun front(index: Int) = row(index).card
        list.gesture(row(0), hold = true)
        assertTrue(front(0).isActivated)
        assertFalse(root.find("Сегодня")!!.isActivated)
        assertFalse(list.getChildAt(0).isActivated)
        assertNull(dialogRootOrNull())
        capture(root, "selected")
        list.gesture(row(1), dx = -100) {
            assertFalse(front(0).isActivated)
            assertTrue("Swipe left offset ${front(1).translationX}, slop ${android.view.ViewConfiguration.get(root.context).scaledTouchSlop}", front(1).translationX < -70.dp)
            assertNull(dialogRootOrNull())
            assertEquals(1f, row(1).find("Удалить операцию")!!.alpha, 0f)
            assertEquals(0f, row(1).find("Изменить операцию")!!.alpha, 0f)
            capture(root, "swipe-delete")
        }
        assertNotNull(dialogRoot.find("Продукты · 292 ₽"))
        capture(dialogRoot, "confirm")
        dialogRoot.click("Нет")
        assertEquals(5, list.count)
        list.gesture(row(0))
        await { dialogRootOrNull() != null }
        assertNotNull(dialogRoot.find("Тинькофф · Сегодня · 17:58"))
        assertNull(dialogRoot.find("Карта"))
        capture(dialogRoot, "details")
        dialogRoot.click("Закрыть")
        assertTrue(row(1).performClick())
        await { dialogRootOrNull() != null }
        assertNotNull(dialogRoot.find("Сегодня · 17:36"))
        dialogRoot.click("Закрыть")
        list.gesture(row(0), dx = 95) {
            assertTrue(front(0).translationX > 70.dp)
            assertEquals(0, front(0).scrollX)
            assertEquals(0f, (root.find("Сегодня")!!.parent as View).translationX, 0f)
            assertEquals(1f, row(0).find("Изменить операцию")!!.alpha, 0f)
            assertEquals(0f, row(0).find("Удалить операцию")!!.alpha, 0f)
            capture(root, "swipe-edit")
        }
        await { dialogRootOrNull() != null }
        assertNotNull(dialogRoot.find("Изменить операцию"))
        assertNotNull(dialogRoot.find("Яблоки"))
        dialogRoot.all().filterIsInstance<EditText>().last().setText("Для пирога")
        dialogRoot.click("Сохранить")
        await { root.find("Для пирога") != null }
        val updated = root.all().filterIsInstance<ListView>().single()
        val second = updated.getChildAt(1).all().filterIsInstance<SwipeRow>().single()
        updated.gesture(second, dx = -95)
        dialogRoot.click("Да")
        await { root.find("−292 ₽") == null && root.find("Для пирога") != null && dialogRootOrNull() == null }
        assertEquals(4, root.all().filterIsInstance<ListView>().single().count)
        assertNotNull(root.find("Продукты"))
        assertNotNull(root.find("−50 ₽"))
        controller.pause().stop().destroy()
    }

    @Test fun monthlySkinsOnlyChangeAppearanceAndShowNumericPlans() {
        val now = LocalDateTime.now()
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val cats = db.categories()
            db.saveCard(Card(0, "Тинькофф", "1234"), true)
            db.saveCard(Card(0, "Сбербанк", "2575"), false)
            for (name in listOf("Альфа-Банк","ВТБ","Газпромбанк","Райффайзенбанк","Мой банк")) {
                db.saveCard(Card(0, name, ""), false)
            }
            db.saveCategory(cats[2], java.time.YearMonth.now(), 3000.toBigDecimal())
            db.saveEntry(Entry(0,cats[2],"2310.56".toBigDecimal(),now,card="Сбербанк"))
            db.saveEntry(Entry(0,cats.single { it.name=="Зарплата" },"163005.27".toBigDecimal(),now,card="Тинькофф"))
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        fun panel() = root.all().filterIsInstance<BalancePanel>().firstOrNull()
        await { panel()?.style == BalanceStyle.BLACK }
        assertNotNull(root.find("•• 1234"))
        assertNull(root.find("Без плана"))
        assertNotNull(root.find("3 000 ₽"))
        assertNotNull(root.find("160 694.71 ₽"))
        assertNull(root.find("🛒")?.background)
        assertEquals(277.2672f, (root.find("🍔")!!.background as PlanRing).sweep, .01f)
        val baselines = listOf("Покупки","Продукты","Кафе","Транспорт").map {
            val label = root.find(it) as TextView
            val point = IntArray(2)
            label.getLocationOnScreen(point)
            point[1] + label.baseline
        }
        assertEquals(1, baselines.distinct().size)
        capture(root, "t-card")
        root.click("Настройки")
        await { root.find("Мои карты") != null }
        capture(root, "bank-list")
        root.click("Тинькофф  •• 1234")
        capture(dialogRoot, "bank-picker")
        dialogRoot.click("Сбербанк  •• 2575")
        await { host.preferences.defaultCard?.bank == "Сбербанк" }
        root.click("Финансы")
        await { panel()?.style == BalanceStyle.SILVER }
        assertNotNull(root.find("•• 2575"))
        assertNotNull(root.find("160 694.71 ₽"))
        capture(root, "sber-card")
        val monthlyHeight = panel()!!.height
        root.click("Год")
        await { panel()?.style == BalanceStyle.BLUE }
        assertNull(root.find("🍔")!!.background)
        capture(root, "year-empty")
        assertEquals(monthlyHeight, panel()!!.height)
        assertNull(root.find("3 000 ₽"))
        val cafe = root.find("Кафе")!!.parent as View
        assertTrue(cafe.performLongClick())
        ui.idle()
        root.click("Редактировать")
        assertNotNull(dialogRoot.find("Годовой лимит"))
        dialogRoot.all().filterIsInstance<EditText>().first { it.hint == "Сумма, ₽" }.setText("12000")
        capture(dialogRoot, "year-limit")
        dialogRoot.click("Сохранить")
        await { root.find("12 000 ₽") != null }
        assertEquals(69.3168f, (root.find("🍔")!!.background as PlanRing).sweep, .01f)
        capture(root, "year-card")
        root.click("Месяц")
        await { root.find("3 000 ₽") != null }
        assertNull(root.find("12 000 ₽"))
        controller.pause().stop().destroy()
    }

    @Test fun scanImageReviewAndSaveProducts() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.click("Продукты")
        dialogRoot.click("Без подкатегории")
        dialogRoot.click("Пятёрочка")
        dialogRoot.click("Сканировать чек")
        capture(dialogRoot, "receipt-source")
        assertNotNull(dialogRoot.find("Сфотографировать"))
        for (extra in listOf("Снять только QR-код","Вставить текст чека","Электронный чек · JSON"))
            assertNull(dialogRoot.find(extra))
        dialogRoot.click("Выбрать изображение")
        val request = shadowOf(host).nextStartedActivityForResult
        assertEquals(android.content.Intent.ACTION_PICK, request.intent.action)
        assertEquals("image/*", request.intent.type)
        val uri = Uri.parse("content://example/receipt.png")
        shadowOf(host.contentResolver).registerInputStream(uri, javaClass.getResourceAsStream("/scan.png")!!)
        // Android's native library cannot run on the host JVM. Optionally run the
        // desktop engine on the decoded bitmap using the same model shipped in the APK.
        val engine = System.getenv("ROVNO_TEST_TESSERACT")
        host.receipts.readLayout = null
        host.receipts.readText = { bitmap ->
            check(bitmap.width > 500 && bitmap.height > 300)
            if (engine.isNullOrBlank()) {
                javaClass.getResourceAsStream("/scan.txt")!!.bufferedReader().use { it.readText() }
            } else {
                val process = ProcessBuilder(engine, "stdin", "stdout", "--tessdata-dir", "src/main/assets",
                    "-l", "rus", "--psm", "6").redirectError(ProcessBuilder.Redirect.INHERIT).start()
                process.outputStream.use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                val text = process.inputStream.bufferedReader().use { it.readText() }
                check(process.waitFor() == 0)
                text
            }
        }
        host.onActivityResult(request.requestCode, android.app.Activity.RESULT_OK, android.content.Intent().setData(uri))
        await(attempts = 1500) { dialogRoot.find("Проверьте чек") != null }
        assertNotNull(dialogRoot.find("Хлеб ржаной"))
        capture(dialogRoot, "receipt-preview")
        dialogRoot.click("Перенести товары · 322.38 ₽")
        assertNotNull(dialogRoot.find("322.38"))
        assertEquals(View.GONE, dialogRoot.find("Калькулятор")?.visibility)
        capture(dialogRoot, "receipt-filled")
        dialogRoot.click("Добавить расход")
        await { root.find("322.38 ₽") != null && dialogRootOrNull() == null }
        root.openHistoryCard()
        await { root.find("Пятёрочка") != null }
        root.click("Пятёрочка")
        await { dialogRootOrNull() != null }
        assertNotNull(dialogRoot.find("Яблоки свежие"))
        assertNotNull(dialogRoot.find("0.75 × 120 ₽ = 90 ₽"))
        assertTrue(File(host.cacheDir, "captures").listFiles().isNullOrEmpty())
        dialogRoot.click("Закрыть")
        controller.pause().stop().destroy()
    }

    @Test fun mismatchCorrectionAndReplacingExistingItems() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.click("Покупки")
        val form = dialogRoot
        fun paste(text: String) {
            val host = controller.get()
            host.receipts.readLayout = { text }
            form.click("Сканировать чек")
            dialogRoot.click("Выбрать изображение")
            val request=shadowOf(host).nextStartedActivityForResult
            val uri=Uri.parse("content://example/image.png")
            shadowOf(host.contentResolver).registerInputStream(uri,javaClass.getResourceAsStream("/scan.png")!!)
            host.onActivityResult(request.requestCode,android.app.Activity.RESULT_OK,android.content.Intent().setData(uri))
            await(1200) { dialogRootOrNull()!=null && dialogRoot.find("Проверьте чек")!=null }
        }
        paste("Хлеб 20.00\nИТОГ 30.00")
        assertNotNull(dialogRoot.find("Только сумма · 30 ₽"))
        assertNull(dialogRoot.find("Перенести товары · 20 ₽"))
        dialogRoot.click("Исправить текст")
        dialogRoot.all().filterIsInstance<EditText>().first().setText("Хлеб 30.00\nИТОГ 30.00")
        dialogRoot.click("Проверить")
        assertNull(dialogRoot.find("Только сумма · 30 ₽"))
        dialogRoot.click("Перенести товары · 30 ₽")
        paste("ИТОГ 110.12")
        dialogRoot.click("Только сумма · 110.12 ₽")
        dialogRoot.click("Отмена")
        assertNotNull(form.find("Хлеб"))
        assertNotNull(form.find("30"))
        paste("Сыр 77.30")
        dialogRoot.click("Перенести товары · 77.3 ₽")
        dialogRoot.click("Перенести")
        dialogRoot.click("Заменить")
        assertNull(form.find("Хлеб"))
        assertNotNull(form.find("Сыр"))
        assertNotNull(form.find("77.3"))
        form.click("Закрыть")
        controller.pause().stop().destroy()
    }

    @Test fun cameraCaptureQrAndCancel() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Кафе") != null }
        root.click("Кафе")
        val form = dialogRoot
        fun camera(): Pair<Int, Uri> {
            form.click("Сканировать чек")
            dialogRoot.click("Сфотографировать")
            val request = shadowOf(host).nextStartedActivityForResult
            assertEquals(android.provider.MediaStore.ACTION_IMAGE_CAPTURE, request.intent.action)
            val output = request.intent.clipData!!.getItemAt(0).uri!!
            assertEquals("content", output.scheme)
            assertTrue(request.intent.flags and android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
            return request.requestCode to output
        }
        val dismissed = camera()
        host.onActivityResult(dismissed.first, android.app.Activity.RESULT_CANCELED, null)
        assertTrue(File(host.cacheDir, "captures").listFiles().isNullOrEmpty())
        val (request, uri) = camera()
        val qr = com.google.zxing.qrcode.QRCodeWriter().encode(
            "t=20261224T1712&s=125.70&fn=101010&i=111&fp=222&n=1",
            com.google.zxing.BarcodeFormat.QR_CODE, 330, 330)
        val pixels = IntArray(330 * 330) { if (qr[it % 330, it / 330]) -16777216 else -1 }
        val image = Bitmap.createBitmap(pixels, 330, 330, Bitmap.Config.ARGB_8888)
        host.contentResolver.openOutputStream(uri)!!.use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
        host.receipts.readLayout = { "" }
        host.onActivityResult(request, android.app.Activity.RESULT_OK, null)
        await { dialogRoot.find("Проверьте чек") != null }
        assertNotNull(dialogRoot.find("Итог из QR-кода"))
        assertNull(dialogRoot.find("Сверить по QR-коду"))
        dialogRoot.click("Только сумма · 125.7 ₽")
        assertNotNull(form.find("125.7"))
        assertTrue(File(host.cacheDir, "captures").listFiles().isNullOrEmpty())
        form.click("Закрыть")
        controller.pause().stop().destroy()
    }

    @Test fun marketplaceSelectionAndShopIcons() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Маркетплейсы") != null }
        for ((i, title) in listOf("Ozon","Wildberries","Бристоль","Чижик","Лента","Магнит","Красное & Белое","Пятёрочка").withIndex()) {
            root.click(if (i < 2) "Маркетплейсы" else "Продукты")
            dialogRoot.click("Без подкатегории")
            if (i == 0) {
                assertNull(dialogRoot.find("Магнит"))
                capture(dialogRoot, "marketplaces")
            }
            dialogRoot.click(title)
            dialogRoot.all().filterIsInstance<EditText>().first().setText((120 + i * 31).toString())
            dialogRoot.click("Добавить расход")
            await { dialogRootOrNull() == null }
            if (i == 1) {
                root.openHistoryCard()
                await { root.find("Ozon") != null && root.find("Wildberries") != null }
                capture(root, "market-history")
                root.click("Финансы")
                await { root.find("Продукты") != null }
            }
        }
        root.openHistoryCard()
        await { root.find("Пятёрочка") != null }
        capture(root, "shop-brands")
        controller.pause().stop().destroy()
    }

    @Test fun faresAndStoreLogosInHistoryAndEditor() {
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val cat = db.categories().first { it.name == "Продукты" }
            for ((i, shop) in listOf("Красное Белое", "Магнит", "Лента").withIndex()) {
                db.saveEntry(Entry(0, cat, (172+i*50).toBigDecimal(), LocalDateTime.now().minusMinutes(15L+i), shop))
            }
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Транспорт") != null }
        root.click("Транспорт")
        await { dialogRoot.find("40 ₽") != null }
        dialogRoot.click("55 ₽")
        assertNotNull(dialogRoot.find("55"))
        capture(dialogRoot, "fares")
        dialogRoot.click("Добавить быструю сумму")
        dialogRoot.all().filterIsInstance<EditText>().first().setText("1200.123400")
        dialogRoot.click("Добавить")
        await { dialogRoot.find("1 200.1234 ₽") != null }
        assertNotNull(dialogRoot.find("1 200.1234"))
        dialogRoot.click("Закрыть")
        root.click("Транспорт")
        await { dialogRoot.find("1 200.1234 ₽") != null }
        assertTrue(dialogRoot.find("1 200.1234 ₽")!!.performLongClick())
        dialogRoot.click("Убрать")
        await { dialogRoot.find("1 200.1234 ₽") == null }
        dialogRoot.click("Закрыть")
        root.click("Продукты")
        await { dialogRoot.find("Добавить быструю сумму") != null }
        assertNull(dialogRoot.find("55 ₽"))
        dialogRoot.click("Без подкатегории")
        capture(dialogRoot, "stores")
        dialogRoot.click("Пятёрочка")
        assertNotNull((dialogRoot.find("Продукты") as TextView).compoundDrawables[0])
        dialogRoot.all().filterIsInstance<EditText>().first().setText("287.6")
        capture(dialogRoot, "store-editor")
        dialogRoot.click("Добавить расход")
        await { dialogRootOrNull() == null }
        root.openHistoryCard()
        await { root.find("Пятёрочка") != null }
        assertNull(root.find("🛒"))
        capture(root, "shops-history")
        root.click("Пятёрочка")
        await { dialogRootOrNull() != null }
        assertNotNull((dialogRoot.find("Продукты") as TextView).compoundDrawables[0])
        dialogRoot.click("Закрыть")
        root.click("Настройки")
        await { root.find("Значки магазинов") != null }
        val toggle = root.find("Значки магазинов") as android.widget.Switch
        toggle.performClick()
        assertFalse(toggle.isChecked)
        await { !host.preferences.storeIcons }
        root.openHistoryCard()
        await { root.find("Пятёрочка") != null }
        assertNotNull(root.find("🛒"))
        controller.pause().stop().destroy()
    }

    @Test fun manageSubcategoriesWithoutLosingDraftOrOldOperations() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Кафе") != null }
        root.click("Кафе")
        val form = dialogRoot
        form.all().filterIsInstance<EditText>().first().setText("120.037")
        form.click("Без подкатегории")
        dialogRoot.click("＋  Добавить")
        val title = dialogRoot.all().filterIsInstance<EditText>().single()
        title.setText("кофе")
        dialogRoot.click("Добавить")
        assertNotNull(title.error)
        title.setText("Десерт")
        dialogRoot.click("Добавить")
        await { form.find("Десерт")!=null }
        assertNotNull(form.find("120.037"))
        form.click("Добавить расход")
        await { root.find("120.037 ₽")!=null }
        root.click("Кафе")
        dialogRoot.click("Без подкатегории")
        dialogRoot.click("Управлять")
        capture(dialogRoot,"subcategories")
        dialogRoot.click("Изменить Десерт")
        dialogRoot.all().filterIsInstance<EditText>().single().setText("Выпечка")
        dialogRoot.click("Сохранить")
        assertNotNull(dialogRoot.find("Выпечка"))
        dialogRoot.click("Удалить Кофе")
        dialogRoot.click("Удалить")
        dialogRoot.click("Готово")
        await { dialogRoot.find("Управлять")!=null }
        assertNotNull(dialogRoot.find("Выпечка"))
        assertNull(dialogRoot.find("Кофе"))
        dialogRoot.click("Выпечка")
        dialogRoot.click("Закрыть")
        root.openHistoryCard()
        await { root.find("Выпечка") != null }
        assertNull(root.find("Десерт"))
        controller.pause().stop().destroy()
    }

    @Test fun lendFromExpenseCategoryAndCollectWithoutDeadline() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Долг") != null }
        root.click("Долг")
        val form = dialogRoot
        assertNotNull(form.find("Дал в долг"))
        val fields = form.all().filterIsInstance<EditText>().toList()
        fields[0].setText("Мария")
        fields[1].setText("2000")
        form.click("Без срока")
        form.click("Добавить долг")
        await { root.find("2 000 ₽")!=null }
        root.click("Долги")
        await { root.find("Мария")!=null }
        root.click("Взял")
        assertNull(root.find("Мария"))
        root.click("Дал")
        assertNotNull(root.find("Без срока"))
        root.click("Мария")
        dialogRoot.click("Получить возврат")
        dialogRoot.click("Записать возврат")
        await { root.find("Нет активных долгов")!=null }
        root.click("Погашены")
        assertNotNull(root.find("Мария"))
        controller.pause().stop().destroy()
    }

    @Test
    @Config(qualifiers = "ru-rRU-w320dp-h640dp-port-xhdpi")
    fun debtButtonsHaveSpaceOnSmallScreens() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Кафе") != null }
        root.click("Долги")
        await { root.find("Добавить долг")?.width ?: 0 > 0 }
        val eye = root.find("Скрыть суммы")!!
        val add = root.find("Добавить долг")!!
        assertTrue(add.left - eye.right >= 16.dp)
        assertTrue(add.right <= (add.parent as View).width)
        capture(root,"debts-small")
        controller.pause().stop().destroy()
    }

    @Test fun debtsFromTabAndRepayment() {
        val now = LocalDateTime.now().minusDays(8)
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val out = db.categories().first { it.debt && it.kind == Kind.EXPENSE }
            val inc = db.categories().first { it.debt && it.kind == Kind.INCOME }
            db.saveDebtMovement(Entry(0,out,2200.toBigDecimal(),now),"Ирина",now.plusDays(5).toLocalDate())
            db.saveDebtMovement(Entry(0,out,5000.toBigDecimal(),now),"Алексей",now.plusDays(9).toLocalDate())
            db.saveDebtMovement(Entry(0,inc,1500.toBigDecimal(),now),"Елена",null)
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Кафе") != null }
        root.click("Долги")
        await { root.find("Ирина") != null }
        assertNotNull(root.find("7 200 ₽"))
        root.click("Добавить долг")
        dialogRoot.click("Я взял в долг")
        val fields=dialogRoot.all().filterIsInstance<EditText>().toList()
        fields[0].setText("Сергей")
        fields[1].setText("12300.15")
        capture(dialogRoot,"new-debt")
        dialogRoot.click("Добавить долг")
        await { root.find("Сергей") != null }
        root.click("Сергей")
        dialogRoot.click("Вернуть долг")
        val money=dialogRoot.all().filterIsInstance<EditText>().first()
        money.setText("15000")
        dialogRoot.click("Записать возврат")
        assertNotNull(money.error)
        money.setText("2000.15")
        dialogRoot.click("Записать возврат")
        await { root.find("10 300 ₽") != null }
        capture(root,"debts")
        root.click("Сергей")
        capture(dialogRoot,"debt")
        dialogRoot.click("Вернуть долг")
        assertNotNull(dialogRoot.find("10 300"))
        dialogRoot.click("Записать возврат")
        await { root.find("Сергей")==null && root.find("Елена")!=null }
        root.click("Погашены")
        assertNotNull(root.find("Сергей"))
        root.openHistoryCard()
        await { root.find("Возврат · Сергей")!=null }
        root.click("Возврат · Сергей")
        await { dialogRootOrNull()!=null }
        dialogRoot.click("Редактировать")
        await { dialogRootOrNull()!=null && dialogRoot.find("Изменить возврат")!=null }
        dialogRoot.click("Закрыть")
        controller.pause().stop().destroy()
    }

    @Test fun createIncomeAndConfirmCategoryDeletion() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.click("Добавить категорию • Доходы")
        val category = dialogRoot.all().filterIsInstance<EditText>().toList()
        assertNull(dialogRoot.find("🎁"))
        capture(dialogRoot, "new-category")
        category.first().setText("Бонус")
        category[1].setText("123.000400")
        dialogRoot.click("Выбрать")
        capture(dialogRoot, "icons")
        dialogRoot.click("🎁")
        assertNotNull(dialogRoot.find("🎁"))
        dialogRoot.click("Редактировать подкатегории")
        for (name in listOf("Конкурс","Работа")) {
            dialogRoot.click("＋  Добавить подкатегорию")
            dialogRoot.all().filterIsInstance<EditText>().single().setText(name)
            dialogRoot.click("Добавить")
        }
        dialogRoot.click("Готово")
        dialogRoot.click("Сохранить")
        await { root.find("Бонус") != null }
        assertNotNull(root.find("123.0004 ₽"))
        assertTrue((root.find("Бонус")!!.parent as View).performLongClick())
        root.click("Редактировать")
        assertNotNull(dialogRoot.find("🎁"))
        assertNull(dialogRoot.find("🚌"))
        capture(dialogRoot, "category")
        dialogRoot.click("🎁")
        dialogRoot.click("💼")
        dialogRoot.click("Сохранить")
        await { dialogRootOrNull() == null }
        root.click("Бонус")
        dialogRoot.all().filterIsInstance<EditText>().first().setText("0.100090000")
        dialogRoot.click("Добавить доход")
        await { root.find("0.10009 ₽") != null }
        val cell = root.find("Бонус")!!.parent as View
        assertTrue(cell.performLongClick())
        root.click("Удалить")
        dialogRoot.click("Да, продолжить")
        val word = dialogRoot.all().filterIsInstance<EditText>().single()
        word.setText("нет")
        dialogRoot.click("Продолжить")
        assertNotNull(word.error)
        word.setText("Удалить")
        dialogRoot.click("Продолжить")
        dialogRoot.click("Удалить категорию, оставить записи")
        await { root.find("Бонус") == null }
        assertNotNull(root.find("0.10009 ₽"))
        root.openHistoryCard()
        await { root.find("Бонус") != null }
        root.click("Настройки")
        await { root.find("Мои карты") != null }
        val toggle = root.find("Письменное подтверждение") as android.widget.Switch
        assertTrue(toggle.isChecked)
        toggle.performClick()
        assertFalse(toggle.isChecked)
        await { !host.preferences.requireWord }
        root.click("Финансы")
        await { root.find("Покупки") != null }
        assertTrue((root.find("Покупки")!!.parent as View).performLongClick())
        root.click("Удалить")
        dialogRoot.click("Да, продолжить")
        dialogRoot.click("Удалить категорию и записи")
        await { root.find("Покупки") == null }
        controller.pause().stop().destroy()
    }

    @Test fun screensAndPurchase() {
        val today = LocalDateTime.now().withHour(14).withMinute(12)
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val cats = db.report(Period()).categories
            db.saveCard(Card(0, "Банк", "0123"), true)
            listOf(4000, 10000, 700, 2000, 25000, 500, 3000, 500, 85000, 15000).forEachIndexed { index, plan ->
                db.saveCategory(cats[index], java.time.YearMonth.from(today), plan.toBigDecimal())
            }
            listOf("3210.76", "7240", "890.50", "540", "24800", "0", "1500", "0", "85000", "12400", "0", "0")
                .forEachIndexed { index, number ->
                    if (number != "0") db.saveEntry(Entry(0, cats[index], number.toBigDecimal(),
                        today.minusHours(index.toLong()).minusDays((index / 3).toLong()),
                        subcategory = cats[index].subcategories.first(), card = "Банк  •• 0123"))
                }
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.click("Покупки")
        assertNotNull(dialogRoot.find("Банк  •• 0123"))
        dialogRoot.click("＋  Добавить товар")
        val fields = dialogRoot.all().filterIsInstance<EditText>().toList()
        assertEquals(3, fields.size)
        fields[0].setText("Сыр")
        fields[1].setText("0,25")
        fields[2].setText("30.4000")
        dialogRoot.click("Добавить")
        val entry = ShadowDialog.getShownDialogs().last { it.isShowing }
        val form = entry.findViewById<View>(android.R.id.content)
        assertNotNull(form.find("7.6"))
        capture(form, "purchase")
        form.click("Добавить расход")
        await { root.find("3 218.36 ₽") != null }
        capture(root, "home")
        root.openHistoryCard()
        await { root.find("Все") != null }
        capture(root, "history")
        assertNotNull(root.find("Сегодня"))
        root.click("Итоги за сегодня")
        assertNotNull(dialogRoot.find("Итог дня"))
        capture(dialogRoot, "day")
        dialogRoot.click("Закрыть")
        root.click("Аналитика")
        await { root.find("Категории") != null }
        // The screenshot helper lays out a custom viewport. Check live scrolling before resizing it.
        val scroll = root.all().filterIsInstance<ScrollView>().first()
        scroll.scrollTo(0, 200.dp)
        val y = scroll.scrollY
        val h = scroll.height
        val location = IntArray(2)
        root.find("Категории")!!.getLocationOnScreen(location)
        val top = location[1]
        assertTrue(y > 0)
        fun toggle(text: String) {
            root.all().filterIsInstance<TextView>().first { it.text == text && it.isClickable }.performClick()
            ui.idle()
            assertSame(scroll, root.all().filterIsInstance<ScrollView>().first())
            assertEquals("Viewport changed", h, scroll.height)
            assertEquals(y, scroll.scrollY)
            root.find("Категории")!!.getLocationOnScreen(location)
            assertEquals(top, location[1])
        }
        toggle("Доходы")
        toggle("Расходы")
        scroll.scrollTo(0, 0)
        capture(root, "stats")
        root.click("Год")
        await { root.find("Месяц") != null && root.find("Баланс за год") != null }
        assertNotNull(root.find(months[today.monthValue - 1]))
        assertNull(root.find(months[(today.monthValue + 2) % 12]))
        root.click("Настройки")
        await { root.find("Мои карты") != null }
        capture(root, "settings")
        controller.pause().stop().destroy()
    }
    @Test fun csvPickerPreviewAndNonConsecutiveMonths() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.click("Настройки")
        await { root.find("Импорт") != null }
        val csv = """Дата,Тип,Категория,Сумма,Комментарий
            |01.01.2026 10:11,Доход,Бонус,10300.0123,
            |10.05.2026 10:33,Расход,Проезд,55,Автобус
            |12.05.2026 17:01,Расход,Проезд,150,Такси
            |01.10.2026 12:00,Доход,Бонус,9735.5,Премия
            |01.10.2026 12:01,Расход,Аптека,52.95,Витамины""".trimMargin()
        val uri = Uri.parse("content://example/input.csv")
        shadowOf(host.contentResolver).registerInputStream(uri, csv.byteInputStream())
        root.click("Импорт")
        val request = shadowOf(host).nextStartedActivityForResult
        assertEquals(android.content.Intent.ACTION_OPEN_DOCUMENT, request.intent.action)
        host.onActivityResult(request.requestCode, android.app.Activity.RESULT_OK, android.content.Intent().setData(uri))
        await { dialogRootOrNull() != null }
        capture(dialogRoot, "import")
        dialogRoot.click("Импортировать")
        await { root.find("Октябрь 2026") != null }
        assertNotNull(root.find("19 777.5623 ₽"))
        root.click("Аналитика")
        await { root.find("Категории") != null }
        root.click("Назад")
        await { root.find("Май 2026") != null }
        root.click("Год")
        await { root.find("Баланс за год") != null }
        assertNull(root.find("Март"))
        assertNotNull(root.find("Октябрь"))
        capture(root, "year")
        root.click("Май")
        await { root.find("Май 2026") != null }
        assertNotNull(root.find("−205 ₽"))
        root.click("Настройки")
        await { root.find("Экспорт") != null }
        val output = java.io.ByteArrayOutputStream()
        val target = Uri.parse("content://example/output.csv")
        shadowOf(host.contentResolver).registerOutputStream(target, output)
        root.click("Экспорт")
        val save = shadowOf(host).nextStartedActivityForResult
        assertEquals(android.content.Intent.ACTION_CREATE_DOCUMENT, save.intent.action)
        host.onActivityResult(save.requestCode, android.app.Activity.RESULT_OK, android.content.Intent().setData(target))
        await { output.size() > 0 }
        assertEquals(5, readCsv(output.toString("UTF-8").reader()).size)
        controller.pause().stop().destroy()
    }


    private fun View.switchOff(title: String) {
        val toggle = find(title) as android.widget.Switch
        assertTrue(toggle.isChecked)
        toggle.performClick()
        ui.idle()
        assertFalse(toggle.isChecked)
    }

    private fun fix(provider: String = LocationManager.GPS_PROVIDER, meters: Float = 12f,
                    age: Long = 0L) = Location(provider).apply {
        latitude = 51.533341
        longitude = 46.034290
        accuracy = meters
        time = System.currentTimeMillis() - age
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - age * 1_000_000L
    }

    private fun MainActivity.systemLocation() = shadowOf(getSystemService(LocationManager::class.java)!!).apply {
        setLocationEnabled(true)
        setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
    }

    @Test fun locationPermissionFixSaveHistoryEditAndRemove() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        val system = host.systemLocation()
        val app = shadowOf(host.application)
        app.denyPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
        await { root.find("Кафе") != null }
        root.click("Зарплата")
        assertNull(dialogRoot.find("Прикрепить геометку"))
        assertNull(shadowOf(host).lastRequestedPermission)
        dialogRoot.click("Закрыть")
        root.click("Кафе")
        val request = shadowOf(host).lastRequestedPermission
        assertEquals(ExpenseLocation.REQUEST, request.requestCode)
        assertEquals(setOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION), request.requestedPermissions.toSet())
        app.grantPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
        host.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(0,0))
        ui.idle()
        val form = dialogRoot
        assertTrue((form.find("Прикрепить геометку") as android.widget.Switch).isChecked)
        assertTrue(system.requestLocationUpdateListeners.isNotEmpty())
        form.all().filterIsInstance<EditText>().first().setText("285.50")
        system.simulateLocation(fix(LocationManager.NETWORK_PROVIDER, 440f))
        system.simulateLocation(fix())
        await { form.find("Точность ±12 м") != null }
        capture(form, "location-entry")
        form.click("Добавить расход")
        await { root.find("285.5 ₽") != null && dialogRootOrNull() == null }
        assertTrue(system.requestLocationUpdateListeners.isEmpty())
        root.openHistoryCard()
        await { root.find("Все") != null && root.find("−285.5 ₽") != null }
        root.click("Кафе")
        await { dialogRootOrNull() != null }
        capture(dialogRoot, "location-details")
        assertNotNull(dialogRoot.find("51.533341, 46.034290"))
        system.setLastKnownLocation(LocationManager.GPS_PROVIDER, fix().apply { latitude = 10.1 })
        dialogRoot.click("Редактировать")
        assertTrue(system.requestLocationUpdateListeners.isEmpty())
        dialogRoot.all().filterIsInstance<EditText>().first().setText("550")
        dialogRoot.click("Сохранить")
        await { root.find("−550 ₽") != null && dialogRootOrNull() == null }
        root.click("Кафе")
        await { dialogRootOrNull() != null }
        assertNotNull(dialogRoot.find("51.533341, 46.034290"))
        dialogRoot.click("Редактировать")
        dialogRoot.switchOff("Сохранить геометку")
        dialogRoot.click("Сохранить")
        await { dialogRootOrNull() == null }
        Ledger(host).use { assertNull(it.history().single().geotag) }
        controller.pause().stop().destroy()
    }

    @Test fun locationDisabledInSettingsNeverPrompts() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        val system = host.systemLocation()
        shadowOf(host.application).denyPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
        await { root.find("Кафе") != null }
        root.click("Настройки")
        await { root.find("Геометки расходов") != null }
        capture(root, "location-settings")
        root.switchOff("Геометки расходов")
        await { !host.preferences.expenseLocations }
        root.click("Финансы")
        await { root.find("Кафе") != null }
        root.click("Кафе")
        assertNull(dialogRoot.find("Прикрепить геометку"))
        assertNull(shadowOf(host).lastRequestedPermission)
        assertTrue(system.requestLocationUpdateListeners.isEmpty())
        dialogRoot.all().filterIsInstance<EditText>().first().setText("50")
        dialogRoot.click("Добавить расход")
        await { root.find("50 ₽") != null }
        Ledger(host).use { assertNull(it.history().single().geotag) }
        controller.pause().stop().destroy()
    }

    @Test fun locationPerEntryOptOutAndDeviceOffDiscardCachedFix() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        val system = host.systemLocation()
        shadowOf(host.application).grantPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
        system.setLastKnownLocation(LocationManager.GPS_PROVIDER, fix())
        await { root.find("Кафе") != null }
        root.click("Кафе")
        assertNotNull(dialogRoot.find("Точность ±12 м"))
        dialogRoot.switchOff("Прикрепить геометку")
        assertTrue(system.requestLocationUpdateListeners.isEmpty())
        dialogRoot.all().filterIsInstance<EditText>().first().setText("10")
        dialogRoot.click("Добавить расход")
        await { root.find("10 ₽") != null }
        root.click("Кафе")
        assertNotNull(dialogRoot.find("Точность ±12 м"))
        system.setLocationEnabled(false)
        dialogRoot.all().filterIsInstance<EditText>().first().setText("20")
        dialogRoot.click("Добавить расход")
        await { root.find("30 ₽") != null }
        Ledger(host).use { db -> assertTrue(db.history().all { it.geotag == null }) }
        controller.pause().stop().destroy()
    }

    @Test fun locationTimeoutAndClosingStopRequests() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        val system = host.systemLocation()
        shadowOf(host.application).grantPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
        ui.idleFor(Duration.ofSeconds(60))
        system.setLastKnownLocation(LocationManager.GPS_PROVIDER, fix(age = 45_000))
        await { root.find("Кафе") != null }
        root.click("Кафе")
        assertNotNull(dialogRoot.find("Определяем место…"))
        controller.pause()
        assertTrue(system.requestLocationUpdateListeners.isEmpty())
        controller.resume()
        assertTrue(system.requestLocationUpdateListeners.isNotEmpty())
        dialogRoot.click("Закрыть")
        assertTrue(system.requestLocationUpdateListeners.isEmpty())
        root.click("Кафе")
        dialogRoot.all().filterIsInstance<EditText>().first().setText("75")
        dialogRoot.click("Добавить расход")
        assertNotNull(dialogRoot.find("Сохранить без геометки"))
        ui.idleFor(Duration.ofSeconds(6))
        await { root.find("75 ₽") != null }
        assertTrue(system.requestLocationUpdateListeners.isEmpty())
        Ledger(host).use { assertNull(it.history().single().geotag) }
        controller.pause().stop().destroy()
    }

    @Test fun locationApproximateFixArrivesDuringSave() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        val system = host.systemLocation()
        shadowOf(host.application).denyPermissions(ACCESS_FINE_LOCATION)
        shadowOf(host.application).grantPermissions(ACCESS_COARSE_LOCATION)
        system.setLastKnownLocation(LocationManager.GPS_PROVIDER, fix())
        await { root.find("Кафе") != null }
        root.click("Кафе")
        assertNull(shadowOf(host).lastRequestedPermission)
        assertTrue(system.getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty())
        dialogRoot.all().filterIsInstance<EditText>().first().setText("44")
        dialogRoot.click("Добавить расход")
        assertNotNull(dialogRoot.find("Сохранить без геометки"))
        system.simulateLocation(fix(LocationManager.NETWORK_PROVIDER, 1200f))
        await { root.find("44 ₽") != null && dialogRootOrNull() == null }
        ui.idleFor(Duration.ofSeconds(7))
        Ledger(host).use { assertEquals(1200f, it.history().single().geotag?.accuracyMeters) }
        assertTrue(system.requestLocationUpdateListeners.isEmpty())
        controller.pause().stop().destroy()
    }

    @Test fun locationPermissionDeniedAndServicesDisabledAllowNormalSaving() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        val system = host.systemLocation()
        shadowOf(host.application).denyPermissions(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
        system.setLocationEnabled(false)
        await { root.find("Кафе") != null }
        root.click("Кафе")
        assertNull(shadowOf(host).lastRequestedPermission)
        assertNotNull(dialogRoot.find("Включить геолокацию на телефоне"))
        dialogRoot.click("Закрыть")
        system.setLocationEnabled(true)
        root.click("Кафе")
        val request = shadowOf(host).lastRequestedPermission
        host.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(-1,-1))
        assertTrue(system.requestLocationUpdateListeners.isEmpty())
        assertNotNull(dialogRoot.find("Разрешить доступ к геопозиции"))
        dialogRoot.all().filterIsInstance<EditText>().first().setText("80")
        dialogRoot.click("Добавить расход")
        await { root.find("80 ₽") != null }
        root.click("Кафе")
        assertSame(request, shadowOf(host).lastRequestedPermission)
        dialogRoot.click("Закрыть")
        Ledger(host).use { assertNull(it.history().single().geotag) }
        controller.pause().stop().destroy()
    }

    @Test fun locationWaitCanBeCancelledOrSkippedAndLateFixIsIgnored() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        val system = host.systemLocation()
        shadowOf(host.application).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
        await { root.find("Кафе") != null }
        root.click("Кафе")
        val editor = dialogRoot
        editor.all().filterIsInstance<EditText>().first().setText("420")
        editor.click("Добавить расход")
        dialogRoot.click("Закрыть")
        ui.idleFor(Duration.ofSeconds(6))
        assertSame(editor, dialogRoot)
        Ledger(host).use { assertTrue(it.history().isEmpty()) }
        editor.click("Добавить расход")
        dialogRoot.click("Сохранить без геометки")
        system.simulateLocation(fix())
        await { root.find("420 ₽") != null }
        assertTrue(system.requestLocationUpdateListeners.isEmpty())
        Ledger(host).use { assertNull(it.history().single().geotag) }
        controller.pause().stop().destroy()
    }

    @Test fun historySearchCombinesFieldsAndRetainsFocus() {
        val ctx = RuntimeEnvironment.getApplication()
        val now = LocalDateTime.now().withNano(0)
        Ledger(ctx).use { db ->
            val debt = db.categories().first { it.kind == Kind.EXPENSE && it.debt }
            db.saveDebtMovement(Entry(0, debt, 1000.toBigDecimal(), now), "Максим Смирнов", null)
            db.saveDebtMovement(Entry(0, debt, 850.toBigDecimal(), now), "Максим Иванов", null)
            val shop = db.categories().first { it.name == "Продукты" }
            db.saveEntry(Entry(0, shop, 150.toBigDecimal(), now, "Пятёрочка", "Чай с мятой"))
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Кафе") != null }
        root.openHistoryCard()
        await { root.find("Все") != null }
        val query = root.find("Поиск в истории") as EditText
        query.requestFocus()
        query.setText("Долг Макс")
        query.append(" С")
        ui.idleFor(Duration.ofMillis(200))
        await { root.find("Дал · Максим Смирнов") != null && root.find("Дал · Максим Иванов") == null }
        assertSame(query, root.find("Поиск в истории"))
        assertTrue(query.hasFocus())
        assertNull(root.find("Пятёрочка"))
        assertNotNull(root.find("−1 000 ₽"))
        assertEquals(1, root.findViewById<ListView>(android.R.id.list).adapter.count)
        capture(root, "history-search")
        root.click("Доходы")
        await { root.find("Ничего не найдено") != null }
        assertEquals("Долг Макс С", query.value)
        root.click("Расходы")
        await { root.find("Дал · Максим Смирнов") != null }
        query.setText("мят прод пяте")
        ui.idleFor(Duration.ofMillis(200))
        await { root.find("Чай с мятой") != null }
        root.click("Итоги за сегодня")
        assertNotNull(dialogRoot.find("−150 ₽"))
        dialogRoot.click("Закрыть")
        root.click("Очистить поиск")
        await { root.find("Дал · Максим Иванов") != null }
        assertEquals("",query.value)
        assertEquals(3, root.findViewById<ListView>(android.R.id.list).adapter.count)
        controller.pause().stop().destroy()
    }

    @Test fun historySearchStoreRankingAndDrillDown() {
        val ctx = RuntimeEnvironment.getApplication()
        val now = LocalDateTime.now().withNano(0)
        Ledger(ctx).use { db ->
            val shop = db.categories().first { it.name == "Продукты" }
            val cafe = db.categories().first { it.name == "Кафе" }
            val purchase = Entry(0, shop, "1250.45".toBigDecimal(), now, "Пятёрочка", "На неделю")
            db.saveEntry(purchase)
            db.saveEntry(purchase.copy(amount = 750.toBigDecimal(), comment = "Овощи"))
            db.saveEntry(purchase.copy(amount = 725.toBigDecimal(), comment = "В прошлом месяце", time = now.minusMonths(1)))
            db.saveEntry(purchase.copy(subcategory = "Магнит", amount = 1804.toBigDecimal()))
            db.saveEntry(purchase.copy(subcategory = "Красное & Белое", amount = "920.55".toBigDecimal()))
            db.saveEntry(purchase.copy(subcategory = "Лента", amount = 635.toBigDecimal()))
            db.saveEntry(purchase.copy(subcategory = "Чижик", amount = 350.toBigDecimal()))
            db.saveEntry(purchase.copy(subcategory = "", amount = 70.toBigDecimal()))
            db.saveEntry(purchase.copy(category = cafe, subcategory = "Кофе", amount = 220.toBigDecimal()))
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Кафе") != null }
        root.click("Аналитика")
        await { root.find("Подкатегории") != null }
        root.click("Подкатегории")
        assertNotNull(root.find("Кофе"))
        root.click("Все категории")
        dialogRoot.click("🛒  Продукты")
        assertNull(root.find("Кофе"))
        assertNotNull(root.find("2 000.45 ₽"))
        assertNotNull(root.find("Без подкатегории"))
        assertNotNull(root.find("5 780 ₽"))
        val scroll = root.all().filterIsInstance<ScrollView>().first()
        ui.idle()
        scroll.scrollTo(0, 385.dp)
        capture(root, "store-ranking")
        root.click("Все подкатегории")
        dialogRoot.click("Пятёрочка")
        assertNotNull(root.find("По фильтру"))
        assertNull(root.find("Магнит"))
        assertNotNull(root.find("2 000.45 ₽"))
        val row = root.all().filterIsInstance<TextView>().last { it.text == "Пятёрочка" }
        (row.parent.parent.parent as View).performClick()
        await { root.find("Снять фильтр") != null }
        assertNotNull(root.find("На неделю"))
        assertNotNull(root.find("Овощи"))
        assertNull(root.find("В прошлом месяце"))
        assertEquals(2, root.findViewById<ListView>(android.R.id.list).adapter.count)
        capture(root, "store-history")
        val query = root.find("Поиск в истории") as EditText
        query.setText("овощ")
        ui.idleFor(Duration.ofMillis(200))
        await { root.find("На неделю") == null }
        assertNotNull(root.find("Овощи"))
        root.click("Очистить поиск")
        await { root.find("На неделю") != null }
        host.onBackPressed()
        await { root.find("По фильтру") != null }
        assertNotNull(root.find("2 000.45 ₽"))
        controller.pause().stop().destroy()
    }

    @Test fun travelEditorCitiesAndRestaurantAliases() {
        val ctx = RuntimeEnvironment.getApplication()
        Ledger(ctx).use { db ->
            db.saveCategory(db.categories().single { it.name=="Транспорт" }.copy(name="Поездки"))
            db.saveCategory(db.categories().single { it.name=="Кафе" }.copy(name="Кофе и рестораны"))
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val host=controller.get()
        val root=host.findViewById<View>(android.R.id.content)
        await { root.find("Поездки")!=null }
        root.click("Кофе и рестораны")
        dialogRoot.click("Без подкатегории")
        capture(dialogRoot,"restaurants")
        for (shop in restaurants) assertNotNull(dialogRoot.find(shop.title))
        dialogRoot.click("Burger King")
        val title = dialogRoot.find("Кофе и рестораны") as TextView
        assertNotNull(title.compoundDrawables[0])
        dialogRoot.click("Закрыть")
        root.click("Поездки")
        val form=dialogRoot
        form.click("Без подкатегории")
        for (type in transports) assertNotNull(dialogRoot.find(type))
        dialogRoot.click("Автобусы")
        val fields=form.all().filterIsInstance<EditText>().toList()
        fields.first().setText("55")
        fields.single { it.hint=="Например, 284Б" }.setText("284Б")
        form.click("Город")
        dialogRoot.click("Энгельс")
        form.click("Куда")
        dialogRoot.click("Саратов")
        capture(form,"trip")
        form.click("Добавить расход")
        await { root.find("55 ₽")!=null && dialogRootOrNull()==null }
        root.openHistoryCard()
        await { root.find("284Б автобус")!=null }
        assertNotNull(root.find("Энгельс → Саратов"))
        capture(root,"trip-history")
        root.click("284Б автобус")
        await { dialogRootOrNull()!=null }
        dialogRoot.click("Редактировать")
        val edit=dialogRoot
        edit.click("Энгельс")
        dialogRoot.click("Саратов")
        edit.click("Автобусы")
        dialogRoot.click("＋  Добавить")
        dialogRoot.all().filterIsInstance<EditText>().single().setText("Поезда")
        dialogRoot.click("Добавить")
        await { edit.find("Поезда")!=null }
        edit.click("Сохранить")
        await { root.find("284Б поезд")!=null }
        assertNotNull(root.find("Саратов"))
        controller.pause().stop().destroy()
    }

    @Test fun foldIncomeKeepsScrollAndHeader() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val root=controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Кафе")!=null }
        val scroll = root.all().filterIsInstance<ScrollView>().first()
        scroll.scrollTo(0,10000)
        ui.idle()
        val before=scroll.scrollY
        assertTrue(before>0)
        val income=root.all().filterIsInstance<TextView>().last { it.text=="Доходы" }
        val pos=IntArray(2)
        income.getLocationOnScreen(pos)
        val y=pos[1]
        repeat(2) {
            (income.parent as View).performClick()
            ui.idleFor(Duration.ofMillis(120))
            assertEquals(before,scroll.scrollY)
            assertSame(scroll,root.all().filterIsInstance<ScrollView>().first())
            income.getLocationOnScreen(pos)
            assertEquals(y,pos[1])
            assertEquals(it==1,root.find("Зарплата")!!.isShown)
        }
        controller.pause().stop().destroy()
    }

    @Test fun mapShowsExpenseTotalsOpensMapAndSavesCorrection() {
        val ctx=RuntimeEnvironment.getApplication()
        val time=LocalDateTime.now().withNano(0)
        val coord=MapPoint(51.533907,46.016305)
        val fix=Geotag(51.533997,46.016305,12f,1000000000)
        val first=Ledger(ctx).use { db ->
            val grocery=db.categories().first { it.name=="Продукты" }
            val cafe=db.categories().first { it.name=="Кафе" }
            val item=Entry(0,grocery, "705.90".toBigDecimal(),time, "Магнит", geotag=fix)
            val id=db.saveEntry(item)
            db.saveEntry(item.copy(amount=100.toBigDecimal()))
            db.saveEntry(item.copy(amount=900.toBigDecimal(),geotag=null))
            db.saveEntry(item.copy(amount=10.toBigDecimal(),time=time.minusMonths(1)))
            db.saveEntry(item.copy(subcategory="Пятёрочка",amount=648.toBigDecimal(),
                geotag=fix.copy(latitude=51.532725,longitude=46.016724)))
            db.saveEntry(item.copy(subcategory="Перекрёсток",amount=2514.toBigDecimal(),
                geotag=fix.copy(latitude=51.531437,longitude=46.017861)))
            db.saveEntry(item.copy(category=cafe,subcategory="Кофе",amount=229.toBigDecimal(),
                geotag=fix.copy(latitude=51.53115,longitude=46.0147)))
            db.saveEntry(item.copy(subcategory="Бристоль",amount=357.toBigDecimal(),
                geotag=fix.copy(latitude=51.533953,longitude=46.01314)))
            id
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val host=controller.get()
        val root=host.findViewById<View>(android.R.id.content)
        val publicTile=System.getenv("ROVNO_TEST_TILE")?.let { File(it) }
        host.tiles=MapTiles { key ->
            if (publicTile!=null && key==TileKey(14,10286,5446))
                VectorTile.read(key,publicTile.readBytes())
            else if (publicTile!=null && key==TileKey(14,10286,5445) && publicTile.resolveSibling("north.pbf").exists())
                VectorTile.read(key,publicTile.resolveSibling("north.pbf").readBytes())
            else VectorTile(key).apply { shops.add(Shop("Магнит",coord)) }
        }
        fun waitMap(view: View):ExpenseMapView {
            var map:ExpenseMapView?=null
            await(500) {
                ui.idleFor(Duration.ofMillis(60))
                map=view.all().filterIsInstance<ExpenseMapView>().firstOrNull()
                map?.hasFrame==true && view.find("Загрузка карты…")==null
            }
            return map!!
        }
        await { root.find("Кафе")!=null }
        root.click("Аналитика")
        await { root.find("Карта расходов")!=null }
        root.click("Карта расходов")
        val map=waitMap(root)
        assertNotNull(root.find("4 553.9 ₽"))
        capture(root,"expense-map")
        assertTrue(map.targets.any { it.items.size==2 && it.sum.exact()=="805.9" })
        root.click("Все места")
        dialogRoot.click("Магнит")
        await { root.find("805.9 ₽")!=null }
        waitMap(root)
        assertNotNull(root.find("805.9 ₽"))
        val selectedMap=root.all().filterIsInstance<ExpenseMapView>().first()
        assertTrue(selectedMap.performClick())
        ui.idle()
        assertNotNull(dialogRoot.find("705.9 ₽"))
        dialogRoot.click("705.9 ₽")
        await { dialogRootOrNull()!=null && dialogRoot.find("Уточнить место")!=null }
        dialogRoot.click("Открыть на карте")
        await { shadowOf(host).peekNextStartedActivity()!=null }
        val intent=shadowOf(host).nextStartedActivity
        assertEquals("ru.yandex.yandexmaps",intent.`package`)
        assertTrue(intent.dataString!!.contains("pt=46.01630"))
        assertTrue(intent.dataString!!.contains(",51.53390"))
        assertFalse(intent.dataString!!.contains("705"))
        dialogRoot.click("Уточнить место")
        val panel=dialogRoot
        val editor=waitMap(panel)
        capture(panel,"pin-adjust")
        assertEquals(coord.lat,editor.center.lat,0.000002)
        panel.click("Сохранить точку")
        await { dialogRootOrNull()!=null && dialogRoot.find("Уточнено вручную")!=null }
        Ledger(host).use {
            val location=it.mappedEntry(first)!!.geotag!!
            assertNotNull(location.manual)
            assertEquals(fix.original,location.original)
        }
        host.mapApp=MapApp.DGIS
        dialogRoot.click("Открыть геометку")
        assertEquals("ru.dublgis.dgismobile",shadowOf(host).nextStartedActivity.`package`)
        dialogRoot.click("Уточнить место")
        dialogRoot.click("Вернуть автоопределение")
        await { dialogRootOrNull()!=null && dialogRoot.find("Точность ±12 м")!=null }
        dialogRoot.click("Закрыть")
        host.onBackPressed()
        await { root.find("Категории")!=null }
        controller.pause().stop().destroy()
    }
}
