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
    @Test fun productManualIconAndAutomaticReset() {
        val ctx = RuntimeEnvironment.getApplication()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = controller.get().findViewById<View>(android.R.id.content)
            await { root.find("Покупки") != null }
            root.click("Покупки")
            val form = dialogRoot
            form.click("Добавить товар")
            val editor = dialogRoot
            val fields = editor.all().filterIsInstance<EditText>().toList()
            fun icon() = editor.all().filterIsInstance<FinanceGlass>().single().iconId
            fields[0].setText("Сыр")
            assertEquals("fin:cheese", icon())
            fields[0].setText("Молоко")
            assertEquals("fin:milk", icon())
            fields[1].setText("2")
            fields[2].setText("109,90")
            capture(editor, "goods-auto")
            editor.click("Выбрать значок товара")
            capture(dialogRoot, "goods-gallery")
            dialogRoot.click("Значок «Хлеб»")
            await { dialogRoot === editor }
            fields[0].setText("Молоко 3%")
            assertEquals("fin:bread", icon())
            editor.click("Выбрать значок товара")
            dialogRoot.click("Подбирать по названию")
            assertEquals("fin:milk", icon())
            editor.click("Выбрать значок товара")
            dialogRoot.click("Значок «Сыр»")
            await { dialogRoot === editor }
            capture(editor, "goods-manual", 320, 640)
            editor.click("Добавить")
            form.click("Молоко 3%")
            assertTrue(dialogRoot.find("Значок · Сыр") != null)
            dialogRoot.click("Сохранить")
            form.click("Добавить расход")
            await { dialogRootOrNull() == null }
            Ledger(ctx).use { db ->
                val saved = db.products(db.history().single().id).single()
                assertEquals("fin:cheese", saved.iconId)
                assertEquals("219.8", saved.cost.exact())
                val analytics = db.priceItems().single()
                assertEquals(ProductKind.MILK, analytics.kind)
                assertEquals(saved.iconId, analytics.iconId)
            }
        } finally { controller.pause().stop().destroy() }
    }


    @Test fun pickerColorsAndTime() {
        val ctx = RuntimeEnvironment.getApplication()
        Ledger(ctx).use { db ->
            val cat = db.categories().first { it.name == "Продукты" }
            db.saveCategory(cat.copy(subcategories = listOf("Лента","Магнит"), customSubs = true))
            db.saveCard(Card(0,"Сбербанк","6170",2),true)
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host = controller.get()
            val root = host.findViewById<View>(android.R.id.content)
            await { root.find("Продукты") != null }
            root.click("Продукты")
            val form = dialogRoot
            form.click("Без подкатегории")
            capture(dialogRoot, "sub-select")
            dialogRoot.click("Изменить Лента")
            assertNull(dialogRoot.find("Чёрный"))
            capture(dialogRoot, "sub-edit")
            dialogRoot.click("Фиолетовый")
            capture(dialogRoot, "colored-sub-edit")
            dialogRoot.all().filterIsInstance<EditText>().single().setText("Пятёрочка")
            dialogRoot.click("Сохранить")
            await { dialogRoot === form }
            form.click("Без подкатегории")
            dialogRoot.all().filterIsInstance<EditText>().single().setText("пят")
            assertNull(dialogRoot.find("Магнит"))
            dialogRoot.click("Пятёрочка")
            form.click("Сбербанк  •• 6170")
            capture(dialogRoot, "card-select")
            dialogRoot.click("Изменить Сбербанк  •• 6170")
            capture(dialogRoot, "card-edit")
            dialogRoot.click("Чёрный")
            dialogRoot.all().filterIsInstance<EditText>().first().setText("Банк")
            dialogRoot.click("Сохранить")
            await { form.find("Банк  •• 6170") != null }
            form.click("Дата и время")
            assertEquals(3, dialogRoot.all().filterIsInstance<ListView>().count())
            dialogRoot.click("Закрыть")
            var result: LocalDateTime? = null
            host.operationTime(LocalDateTime.of(2027,1,4,11,30)) { result = it }
            capture(dialogRoot, "operation-time")
            val wheels = dialogRoot.all().filterIsInstance<ListView>().toList()
            assertNotNull(dialogRoot.find("Выбрать 4 янв. 2027 в 11:30"))
            val target = wheels.first().getPositionForView(dialogRoot.find("4 янв. 2027")!!)
            wheels.first().setSelectionFromTop(target - 1, 0)
            wheels.last().setSelectionFromTop(31, 0)
            capture(dialogRoot, "operation-shift")
            dialogRoot.click("Выбрать 5 янв. 2027 в 11:31")
            assertEquals(LocalDateTime.of(2027,1,5,11,31),result)
            for (time in listOf("00:00", "23:59")) {
                val edge = LocalDateTime.parse("2027-01-04T$time")
                host.operationTime(edge) { result = it }
                capture(dialogRoot, "operation-" + time.replace(":", ""))
                dialogRoot.click("Выбрать 4 янв. 2027 в $time")
                assertEquals(edge, result)
            }
            Ledger(ctx).use { db ->
                assertEquals(1,db.preferences().defaultCard!!.color)
                val saved = db.categories().first { it.name=="Продукты" }
                assertEquals(6,saved.subIcon("Пятёрочка",true).tone)
            }
        } finally { controller.pause().stop().destroy() }
    }


    @Test @Config(qualifiers="ru-rRU-w320dp-h760dp-port-xhdpi")
    fun forecastNarrowChat() {
        val today=java.time.LocalDate.now()
        val data=Forecast(Period(),today,null,"28530.14".toBigDecimal(),"60730.76".toBigDecimal(),
            List(25) { "4343.85".toBigDecimal() },listOf(5000.toBigDecimal()),previousWeek="7703.97".toBigDecimal())
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            host.forecastChat(data)
            fun waitForReply()=repeat(155) { ui.idleFor(Duration.ofMillis(40)) }
            fun send(text:String) {
                dialogRoot.click("Отправить · "+text)
                waitForReply()
            }
            assertNull(dialogRoot.find("Отправить · Своя сумма"))
            assertNotNull(dialogRoot.find("Участников: 1"))
            repeat(3) { index ->
                ui.idleFor(Duration.ofMillis(420))
                assertNotNull(dialogRoot.find("Участников: ${index+2}"))
            }
            repeat(2) { waitForReply() }
            val greetings=dialogRoot.all().filterIsInstance<TextView>().map { it.text.toString() }.toList()
            if ("1f9f1.png" in host.assets.list("apple").orEmpty()) {
                val notice = dialogRoot.find("Чат «$DEFAULT_GROUP» создан") as TextView
                val styled = notice.text as android.text.Spanned
                assertEquals(1, styled.getSpans(0, styled.length, android.text.style.ImageSpan::class.java).size)
            }
            val voices=listOf("Я Хранитель","Я Балансирующий","Я Щедрый","Мы втроём")
            val positions=voices.map { voice -> greetings.indexOfFirst { it.contains(voice,ignoreCase=true) } }
            assertTrue(positions.first()>=0 && positions.zipWithNext().all { (a,b) -> a<b })
            send("Кто вы такие?")
            waitForReply()
            for(line in listOf("Привет, я Щедрый 😉","Подскажу, где можно чуть разгуляться и не уйти в минус 😎",
                "Щедрый 🥳","Экономия без фанатизма"))
                assertNotNull(line,dialogRoot.find(line))
            assertNull(dialogRoot.find("Если передумаете, зажмите свой ответ и нажмите на карандаш ✏️"))
            val more=dialogRoot.all().filterIsInstance<TextView>().map { it.text.toString() }.toList()
            for(voice in voices.take(2)) assertEquals(2,more.count { it.contains(voice,ignoreCase=true) })
            dialogRoot.click("Кто вы такие?")
            assertNotNull(dialogRoot.find("Редактировать"))
            dialogRoot.click("Отменить выделение")
            ui.idleFor(Duration.ofMillis(200))
            assertNull(dialogRoot.find("Редактировать"))
            dialogRoot.click("Кто вы такие?")
            dialog.cancel()
            ui.idleFor(Duration.ofMillis(200))
            assertNotNull(dialogRoot.find("Кто вы такие?"))
            val own=dialogRoot.all().first { it.contentDescription?.startsWith("Ваш ответ · Кто вы такие?")==true }
            val history=dialogRoot.all().filterIsInstance<ScrollView>().first()
            history.computeScroll()
            history.scrollTo(0,(own.top-160.dp).coerceAtLeast(0))
            ui.idleFor(Duration.ofMillis(120))
            val arrow=checkNotNull(dialogRoot.find("К последнему сообщению"))
            assertTrue(arrow.isShown)
            arrow.performClick()
            repeat(25) { ui.idleFor(Duration.ofMillis(25)); history.computeScroll() }
            assertFalse(history.canScrollVertically(1))
            assertFalse(arrow.isShown)
            history.scrollTo(0,(own.top-160.dp).coerceAtLeast(0))
            ui.idleFor(Duration.ofMillis(120))
            assertTrue(own.performLongClick())
            ui.idleFor(Duration.ofMillis(240))
            capture(dialogRoot,"budget-pencil",320,760)
            val pencil=checkNotNull(dialogRoot.find("Редактировать"))
            val answerAt=IntArray(2)
            val pencilAt=IntArray(2)
            own.getLocationInWindow(answerAt)
            pencil.getLocationInWindow(pencilAt)
            assertEquals(answerAt[0]+own.width/2,pencilAt[0]+pencil.width/2)
            assertEquals(answerAt[1]+4.dp,pencilAt[1]+pencil.height)
            val timeline=host.access.sheets.last().body
            val earlier=timeline.getChildAt(timeline.indexOfChild(own)-1)
            val newest=timeline.getChildAt(timeline.childCount-1)
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
            dialogRoot.click("Редактировать")
            repeat(8) { ui.idleFor(Duration.ofMillis(20)) }
            if(android.animation.ValueAnimator.areAnimatorsEnabled()) {
                assertTrue("Last row ${newest.alpha}, answer ${own.alpha}",newest.alpha<own.alpha)
                assertEquals(1f,earlier.alpha,0.01f)
                capture(dialogRoot,"budget-removal",320,760)
            }
            waitForReply()
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            assertNotNull(dialogRoot.find("Отправить · Кто вы такие?"))
            dialogRoot.click("Отправить · Давайте начнём")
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
            assertEquals(listOf("typing","done","typing","done","controls"),events)
            assertTrue(dialogRoot.all().filterIsInstance<TextView>().any { it.text.contains("4\u00a0343.85\u00a0₽") })
            capture(dialogRoot,"budget-narrow",320,760)
            send("Лимит — 89 260.9 ₽")
            assertNotNull(dialogRoot.find("Хранитель"))
            assertNull(dialogRoot.find("Назад"))
            assertNull(dialogRoot.find("Дальше"))
            capture(dialogRoot,"budget-keeper",320,760)
            val keeper=dialogRoot.all().filterIsInstance<TextView>().single { it.text.contains("Рекомендую отложить") }
            assertTrue((keeper.text as android.text.Spanned).getSpans(0,keeper.length(),ChatMoneySpan::class.java).size>=2)
            assertTrue(keeper.text.endsWith("Сколько отложим?"))
            for(amount in listOf("60\u00a0730.76\u00a0₽","12\u00a0146.15\u00a0₽")) {
                val pos=keeper.text.indexOf(amount)
                assertTrue(pos>=0)
                assertEquals(keeper.layout.getLineForOffset(pos),keeper.layout.getLineForOffset(pos+amount.lastIndex))
            }
            send("Отложу 12 146.15 ₽")
            assertNotNull(dialogRoot.find("За неделю ушло на 2\u00a0703.97\u00a0₽ меньше, чем за прошлую"))
            assertNotNull(dialogRoot.find("Красиво сэкономили 👏"))
            assertNotNull(dialogRoot.find("Может быть намечается что-то крупное, чего мы ещё не учли? 👀"))
            val scroll=dialogRoot.all().filterIsInstance<ScrollView>().first()
            // ScrollView normally advances the scroller in the draw pass.
            repeat(20) { ui.idleFor(Duration.ofMillis(20)); scroll.computeScroll() }
            assertTrue("Scroll ${scroll.scrollY} height ${scroll.height} content ${scroll.getChildAt(0).height}", scroll.scrollY+scroll.height>=scroll.getChildAt(0).height)
            capture(dialogRoot,"budget-week",320,760,bottom=true)
            assertTrue(dialogRoot.all().any { it.background is ChatWallpaper })
            // Let the floating date disappear after resizing the transcript.
            capture(dialogRoot,"chat-scrolling",393,804,bottom=true)
            ui.idleFor(Duration.ofMillis(1200))
            capture(dialogRoot,"chat-replies",393,804,bottom=true)
            send("Да, планирую")
            assertNotNull(dialogRoot.find("Отправить · Оставлю 9 716.92 ₽"))
            assertNotNull(dialogRoot.find("Отправить · Оставлю 4 858.46 ₽"))
            capture(dialogRoot,"budget-sums",320,760)
            dialogRoot.click("Давайте начнём")
            dialogRoot.click("Редактировать")
            waitForReply()
            assertNotNull(dialogRoot.find("Отправить · Кто вы такие?"))
            assertNull(dialogRoot.find("Да, планирую"))
            assertNull(dialogRoot.find("Отправить · Своя сумма"))
            assertEquals(1,dialogRoot.all().filterIsInstance<TextView>().count { it.text=="Щедрый вступил в чат" })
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

    @Test fun sheetPullGestures() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            fun frames()=ui.idleFor(Duration.ofMillis(500))
            fun drag(start:Int,delta:Int,action:Int=MotionEvent.ACTION_UP,ms:Long=400,drawer:View?=null,
                     check:()->Unit={}) {
                val window=if(drawer==null) dialog else null
                val time=SystemClock.uptimeMillis()
                fun point(a:Int,y:Int,t:Long) {
                    val e=MotionEvent.obtain(time,time+t,a,90.dp.toFloat(),y.dp.toFloat(),0)
                    if(drawer!=null) drawer.dispatchTouchEvent(e) else window!!.dispatchTouchEvent(e)
                    e.recycle()
                }
                point(MotionEvent.ACTION_DOWN,start,0)
                for(i in 1..4) point(MotionEvent.ACTION_MOVE,start+delta*i/4,ms*i/4)
                check()
                point(action,start+delta,ms+5)
                frames()
            }
            root.click("Лимит")
            frames()
            val chat=dialog
            dialogRoot.click("Строим бюджет 🧱")
            frames()
            val info=dialog
            val panel=(dialogRoot as ViewGroup).getChildAt(0)
            val widths=listOf("Переименовать","Заново","Удалить чат").map { (dialogRoot.find(it)!!.parent as View).width }
            assertTrue(widths.min()>0 && widths.max()-widths.min()<=1)
            capture(dialogRoot,"group-equal")
            drag(11,0)
            assertTrue(info.isShowing)
            drag(11,31) {
                assertEquals(31.dp.toFloat(),panel.translationY,2f)
                assertTrue(info.window!!.attributes.dimAmount in .1f.. .5999f)
            }
            assertEquals(0f,panel.translationY,.1f)
            assertEquals(.6f,info.window!!.attributes.dimAmount,.001f)
            drag(34,180,MotionEvent.ACTION_CANCEL)
            assertTrue(info.isShowing)
            assertEquals(0f,panel.translationY,.1f)
            drag(12,180)
            assertFalse(info.isShowing)
            assertSame(chat,dialog)
            drag(36,56,ms=35)
            assertFalse(chat.isShowing)
            val small=Sheet(host,"Короткая")
            small.show()
            frames()
            drag(10,48)
            assertFalse(small.showing)
            val list=Sheet(host,"Список")
            repeat(60) { list.caption("Строка "+it) }
            list.show()
            frames()
            val scroll=list.body.parent as ScrollView
            scroll.scrollTo(0,600.dp)
            drag(150,160) {
                assertEquals(0f,(scroll.parent as View).translationY,.1f)
                assertTrue(scroll.scrollY<600.dp)
            }
            assertTrue(list.showing)
            scroll.scrollTo(0,0)
            drag(150,160)
            assertFalse(list.showing)
            root.click("Уведомления")
            frames()
            val drawer=host.content.getChildAt(1)
            drag(11,170,drawer=drawer) { assertEquals(0f,drawer.translationY,.1f) }
            assertTrue(host.noticesOpen)
            drag(180,-40,drawer=drawer) { assertEquals(-40.dp.toFloat(),drawer.translationY,1f) }
            assertTrue(host.noticesOpen)
            drag(200,-170,drawer=drawer) { assertTrue(drawer.translationY<0f) }
            assertFalse(host.noticesOpen)
            root.click("Уведомления")
            frames()
            val again=host.content.getChildAt(1)
            again.click("Закрыть")
            ui.idleFor(Duration.ofMillis(85))
            assertTrue(again.translationY<0f)
            frames()
            assertFalse(host.noticesOpen)
            assertEquals(1,host.content.childCount)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun financeEditorsSlideAndFadeTogether() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            await { host.findViewById<View>(android.R.id.content).find("Лимит")!=null }
            val categories=Ledger(host).use { it.categories() }
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
            fun sample():Int {
                val sheet=host.access.sheets.last()
                val window=dialog.window!!
                val panel=(dialogRoot as ViewGroup).getChildAt(0)
                val shades=mutableSetOf<Float>()
                val positions=List(24) {
                    ui.idleFor(Duration.ofMillis(16))
                    shades.add(window.attributes.dimAmount)
                    panel.translationY
                }
                if(android.animation.ValueAnimator.areAnimatorsEnabled())
                    assertTrue(positions.toString(),positions.distinct().size>=4)
                assertEquals(153,sheet.shadeAlpha)
                assertEquals(0f,panel.translationY,.1f)
                dialogRoot.click("Закрыть")
                // ColorDrawable scales its base color alpha with integer arithmetic.
                val expected=android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK)
                val fade=List(26) {
                    ui.idleFor(Duration.ofMillis(16))
                    val alpha=sheet.shadeAlpha!!
                    expected.alpha=(153f*(1-panel.translationY/panel.height)).toInt()
                    assertEquals(expected.alpha.toFloat(),alpha.toFloat(),1f)
                    alpha
                }
                if(android.animation.ValueAnimator.areAnimatorsEnabled())
                    assertTrue(fade.toString(),fade.distinct().size>=4)
                assertTrue(fade.zipWithNext().all { (a,b) -> a>=b })
                assertEquals(0,fade.last())
                assertFalse(sheet.showing)
                return shades.size
            }
            host.categoryEditor(Kind.EXPENSE)
            val counts=mutableListOf(sample())
            for(kind in listOf(Kind.EXPENSE, Kind.INCOME)) {
                val category=categories.first { it.kind==kind && !it.debt }
                host.entryEditor(category)
                counts.add(sample())
                host.entryEditor(category, Entry(1,category,125.toBigDecimal(),LocalDateTime.now()))
                counts.add(sample())
            }
            host.categoryEditor(Kind.EXPENSE,categories.first { it.kind==Kind.EXPENSE && !it.debt })
            counts.add(sample())
            host.cardEditor()
            counts.add(sample())
            host.operationTime(LocalDateTime.now()) {}
            counts.add(sample())
            assertEquals(List(8) { 1 },counts)
        } finally {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            controller.pause().stop().destroy()
        }
    }

    @Test fun sheetPullAcrossEditors() {
        val ctx=RuntimeEnvironment.getApplication()
        val now=LocalDateTime.now()
        val categories=Ledger(ctx).use { it.categories() }
        val food=categories.first { it.name=="Продукты" }
        val pay=categories.first { it.kind==Kind.INCOME && !it.debt }
        val debt=categories.first { it.kind==Kind.EXPENSE && it.debt }
        val milk=Product("Молоко",1.toBigDecimal(),95.toBigDecimal())
        Ledger(ctx).use { it.saveEntry(Entry(0,food,milk.cost,now,"Лента",products=listOf(milk))) }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            fun closeByHandle(opening:Boolean=false) {
                await { dialogRootOrNull()!=null }
                ui.idleFor(Duration.ofMillis(if(opening) 125 else 450))
                val window=dialog
                val panel=(dialogRoot as ViewGroup).getChildAt(0)
                val pos=IntArray(2)
                panel.getLocationOnScreen(pos)
                val initial=panel.translationY
                val start=SystemClock.uptimeMillis()
                fun point(action:Int,dy:Int,time:Long) {
                    val e=MotionEvent.obtain(start,start+time,action,90.dp.toFloat(),pos[1]+(12+dy).dp.toFloat(),0)
                    window.dispatchTouchEvent(e)
                    e.recycle()
                }
                point(MotionEvent.ACTION_DOWN,0,0)
                point(MotionEvent.ACTION_MOVE,30,90)
                assertTrue(panel.translationY>initial)
                point(MotionEvent.ACTION_MOVE,132,400)
                point(MotionEvent.ACTION_UP,132,490)
                ui.idleFor(Duration.ofMillis(420))
                assertFalse(window.isShowing)
            }
            host.entryEditor(food)
            closeByHandle(opening=true)
            host.entryEditor(pay)
            closeByHandle()
            val rule=Schedule("Магазин",food,500.toBigDecimal(),now.toLocalDate())
            host.scheduleEditor(rule)
            closeByHandle()
            host.scheduleEditor(rule.copy(id=1))
            closeByHandle()
            host.debtDetails(Debt(Entry(1,debt,400.toBigDecimal(),now),"Анна",now.toLocalDate(),emptyList()))
            closeByHandle()
            host.openPrice(milk.name)
            closeByHandle()
            val goal=Goal(1,"Отпуск",5000.toBigDecimal(),listOf(Deposit(1,100.toBigDecimal(),now,null)),Design.PIG,-1,"")
            val page=host.goalPage(listOf(goal))
            for(action in listOf("Добавить цель","Изменить цель · Отпуск","Пополнить","Снять","Пополнения · Отпуск")) {
                page.click(action)
                closeByHandle()
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun sheetPullPreview() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            root.click("Лимит")
            ui.idleFor(Duration.ofSeconds(14))
            val chat=dialogRoot
            chat.click("Строим бюджет 🧱")
            ui.idleFor(Duration.ofMillis(500))
            val window=dialog
            val top=dialogRoot
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
            val frames=File("build/screens/pull").apply { mkdirs() }
            val scale=393f/chat.width
            val image=Bitmap.createBitmap(393,(chat.height*scale).toInt(),Bitmap.Config.ARGB_8888)
            var index=0
            fun sample() {
                val canvas=Canvas(image)
                canvas.scale(scale,scale)
                chat.draw(canvas)
                if(window.isShowing) {
                    canvas.drawColor(tint(0,(255*window.window!!.attributes.dimAmount).toInt()))
                    canvas.translate(0f,(chat.height-top.height).toFloat())
                    top.draw(canvas)
                }
                File(frames,("${100+index++}.png")).outputStream().use {
                    image.compress(Bitmap.CompressFormat.PNG,100,it)
                }
            }
            fun advance() {
                // Drive each Choreographer frame before sampling the 40 ms GIF interval.
                repeat(4) { ui.idleFor(Duration.ofMillis(10)) }
                sample()
            }
            fun pull(steps:List<Int>) {
                val time=SystemClock.uptimeMillis()
                fun point(a:Int,dy:Int) {
                    val e=MotionEvent.obtain(time,SystemClock.uptimeMillis(),a,175.dp.toFloat(),(12+dy).dp.toFloat(),0)
                    window.dispatchTouchEvent(e)
                    e.recycle()
                }
                point(MotionEvent.ACTION_DOWN,0)
                for(d in steps) { ui.idleFor(Duration.ofMillis(40)); point(MotionEvent.ACTION_MOVE,d); sample() }
                point(MotionEvent.ACTION_UP,steps.last())
                val positions=List(9) {
                    advance()
                    if(window.isShowing) (top as ViewGroup).getChildAt(0).translationY else top.height.toFloat()
                }
                if(steps.last()>112 && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    assertTrue(positions.toString(),positions.zipWithNext().all { (a,b) -> a<=b })
                    assertTrue(positions.toString(),positions.distinct().size>=4)
                    assertTrue(positions.toString(),positions.first()>steps.last().dp)
                }
            }
            sample()
            pull(listOf(10,21,32,44,55,61,64,65))
            assertTrue(window.isShowing)
            pull(listOf(10,22,44,69,99,131,160,185,208))
            assertFalse(window.isShowing)
            image.recycle()
        } finally {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            controller.pause().stop().destroy()
        }
    }

    @Test fun forecastGuideFoldsToSingleLineAndRemembersChoice() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val today=java.time.LocalDate.of(2026,12,29)
            val data=Forecast(Period(java.time.YearMonth.from(today)),today,"89260.90".toBigDecimal(),
                "28530.14".toBigDecimal(),"60730.76".toBigDecimal(),List(20){ 2900.toBigDecimal() },
                listOf(980,4350,1690,2350,1500,790,570).map { it.toBigDecimal() })
            host.forecastPrefs.edit().putInt("guideGraph",1).putString("mode","FREE").apply()
            val board=host.column().apply { setBackgroundColor(backdrop); pad(16) }
            val card=board.put(host.forecastPanel(data))
            val heading=card.getChildAt(0)
            val details=card.getChildAt(1)
            val info=heading.find("Как рассчитан ориентир")!!
            val sum=requireNotNull(data.allowance(SpendingMode.FREE)).limitText()
            fun frames()=ui.idleFor(Duration.ofMillis(450))
            assertEquals(View.VISIBLE,info.visibility)
            card.click("Ориентир на сегодня")
            frames()
            assertEquals(View.GONE,info.visibility)
            assertEquals(View.GONE,details.visibility)
            assertNotNull(heading.find("Сегодня"))
            assertNotNull(heading.find("Обсудить прогноз"))
            assertNotNull(heading.find(sum))
            val restored=host.forecastPanel(data)
            assertEquals(View.GONE,restored.getChildAt(1).visibility)
            assertNotNull(restored.getChildAt(0).find(sum))
            val deficit=host.forecastPanel(data.copy(balance=(-500).toBigDecimal()))
            assertNotNull(deficit.getChildAt(0).find("Свободных денег нет"))
            assertNull(deficit.getChildAt(0).find("0 ₽"))
            val empty=host.forecastPanel(data.copy(limit=null))
            assertNull(empty.find("Развернуть карточку лимита"))
            assertNotNull(empty.find("Лимит"))
            card.click("Сегодня")
            frames()
            assertEquals(View.VISIBLE,details.visibility)
            assertEquals(View.VISIBLE,info.visibility)
            assertTrue(host.forecastPrefs.getBoolean("guideExpanded",false))
            (details as CardFold).foldForDrag()
            frames()
            assertEquals(View.GONE,info.visibility)
            assertTrue(host.forecastPrefs.getBoolean("guideExpanded",false))
            details.restoreAfterDrag()
            frames()
            assertEquals(View.VISIBLE,info.visibility)
            board.put(restored,top=14)
            board.put(deficit,top=14)
            board.put(empty,top=14)
            capture(board,"guide-folded",393,540)
            assertEquals(66.dp,restored.height)
            assertEquals(1,(restored.find(sum) as TextView).lineCount)
            host.privacy.setHidden(true)
            host.forecastPrefs.edit().putBoolean("guideExpanded",false).apply()
            val masked=host.forecastPanel(data)
            assertNull(masked.find(sum))
            assertNotNull(masked.getChildAt(0).find(HIDDEN_AMOUNT))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastDetailsSwipeChangesSheetAndCard() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val today=java.time.LocalDate.of(2026,12,22)
            val loan=Debt(Entry(7,Category(17,Kind.INCOME,"Долг","",debt=true),
                1200.toBigDecimal(),today.atStartOfDay()),"Иван",today.plusDays(2),emptyList())
            val data=Forecast(Period(java.time.YearMonth.from(today)),today,14250.toBigDecimal(),
                6250.toBigDecimal(),54480.toBigDecimal(),List(20){ 900.toBigDecimal() },emptyList(),
                scheduled=800.toBigDecimal(),debts=listOf(loan),reservedDebtIds=setOf(7L))
            host.forecastPrefs.edit().putString("mode","BALANCED").apply()
            val panel=host.forecastPanel(data)
            fun frames()=ui.idleFor(Duration.ofMillis(460))
            panel.click("Как рассчитан ориентир")
            frames()
            fun check(mode:SpendingMode,held:String,free:String,day:String) {
                val sheet=dialogRoot
                val result=sheet.find("$free ₽ ÷ 10 дней = $day ₽") as TextView
                val styled=result.text as android.text.Spanned
                val span=styled.getSpans(0,styled.length,android.text.style.ForegroundColorSpan::class.java).single()
                assertEquals(mode.chatColor,span.foregroundColor)
                assertEquals("$day ₽",styled.subSequence(styled.getSpanStart(span),styled.getSpanEnd(span)).toString())
                assertTrue(result.isShown)
                assertNotNull(sheet.find("$held ₽"))
                assertNotNull(sheet.find("$free ₽"))
                assertNotNull(sheet.find("8 000 ₽"))
                assertNotNull(panel.find("Режим расходов · "+mode.title))
                assertNotNull(panel.find("$day ₽"))
                assertEquals(mode.name,host.forecastPrefs.getString("mode",null))
            }
            capture(dialogRoot,"limit-balanced")
            check(SpendingMode.BALANCED,"2 300","5 700","570")
            dialogRoot.click("Платежи и резервы")
            frames()
            capture(dialogRoot,"limit-details")
            for(value in listOf("1 200 ₽","800 ₽","300 ₽")) assertTrue(dialogRoot.find(value)!!.isShown)
            fun swipe(distance:Int,cancel:Boolean=false) {
                val track=dialogRoot.all().filterIsInstance<SwipePicker>().single()
                Touch(dialogRoot,track).apply {
                    send(MotionEvent.ACTION_DOWN)
                    send(MotionEvent.ACTION_MOVE,dx=distance.dp)
                    send(if(cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP,dx=distance.dp)
                    finish()
                }
            }
            swipe(-85,true)
            check(SpendingMode.BALANCED,"2 300","5 700","570")
            swipe(-100)
            check(SpendingMode.FREE,"2 000","6 000","600")
            capture(dialogRoot,"limit-free")
            swipe(-96)
            check(SpendingMode.SAVE,"3 200","4 800","480")
            capture(dialogRoot,"limit-keeper")
            swipe(93)
            check(SpendingMode.FREE,"2 000","6 000","600")
            val track=dialogRoot.all().filterIsInstance<SwipePicker>().single()
            Touch(dialogRoot,track).apply {
                val x=track.width/2-18.dp
                send(MotionEvent.ACTION_DOWN,dx=x,dy=-30.dp)
                send(MotionEvent.ACTION_UP,dx=x,dy=-30.dp)
                finish()
            }
            check(SpendingMode.SAVE,"3 200","4 800","480")
            capture(dialogRoot,"limit-narrow",320,720)
            dialogRoot.click("Закрыть")
            frames()
            val restored=host.forecastPanel(data)
            restored.click("Как рассчитан ориентир")
            frames()
            check(SpendingMode.SAVE,"3 200","4 800","480")
            host.privacy.setHidden(true)
            frames()
            assertTrue(dialogRoot.all().filterIsInstance<TextView>().none { it.text.contains("₽") })
            host.privacy.setHidden(false)
            frames()
            check(SpendingMode.SAVE,"3 200","4 800","480")
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastOverrunRateAndLegend() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val today=java.time.LocalDate.of(java.time.LocalDate.now().year,12,30)
            val data=Forecast(Period(java.time.YearMonth.from(today)),today,15000.toBigDecimal(),
                "28530.14".toBigDecimal(),"60730.76".toBigDecimal(),List(20) { 900.toBigDecimal() },
                listOf(180,4200,1200,1350,700,390,100).map { it.toBigDecimal() },
                scheduled=500.toBigDecimal(),expensesByDay=mapOf(today to 100.toBigDecimal()))
            assertNotNull(data.paymentWarning)
            assertEquals("383.87",data.overrunRemaining?.exact())
            assertEquals("0",data.dailyGuide.exact())
            assertNull(data.copy(balance=400.toBigDecimal()).overrunRemaining)
            assertNull(data.copy(balance=0.toBigDecimal()).overrunRemaining)
            assertEquals("250",data.copy(balance=1000.toBigDecimal()).overrunRemaining?.exact())
            val board=host.column().apply { setBackgroundColor(FinanceStyle.canvas); pad(16) }
            host.forecastPrefs.edit().putInt("guideGraph",0).apply()
            val over=board.put(host.forecastPanel(data))
            assertNotNull(over.find("383.87 ₽"))
            assertNull(over.find("483.87 ₽"))
            assertNotNull(host.forecastPanel(data.copy(scheduled=0.toBigDecimal())).find("383.87 ₽"))
            assertNotNull(host.forecastPanel(data.copy(expensesByDay=emptyMap())).find("483.87 ₽"))
            assertNotNull(host.forecastPanel(data.copy(expensesByDay=mapOf(today to 900.toBigDecimal()))).find("0 ₽"))
            assertNotNull(over.find("По возможности воздержитесь от трат"))
            host.forecastPrefs.edit().putInt("guideGraph",1).apply()
            val regular=board.put(host.forecastPanel(data.copy(limit=80000.toBigDecimal())),top=12)
            capture(board,"guide-restored",393,555)
            for(card in listOf(over,regular)) {
                fun baseline(tv:TextView):Float {
                    var y=tv.baseline.toFloat()+tv.layout.getLineBaseline(tv.lineCount-1)-tv.layout.getLineBaseline(0)
                    var v:View=tv
                    while(v!==card) { y+=v.y; v=v.parent as View }
                    return y
                }
                val period=card.all().filterIsInstance<TextView>().first { it.text.contains("До 31 декабря") }
                assertEquals(baseline(period),baseline(card.find("Траты за 7 дней") as TextView),1f)
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastLargePurchaseFromLedger() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val first=java.time.LocalDate.of(2026,4,1)
            val period=Period(java.time.YearMonth.from(first))
            await { host.findViewById<View>(android.R.id.content).find("Лимит")!=null }
            Ledger(host).use { db ->
                val salary=db.categories().first { it.kind==Kind.INCOME && !it.debt }
                val food=db.categories().first { it.kind==Kind.EXPENSE && !it.debt }
                db.saveEntry(Entry(0,salary,30000.toBigDecimal(),first.atStartOfDay()))
                fun load(day:Int)=db.forecast(period,db.report(period),15000.toBigDecimal(),first.withDayOfMonth(day))!!
                host.saveForecast(load(1),SpendingMode.BALANCED)
                val purchase=Entry(0,food,8000.toBigDecimal(),first.atTime(12,0))
                val id=db.saveEntry(purchase)
                val card=host.forecastPanel(host.forecastSettings(load(2)))
                assertNotNull(card.find("241.37 ₽"))
                card.click("Как рассчитан ориентир")
                ui.idleFor(Duration.ofMillis(450))
                val formula="500 − 258,63 = 241,37 ₽"
                assertNotNull(dialogRoot.find(formula))
                assertNotNull(dialogRoot.find("Перерасход 7 500 ₽ разделён на 29 дней: $formula."))
                capture(dialogRoot,"limit-large-purchase",320,780)
                dialogRoot.click("Закрыть")
                ui.idleFor(Duration.ofMillis(400))
                db.saveEntry(purchase.copy(id=id,amount=400.toBigDecimal()))
                assertEquals("600",host.forecastSettings(load(2)).dailyGuide.exact())
                db.deleteEntry(id)
                assertEquals("1000",host.forecastSettings(load(2)).dailyGuide.exact())
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastDayRemainderFromLedger() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val today=java.time.LocalDate.of(2026,12,30)
            val period=Period(java.time.YearMonth.from(today))
            await { host.findViewById<View>(android.R.id.content).find("Лимит")!=null }
            Ledger(host).use { db ->
                val salary=db.categories().first { it.kind==Kind.INCOME && !it.debt }
                val food=db.categories().first { it.kind==Kind.EXPENSE && !it.debt }
                val yesterday=today.minusDays(1).atStartOfDay()
                db.saveEntry(Entry(0,salary,90000.toBigDecimal(),yesterday))
                db.saveEntry(Entry(0,food,28530.toBigDecimal(),yesterday))
                fun load(day:java.time.LocalDate=today)=db.forecast(period,db.report(period),15000.toBigDecimal(),day)!!
                assertEquals("483.87",load().overrunRemaining?.exact())
                val purchase=Entry(0,food,100.toBigDecimal(),today.atTime(11,25))
                val id=db.saveEntry(purchase)
                val forecast=load()
                assertEquals("383.87",forecast.overrunRemaining?.exact())
                val board=host.column().apply { setBackgroundColor(FinanceStyle.canvas); pad(16) }
                val card=board.put(host.forecastPanel(forecast))
                assertNotNull(card.find("383.87 ₽"))
                assertNotNull(card.find("По возможности воздержитесь от трат"))
                capture(board,"daily-after",393,245)
                card.click("Как рассчитан ориентир")
                ui.idleFor(Duration.ofMillis(450))
                assertNull(dialogRoot.find("Пересмотреть лимит"))
                assertNotNull(dialogRoot.find("Лимит на сегодня"))
                assertNotNull(dialogRoot.find("483.87 ₽"))
                assertNotNull(dialogRoot.find("100 ₽"))
                for(width in listOf(393,320)) {
                    capture(dialogRoot,"daily-detail-$width",width,780)
                    val value=dialogRoot.find("383.87 ₽") as TextView
                    assertEquals(1,value.lineCount)
                    assertEquals(0,value.layout.getEllipsisCount(0))
                    assertTrue(value.layout.getLineWidth(0)<=value.width+1f)
                }
                dialogRoot.click("Закрыть")
                ui.idleFor(Duration.ofMillis(400))
                host.forecastPrefs.edit().putBoolean("guideExpanded",false).apply()
                assertNotNull(host.forecastPanel(forecast).find("383.87 ₽"))
                db.saveEntry(purchase.copy(id=id,amount=600.toBigDecimal()))
                assertEquals("0",load().overrunRemaining?.exact())
                assertEquals("483.87",load(today.plusDays(1)).overrunRemaining?.exact())
                db.deleteEntry(id)
                assertEquals("483.87",load().overrunRemaining?.exact())
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastGuideSeparatesCurrentAndNextLimits() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val today=java.time.LocalDate.of(2026,12,28)
            val data=Forecast(Period(java.time.YearMonth.from(today)),today,15000.toBigDecimal(),
                "28530.14".toBigDecimal(),"60730.76".toBigDecimal(),emptyList(),
                listOf(180,420,1200,240,100,390,265).map { it.toBigDecimal() },
                plannedNext="25677.13".toBigDecimal())
            fun balance(card:Card?)=host.balancePanel(Totals("10877.53".toBigDecimal(),data.spent),
                data.balance,"Баланс на конец месяца",card) as BalancePanel
            assertTrue(darkTheme)
            assertFalse((balance(null).find(data.balance.rubles()) as TextView).typeface.isBold)
            val bank=Card(1,"ВТБ","6170")
            assertEquals(BalanceStyle.GRAPHITE,balance(null).style)
            assertEquals(BalanceStyle.GRAPHITE,balance(bank).style)
            assertEquals(BalanceStyle.GRAPHITE,balance(bank.copy(bank="Т-Банк")).style)
            assertEquals(BalanceStyle.GRAPHITE,balance(bank.copy(bank="Сбербанк")).style)
            assertNull(balance(null).find("•• 6170"))
            assertNotNull(balance(bank).find("•• 6170"))
            val panel=host.forecastPanel(data)
            assertNotNull(panel.find("Лимит превышен"))
            assertNotNull(panel.find("Обсудить прогноз"))
            assertNotNull(panel.find(data.dailyGuide.rubles()))
            assertNull(panel.find("Режим расходов · Балансирующий"))
            val preview=host.column().apply { setBackgroundColor(0xff121212.toInt()); pad(16) }
            preview.put(balance(bank))
            val variants=host.column().apply { setBackgroundColor(0xff121212.toInt()); pad(16) }
            for(index in 0..2) {
                host.forecastPrefs.edit().putInt("guideGraph",index).apply()
                panel.click("Как рассчитан ориентир")
                assertNotNull(dialogRoot.find("Январь 2027 · лимит "+data.plannedNext!!.chatRubles()))
                assertNull(dialogRoot.find("Вид графика"))
                assertNotNull(dialogRoot.find("Сверх лимита"))
                if(index==0) capture(dialogRoot,"limit-over")
                dialogRoot.click("Закрыть")
                ui.idleFor(Duration.ofMillis(320))
                assertEquals(index,host.forecastPrefs.getInt("guideGraph",0))
                preview.put(host.forecastPanel(data),top=14)
                variants.put(host.forecastPanel(data.copy(limit=40000.toBigDecimal())),top=14)
            }
            capture(preview,"forecast-graphite",393,770)
            capture(variants,"forecast-within",393,720)
            val narrow=host.column().apply { setBackgroundColor(0xff121212.toInt()); pad(16) }
            narrow.put(balance(null))
            narrow.put(host.forecastPanel(data.copy(limit=null)),top=14)
            narrow.put(host.forecastPanel(data.copy(limit=data.spent)),top=14)
            capture(narrow,"forecast-narrow",320,625)
            val blank=host.forecastPanel(data.copy(limit=null))
            assertNotNull(blank.find("Лимит"))
            assertNull(blank.find("15182.69".toBigDecimal().rubles()))
            host.privacy.setHidden(true)
            assertNull(balance(bank).find("•• 6170"))
            val hidden=host.forecastPanel(data)
            assertNotNull(hidden.find(HIDDEN_AMOUNT))
            assertTrue(hidden.all().filterIsInstance<TextView>().none { it.text.any(Char::isDigit) })
            hidden.click("Как рассчитан ориентир")
            assertTrue(dialogRoot.all().filterIsInstance<TextView>().none { it.text.contains("483") })
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastReturnToQuestionAndDates() {
        val today=java.time.LocalDate.now()
        val data=Forecast(Period(),today,null,0.toBigDecimal(),15000.toBigDecimal(),
            List(10) { 500.toBigDecimal() },emptyList())
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            val key=data.period.budgetKey+".times"
            fun waitForTurn()=ui.idleFor(Duration.ofSeconds(14))
            fun send(text:String) { dialogRoot.click("Отправить · $text"); waitForTurn() }
            fun stamps()=dialogRoot.all().filterIsInstance<ChatStamp>().toList()
            host.forecastChat(data)
            waitForTurn()
            send(Chat.start())
            val before=stamps().size
            send(Chat.custom())
            assertNotNull(dialogRoot.find(Chat.inputLimit("месяц")))
            assertEquals(before+2,stamps().size)
            dialogRoot.click("Отправить · "+Chat.ready())
            assertNull(dialogRoot.find(Chat.inputLimit("месяц")))
            assertEquals(before+1,stamps().size)
            assertNotNull(dialogRoot.find("Отправить · Лимит — 15 000 ₽"))
            assertNotNull(dialogRoot.find(Chat.proposeLimit(15000.toBigDecimal().chatRubles(),"месяц")))
            waitForTurn()
            assertTrue(stamps().all { it.text.matches(Regex("[0-9]{2}:[0-9]{2}")) })
            send("Лимит — 15 000 ₽")
            send(Chat.details())
            send(Chat.custom())
            send(Chat.ready())
            assertNotNull(dialogRoot.find("Отправить · Отложу 3 000 ₽"))
            assertEquals(2,stamps().count { it.own && (it.parent as View).find(Chat.custom())!=null })
            dialogRoot.click("Закрыть")
            waitForTurn()
            val times=org.json.JSONObject(host.forecastPrefs.getString(key,null)!!)
            val old=today.withDayOfYear(1).minusDays(1)
            fun epoch(day:java.time.LocalDate,h:Int,m:Int)=day.atTime(h,m).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            for(k in listOf("0.helloSave.0","0.helloBalance.0","0.helloFree.0")) {
                assertTrue(k,times.has(k))
                times.put(k,epoch(old,23,59))
            }
            times.put("0.helloFree.1",epoch(today,0,1))
            host.forecastPrefs.edit().putString(key,times.toString()).apply()
            host.forecastChat(data)
            waitForTurn()
            assertEquals("31 декабря "+old.year,old.chatDay())
            assertEquals("1 января",today.withDayOfYear(1).chatDay())
            assertEquals("00:01",stamps()[3].text.toString())
            assertEquals("23:59",stamps()[2].text.toString())
            val body=host.access.sheets.last().body
            assertEquals(1,body.all().filterIsInstance<TextView>().count { it.text.toString()==today.chatDay() })
            val scroll=body.parent as ScrollView
            scroll.scrollTo(0,120.dp)
            val chip=checkNotNull(dialogRoot.find(old.chatDay()))
            assertTrue(chip.isShown)
            capture(dialogRoot,"chat-calendar",heightDp=720)
            scroll.scrollTo(0,750.dp)
            assertEquals(today.chatDay(),(chip as TextView).text.toString())
            waitForTurn()
            assertFalse(chip.isShown)
            assertNotNull(dialogRoot.find("Отправить · Отложу 3 000 ₽"))
            capture(dialogRoot,"chat-ready",bottom=true)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastChangeExceededLimitKeepsHistory() {
        val today=java.time.LocalDate.now()
        val data=Forecast(Period(),today,15000.toBigDecimal(),"28530.14".toBigDecimal(),
            "60730.76".toBigDecimal(),List(10) { 500.toBigDecimal() },emptyList())
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            fun frames()=ui.idleFor(Duration.ofSeconds(18))
            fun send(text:String) { dialogRoot.click("Отправить · $text"); frames() }
            fun transcript()=host.access.sheets.last().body.all().filterIsInstance<TextView>()
                .filterNot { it is ChatStamp }.map { it.text.toString() }.toList()
            host.forecastChat(data)
            frames()
            assertNotNull(dialogRoot.find("Отправить · Изменить лимит"))
            val options=listOf("Зарплата и цели","Разобрать покупки",Chat.remove(),Chat.change())
            assertEquals(options,transcript().takeLast(options.size))
            val messages=transcript().dropLast(options.size)
            assertTrue(messages.isNotEmpty())
            send("Изменить лимит")
            val revised=transcript()
            assertEquals(messages+Chat.changeNext(),revised.take(messages.size+1))
            assertEquals(1,dialogRoot.all().filterIsInstance<ChatStamp>().count { it.own })
            assertNotNull(dialogRoot.find("Отправить · Своя сумма"))
            assertNull(dialogRoot.find("Отправить · "+Chat.more("3 месяца")))
            send("План на следующий месяц")
            send(Chat.more("3 месяца"))
            val first=transcript()
            send(Chat.custom())
            send(Chat.ready())
            assertEquals(first.takeWhile { it!=Chat.acceptPlan() },transcript().takeWhile { it!=Chat.custom() })
            assertNull(dialogRoot.find(Chat.inputNext("месяц")))
            assertNotNull(dialogRoot.find("Отправить · "+Chat.acceptPlan()))
            val saved=transcript()
            dialogRoot.click("Закрыть")
            frames()
            host.forecastChat(data)
            frames()
            assertEquals(saved,transcript())
            val next=data.period.after(1).budgetKey
            host.forecastPrefs.edit().putString(next,"44000").apply()
            send(Chat.acceptPlan())
            assertEquals("44000",host.forecastPrefs.getString(next,null))
            send(Chat.again())
            assertEquals("44000",host.forecastPrefs.getString(next,null))
            assertFalse(host.forecastPrefs.contains(data.period.after(2).budgetKey))
            send(Chat.take(data.steps.first().rubles()))
            send(Chat.done())
            assertEquals(data.steps.first().exact(),host.forecastPrefs.getString(next,null))
            assertFalse(host.forecastPrefs.contains(data.period.after(2).budgetKey))
            assertTrue(Chat.moreSpent("150 ₽").endsWith("Но давайте чуть притормозим 😅"))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun exceededLimitEditsCurrentAndRejectsLongPaste() {
        val data=Forecast(Period(),java.time.LocalDate.now(),15000.toBigDecimal(),"28530.14".toBigDecimal(),
            "60730.76".toBigDecimal(),List(10) { 500.toBigDecimal() },emptyList())
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val key=data.period.budgetKey
            val next=data.period.after(1).budgetKey
            host.forecastPrefs.edit().putString(key,"15000").putString(next,"44000").apply()
            fun frames()=ui.idleFor(Duration.ofSeconds(18))
            fun send(text:String) { dialogRoot.click("Отправить · $text"); frames() }
            host.forecastChat(data)
            frames()
            send("Изменить лимит")
            send("Своя сумма")
            val amount=dialogRoot.all().filterIsInstance<EditText>().first()
            amount.requestFocus()
            val digits="123456789012345678901234"
            for(c in digits) {
                amount.text.append(c)
                assertEquals(amount.length(),amount.selectionEnd)
            }
            assertEquals(groupedDigits(digits),amount.value)
            amount.setSelection(6)
            amount.text.insert(6,"9")
            assertEquals(25,amount.value.count(Char::isDigit))
            amount.setText("9".repeat(300))
            dialogRoot.click("Ответить")
            assertNotNull(amount.error)
            assertEquals("15000",host.forecastPrefs.getString(key,null))
            amount.setText("20000")
            dialogRoot.click("Ответить")
            frames()
            assertNull(dialogRoot.find("Отправить · "+Chat.more("3 месяца")))
            send(Chat.leave())
            assertEquals("20000",host.forecastPrefs.getString(key,null))
            assertEquals("44000",host.forecastPrefs.getString(next,null))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastReplyFlightAndPrivacy() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
            root.click("Лимит")
            repeat(230) { ui.idleFor(Duration.ofMillis(40)) }
            val chosen=checkNotNull(dialogRoot.find("Отправить · Кто вы такие?"))
            val other=checkNotNull(dialogRoot.find("Отправить · Давайте начнём"))
            assertTrue(chosen.width>0)
            assertTrue(chosen.performClick())
            repeat(5) { ui.idleFor(Duration.ofMillis(20)) }
            if(android.animation.ValueAnimator.areAnimatorsEnabled()) {
                assertTrue("scale="+chosen.scaleX,chosen.scaleX>1f)
                assertTrue("fade="+other.alpha,other.alpha>0f && other.alpha<1f)
                assertTrue("shift="+chosen.translationY,chosen.translationY!=0f)
            }
            dialogRoot.click("Скрыть суммы")
            repeat(12) { ui.idleFor(Duration.ofMillis(40)) }
            assertNull(chosen.parent)
            assertNull(other.parent)
            assertEquals(1,dialogRoot.all().count { it.contentDescription?.startsWith("Ваш ответ · Кто вы такие?")==true })
        } finally {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            controller.pause().stop().destroy()
        }
    }

    @Test fun forecastEmptyAccountPurchaseAndPlan() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            fun advance()=repeat(240) { ui.idleFor(Duration.ofMillis(40)) }
            fun send(value:String) { dialogRoot.click("Отправить · "+value); advance() }
            fun contains(value:String)=dialogRoot.all().filterIsInstance<TextView>().any { it.text.contains(value) }
            root.click("Лимит")
            advance()
            send("Давайте начнём")
            assertTrue(contains("Укажите остаток"))
            assertFalse(contains("тратили в среднем"))
            assertNull(dialogRoot.find("Отправить · Своя сумма"))
            send("Указать остаток")
            dialogRoot.click("Закрыть")
            advance()
            Ledger(host).use { assertTrue(it.history().isEmpty()) }
            assertNotNull(dialogRoot.find("Отправить · Указать остаток"))
            assertNull(dialogRoot.find("Отправить · Своя сумма"))
            send("Позже")
            assertNull(dialogRootOrNull())
            assertFalse(host.forecastPrefs.contains(Period().budgetKey))
            root.click("Лимит")
            advance()
            if (dialogRoot.find("Отправить · Давайте начнём") != null) send("Давайте начнём")
            send("Указать остаток")
            dialogRoot.all().filterIsInstance<EditText>().first().setText("20000")
            dialogRoot.click("Записать доход")
            await { dialogRootOrNull()!=null && dialogRoot.find("Записать доход")==null }
            advance()
            assertTrue(contains("Какой лимит поставить"))
            send("Своя сумма")
            dialogRoot.all().filterIsInstance<EditText>().first().setText("15000")
            dialogRoot.click("Ответить")
            advance()
            assertTrue(contains("в день"))
            assertNull(dialogRoot.find("Отправить · Не откладывать — 0 ₽"))
            assertNull(dialogRoot.find("Отправить · Да, планирую"))
            assertFalse(contains("Выбрать режим"))
            capture(dialogRoot,"first-limit",bottom=true)
            send("Поставить другую сумму")
            send("Своя сумма")
            dialogRoot.all().filterIsInstance<EditText>().first().setText("15000")
            dialogRoot.click("Ответить")
            advance()
            send("Оставить 15 000 ₽")
            await { root.find("Ориентир на сегодня")!=null }
            val key=Period().budgetKey
            assertEquals("15000",host.forecastPrefs.getString(key,null))
            assertTrue(host.forecastPrefs.getBoolean("$key.simple",false))
            assertNull(root.find("Режим расходов · Балансирующий"))
            Ledger(host).use { assertEquals("20000",it.history().single().amount.exact()) }
            root.click("Обсудить прогноз")
            advance()
            assertNotNull(dialogRoot.find("Оставить "+15000.toBigDecimal().chatRubles()))
            send("Обсудить ещё раз")
            assertNotNull(dialogRoot.find("Отправить · Своя сумма"))
            send("Лимит — 20 000 ₽")
            assertNotNull(dialogRoot.find("Отправить · Не откладывать — 0 ₽"))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun quickLoanAndScheduledPayment() {
        val today=java.time.LocalDate.now()
        val inc=Category(17,Kind.INCOME,"Долг","fin:debt",debt=true)
        val loan=Debt(Entry(9,inc,3000.toBigDecimal(),today.atStartOfDay()),"Иван",today,emptyList())
        val data=Forecast(Period(),today,null,0.toBigDecimal(),20000.toBigDecimal(),emptyList(),emptyList(),
            scheduled=1000.toBigDecimal(),debts=listOf(loan))
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            fun frames()=ui.idleFor(Duration.ofSeconds(18))
            fun send(label:String) { dialogRoot.click("Отправить · "+label); frames() }
            host.forecastChat(data)
            frames()
            send(Chat.start())
            send(Chat.custom())
            dialogRoot.all().filterIsInstance<EditText>().first().setText("15000")
            dialogRoot.click("Ответить")
            frames()
            send(Chat.loanYes())
            val messages=dialogRoot.all().filterIsInstance<TextView>().joinToString(" "){it.text}.replace('\u00a0',' ')
            assertTrue(messages.contains("регулярные платежи"))
            assertTrue(messages.contains("11 000 ₽ на"))
            assertNull(dialogRoot.find("Отправить · Да, планирую"))
            send("Оставить 15 000 ₽")
            assertEquals(setOf("9"),host.forecastPrefs.getStringSet(data.period.budgetKey+".debts",null))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastKnowsOnlyPostedInflowsAcrossPeriods() {
        val today=java.time.LocalDate.of(2026,4,1)
        val period=Period(java.time.YearMonth.from(today))
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val income=db.categories().first { it.kind==Kind.INCOME && !it.debt }
            val expense=db.categories().first { it.kind==Kind.EXPENSE && !it.debt }
            fun load()=db.forecast(period,db.report(period),15000.toBigDecimal(),today)!!
            val snapshot=load().roundSnapshot()
            db.saveEntry(Entry(0,income,20000.toBigDecimal(),today.plusDays(2).atStartOfDay()))
            assertFalse(load().balanceKnown)
            assertEquals("500",load().dailyGuide.exact())
            val old=db.saveEntry(Entry(0,income,30000.toBigDecimal(),today.minusYears(1).atStartOfDay()))
            assertTrue(load().balanceKnown)
            assertEquals("500",load().dailyGuide.exact())
            assertFalse(load().replaySnapshot(snapshot).balanceKnown)
            db.saveEntry(Entry(0,expense,30000.toBigDecimal(),today.minusDays(1).atStartOfDay()))
            assertTrue(load().balanceKnown)
            assertFalse(load().canShowGuide)
            db.deleteEntry(old)
            assertFalse(load().balanceKnown)
            assertTrue(load().needsOpeningBalance)
            assertFalse(load().canShowGuide)
            val returned=db.writableDatabase.transferCategory(Kind.RETURN)
            db.saveEntry(Entry(0,returned,"30000.01".toBigDecimal(),today.atStartOfDay()))
            assertTrue(load().almostNoCash)
        }
    }

    @Test fun forecastExpensesWithoutIncomeAskForCurrentBalance() {
        val ctx=RuntimeEnvironment.getApplication()
        val key=Period().budgetKey
        ctx.forecastPrefs.edit().putString(key,"15000").putBoolean("$key.simple",true).apply()
        Ledger(ctx).use { db ->
            val expense=db.categories().first { it.kind==Kind.EXPENSE && !it.debt }
            db.saveEntry(Entry(0,expense,400.toBigDecimal(),LocalDateTime.now()))
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Указать остаток")!=null }
            assertNotNull(root.find("Доход пока не записан"))
            assertNull(root.find("Как рассчитан ориентир"))
            capture(root,"expenses-without-income")
            root.click("Указать остаток")
            dialogRoot.click("Закрыть")
            ui.idleFor(Duration.ofMillis(500))
            Ledger(host).use { assertEquals(1,it.history().size) }
            root.click("Обсудить прогноз")
            ui.idleFor(Duration.ofSeconds(18))
            assertNull(dialogRoot.find("Отправить · Изменить лимит"))
            dialogRoot.click("Отправить · Указать остаток")
            val form=dialogRoot
            form.all().filterIsInstance<EditText>().single().setText("1200")
            assertNotNull(form.find("В историю запишем доход 1 600 ₽"))
            form.click("Записать доход")
            await { root.find("Как рассчитан ориентир")!=null }
            assertEquals("15000",ctx.forecastPrefs.getString(key,null))
            assertTrue(ctx.forecastPrefs.getBoolean("$key.simple",false))
            Ledger(host).use { db ->
                assertEquals(2,db.history().size)
                assertEquals("1200",db.report(Period()).closing.balance.exact())
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastPlanPennyAndPaymentCards() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val first=java.time.LocalDate.of(2026,4,1)
            val plan=Forecast(Period(java.time.YearMonth.from(first)),first,15000.toBigDecimal(),
                0.toBigDecimal(),0.toBigDecimal(),emptyList(),emptyList(),balanceKnown=false)
            val known=plan.copy(balanceKnown=true)
            val penny=known.copy(balance="0.01".toBigDecimal())
            val short=known.copy(balance=4000.toBigDecimal(),scheduled=5000.toBigDecimal())
            val budget=short.copy(balance=20000.toBigDecimal(),scheduled=16000.toBigDecimal())
            val board=host.column().apply { setBackgroundColor(backdrop); pad(16) }
            val planned=board.put(host.forecastPanel(plan))
            assertNotNull(planned.find("500 ₽"))
            assertNotNull(planned.find("Как рассчитан ориентир"))
            val tiny=board.put(host.forecastPanel(penny),top=10)
            assertNotNull(tiny.find("Свободных денег почти нет"))
            assertNotNull(tiny.find("Добавить доход"))
            assertNull(tiny.find("0 ₽"))
            val blocked=board.put(host.forecastPanel(short),top=10)
            assertNotNull(blocked.find("Не хватает денег на платежи"))
            assertNotNull(blocked.find("Добавить доход"))
            assertNull(blocked.find("500 ₽"))
            capture(board,"plan-and-payments",393,925)
            val limited=host.forecastPanel(budget)
            assertNotNull(limited.find("Платежи не укладываются в лимит"))
            assertNotNull(limited.find("Обсудить лимит"))
            host.forecastPrefs.edit().putBoolean("guideExpanded",false).apply()
            assertNotNull(host.forecastPanel(plan).getChildAt(0).find("По плану"))
            assertNotNull(host.forecastPanel(short).getChildAt(0).find("Не хватает 1 000 ₽"))
            val deficit=short.copy(balance=3000.toBigDecimal(),scheduled=5300.toBigDecimal())
            assertNotNull(host.forecastPanel(deficit).getChildAt(0).find("Не хватает 2 300 ₽"))
            val optional=deficit.copy(scheduled=300.toBigDecimal(),savings=5000.toBigDecimal())
            assertNotNull(host.forecastPanel(optional).getChildAt(0).find("Не хватает 2 300 ₽"))
            assertNotNull(host.forecastPanel(penny).getChildAt(0).find("Свободных денег почти нет"))
            host.privacy.setHidden(true)
            assertFalse(host.forecastPanel(short).all().filterIsInstance<TextView>().any { it.text.any(Char::isDigit) })
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastCashStatusAndIncomeRefresh() {
        val ctx=RuntimeEnvironment.getApplication()
        val key=Period().budgetKey
        Ledger(ctx).use { db ->
            val expense=db.categories().first { it.kind==Kind.EXPENSE && !it.debt }
            val income=db.categories().first { it.kind==Kind.INCOME && !it.debt }
            db.saveEntry(Entry(0,income,100.toBigDecimal(),LocalDateTime.now()))
            db.saveEntry(Entry(0,expense,1350.toBigDecimal(),LocalDateTime.now()))
        }
        ctx.forecastPrefs.edit().putString(key,"15000").putString("mode","FREE").apply()
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Свободных денег нет")!=null }
            assertNotNull(root.find("Баланс: −1 250 ₽"))
            assertNull(root.find("Режим расходов · Щедрый"))
            capture(root,"cash-deficit")
            host.privacy.setHidden(true)
            await { root.find("Баланс: "+HIDDEN_AMOUNT)!=null }
            assertNull(root.find("Баланс: −1 250 ₽"))
            host.privacy.setHidden(false)
            await { root.find("Баланс: −1 250 ₽")!=null }
            root.click("Обсудить прогноз")
            ui.idleFor(Duration.ofSeconds(10))
            assertNotNull(dialogRoot.find("Не хватает "+1250.toBigDecimal().chatRubles()+"."))
            dialogRoot.click("Закрыть")
            ui.idleFor(Duration.ofSeconds(1))
            root.click("Добавить доход")
            await { dialogRootOrNull()!=null && dialogRoot.find("Зарплата")!=null }
            dialogRoot.click("Зарплата")
            dialogRoot.all().filterIsInstance<EditText>().first().setText("21250")
            dialogRoot.click("Добавить доход")
            await { root.find("Режим расходов · Щедрый")!=null }
            assertNull(root.find("Свободных денег нет"))
            val expected=15000.toBigDecimal().divide(Period().month.lengthOfMonth().toBigDecimal(),2,java.math.RoundingMode.DOWN)
            // Early in the month today's debit can cap the suggestion below the opening rate.
            val remainingDays=Period().month.lengthOfMonth()-java.time.LocalDate.now().dayOfMonth+1
            val available=(15000-1350).toBigDecimal().divide(remainingDays.toBigDecimal(),2,java.math.RoundingMode.DOWN)
            assertNotNull(root.find(expected.min(available).limitText()))
            assertEquals(expected.exact(),ctx.forecastPrefs.getString(key+".rate",null))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastRemoveKeepsConversationAndClosesOnAcknowledgement() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            val key=Period().budgetKey
            fun frames()=ui.idleFor(Duration.ofSeconds(15))
            fun send(label:String) { dialogRoot.click("Отправить · "+label); frames() }
            for(mode in SpendingMode.entries) {
                val data=Forecast(Period(),java.time.LocalDate.now(),15000.toBigDecimal(),0.toBigDecimal(),
                    (if(mode==SpendingMode.FREE) -150 else 20000).toBigDecimal(),List(9) { 500.toBigDecimal() },emptyList())
                host.forecastPrefs.edit().clear().apply()
                host.saveForecast(data,mode)
                val history=BudgetDialogue(data)
                history.answer(15000.toBigDecimal())
                history.answer(0.toBigDecimal())
                history.answer(0.toBigDecimal())
                history.completeRound(mode)
                history.applied=true
                history.save(host)
                host.forecastChat(data)
                frames()
                send("Убрать лимит")
                assertFalse(host.forecastPrefs.contains(key))
                assertNotNull(dialogRoot.find("Отправить · Спасибо"))
                assertNotNull(dialogRoot.find("Отправить · Хорошо"))
                assertNotNull(dialogRoot.find("Отправить · Обсудим новый лимит"))
                assertNotNull(dialogRoot.find(Chat.picked(mode.title)))
                val line=mode.limitRemoved("месяц",data.hasCash).lines().first()
                assertNotNull(dialogRoot.find(line))
                if(mode==SpendingMode.FREE) capture(dialogRoot,"cash-removed",heightDp=852,bottom=true)
                val cleared=data.copy(limit=null)
                dialogRoot.click("Закрыть")
                frames()
                host.forecastChat(cleared)
                frames()
                val ack=if(mode==SpendingMode.SAVE) "Хорошо" else "Спасибо"
                send(ack)
                assertNull(dialogRootOrNull())
                host.forecastChat(cleared)
                frames()
                assertNotNull(dialogRoot.find(Chat.picked(mode.title)))
                assertNotNull(dialogRoot.find(line))
                assertNotNull(dialogRoot.find(ack))
                assertNull(dialogRoot.find("Отправить · Спасибо"))
                assertNotNull(dialogRoot.find("Отправить · Своя сумма"))
                dialogRoot.click("Закрыть")
                frames()
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastReactionsFollowChoiceTimeAndTipWaitsForOpen() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            val data=Forecast(Period(),java.time.LocalDate.now(),15000.toBigDecimal(),0.toBigDecimal(),
                22000.toBigDecimal(),List(8) { 600.toBigDecimal() },emptyList())
            fun openAfter(ms:Long):Long {
                host.forecastPrefs.edit().clear().apply()
                host.saveForecast(data,SpendingMode.FREE)
                val history=BudgetDialogue(data)
                history.answer(15000.toBigDecimal())
                history.answer(0.toBigDecimal())
                history.answer(0.toBigDecimal())
                history.completeRound(SpendingMode.FREE)
                history.applied=true
                history.pickedAt=System.currentTimeMillis()-ms
                history.save(host)
                host.forecastChat(data)
                return history.pickedAt
            }
            fun advance(ms:Long)=ui.idleFor(Duration.ofMillis(ms))
            val first=Chat.winFree().lines().first()
            val second=Chat.winFree().lines()[1]
            val last=Chat.balanceToFree()
            openAfter(1550)
            assertNotNull(dialogRoot.find(first))
            assertNull(dialogRoot.find(second))
            assertNull(dialogRoot.find(last))
            assertNull(dialogRoot.find(Chat.boss()))
            advance(1000)
            assertNotNull(dialogRoot.find(second))
            assertNull(dialogRoot.find(last))
            dialogRoot.click("Закрыть")
            advance(500)
            val chosen=openAfter(10000)
            assertNotNull(dialogRoot.find(last))
            assertNull(dialogRoot.find(Chat.boss()))
            assertNull(dialogRoot.find("Отправить · Убрать лимит"))
            fun stamps()=org.json.JSONObject(host.forecastPrefs.getString(data.period.budgetKey+".times",null)!!)
            assertEquals(chosen+360+Chat.typingMs,stamps().getLong("0.winFree.0"))
            assertTrue(stamps().getLong("0.BALANCED.0")<chosen+10000)
            assertFalse(stamps().has("0.groupHint.0"))
            advance(1450)
            assertNotNull(dialogRoot.find(Chat.boss()))
            dialogRoot.click("Закрыть")
            advance(500)
            host.forecastChat(data)
            assertNotNull(dialogRoot.find(Chat.boss()))
            assertNull(dialogRoot.find(Chat.groupHint().lines().last()))
            advance(5000)
            assertNotNull(dialogRoot.find("Отправить · Убрать лимит"))
            assertEquals(1,dialogRoot.all().filterIsInstance<TextView>().count { it.text==Chat.boss() })
            assertTrue(BudgetDialogue(data).apply { restore(host) }.reacted)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastCarryFollowsLedgerAndLimitChanges() {
        val ctx=RuntimeEnvironment.getApplication()
        val first=java.time.LocalDate.of(2026,4,12)
        val period=Period(java.time.YearMonth.from(first))
        Ledger(ctx).use { db ->
            val expense=db.categories().first { it.kind==Kind.EXPENSE && !it.debt }
            fun load(offset:Long,limit:Int=15000)=ctx.forecastSettings(db.forecast(period,
                db.report(period),limit.toBigDecimal(),first.plusDays(offset))!!)
            val income=db.categories().first { it.kind==Kind.INCOME && !it.debt }
            db.saveEntry(Entry(0,income,50000.toBigDecimal(),first.atStartOfDay()))
            val basis=db.forecast(period,db.report(period),15000.toBigDecimal(),first)!!
            ctx.saveForecast(basis,SpendingMode.BALANCED)
            val entry=Entry(0,expense,400.toBigDecimal(),first.atStartOfDay())
            val id=db.saveEntry(entry)
            assertEquals("500",load(0).dailyGuide.exact())
            assertEquals("600",load(1).dailyGuide.exact())
            db.saveEntry(entry.copy(id=id,amount=650.toBigDecimal()))
            assertEquals("491.66",load(1).dailyGuide.exact())
            db.deleteEntry(id)
            assertEquals("1000",load(1).dailyGuide.exact())
            ctx.saveForecast(load(1).copy(limit=9000.toBigDecimal()),SpendingMode.FREE)
            assertNull(load(1,9000).carry)
            assertEquals("300",load(1,9000).dailyGuide.exact())
            ctx.saveForecast(load(1).copy(limit=null),SpendingMode.FREE)
            assertFalse(ctx.forecastPrefs.contains(period.budgetKey+".rate"))
        }
    }

    @Test fun forecastGroupedDebts() {
        val today=java.time.LocalDate.of(2026,11,1)
        val inc=Category(17,Kind.INCOME,"Долг","🤝",debt=true)
        fun loan(id:Long,person:String,due:Int,value:Int):Debt {
            val entry=Entry(id,inc,value.toBigDecimal(),today.atStartOfDay())
            return Debt(entry,person,today.withDayOfMonth(due),emptyList())
        }
        val a=loan(9,"Леха",15,4200)
        val b=loan(10," леха ",15,1000)
        val c=loan(11,"ЛЁХА",17,300)
        val payment=a.first.copy(id=120,amount=200.toBigDecimal(),category=inc.copy(kind=Kind.EXPENSE))
        val debts=listOf(c.copy(person="леха"),a.copy(payments=listOf(payment)),b)
        val byDate=debts.groupDebts()
        assertEquals(2,byDate.size)
        assertEquals("5000",byDate.first().remaining.exact())
        val other=listOf(b.copy(due=today.plusMonths(1)),b.copy(due=null),b.copy(first=payment))
        assertEquals(4,(debts+other).groupDebts(true).size)
        val data=Forecast(Period(java.time.YearMonth.from(today)),today,null,0.toBigDecimal(),
            15000.toBigDecimal(),emptyList(),emptyList(),debts=debts)
        val draft=BudgetDialogue(data)
        draft.answer(15000.toBigDecimal())
        val group=draft.loans.single()
        assertSame(group,draft.pendingLoan)
        fun text(mode:SpendingMode)=group.scheduleText(mode,false,today).replace('\u00a0',' ')
        assertEquals("Напоминаю: 15 ноября вам необходимо вернуть Лехе сумму 5 000 ₽.\nСрок следующего платежа — 17 ноября, размер — 300 ₽.\nОбщий долг составляет 5 300 ₽.",text(SpendingMode.SAVE))
        assertEquals("15 ноября нужно вернуть Лехе 5 000 ₽, а 17 ноября ещё 300 ₽.\nПредлагаю заранее отложить всю сумму, то есть 5 300 ₽, чтобы потом не ужиматься.",text(SpendingMode.BALANCED))
        assertEquals("Лехе должок 👀\n15 ноября отдаём 5 000 ₽\n17 ноября ещё 300 ₽\nПрипрячем всё сразу, чтобы без суеты?",text(SpendingMode.FREE))
        for(mode in SpendingMode.entries) {
            val hidden=group.scheduleText(mode,true,today)
            assertEquals(if(mode==SpendingMode.FREE) 2 else 3,hidden.split(HIDDEN_AMOUNT).size-1)
            assertFalse(hidden.contains("300"))
        }
        draft.answerLoan(group,true)
        assertEquals(setOf(9L,10L,11L),draft.forecast().reservedDebtIds)
        assertEquals("5300",draft.forecast().debtReserve.exact())
        assertNull(draft.pendingLoan)
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val now=LocalDateTime.now()
            val salary=db.categories().first { it.kind==Kind.INCOME && !it.debt }
            val costs=db.categories().filter { it.kind==Kind.EXPENSE && !it.debt }
            db.saveEntry(Entry(0,salary,"89260.90".toBigDecimal(),now))
            listOf("10530.14","8600","7400","2000").forEachIndexed { index,cost ->
                db.saveEntry(Entry(0,costs[index],cost.toBigDecimal(),now))
            }
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            draft.save(host)
            val restored=BudgetDialogue(data).apply { restore(host) }
            assertEquals("5300",restored.forecast().debtReserve.exact())
            restored.reconsiderLoan(restored.loans.single())
            assertEquals("0",restored.forecast().debtReserve.exact())
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Покупки")!=null }
            await { root.find("Покупки")!=null && root.all().filterIsInstance<TextView>().any { it.currentTextColor==ink } }
            ui.idleFor(Duration.ofMillis(380))
            capture(root,"standard-home")
            root.click("Аналитика")
            await { root.find("Баланс за месяц")!=null }
            ui.idleFor(Duration.ofMillis(380))
            capture(root,"standard-analytics")
            val list=host.debtPage(debts)
            assertEquals(2,list.all().filterIsInstance<TextView>().count { it.text.toString().equals("Леха",true) })
            list.click("Леха")
            assertNotNull(dialogRoot.find("Выберите запись для просмотра или изменения"))
            dialogRoot.click("Закрыть")
            host.forecastPrefs.edit().clear().apply()
            host.forecastChat(data)
            fun frames()=repeat(300) { ui.idleFor(Duration.ofMillis(40)) }
            frames()
            assertEquals(ChatStyle.header,dialog.window!!.statusBarColor)
            assertEquals(ChatStyle.canvas,dialog.window!!.navigationBarColor)
            dialogRoot.click("Отправить · Кто вы такие?")
            frames()
            fun lines()=dialogRoot.all().filterIsInstance<TextView>().map { it.text.toString() }.toList()
            assertFalse(lines().any { it.contains("зажмите свой ответ") })
            dialogRoot.click("Отправить · Давайте начнём")
            frames()
            val timeline=lines()
            val start=timeline.indexOf("Давайте начнём")
            assertTrue(start>=0 && timeline.indexOfFirst { it.contains("А и кстати") }>start)
            assertTrue(timeline.indexOfFirst { it.contains("зажмите свой ответ") }>start)
            // The suggested amount leaves 5% of the balance after the 5,300 due.
            dialogRoot.click("Отправить · Лимит — 14 515 ₽")
            frames()
            assertEquals(1,lines().count { it.contains("Лехе") })
            capture(dialogRoot,"group-debts",bottom=true)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastLowLimitReview() {
        val today=java.time.LocalDate.now()
        val data=Forecast(Period(),today,null,0.toBigDecimal(),15000.toBigDecimal(),emptyList(),emptyList())
        val low=data.copy(limit=1000.toBigDecimal(),spent=6000.toBigDecimal())
        assertTrue(low.veryLow)
        assertTrue(low.steps.isEmpty())
        assertTrue(data.needsWarning("999.99".toBigDecimal()))
        assertFalse(data.needsWarning("1000.01".toBigDecimal()))
        assertTrue(data.copy(history=List(8) { 2500.toBigDecimal() }).needsWarning(2100.toBigDecimal()))
        for(mode in SpendingMode.entries) {
            val check=LowReview(1000.toBigDecimal(),mode,false)
            val year=data.copy(period=Period(yearMode=true),balance=50000.toBigDecimal())
            val daily=1000.toBigDecimal().divide(year.periodDays.toBigDecimal(),2,java.math.RoundingMode.HALF_UP)
            assertTrue(check.question(year,false).contains(daily.chatRubles()))
            assertFalse(check.question(year,true).contains(daily.chatRubles()))
            assertFalse(check.question(data,false).contains("ниже ваших обычных"))
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            fun frames()=ui.idleFor(Duration.ofSeconds(14))
            fun send(label:String) { dialogRoot.click("Отправить · "+label); frames() }
            fun type(value:String) {
                dialogRoot.all().filterIsInstance<EditText>().first().setText(value)
                dialogRoot.click("Ответить")
                frames()
            }
            host.forecastChat(data)
            frames()
            send("Давайте начнём")
            send("Своя сумма")
            type("1000")
            val key=data.period.budgetKey
            assertFalse(host.forecastPrefs.contains(key))
            fun controls()=dialogRoot.all().mapNotNull { it.contentDescription?.toString() }
                .filter { it.startsWith("Отправить · ") }.map { it.substringAfter(" · ") }.toList()
            val options=listOf("Да, оставить 1 000 ₽","Поставить другую сумму","Убрать лимит","Своя сумма")
            assertEquals(options,controls())
            capture(dialogRoot,"low-review",bottom=true)
            dialogRoot.click("Закрыть")
            frames()
            host.forecastChat(data)
            frames()
            assertEquals(options,controls())
            send("Поставить другую сумму")
            send("Своя сумма")
            type("750")
            send("Да, оставить 750 ₽")
            assertEquals("750",host.forecastPrefs.getString(key,null))
            await { root.find("Очень низкий лимит")!=null }
            assertNull(root.find("Ориентир на сегодня"))
            capture(root,"low-card")
            root.click("Обсудить прогноз")
            frames()
            send("Изменить лимит")
            send("Своя сумма")
            type("750.00")
            assertNull(dialogRootOrNull())
            root.click("Обсудить прогноз")
            frames()
            send("Изменить лимит")
            send("Своя сумма")
            type("800")
            send("Своя сумма")
            type("800")
            assertEquals("800",host.forecastPrefs.getString(key,null))
            host.forecastChat(data.copy(limit=800.toBigDecimal()))
            frames()
            send("Изменить лимит")
            send("Своя сумма")
            type("600")
            send("Убрать лимит")
            assertNull(host.forecastPrefs.getString(key,null))
            val chat=dialog
            send("Обсудим новый лимит")
            assertSame(chat,dialog)
            assertNotNull(dialogRoot.find("Убрать лимит"))
            assertNotNull(dialogRoot.find("Обсудим новый лимит"))
            assertNotNull(dialogRoot.find("Отправить · Своя сумма"))
            assertNull(dialogRoot.find("Отправить · Давайте начнём"))
            assertNull(dialogRoot.find("Отправить · Спасибо"))
            assertNull(host.forecastPrefs.getString(key,null))
            dialogRoot.click("Закрыть")
            frames()
            host.forecastChat(data)
            frames()
            assertNotNull(dialogRoot.find("Обсудим новый лимит"))
            assertNotNull(dialogRoot.find("Отправить · Своя сумма"))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastInsightPrivacyAndReturn() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            val data=Forecast(Period(),java.time.LocalDate.now(),15000.toBigDecimal(),0.toBigDecimal(),
                20000.toBigDecimal(),emptyList(),emptyList())
            fun frames()=ui.idleFor(Duration.ofSeconds(30))
            host.forecastChat(data)
            frames()
            dialogRoot.click("Отправить · Зарплата и цели")
            await { ui.idleFor(Duration.ofMillis(500)); dialogRoot.find("Отправить · Вернуться к бюджету")!=null }
            frames()
            dialogRoot.click("Отправить · Вернуться к бюджету")
            frames()
            dialogRoot.click("Отправить · Разобрать покупки")
            await { ui.idleFor(Duration.ofMillis(500)); dialogRoot.find("Отправить · Вернуться к бюджету")!=null }
            frames()
            dialogRoot.click("Скрыть суммы")
            frames()
            assertNull(dialogRoot.find("Отправить · Разобрать покупки"))
            assertNull(dialogRoot.find("Отправить · Вернуться к бюджету"))
            dialogRoot.click("Показать суммы")
            frames()
            assertNotNull(dialogRoot.find("Отправить · Зарплата и цели"))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastCommonAdvice() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            val data=Forecast(Period(),java.time.LocalDate.now(),null,0.toBigDecimal(),20000.toBigDecimal(),
                emptyList(),emptyList(),historyReady=true)
            val draft=BudgetDialogue(data).apply {
                welcome=false
                started=true
                answer(15000.toBigDecimal())
                repeat(3) { answer(0.toBigDecimal()) }
            }
            host.prepareForecastChat(data,draft) {}.open()
            fun frames()=ui.idleFor(Duration.ofSeconds(30))
            fun offers()=dialogRoot.all().filter { it.contentDescription?.startsWith("Выбрать · ")==true }.toList()
            frames()
            assertEquals(1,offers().size)
            dialogRoot.click("Скрыть суммы")
            frames()
            assertTrue(offers().single().contentDescription.contains(HIDDEN_AMOUNT))
            dialogRoot.click("Показать суммы")
            frames()
            dialogRoot.click("Отправить · Сравнить режимы")
            frames()
            assertEquals(3,offers().size)
            dialogRoot.click("Отправить · Свернуть сравнение")
            frames()
            assertEquals(1,offers().size)
            dialogRoot.click("Отправить · Сравнить режимы")
            frames()
            offers().first { it.contentDescription.contains("Хранитель") }.performClick()
            frames()
            assertEquals("SAVE",host.forecastPrefs.getString("mode",null))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun forecastRoundHistoryAndGroup() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            val key=Period().budgetKey
            val data=Forecast(Period(),java.time.LocalDate.now(),null,0.toBigDecimal(),15000.toBigDecimal(),
                List(10) { 500.toBigDecimal() },emptyList())
            fun frames()=ui.idleFor(Duration.ofSeconds(16))
            fun send(label:String) { dialogRoot.click("Отправить · "+label); frames() }
            fun lines()=dialogRoot.all().filterIsInstance<TextView>().map { it.text.toString() }.toList()
            for(mode in SpendingMode.entries) {
                host.forecastPrefs.edit().clear().apply()
                host.forecastChat(data)
                frames()
                send("Давайте начнём")
                send("Лимит — 15 000 ₽")
                send("Не откладывать — 0 ₽")
                send("Не планирую")
                assertTrue(dialogRoot.all().first { it.contentDescription?.startsWith("Выбрать · "+mode.title)==true }.performClick())
                frames()
                assertEquals(mode.name,host.forecastPrefs.getString("mode",null))
                val next=data.copy(limit=15000.toBigDecimal(),spent=500.toBigDecimal(),balance=11000.toBigDecimal())
                host.forecastPrefs.edit().putString("mode",SpendingMode.BALANCED.name).apply()
                host.forecastChat(next)
                frames()
                val sequence=lines()
                val at=sequence.indexOf(Chat.picked(mode.title))
                assertTrue(at>0)
                assertFalse(sequence.any { it.contains(11500.toBigDecimal().chatRubles()) })
                val names=sequence.drop(at+1).filter { v -> SpendingMode.entries.any { it.title==v } }
                assertEquals((listOf(mode)+SpendingMode.entries.filter { it!=mode }+SpendingMode.FREE).map { it.title },names)
                assertTrue(sequence.any { it.startsWith("Нажмите на название группы") })
                capture(dialogRoot,"winner-"+mode.name,bottom=true)
                dialogRoot.click("Закрыть")
                frames()
                val beforeOpening=host.forecastPrefs.all
                val draft=BudgetDialogue(next).apply { restore(host) }
                val opening=host.prepareForecastChat(next,draft) {}
                while(opening.prepareFrame()) { /* drain prebuilt rows */ }
                assertEquals(beforeOpening,host.forecastPrefs.all)
                assertTrue(host.access.sheets.isEmpty())
                opening.open()
                assertEquals(sequence,lines())
                frames()
                val scroll=dialogRoot.all().filterIsInstance<ScrollView>().first()
                val original=dialogRoot.find(Chat.picked(mode.title))!!
                scroll.scrollTo(0,120.dp)
                val beforeRename=scroll.scrollY
                assertTrue(scroll.canScrollVertically(1))
                dialogRoot.click("4 участника")
                assertNotNull(dialogRoot.find("Босс (Вы)"))
                assertNotNull(dialogRoot.find("🏗️"))
                frames()
                capture(dialogRoot,"group-info")
                dialogRoot.click("Переименовать")
                dialogRoot.all().filterIsInstance<EditText>().first().setText("Наша смета")
                dialogRoot.click("Сохранить")
                frames()
                assertNotNull(dialogRoot.find("Наша смета"))
                assertSame(original,dialogRoot.find(Chat.picked(mode.title)))
                assertEquals(beforeRename,scroll.scrollY)
                dialogRoot.click("Закрыть")
                frames()
                host.forecastChat(next)
                dialogRoot.click("Наша смета")
                if(mode!=SpendingMode.FREE) {
                    dialogRoot.click("Заново")
                    frames()
                    assertNull(dialogRoot.find(Chat.picked(mode.title)))
                    assertNull(dialogRoot.find("Давайте начнём"))
                    assertNotNull(dialogRoot.find("Отправить · Своя сумма"))
                    assertNotNull(dialogRoot.find("Отправить · Лимит — 11 500 ₽"))
                    assertEquals("15000",host.forecastPrefs.getString(key,null))
                    dialogRoot.click("Наша смета")
                }
                val other=Period().copy(yearMode=true).budgetKey
                host.forecastPrefs.edit().putString(other,"200000").putString(key+".savings","235")
                    .putStringSet(key+".debts",setOf("15")).putString(key+".low","900").apply()
                val before=host.forecastPrefs.all
                dialogRoot.click("Удалить чат")
                frames()
                assertNotNull(dialogRoot.find("История переписки и установленный лимит за этот период будут удалены. Это действие нельзя отменить."))
                capture(dialogRoot,"delete-confirm")
                dialogRoot.click("Отмена")
                assertEquals(before,host.forecastPrefs.all)
                dialogRoot.click("Удалить чат")
                dialogRoot.click("Удалить")
                frames()
                val prefs=host.forecastPrefs
                assertFalse(prefs.contains("chat."+key))
                assertFalse(prefs.contains("group."+key))
                assertFalse(prefs.contains(key))
                assertTrue(prefs.all.keys.none { it.startsWith("$key.") })
                assertEquals("200000",prefs.getString(other,null))
                await { root.find("Лимит")!=null }
                root.click("Лимит")
                frames()
                assertNotNull(dialogRoot.find(DEFAULT_GROUP))
                for(speaker in SpendingMode.entries) assertNotNull(dialogRoot.find(speaker.title+" вступил в чат"))
                for(intro in listOf(Chat.helloSave(),Chat.helloBalance(),Chat.helloFree())) {
                    assertTrue(lines().any { it.startsWith(intro.substringBefore(' ').trim()) })
                }
                capture(dialogRoot,"chat-fresh",bottom=true)
                assertNull(dialogRoot.find(Chat.picked(mode.title)))
                assertNotNull(dialogRoot.find("Отправить · Давайте начнём"))
                send("Давайте начнём")
                assertNotNull(dialogRoot.find("Отправить · Указать остаток"))
                assertNull(dialogRoot.find("Отправить · Своя сумма"))
                dialogRoot.click("Закрыть")
                frames()
            }
        } finally { controller.pause().stop().destroy() }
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
        val sample=BudgetDialogue(data.copy(debts=listOf(alex,anna,anna.copy(first=entry.copy(id=10),person="Елена"))))
        assertEquals(SpendingMode.entries.toSet(),sample.loans.map(sample::loanSpeaker).toSet())
        assertTrue(sample.loanQuestion(sample.loans[1],false).contains("Ещё висит долг"))
        assertFalse(sample.loanQuestion(sample.loans[1],false).contains("вернуть через"))
        assertTrue(sample.loanQuestion(sample.loans.first(),false).contains("Срок возврата"))
        assertTrue(sample.loanQuestion(sample.loans.last(),false).contains("Отложим деньги сейчас"))
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Лимит")!=null }
            fun frames(n:Int=150)=repeat(n) { ui.idleFor(Duration.ofMillis(40)) }
            fun send(text:String) {
                dialogRoot.click("Отправить · "+text)
                frames()
            }
            fun contains(text:String)=dialogRoot.all().filterIsInstance<TextView>().any { it.text.contains(text) }
            host.forecastChat(data)
            frames(200)
            send("Давайте начнём")
            frames(40)
            assertTrue(contains("зажмите свой ответ"))
            assertTrue(contains("регулярные платежи"))
            send("Лимит — 20 000 ₽")
            assertTrue(contains("Александр"))
            assertTrue(contains(3000.toBigDecimal().chatRubles()))
            capture(dialogRoot,"budget-loan",393,852)
            val timeline=dialogRoot.all().filterIsInstance<ScrollView>().first().getChildAt(0) as ViewGroup
            val offset=timeline.childCount-5
            val reply=timeline.getChildAt(offset+1)
            assertEquals(10.dp,reply.top-timeline.getChildAt(offset).bottom)
            assertEquals(10.dp,timeline.getChildAt(offset+2).top-reply.bottom)
            assertEquals(16.dp,timeline.getChildAt(offset+3).top-timeline.getChildAt(offset+2).bottom)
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
            dialogRoot.click("Да, отложим")
            dialogRoot.click("Редактировать")
            frames()
            assertFalse(contains("Анна"))
            assertNotNull(dialogRoot.find("Отправить · Да, отложим"))
            send("Да, отложим")
            assertNotNull(dialogRoot.find("Отправить · Пока нет"))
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
            // Exercise the history-based ceiling with seven prior spending days.
            repeat(7) { db.saveEntry(Entry(0,expense,1000.toBigDecimal(),today.withDayOfMonth(1).minusDays(it+1L).atStartOfDay())) }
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
            assertEquals("965",manual.allowance(SpendingMode.FREE)!!.exact())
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
        await { root.find("Лимит")!=null }
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
        try {
            fun frames(count:Int=182)=repeat(count) { ui.idleFor(Duration.ofMillis(40)) }
            fun open() {
                root.click("Обсудить прогноз")
                assertNotNull(dialogRoot.find("Строим бюджет 🧱"))
                if(dialogRoot.find("1 участник")!=null) {
                    frames(200)
                    dialogRoot.click("Отправить · Давайте начнём")
                }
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
            val start=checkNotNull(dialogRoot.find("Давайте начнём"))
            send("Своя сумма")
            assertSame(start,dialogRoot.find("Давайте начнём"))
            val limitForm=dialogRoot
            val formBody=host.access.sheets.last().body
            val formIndex=formBody.childCount-2
            assertEquals(20.dp,formBody.getChildAt(formIndex).top-formBody.getChildAt(formIndex-1).bottom)
            capture(dialogRoot,"budget-input",bottom=true)
            limitForm.all().filterIsInstance<EditText>().first().setText("14000")
            capture(dialogRoot,"chat-amount",393,758,bottom=true)
            val amountBox=limitForm.all().filterIsInstance<EditText>().first()
            val suffix=requireNotNull(limitForm.find("₽"))
            assertTrue(suffix.x < amountBox.right && suffix.x > amountBox.left+amountBox.paint.measureText("14 000"))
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
            val alternative=checkNotNull(dialogRoot.find("Отправить · Выбрать готовый ответ"))
            val resumedStart=checkNotNull(dialogRoot.find("Давайте начнём"))
            dialogRoot.click("Ответить")
            frames(2)
            assertSame(resumedStart,dialogRoot.find("Давайте начнём"))
            val flight=dialogRoot.all().first { it.contentDescription?.startsWith("Ваш ответ · Лимит")==true }
            if(android.animation.ValueAnimator.areAnimatorsEnabled()) {
                assertTrue("typed scale "+flight.scaleX,flight.scaleX>1f)
                assertTrue(alternative.alpha<1f && alternative.alpha>0f)
                assertTrue(flight.translationX!=0f)
                capture(dialogRoot,"typed-flight")
            }
            frames(3)
            val stamp=flight.all().filterIsInstance<ChatStamp>().single()
            assertEquals(0,stamp.ticks)
            assertNull(dialogRoot.find("Хранитель печатает"))
            frames(6)
            assertEquals(1,stamp.ticks)
            assertNull(dialogRoot.find("Хранитель печатает"))
            frames(5)
            assertEquals(2,stamp.ticks)
            assertNull(dialogRoot.find("Хранитель печатает"))
            frames(6)
            val indicator=dialogRoot.find("Хранитель печатает") as ViewGroup
            fun highestDot()=(2..4).minBy { indicator.getChildAt(it).translationY }
            assertEquals(2,highestDot())
            frames(4)
            assertEquals(3,highestDot())
            frames(3)
            assertEquals(4,highestDot())
            dialogRoot.all().filterIsInstance<ScrollView>().first().computeScroll()
            capture(dialogRoot,"budget-typing",393,852,bottom=true)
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
            capture(dialogRoot,"chat-choices",393,812,bottom=true)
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
            fun checkMode(name:String) {
                val control=root.all().filterIsInstance<SwipePicker>().first()
                assertEquals(listOf(name),control.all().filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList())
                assertEquals(2,control.all().filterIsInstance<android.widget.ImageView>().count { it.isShown })
            }
            checkMode("Балансирующий")
            val picker=root.find("Режим расходов · Балансирующий")!!
            Touch(root,picker).apply {
                send(MotionEvent.ACTION_DOWN)
                send(MotionEvent.ACTION_MOVE,dx=-100.dp)
                val belt=(picker as ViewGroup).all().filterIsInstance<TextView>().filter { it.isShown }.toList()
                assertEquals(2,belt.size)
                assertTrue(belt.any { it.translationX<0f } && belt.any { it.translationX>0f })
                capture(root,"assistant-scroll")
                send(MotionEvent.ACTION_UP,dx=-100.dp)
                finish()
            }
            assertNotNull(root.find("Режим расходов · Щедрый"))
            assertEquals("FREE",ctx.forecastPrefs.getString("mode",null))
            fun screenY(view:View)=IntArray(2).also { view.getLocationInWindow(it) }[1]
            val previousY=screenY(root.find("Режим расходов · Щедрый")!!)
            host.privacy.setHidden(true)
            await { frames(1); root.find("Показать суммы")!=null }
            frames(10)
            assertEquals(previousY,screenY(root.find("Режим расходов · Щедрый")!!))
            checkMode("Щедрый")
            capture(root,"daily-budget-hidden")
            host.privacy.setHidden(false)
            // Refresh replaces the picker. Its page visibility is set in the layout listener.
            await { frames(1); root.find("Скрыть суммы")!=null &&
                root.find("Режим расходов · Щедрый")?.isLaidOut==true }
            checkMode("Щедрый")
            open()
            frames(105)
            assertNotNull(dialogRoot.find("Мой выбор — Балансирующий"))
            fun checkActions() {
                val actions=dialogRoot.all().mapNotNull { it.contentDescription?.toString() }
                    .filter { it.startsWith("Отправить · ") }.toList()
                assertEquals(listOf("Отправить · Зарплата и цели","Отправить · Разобрать покупки",
                    "Отправить · Убрать лимит","Отправить · Изменить лимит"),actions)
                assertNull(dialogRoot.find("Назад"))
                assertNull(dialogRoot.find("Дальше"))
            }
            checkActions()
            capture(dialogRoot,"budget-manage")
            send("Изменить лимит")
            assertNotNull(dialogRoot.find("Мой выбор — Балансирующий"))
            assertNotNull(dialogRoot.find("Изменить лимит"))
            capture(dialogRoot,"chat-change",bottom=true)
            send("Давай поподробнее")
            assertNotNull(dialogRoot.find("Отправить · Понятно, берём 60 730 ₽"))
            send("Понятно, берём 60 730 ₽")
            dialogRoot.click("Закрыть")
            frames(12)
            assertEquals("14250",ctx.forecastPrefs.getString(key,null))
            open()
            assertNotNull(dialogRoot.find("Мой выбор — Балансирующий"))
            assertNotNull(dialogRoot.find("Изменить лимит"))
            send("Не откладывать — 0 ₽")
            send("Не планирую")
            send("Без запаса")
            frames(70)
            assertEquals(1,dialogRoot.all().filterIsInstance<TextView>().count { it.text.toString()=="Выбрать режим" })
            send("Сравнить режимы")
            assertEquals(3,dialogRoot.all().filterIsInstance<TextView>().count { it.text.toString()=="Выбрать режим" })
            assertTrue(dialogRoot.all().filterIsInstance<TextView>().any { it.text.endsWith("Кого выберете?") })
            capture(dialogRoot,"budget-offers")
            send("Начать заново")
            send("Своя сумма")
            dialogRoot.all().filterIsInstance<EditText>().first().setText("5250")
            dialogRoot.click("Ответить")
            frames()
            // Editing the current limit keeps this period even when the new amount is exceeded.
            assertNotNull(dialogRoot.find("Отправить · Оставить лимит"))
            assertNull(dialogRoot.find("Отправить · Беру 5 625 ₽"))
            // A fresh discussion can also preview a gradual reduction.
            dialogRoot.click(DEFAULT_GROUP)
            frames()
            dialogRoot.click("Заново")
            frames()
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
            assertNull(ctx.forecastPrefs.getString(future,null))
            assertNull(ctx.forecastPrefs.getString(Period().after(3).budgetKey,null))
            dialogRoot.click("Лимит — 5\u00a0250\u00a0₽")
            dialogRoot.click("Редактировать")
            frames()
            dialogRoot.all().filterIsInstance<EditText>().first().setText("6250")
            dialogRoot.click("Ответить")
            frames()
            assertTrue(dialogRoot.all().filterIsInstance<TextView>().any { it.text.contains("ровно ваш лимит") })
            send("Оставить лимит")
            await { frames(1); root.find("Лимит исчерпан")!=null }
            open()
            checkActions()
            send("Убрать лимит")
            assertNull(ctx.forecastPrefs.getString(key,null))
            await { frames(1); root.find("Лимит")!=null }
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

    // Existing installations can place the payment deck directly above expenses.
    private val savedOrder=listOf(FinanceCard.GUIDE,FinanceCard.SCHEDULE,FinanceCard.EXPENSE,FinanceCard.INCOME)
    private fun useSavedOrder() {
        RuntimeEnvironment.getApplication().getSharedPreferences("finance_cards",0).edit()
            .putString("order",savedOrder.joinToString(","){it.name}).commit()
    }

    @Test fun financeCardsFoldDuringDragAndRestore() {
        useSavedOrder()
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val expense=db.categories().first { it.kind==Kind.EXPENSE }
            repeat(4) { i -> db.saveSchedule(Schedule("Счёт $i",expense,100.toBigDecimal(),
                java.time.LocalDate.now().plusDays(i+1L))) }
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { (root.find("Покупки")?.width ?: 0)>0 }
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
            val scroll=host.content.getChildAt(0) as ScrollView
            fun waitFrames(ms:Int)=repeat(ms/10) { ui.idleFor(Duration.ofMillis(10)) }
            fun y(v:View)=IntArray(2).also { v.getLocationOnScreen(it) }[1]
            fun card(k:FinanceCard)=root.all().first { it.tag==k }
            fun order()=root.all().mapNotNull { it.tag as? FinanceCard }.toList()
            val expense=card(FinanceCard.EXPENSE)
            val title=expense.find("Расходы")!!
            val panel=card(FinanceCard.SCHEDULE)
            fun center(grip:View) {
                scroll.scrollBy(0,y(grip)-y(scroll)-270.dp)
                waitFrames(80)
            }
            center(title)
            val height=expense.height
            val original=order()
            fun lift(grip:View,source:View)=Touch(root,grip).apply {
                hold()
                assertSame(source,host.tileFocus?.source)
            }
            for(end in 0..2) {
                val gesture=lift(title,expense)
                assertEquals(height,expense.height)
                gesture.send(MotionEvent.ACTION_MOVE,dy=-65.dp)
                waitFrames(90)
                assertTrue("fold "+expense.height+" / "+height,expense.height in 67.dp until height)
                waitFrames(200)
                assertEquals(66.dp,expense.height)
                assertFalse(Kind.EXPENSE in host.collapsed)
                if(end==0) capture(root,"finance-drag-folded")
                when(end) {
                    0 -> { gesture.send(MotionEvent.ACTION_MOVE); gesture.send(MotionEvent.ACTION_UP) }
                    1 -> gesture.send(MotionEvent.ACTION_UP,dy=-900.dp)
                    else -> gesture.send(MotionEvent.ACTION_CANCEL)
                }
                waitFrames(550)
                assertNull(host.tileFocus)
                assertEquals(original,order())
                assertEquals(height,expense.height)
            }
            expense.click("Расходы")
            waitFrames(310)
            assertEquals(66.dp,expense.height)
            lift(title,expense).apply {
                send(MotionEvent.ACTION_MOVE,dy=-65.dp)
                waitFrames(280)
                send(MotionEvent.ACTION_UP)
            }
            waitFrames(550)
            assertTrue(Kind.EXPENSE in host.collapsed)
            assertEquals(66.dp,expense.height)
            expense.click("Расходы")
            waitFrames(300)
            center(title)
            // Release before the first frame. The full fold must still occur.
            val dy=y(panel)+panel.height/2-y(title)-title.height/2
            lift(title,expense).apply {
                send(MotionEvent.ACTION_MOVE,dy=dy)
                send(MotionEvent.ACTION_UP,dy=dy)
            }
            waitFrames(270)
            assertEquals(66.dp,expense.height)
            waitFrames(520)
            assertEquals(height,expense.height)
            assertEquals(original.moving(2,1),order())
            assertEquals(order(),FinanceCards(host).visible(true))
            root.click("Развернуть регулярные операции")
            waitFrames(310)
            val header=panel.find("Регулярные операции")!!
            center(header)
            val openHeight=panel.height
            lift(header,panel).apply {
                send(MotionEvent.ACTION_MOVE,dy=-45.dp)
                waitFrames(300)
                assertTrue(panel.height<openHeight)
                send(MotionEvent.ACTION_UP)
            }
            waitFrames(570)
            assertNotNull(root.find("Свернуть регулярные операции"))
            assertEquals(openHeight,panel.height)
            assertEquals(order(),FinanceCards(host).visible(true))
        } finally {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            controller.pause().stop().destroy()
        }
    }

    @Test fun financeCardsMoveDownExpanded() {
        useSavedOrder()
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { (root.find("Покупки")?.width ?: 0)>0 }
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
            val scroll=host.content.getChildAt(0) as ScrollView
            val expense=root.all().first { it.tag==FinanceCard.EXPENSE }
            val title=expense.find("Расходы")!!
            val openHeight=expense.height
            val record=System.getenv("ROVNO_CAPTURE")=="1"
            var frame=0
            fun sample() {
                repeat(4) { ui.idleFor(Duration.ofMillis(10)) }
                if(record) capture(root,"drag-"+(frame++).toString().padStart(3,'0'),393,852)
            }
            scroll.scrollTo(0,10000)
            repeat(3) { sample() }
            Touch(root,title).apply {
                hold()
                repeat(6) { sample() }
                for(i in 1..13) {
                    send(MotionEvent.ACTION_MOVE,dy=(i*12).dp)
                    sample()
                }
                assertEquals(66.dp,expense.height)
                send(MotionEvent.ACTION_UP,dy=156.dp)
                repeat(17) { sample() }
            }
            assertNull(host.tileFocus)
            assertEquals(openHeight,expense.height)
            assertEquals(FinanceCard.EXPENSE,FinanceCards(host).visible(true).last())
            assertEquals(FinanceCard.EXPENSE,root.all().mapNotNull { it.tag as? FinanceCard }.last())
        } finally {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            controller.pause().stop().destroy()
        }
    }

    @Test fun financeCardsMenuDragRenameAndRestore() {
        useSavedOrder()
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            fun card(k:FinanceCard)=root.all().firstOrNull { it.tag==k }
            fun frames()=ui.idleFor(Duration.ofMillis(380))
            fun y(v:View)=IntArray(2).also { v.getLocationOnScreen(it) }[1]
            fun order()=root.all().mapNotNull { it.tag as? FinanceCard }.toList()
            await { card(FinanceCard.GUIDE)?.width ?: 0 >0 }
            val guide=card(FinanceCard.GUIDE)!!
            val setup=guide.find("Лимит")!!
            assertNull(guide.find("Ориентир на сегодня"))
            assertTrue(guide.find("Обсудить прогноз")!!.left>setup.right)
            capture(root,"finance-no-limit")
            for(k in FinanceCard.entries) {
                val v=card(k)!!
                val scroll=host.content.getChildAt(0) as ScrollView
                val grip=v.find(if(k==FinanceCard.GUIDE) "Лимит" else k.title)!!
                scroll.scrollBy(0,y(grip)-y(scroll)-130.dp)
                frames()
                Touch(root,grip).apply {
                    hold()
                    send(MotionEvent.ACTION_UP)
                    finish()
                }
                assertSame(k.name,v,host.tileFocus?.source)
                assertTrue(root.find("Переименовать")!!.isShown)
                assertTrue(root.find("Удалить")!!.isShown)
                if(k==FinanceCard.EXPENSE) capture(root,"finance-card-menu")
                root.click("Удалить")
                assertNotNull(dialogRoot.find("Удалить карточку?"))
                val name=if(k==FinanceCard.GUIDE) "Лимит" else k.title
                assertTrue(dialogRoot.all().filterIsInstance<TextView>().any { "«$name»" in it.text.toString() })
                assertNotNull(dialogRoot.find("Да, продолжить"))
                dialogRoot.click("Отмена")
                frames()
                assertSame(v,card(k))
                assertEquals(savedOrder,FinanceCards(host).visible(true))
            }
            val scroll=host.content.getChildAt(0) as ScrollView
            scroll.scrollTo(0,0)
            frames()
            val schedules=card(FinanceCard.SCHEDULE)!!
            val delta=y(schedules)+schedules.height/2-y(setup)-setup.height/2
            Touch(root,setup).apply {
                hold()
                send(MotionEvent.ACTION_MOVE,dy=delta)
                send(MotionEvent.ACTION_UP,dy=delta)
                finish()
            }
            val moved=listOf(FinanceCard.SCHEDULE,FinanceCard.GUIDE,FinanceCard.EXPENSE,FinanceCard.INCOME)
            assertEquals(moved,order())
            assertEquals(moved,FinanceCards(host).visible(true))
            assertTrue(schedules.performLongClick())
            frames()
            root.click("Переименовать")
            val input=dialogRoot.all().filterIsInstance<EditText>().first()
            input.setText("   ")
            dialogRoot.click("Сохранить")
            assertNotNull(input.error)
            input.setText("Мои платежи")
            dialogRoot.click("Сохранить")
            await { root.find("Мои платежи")!=null }
            assertTrue(card(FinanceCard.SCHEDULE)!!.performLongClick())
            frames()
            root.click("Удалить")
            assertNotNull(card(FinanceCard.SCHEDULE))
            assertTrue(dialogRoot.all().filterIsInstance<TextView>().any { "«Мои платежи»" in it.text.toString() })
            frames()
            capture(dialogRoot,"finance-card-confirm")
            dialogRoot.click("Да, продолжить")
            await { card(FinanceCard.SCHEDULE)==null }
            assertNotNull(root.find("Покупки"))
            root.openSetting("Внешний вид")
            root.click("Карточки «Финансов»")
            assertNotNull(dialogRoot.find("Восстановить «Мои платежи»"))
            assertNull(root.find("Apple"))
            dialogRoot.click("Восстановить «Мои платежи»")
            await { root.find("Скрыто · 0") != null }
            root.closeSetting()
            root.click("Финансы")
            await { card(FinanceCard.SCHEDULE)!=null }
            assertNotNull(root.find("Мои платежи"))
            assertEquals(moved,order())
            val restored=card(FinanceCard.GUIDE)!!
            assertTrue(restored.performAccessibilityAction(R.id.tile_before,null))
            frames()
            assertEquals(savedOrder,order())
        } finally { controller.pause().stop().destroy() }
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
        // The schedule card follows both category grids on a new account.
        (host.content.getChildAt(0) as ScrollView).scrollTo(0,Int.MAX_VALUE / 2)
        ui.idleFor(Duration.ofMillis(120))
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
        // The zero-balance status can push the second row below the viewport.
        grid.requestRectangleOnScreen(android.graphics.Rect(0,0,grid.width,grid.height),true)
        ui.idleFor(Duration.ofMillis(120))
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
        // The schedule card follows both category grids on a new account.
        (host.content.getChildAt(0) as ScrollView).scrollTo(0,Int.MAX_VALUE / 2)
        ui.idleFor(Duration.ofMillis(120))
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
        var cancelled = false
        host.recoveryDialog(key, { cancelled = true }) { done = true }
        dialogRoot.click("Закрыть")
        ui.idleFor(Duration.ofMillis(380))
        assertTrue(cancelled)
        assertFalse(done)
        cancelled = false
        host.recoveryDialog(key, { cancelled = true }) { done=true }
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
        assertFalse(cancelled)
        assertTrue(done)
        controller.pause().stop().destroy()
    }

    @Test fun balanceAndGoalsWithoutDecorations() {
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
        await { root.find("Скрыть суммы") != null }
        capture(root,"balance-clean")
        root.click("Скрыть суммы")
        await { root.find("Показать суммы") != null }
        root.click("Показать суммы")
        await { root.find("Скрыть суммы") != null }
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
            db.saveCategory(mobile.copy(subcategories=listOf("МТС"),customSubs=true))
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
            assertNull(dialogRoot.find(operator))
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
        await { root.find("Вход и безопасность")!=null }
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

    @Test @Config(qualifiers="ru-rRU-w320dp-h640dp-port-xhdpi")
    fun periodMonthAndYearWheels() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host = controller.get()
            val root = host.findViewById<View>(android.R.id.content)
            await { root.find("Покупки") != null }
            root.click(host.period.title)
            val wheels = dialogRoot.all().filterIsInstance<TimeWheel>().toList()
            assertEquals(2, wheels.size)
            assertEquals(12, wheels.first().count - 4)
            assertEquals(9000, wheels.last().count - 4)
            wheels.first().setSelectionFromTop(11, 0)
            wheels.last().setSelectionFromTop(1028, 0)
            capture(dialogRoot, "period-december")
            assertTrue(wheels.first().left < wheels.last().left)
            dialogRoot.click("Выбрать декабрь 2028")
            await { root.find("Декабрь 2028") != null }
            assertEquals(Period(java.time.YearMonth.of(2028,12)), host.period)
            root.click(host.period.title)
            dialogRoot.click("Год")
            capture(dialogRoot, "period-year")
            assertEquals(1, dialogRoot.all().filterIsInstance<TimeWheel>().count { it.isShown })
            dialogRoot.click("Текущий год")
            await { host.period == Period(yearMode=true) }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun savingsIllustrationsStopAtTarget() {
        val context = RuntimeEnvironment.getApplication()
        for (design in Design.entries) {
            fun render(ratio: Float): Bitmap {
                val view = SavingsIcon(context, design, ratio)
                view.layout(0,0,200,160)
                // A child draws into its parent canvas, which can be much larger than the icon.
                val parent = Bitmap.createBitmap(480,640,Bitmap.Config.ARGB_8888)
                view.draw(Canvas(parent))
                return Bitmap.createBitmap(parent,0,0,200,160)
            }
            assertFalse(render(0f).sameAs(render(.5f)))
            assertFalse(render(.5f).sameAs(render(1f)))
            assertTrue(render(1f).sameAs(render(3.25f)))
        }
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
        assertNotNull(root.find("Сверх цели 20 000 ₽"))
        capture(root,"goal-excess")
        root.click("Пополнения · Путешествие")
        assertNotNull(dialogRoot.find("30 000 ₽"))
        dialogRoot.click("Закрыть")
        root.click("Настройки")
        await { root.find("Ровно · Версия ${BuildConfig.VERSION_NAME}")!=null }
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
        root.closeSetting()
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
        RuntimeEnvironment.getApplication().getSharedPreferences("MainActivity",0).edit().putBoolean("darkTheme",false).apply()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        assertTrue(darkTheme)
        assertNull(root.find("История операций"))
        root.openSetting("Внешний вид")
        await { root.find("Внешний вид")!=null }
        assertNull(root.find("Светлая"))
        assertNull(root.find("Тема приложения"))
        assertNotNull(root.find("Карточки «Финансов»"))
        assertTrue((root.find("Буквы подкатегорий") as android.widget.Switch).isChecked)
        assertNull(root.find("Apple"))
        assertNull(root.find("Система"))
        assertNull(root.find("Стиль эмодзи"))
        assertNull(root.find("Визуализация накоплений"))
        assertNull(root.find("Пример баланса"))
        capture(root,"bank-theme")
        root.closeSetting()
        root.click("Финансы")
        await { root.find("Покупки") != null }
        capture(root,"bank-home")
        root.click("Аналитика")
        await { root.all().any { it is Ring } }
        assertNull(root.find("История операций"))
        capture(root,"bank-analytics")
        val caption=root.find("Баланс за месяц") as TextView
        assertEquals(android.view.Gravity.START,caption.gravity and android.view.Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK)
        val scroll = root.all().filterIsInstance<ScrollView>().first()
        scroll.scrollTo(0, 330.dp)
        capture(root,"bank-ring")
        root.openHistoryCard()
        await { root.find("Поиск в истории") != null }
        capture(root,"bank-history")
        controller.pause().stop().destroy()
        val next = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertTrue(darkTheme)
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
        root.openSetting("Вход и безопасность")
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
        root.closeSetting()
        root.click("Мои карты")
        await { root.find("Добавить карту") != null }
        root.click("Добавить карту")
        val bank = dialogRoot.all().filterIsInstance<EditText>().first()
        bank.setText("Тест")
        host.copies.edit().putBoolean("ready", true).apply()
        controller.pause().stop()
        assertTrue(host.access.blocking)
        assertFalse(bank.isShown)
        controller.restart().start().resume().visible()
        capture(root, "pin-entry")
        root.click("Забыли PIN?")
        assertNotNull(root.find("Забыли PIN-код?"))
        capture(root, "prefs-recover")
        host.onBackPressed()
        assertTrue(host.access.blocking)
        assertNotNull(root.find("Введите PIN-код"))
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
        next.openSetting("Вход и безопасность")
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
            assertNotNull(root.find("Скрыть суммы"))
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
        root.openSetting("Распознавание чеков")
        val opt = "Отправлять фото чеков"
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
        dialogRoot.click("Разрешить автоотправку")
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

    @Test fun chatUsesBundledEmojiRegardlessOfLegacyPreference() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("MainActivity", 0).edit().putBoolean("appleEmoji", false).apply()
        val message = "Строим бюджет 🧱"
        val label = ctx.label(message)
        label.chatSymbols(message)
        assertEquals(message, label.text.toString())
        val spans = (label.text as? android.text.Spanned)?.getSpans(0, message.length,
            android.text.style.ImageSpan::class.java)
        assertEquals(if ("1f9f1.png" in ctx.assets.list("apple").orEmpty()) 1 else 0, spans?.size ?: 0)
        ctx.restoreOptions((1 shl 1) or (1 shl 2) or (1 shl 4) or (1 shl 5))
        assertTrue(ctx.getSharedPreferences("MainActivity", 0).getBoolean("prefer_2gis", false))
        assertFalse(ctx.getSharedPreferences("balance", 0).getBoolean("hidden", true))
        assertTrue(ctx.getSharedPreferences("balance", 0).getBoolean("faceDown", false))
    }

    @Test fun productGalleryUsesDistinctIcons() {
        val ctx=RuntimeEnvironment.getApplication()
        val products=listOf("Яблоко","Банан","Огурцы","Клубника","Лимон","Хлеб","Молоко","Яйца",
            "Сыр","Стейк","Салат","Суп","Пицца","Картошка фри","Панкейки","Попкорн",
            "Мороженое","Пончик","Торт","Шоколад","Сок","Вода","Коктейль","Шампанское")
        val kinds=products.map { ProductKind.identify(it) }
        assertEquals(products.size,kinds.map { it.icon }.distinct().size)
        fun sample():View {
            return ctx.column().apply {
                setBackgroundColor(FinanceStyle.bar)
                pad(10,12)
                for(group in products.chunked(4)) {
                    val line=put(ctx.row())
                    for(title in group) {
                        val cell=line.put(ctx.column().apply { gravity=android.view.Gravity.CENTER },0,86.dp,1f)
                        cell.put(ctx.productIcon(ProductKind.identify(title)),44.dp,44.dp)
                        cell.put(ctx.figure(title,13,ink,android.view.Gravity.CENTER).financeFont(570).single(),top=5)
                    }
                }
            }
        }
        capture(sample(),"products-gallery",400,540)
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
            val icons=screen.all().filterIsInstance<ProductIcon>().toList()
            assertEquals(listOf(R.drawable.fin_beer,R.drawable.fin_chocolate,R.drawable.fin_milk,
                R.drawable.fin_milk,R.drawable.fin_condom).sorted(),icons.map { it.kind.icon }.sorted())
            assertTrue(icons.all { it.drawable is android.graphics.drawable.VectorDrawable })
        }
        await { root.find("Покупки") != null }
        root.click("Аналитика")
        await { root.find("Товары") != null }
        root.click("Товары")
        await { root.find("Творожок") != null }
        checkIcons(root)
        capture(root, "product-symbols")
        root.click("Творожок")
        val heading=dialogRoot.find("Творожок") as TextView
        assertTrue(heading.compoundDrawablesRelative[0] is android.graphics.drawable.VectorDrawable)
        capture(dialogRoot,"product-detail-icon")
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
        await { dialogRootOrNull() != null && dialogRoot.find("Редактировать") != null }
        assertNotNull(dialogRoot.find(milk))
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
        capture(root, "history-narrow", 320, 740)
        val list = root.all().filterIsInstance<ListView>().single()
        for (size in listOf(320, 360, 393, 430)) {
            list.measure(View.MeasureSpec.makeMeasureSpec(size.dp, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640.dp, View.MeasureSpec.EXACTLY))
            list.layout(0, 0, size.dp, 640.dp)
            val rows = list.all().filterIsInstance<SwipeRow>().toList()
            assertEquals(4, rows.size)
            assertTrue(rows.all { it.card.height >= 66.dp })
            assertTrue(rows[1].card.height > rows.first().card.height)
            val route = rows[1].find("Саратов → Энгельс") as TextView
            assertEquals(0, route.layout.getEllipsisCount(route.lineCount - 1))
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
    private fun View.openSetting(title: String) {
        click("Настройки")
        await { find("Вход и безопасность") != null }
        click(title)
        await { find("Назад") != null && find(title) != null }
    }

    private fun View.closeSetting() {
        click("Назад")
        await { find("Мои карты") != null && find("Вход и безопасность") != null }
    }

    @Test fun settingsRoutesAndBack() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host = controller.get()
            val root = host.findViewById<View>(android.R.id.content)
            await { root.find("Кафе") != null }
            root.click("Настройки")
            await { root.find("Вход и безопасность") != null }
            ui.idleFor(Duration.ofMillis(240))
            capture(root, "prefs-home")
            capture(root, "prefs-small", 320, 680)
            for (section in SettingsSection.entries) {
                root.click(section.title)
                await { root.find("Назад") != null }
                assertEquals(section, host.settingsSection)
                capture(root, "prefs-" + section.name)
                if (section == SettingsSection.BACKUP) {
                    val toggle = root.find("Автокопирование") as android.widget.Switch
                    // Robolectric has no AndroidKeyStore. A failed key lookup must undo the switch.
                    toggle.performClick()
                    assertFalse(toggle.isChecked)
                    assertFalse(host.autoCopies())
                    host.copies.edit().putBoolean("ready", true).apply()
                    toggle.performClick()
                    val folder = shadowOf(host).nextStartedActivityForResult
                    assertEquals(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE, folder.intent.action)
                    host.onActivityResult(folder.requestCode, android.app.Activity.RESULT_CANCELED, null)
                    assertFalse(toggle.isChecked)
                    assertFalse(host.autoCopies())
                }
                if (section == SettingsSection.LOCATION) {
                    root.click("2ГИС")
                    assertEquals(MapApp.DGIS, host.mapApp)
                }
                host.onBackPressed()
                await { root.find("Вход и безопасность") != null && root.find("Назад") == null }
                assertNull(host.settingsSection)
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun historyChartPeriodsAndSelection() {
        val ctx=RuntimeEnvironment.getApplication()
        val now=LocalDateTime.now().withHour(14).withMinute(10)
        val day=now.toLocalDate()
        Ledger(ctx).use { db ->
            val cats=db.categories()
            val shop=cats.first { it.name=="Продукты" }
            val cafe=cats.first { it.name=="Кафе" }
            val bus=cats.first { it.name=="Транспорт" }
            val other=cats.first { it.name=="Покупки" }
            listOf(shop to 7640,cafe to 5320,bus to 3280,other to 2180).forEachIndexed { index,(c,v) ->
                db.saveEntry(Entry(0,c,v.toBigDecimal(),now.minusMinutes(index*25L),card="Банк  •• 0123"))
            }
            db.saveEntry(Entry(0,shop,21000.toBigDecimal(),now.minusMonths(1)))
        }
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Кафе")!=null }
            root.click("История")
            fun plot()=root.all().filterIsInstance<HistoryPlot>().firstOrNull()
            await { plot()!=null }
            root.click("Расходы")
            await { plot()?.contentDescription?.startsWith("Расходы 18 420 ₽")==true }
            ui.idleFor(Duration.ofMillis(350))
            capture(root,"history-chart")
            fun tapPlot(x:Float,y:Float) {
                val v=plot()!!
                val time=SystemClock.uptimeMillis()
                for(a in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event=MotionEvent.obtain(time,time,a,v.width*x/360,v.height*y/238,0)
                    v.dispatchTouchEvent(event)
                    event.recycle()
                }
            }
            tapPlot(263f,96f)
            await { plot()?.contentDescription?.startsWith("Продукты 7 640 ₽")==true }
            ui.idleFor(Duration.ofMillis(350))
            capture(root,"history-chosen")
            assertEquals(2,root.findViewById<ListView>(android.R.id.list).count)
            tapPlot(263f,96f)
            await { plot()?.contentDescription?.startsWith("Расходы")==true }
            root.findViewById<ListView>(android.R.id.list).gesture(plot()!!,dx=115)
            await { plot()?.contentDescription?.startsWith("Расходы 21 000 ₽")==true }
            root.click("Следующий период")
            await { plot()?.contentDescription?.startsWith("Расходы 18 420 ₽")==true }
            root.click("Неделя")
            await { root.find(host.historyFilter.window!!.title)!=null }
            assertEquals(HistoryUnit.WEEK,host.historyFilter.window!!.unit)
            root.click("Год")
            await { root.find(day.year.toString())!=null }
            val ring = plot()
            root.click("Столбчатая диаграмма")
            await { plot()!=null && plot()!==ring && root.find("Столбчатая диаграмма")?.isSelected==true }
            ui.idleFor(Duration.ofMillis(350))
            capture(root,"history-year")
            capture(root,"history-year-small",320,720)
            assertEquals("Янв Фев Мар Апр Май Июн Июл Авг Сен Окт Ноя Дек",
                (0..11).joinToString(" ") { host.historyFilter.window!!.tick(it) })
            tapPlot(16+(day.monthValue-.5f)*328/12,175f)
            await { plot()?.contentDescription?.startsWith(months[day.monthValue-1]+" 18 420 ₽")==true }
            root.click("Скрыть суммы")
            await { plot()?.contentDescription?.contains(HIDDEN_AMOUNT)==true }
            assertNull(root.find("7 640 ₽"))
            root.click("Показать суммы")
            await { plot()?.contentDescription?.contains("18 420 ₽")==true }
            root.click("Сбросить выбор  ×")
            await { root.find("Сбросить выбор  ×")==null }
            root.click("Доходы")
            await { root.find("Нет данных за период")!=null }
            root.click("Расходы")
            await { root.find("Нет данных за период")==null }
            root.click("Открыть поиск")
            val search = root.find("Поиск в истории") as EditText
            search.setText("транспорт")
            ui.idleFor(Duration.ofMillis(200))
            await { plot()?.contentDescription?.startsWith("Расходы 3 280 ₽")==true }
            assertTrue(search.hasFocus())
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun historyChartCountsFullRangeAndFilters() {
        val date=java.time.LocalDate.of(2026,1,1)
        val week=HistoryWindow(date,HistoryUnit.WEEK)
        assertEquals("2025-12-29",week.start.toString())
        assertEquals("2026-01-05",week.end.toString())
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val shop=db.categories().first { it.name=="Продукты" }
            repeat(80) { db.saveEntry(Entry(0,shop,"1.25".toBigDecimal(),date.atTime(12,0).minusMinutes(it.toLong()),comment="Яблоки",card="А")) }
            db.saveEntry(Entry(0,shop,200.toBigDecimal(),week.start.atStartOfDay(),comment="Яблоки",card="А"))
            db.saveEntry(Entry(0,shop,300.toBigDecimal(),week.end.atStartOfDay(),comment="Яблоки",card="А"))
            db.saveEntry(Entry(0,shop,500.toBigDecimal(),date.atTime(13,0),comment="Груши",card="А"))
            db.saveEntry(Entry(0,shop,100.toBigDecimal(),date.atTime(14,0),comment="Яблоки",card="Б"))
            val filter=HistoryFilter(window=week,card="А",query="ябл")
            val page=filter.read(db)
            assertEquals(60,page.entries.size)
            assertEquals("300",page.chart!!.total.exact())
            assertEquals(21,filter.read(db,page.entries.last()).entries.size)
            assertEquals("100",filter.copy(bucket=3).read(db).days.getValue(date).expense.exact())
            assertEquals(1,filter.copy(bucket=0).read(db).entries.size)
        }
    }

    private fun View.openHistoryCard() {
        if(find("История")==null) {
            click("Финансы")
            await { find("История")!=null }
        }
        click("История")
        await { find("За всё время") != null }
        click("За всё время")
        await { find("Показать диаграмму") != null }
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

    private fun capture(view: View, name: String, widthDp:Int=393, heightDp:Int=812,bottom:Boolean=false) {
        ui.idle()
        val w = widthDp.dp
        val h = heightDp.dp
        val mode = if (dialogRootOrNull() != null && dialog.window!!.attributes.height!=fill) View.MeasureSpec.AT_MOST else View.MeasureSpec.EXACTLY
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, mode))
        val height = view.measuredHeight
        view.layout(0, 0, w, height)
        if(bottom) view.all().filterIsInstance<ScrollView>().first().run { scrollTo(0,getChildAt(0).height) }
        val image = Bitmap.createBitmap(w, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(image))
        val file = File("build/screens/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }

    @Test @Config(qualifiers = "ru-rRU-w390dp-h860dp-port-xxhdpi-nokeys")
    fun entryIncomeKeypadAndPresets() {
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val category = db.categories().first { it.name == "Зарплата" }
            for (value in listOf(15000, 25000, 35000)) db.addPreset(category.id, value.toBigDecimal())
            db.saveCard(Card(0, "Сбербанк", "6170"), true)
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = controller.get().findViewById<View>(android.R.id.content)
            await { root.find("Зарплата") != null }
            root.click("Зарплата")
            val form = dialogRoot
            assertNull(form.find("Сканировать чек"))
            assertNull(form.find("Добавить товар"))
            assertNull(form.find("Стереть цифру"))
            form.click("Без подкатегории")
            dialogRoot.click("Аванс")
            val amount = form.all().filterIsInstance<EditText>().first()
            form.all().filterIsInstance<EditText>().last().setText("За первую половину декабря")
            await { form.find("35 000 ₽") != null }
            assertTrue(amount.requestFocus())
            for (key in listOf("3", "5", "00", "0")) form.click(key)
            assertEquals("35 000", amount.value)
            assertTrue(form.find("35 000 ₽")!!.isSelected)
            capture(form, "entry-keypad", 390, 860)
            assertTrue(form.find("00")!!.isShown)
            form.click("Стереть цифру")
            form.click(",")
            form.click("5")
            assertEquals("3 500,5", amount.value)
            assertFalse(form.find("35 000 ₽")!!.isSelected)
            val erase = form.find("Стереть цифру")
            form.click("Готово")
            assertFalse(form.find("00")!!.isShown)
            assertTrue(amount.requestFocus())
            assertSame(erase, form.find("Стереть цифру"))
            form.click("Скрыть клавиатуру")
            form.click("35 000 ₽")
            assertEquals("35 000", amount.value)
            capture(form, "entry-income", 390, 860)
            form.click("Добавить доход")
            await { dialogRootOrNull() == null && root.find("35 000 ₽") != null }
        } finally { controller.pause().stop().destroy() }
    }

    @Test @Config(qualifiers = "ru-rRU-w320dp-h640dp-port-xhdpi-nokeys")
    fun entryRemovingLastItemRestoresAmount() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = controller.get().findViewById<View>(android.R.id.content)
            await { root.find("Покупки") != null }
            root.click("Покупки")
            val form = dialogRoot
            val amount = form.all().filterIsInstance<EditText>().first()
            amount.setText("1248,50")
            amount.requestFocus()
            capture(form, "entry-narrow", 320, 640)
            form.click("Добавить товар")
            val fields = dialogRoot.all().filterIsInstance<EditText>().toList()
            fields[0].setText("Сыр")
            fields[1].setText("2")
            fields[2].setText("350")
            dialogRoot.click("Добавить")
            assertEquals("700", amount.value)
            assertFalse(amount.isEnabled)
            assertFalse(form.find("00")!!.isShown)
            assertTrue(form.find("Сканировать чек")!!.isShown)
            form.click("Убрать Сыр")
            assertTrue(amount.isEnabled)
            assertEquals("1 248,50", amount.value)
            assertTrue(form.find("Калькулятор")!!.isShown)
            assertTrue(form.find("Сканировать чек")!!.isShown)
            capture(form, "entry-narrow-restored", 320, 640)
        } finally { controller.pause().stop().destroy() }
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
        assertNotNull(dialogRoot.find("Супермаркет · 17:58"))
        assertNotNull(dialogRoot.find("Карта"))
        assertNotNull(dialogRoot.find("Тинькофф"))
        assertNotNull(dialogRoot.find("Дата"))
        capture(dialogRoot, "details")
        dialogRoot.click("Закрыть")
        assertTrue(row(1).performClick())
        await { dialogRootOrNull() != null }
        assertNotNull(dialogRoot.find("Расход · 17:36"))
        assertNotNull(dialogRoot.find("Без карты"))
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
        assertNotNull(root.find("Супермаркет"))
        assertNotNull(root.find("−50 ₽"))
        controller.pause().stop().destroy()
    }

    @Test fun financeIconIdsAndLegacyRecords() {
        val ctx=RuntimeEnvironment.getApplication()
        Ledger(ctx).use { db ->
            val market=db.categories().first { it.name=="Продукты" }
            db.writableDatabase.execSQL("UPDATE category SET icon=? WHERE id=?",arrayOf("🛒",market.id))
            assertEquals("fin:cart",db.categories().first { it.id==market.id }.icon)
            for (kind in Kind.budget) {
                val id=db.saveCategory(Category(0,kind,"Моя категория","fin:delivery"))
                assertEquals("fin:delivery",db.categories().single { it.id==id }.icon)
                db.readableDatabase.rawQuery("SELECT icon FROM category WHERE id=?",arrayOf(id.toString())).use {
                    assertTrue(it.moveToFirst())
                    assertEquals("fin:delivery",it.getString(0))
                }
            }
        }
        assertEquals("fin:phone",categoryIconId("🪩","Связь",Kind.EXPENSE))
        assertEquals("fin:other",categoryIconId("🪩","Другое",Kind.EXPENSE))
        fun render():Bitmap {
            val v=FinanceGlass(ctx,"fin:bus")
            v.layout(0,0,120,120)
            return Bitmap.createBitmap(120,120,Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
        }
        val icon = render()
        ctx.getSharedPreferences("MainActivity", 0).edit().putBoolean("appleEmoji", true).apply()
        assertTrue(icon.sameAs(render()))
    }

    @Test fun roundedCatalogIcons() {
        val ctx=RuntimeEnvironment.getApplication()
        val sample=ctx.row().apply { setBackgroundColor(FinanceStyle.bar); pad(8) }
        val items=listOf("кошелёк" to "fin:wallet", "посылка" to "fin:box", "чек" to "fin:bill")
        for ((term,id) in items) {
            assertEquals(id, matchingIcons(term).first())
            val icon=FinanceGlass(ctx,id)
            assertEquals("Значок «${financeArt.getValue(id).title}»", icon.contentDescription)
            sample.put(icon,90.dp,90.dp,left=if(sample.childCount==0) 0 else 8)
        }
        capture(sample,"rounded-icons",302,106)
    }

    @Test fun financeMobileIcons() {
        val ctx=RuntimeEnvironment.getApplication()
        val keys=listOf("bear","refund","work","cake","taxi","bike","paw","leaf","shirt","art","food","ticket")
        val sample=ctx.column().apply { setBackgroundColor(FinanceStyle.bar); pad(16,12) }
        val ids=keys.map { "fin:$it" }
        assertEquals(12,ids.map { financeArt.getValue(it).drawable }.distinct().size)
        for (group in ids.chunked(4)) {
            val row=sample.put(ctx.row())
            for (id in group) {
                val slot=row.put(ctx.column().apply { gravity=android.view.Gravity.CENTER },0,92.dp,1f)
                slot.put(FinanceGlass(ctx,id),76.dp,76.dp)
            }
        }
        capture(sample,"mobile-icons",400,300)
        val tones=listOf(80,110,200,300).map { planTint(Kind.EXPENSE,it.toBigDecimal(),100.toBigDecimal(),false) }
        for (id in ids) {
            fun render(tone:GlassTone?):Bitmap {
                val view=FinanceGlass(ctx,id,tone)
                view.layout(0,0,130,130)
                return Bitmap.createBitmap(130,130,Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            }
            val variants=(listOf(null)+tones).map { render(it) }
            for ((a,b) in variants.zipWithNext()) assertFalse(id,a.sameAs(b))
        }
    }

    @Test fun financeReferenceArtworkAndBalance() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val sample=host.column().apply { setBackgroundColor(FinanceStyle.canvas); pad(15,12) }
            val total=Totals(48250.toBigDecimal(),19800.toBigDecimal())
            val bank=Card(1,"Банк","6170")
            val title="Баланс на конец месяца"
            val card=sample.put(host.financeBalance(total,total.balance,title,bank))
            val block=sample.put(host.column().apply { background=FinanceStyle.panel(); pad(7,14) },top=12)
            val titles=listOf("Магазины","Проезд","Кафе","Покупки","Переводы","Долг","Связь","Аптека")
            for ((i,group) in financeArt.keys.take(8).chunked(4).withIndex()) {
                val line=block.put(host.row(),top=if(i==0) 0 else 17)
                for ((j,id) in group.withIndex()) {
                    val cell=line.put(host.column().apply { gravity=android.view.Gravity.CENTER_HORIZONTAL },0,wrap,1f)
                    cell.put(host.label(titles[4*i+j],14,ink,false,android.view.Gravity.CENTER).financeFont(570))
                    cell.put(FinanceGlass(host,id),52.dp,52.dp,top=10)
                }
            }
            val strip=sample.put(host.row().apply { background=FinanceStyle.panel(); pad(7,14) },top=12)
            for (value in listOf(80,110,200,300)) {
                val cell=strip.put(host.column().apply { gravity=android.view.Gravity.CENTER_HORIZONTAL },0,wrap,1f)
                cell.put(FinanceGlass(host,"fin:cart",planTint(Kind.EXPENSE,value.toBigDecimal(),100.toBigDecimal(),false)),66.dp,66.dp)
                cell.put(host.label("$value%",16,ink,true,android.view.Gravity.CENTER).financeFont(),top=7)
            }
            capture(sample,"finance-reference",393,576)
            val amount=card.find(total.balance.rubles())!!
            val digits=card.find("•• 6170")!!
            fun center(v:View):Int {
                val box=android.graphics.Rect()
                v.getDrawingRect(box)
                card.offsetDescendantRectToMyCoords(v,box)
                return box.centerY()
            }
            assertTrue(kotlin.math.abs(center(amount)-center(digits))<=3.dp)
            assertTrue(card.width.toFloat()/card.height in 1.91f..2.10f)
            val narrow=host.column().apply { setBackgroundColor(FinanceStyle.canvas); pad(15,12) }
            val amount2="60730.76".toBigDecimal()
            val visible=narrow.put(host.financeBalance(total,amount2,title,bank))
            host.privacy.setHidden(true)
            val hidden=narrow.put(host.financeBalance(total,amount2,title,bank),top=10)
            capture(narrow,"finance-mask",320,410)
            assertNull(hidden.find("•• 6170"))
            assertEquals(visible.height,hidden.height)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun financeGlassTiersAndNoManualColor() {
        fun shade(n:String,limit:Int=100,hidden:Boolean=false)=
            planTint(Kind.EXPENSE,n.toBigDecimal(),limit.toBigDecimal(),hidden)
        assertEquals(shade("0"),shade("100"))
        assertNotEquals(shade("100"),shade("100.01"))
        assertEquals(0xff675b,shade("200")!!.body)
        assertEquals(0xff2849,shade("300")!!.body)
        assertEquals(shade("300"),shade("900"))
        assertEquals(shade("150",0),shade("300",hidden=true))
        assertTrue(android.graphics.Color.green(shade("110")!!.body)>android.graphics.Color.green(shade("180")!!.body))
        assertTrue(android.graphics.Color.green(shade("220")!!.body)>android.graphics.Color.green(shade("280")!!.body))
        val ctx=RuntimeEnvironment.getApplication()
        Ledger(ctx).use { db ->
            val cats=db.categories().filter { it.kind==Kind.EXPENSE }
            for((i,amount) in listOf("2400","3300","6000","9000").withIndex()) {
                db.saveCategory(cats[i],java.time.YearMonth.now(),3000.toBigDecimal())
                db.saveEntry(Entry(0,cats[i],amount.toBigDecimal(),LocalDateTime.now()))
            }
            db.saveEntry(Entry(0,db.categories().first { it.kind==Kind.INCOME },50000.toBigDecimal(),LocalDateTime.now()))
        }
        ctx.forecastPrefs.edit().putString(Period().budgetKey,"30000").apply()
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { (root.find("Покупки")?.width ?: 0)>0 }
            val cards=root.all().mapNotNull { it.tag as? FinanceCard }.toList()
            assertEquals(listOf(FinanceCard.GUIDE,FinanceCard.EXPENSE,FinanceCard.INCOME,FinanceCard.SCHEDULE),cards)
            val icons=root.all().filterIsInstance<FinanceGlass>().toList()
            assertEquals(listOf("80","110","200","300").map { shade(it) },icons.take(4).map { it.tone })
            capture(root,"finance-glass",393,880)
            root.click("Добавить категорию • Расходы")
            dialogRoot.click("Выбрать значок")
            val choices=dialogRoot.all().filterIsInstance<FinanceGlass>().map {
                financeArt.getValue(it.iconId)
            }.toList()
            assertTrue(choices.size>=96)
            assertEquals(choices.size,choices.map { it.drawable }.distinct().size)
            assertEquals("Поиск по названию", dialogRoot.all().filterIsInstance<EditText>().single().hint)
            assertEquals(financeArt.values.toSet().size,choices.size)
            assertEquals(financeArt.values.toSet(),choices.toSet())
            capture(dialogRoot,"finance-art")
            val search=dialogRoot.all().filterIsInstance<EditText>().single()
            for (term in listOf("автомобиль","МАШИНА","тачка","car","  Авто  машина ")) {
                search.setText(term)
                assertEquals("fin:car",dialogRoot.all().filterIsInstance<FinanceGlass>().first().iconId)
            }
            search.setText("кошелек")
            assertNotNull(dialogRoot.find("Значок «Кошелёк»"))
            search.setText("")
            assertEquals(financeArt.keys.toList(),dialogRoot.all().filterIsInstance<FinanceGlass>().map { it.iconId }.toList())
        } finally { controller.pause().stop().destroy() }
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
        await { panel()?.style == BalanceStyle.GRAPHITE }
        assertNotNull(root.find("•• 1234"))
        assertNull(root.find("Без плана"))
        assertNotNull(root.find("3 000 ₽"))
        assertNotNull(root.find("160 694.71 ₽"))
        assertNull(root.find("Значок «Корзина»")?.background)
        val cafeIcon=root.find("Значок «Бургер»") as FinanceGlass
        assertNull(cafeIcon.background)
        assertEquals(0x63e9a1,cafeIcon.tone!!.body)
        val baselines = listOf("Покупки","Продукты","Кафе","Транспорт").map {
            val label = root.find(it) as TextView
            val point = IntArray(2)
            label.getLocationOnScreen(point)
            point[1] + label.baseline
        }
        assertEquals(1, baselines.distinct().size)
        capture(root, "t-card")
        root.openSetting("Мои карты")
        await { root.find("Мои карты") != null }
        capture(root, "bank-list")
        root.click("Тинькофф  •• 1234")
        capture(dialogRoot, "bank-picker")
        dialogRoot.click("Сбербанк  •• 2575")
        await { host.preferences.defaultCard?.bank == "Сбербанк" }
        root.closeSetting()
        root.click("Финансы")
        await { root.find("Покупки") != null && panel()?.style == BalanceStyle.GRAPHITE }
        assertNotNull(root.find("•• 2575"))
        assertNotNull(root.find("160 694.71 ₽"))
        capture(root, "sber-card")
        val monthlyHeight = panel()!!.height
        val monthPanel=panel()
        root.click(host.period.title)
        dialogRoot.click("Год")
        dialogRoot.click("Выбрать год")
        await { panel()!==monthPanel && panel()?.style == BalanceStyle.GRAPHITE }
        assertNull(root.find("Значок «Бургер»")!!.background)
        capture(root, "year-empty")
        assertEquals(monthlyHeight, panel()!!.height)
        assertNull(root.find("3 000 ₽"))
        val cafe = root.find("Кафе")!!.parent as View
        assertTrue(cafe.performLongClick())
        ui.idle()
        root.click("Редактировать")
        assertNotNull(dialogRoot.find("Годовой лимит"))
        dialogRoot.all().filterIsInstance<EditText>().first { it.hint == "Без плана" }.setText("12000")
        capture(dialogRoot, "year-limit")
        dialogRoot.click("Сохранить")
        await { root.find("12 000 ₽") != null }
        assertEquals(cafeIcon.tone,(root.find("Значок «Бургер»") as FinanceGlass).tone)
        capture(root, "year-card")
        root.click(host.period.title)
        dialogRoot.click("Месяц")
        capture(dialogRoot, "period-wheels")
        dialogRoot.click("Выбрать " + host.period.copy(yearMode=false).title.lowercase(russian))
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
        dialogRoot.click("Добавить подкатегорию")
        dialogRoot.all().filterIsInstance<EditText>().single().setText("Пятёрочка")
        dialogRoot.click("Добавить")
        await { dialogRoot.find("Сканировать чек")!=null }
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
        assertNotNull(dialogRoot.find("0.75 × 120 ₽"))
        assertNotNull(dialogRoot.find("90 ₽"))
        assertTrue(File(host.cacheDir, "captures").listFiles().isNullOrEmpty())
        dialogRoot.click("Закрыть")
        controller.pause().stop().destroy()
    }

    private fun scanText(host: MainActivity, target: View, text: String) {
        host.receipts.readLayout = { text }
        target.click("Сканировать чек")
        dialogRoot.click("Выбрать изображение")
        val request=shadowOf(host).nextStartedActivityForResult
        val uri=Uri.parse("content://example/image.png")
        shadowOf(host.contentResolver).registerInputStream(uri,javaClass.getResourceAsStream("/scan.png")!!)
        host.onActivityResult(request.requestCode,android.app.Activity.RESULT_OK,android.content.Intent().setData(uri))
        await(1200) { dialogRootOrNull()!=null && dialogRoot.find("Проверьте чек")!=null }
    }

    @Test fun scanConfirmSingleMissingItem() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.click("Покупки")
        val form = dialogRoot
        scanText(host, form, "Хлеб 20.00\nИТОГ 50.00")
        dialogRoot.click("Пропущен один товар")
        assertNotNull(dialogRoot.find("Неизвестный товар"))
        dialogRoot.click("Перенести товары · 50 ₽")
        assertNotNull(form.find("Неизвестный товар"))
        assertNotNull(form.find("50"))
        form.click("Закрыть")
        controller.pause().stop().destroy()
    }

    @Test fun scanKeepRemainder() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.click("Покупки")
        val form = dialogRoot
        scanText(host, form, "Хлеб 20.00\nПозиций: 3\nИТОГ 50.00")
        dialogRoot.click("Перенести с остатком · 30 ₽")
        for (field in listOf("Хлеб","Нераспознанные товары","50"))
            assertNotNull(field, form.find(field))
        form.click("Добавить расход")
        await { root.find("50 ₽") != null && dialogRootOrNull() == null }
        controller.pause().stop().destroy()
    }

    @Test fun scanMissingItems() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.click("Покупки")
        val form = dialogRoot
        scanText(controller.get(), form, "Хлеб 20.00\nПозиций: 3\nИТОГ 50.00")
        assertNotNull(dialogRoot.find("Перенести с остатком · 30 ₽"))
        dialogRoot.click("Ввести товар и сумму")
        val fields = dialogRoot.all().filterIsInstance<EditText>().toList()
        fields.first().setText("Сок")
        fields.last().setText("10")
        dialogRoot.click("Добавить")
        assertNotNull(dialogRoot.find("Неизвестный товар"))
        dialogRoot.click("Перенести товары · 50 ₽")
        for (field in listOf("Хлеб","Сок","Неизвестный товар","50"))
            assertNotNull(field, form.find(field))
        form.click("Закрыть")
        controller.pause().stop().destroy()
    }

    @Test fun scanStoreAndTicketFields() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.click("Покупки")
        val form = dialogRoot
        scanText(controller.get(), form, "Магнит\n25.12.26 10:19:08\nХлеб 30.00\nИТОГ 30.00")
        dialogRoot.click("Перенести товары · 30 ₽")
        assertNotNull(form.find("Магнит"))
        assertNotNull(form.find("10:19"))
        assertNotNull(form.find("Хлеб"))
        form.click("Закрыть")
        root.click("Транспорт")
        val fare = dialogRoot
        scanText(controller.get(), fare, "Маршрут: 284-Б\nНаправление: Энгельс — Саратов\n26.12.26 08:31\nОплата картой 40.00")
        dialogRoot.click("Перенести поездку · 40 ₽")
        for (field in listOf("284-Б","Энгельс","Саратов","08:31","40"))
            assertNotNull(field, fare.find(field))
        fare.click("Закрыть")
        controller.pause().stop().destroy()
    }

    @Test fun mismatchCorrectionAndReplacingExistingItems() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val root = controller.get().findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.click("Покупки")
        val form = dialogRoot
        fun paste(text: String) = scanText(controller.get(), form, text)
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
        dialogRoot.click("Без товаров · 125.7 ₽")
        assertNotNull(form.find("17:12"))
        assertNotNull(form.find("125.7"))
        assertTrue(File(host.cacheDir, "captures").listFiles().isNullOrEmpty())
        form.click("Закрыть")
        controller.pause().stop().destroy()
    }

    @Test fun marketplaceSelectionAndShopIcons() {
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            for(cat in db.categories().filter { it.name in listOf("Продукты","Маркетплейсы") }) {
                val subs=if(cat.name.isMarketName()) listOf("Ozon","Wildberries")
                    else listOf("Бристоль","Чижик","Лента","Магнит","Красное & Белое","Пятёрочка")
                db.saveCategory(cat.copy(subcategories=subs,customSubs=true))
            }
        }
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

    @Test fun faresAndInitialsInHistoryAndEditor() {
        Ledger(RuntimeEnvironment.getApplication()).use { db ->
            val cat = db.categories().first { it.name == "Продукты" }
            db.saveCategory(cat.copy(subcategories=listOf("Продукты у дома","Пятёрочка","Ёлка","Магнит","Лента"),customSubs=true,
                letterColors=mapOf("Пятёрочка".subKey() to 6)))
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
        assertEquals(2, (dialogRoot.all().filterIsInstance<FinanceGlass>().single().parent as ViewGroup).childCount)
        dialogRoot.all().filterIsInstance<EditText>().first().setText("287.6")
        capture(dialogRoot, "store-editor")
        dialogRoot.click("Добавить расход")
        await { dialogRootOrNull() == null }
        root.openHistoryCard()
        await { root.find("Пятёрочка") != null }
        assertNull(root.find("Значок «Корзина»"))
        capture(root, "shops-history")
        root.click("Пятёрочка")
        await { dialogRootOrNull() != null }
        assertTrue(dialogRoot.find("Продукты") is TextView)
        assertEquals(2, (dialogRoot.all().filterIsInstance<FinanceGlass>().single().parent as ViewGroup).childCount)
        capture(dialogRoot,"colored-expense-details")
        dialogRoot.click("Закрыть")
        root.openSetting("Внешний вид")
        await { root.find("Буквы подкатегорий") != null }
        val toggle = root.find("Буквы подкатегорий") as android.widget.Switch
        toggle.performClick()
        assertFalse(toggle.isChecked)
        await { !host.preferences.storeIcons }
        root.closeSetting()
        root.openHistoryCard()
        await { root.find("Пятёрочка") != null }
        assertNotNull(root.find("Значок «Корзина»"))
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
        dialogRoot.click("Добавить подкатегорию")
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
        capture(form, "new-lent", 320, 680)
        form.click("Срок возврата")
        dialogRoot.click("Без срока")
        assertNotNull(form.find("Без срока"))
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

    @Test fun editDebtAndRepaymentKeepsMovementsLinked() {
        val ctx = RuntimeEnvironment.getApplication()
        val at = LocalDateTime.of(2026,12,10,14,25)
        val due = at.plusDays(19).toLocalDate()
        val card = "Банк •• 0123"
        Ledger(ctx).use { db ->
            val incoming = db.categories().first { it.debt && it.kind == Kind.INCOME }
            val outgoing = db.categories().first { it.debt && it.kind == Kind.EXPENSE }
            val id = db.saveDebtMovement(Entry(0,incoming,12000.toBigDecimal(),at,
                comment="На ремонт машины",card=card),"Андрей К.",due)
            db.saveDebtMovement(Entry(0,outgoing,4000.toBigDecimal(),at.plusDays(8),
                comment="Первый платёж",card=card),"Андрей К.",null,id)
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = controller.get().findViewById<View>(android.R.id.content)
            await { root.find("Кафе") != null }
            root.click("Долги")
            await { root.find("Андрей К.") != null }
            root.click("Андрей К.")
            dialogRoot.click("Изменить долг")
            val edit = dialogRoot
            assertNotNull(edit.find("8 000 ₽"))
            assertNotNull(edit.find("4 000 ₽"))
            capture(edit,"edit-loan")
            capture(edit,"edit-loan-small",320,640)
            val fields = edit.all().filterIsInstance<EditText>().toList()
            fields[0].setText("Андрей Котов")
            fields[1].setText("3500")
            assertNotNull(edit.find("Сверх долга"))
            assertNotNull(edit.find("500 ₽"))
            fields[1].setText("13000.25")
            assertNotNull(edit.find("9 000.25 ₽"))
            edit.click("Срок возврата")
            dialogRoot.click("Без срока")
            assertNotNull(edit.find("Без срока"))
            edit.click("Сохранить")
            await { root.find("Андрей Котов") != null && dialogRootOrNull() == null }
            root.click("Андрей Котов")
            dialogRoot.click("Изменить возврат")
            val pay = dialogRoot
            assertNotNull(pay.find("Андрей Котов"))
            assertNotNull(pay.find("9 000.25 ₽"))
            capture(pay,"edit-repayment")
            capture(pay,"edit-repayment-small",320,640)
            val values = pay.all().filterIsInstance<EditText>().toList()
            assertEquals(2,values.size)
            values[0].setText("14000")
            assertNotNull(pay.find("Сверх долга"))
            assertNotNull(pay.find("999.75 ₽"))
            values[0].setText("13000.25")
            assertNotNull(pay.find("0 ₽"))
            values[0].setText("5000.25")
            assertNotNull(pay.find("8 000 ₽"))
            values[1].setText("Перевод")
            pay.click("Сохранить")
            await { root.find("8 000 ₽") != null && dialogRootOrNull() == null }
            Ledger(ctx).use { db ->
                val saved = db.debts().single()
                assertNull(saved.due)
                assertEquals("Андрей Котов",saved.person)
                assertEquals("13000.25",saved.first.amount.exact())
                assertEquals("5000.25",saved.payments.single().amount.exact())
                assertEquals("Перевод",saved.payments.single().comment)
                assertEquals(card,saved.payments.single().card)
                assertEquals("8000",saved.remaining.exact())
            }
        } finally { controller.pause().stop().destroy() }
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
        val due = java.time.LocalDate.now().plusMonths(1)
        dialogRoot.click(due.format(dateFormat))
        capture(dialogRoot, "debt-deadline")
        val chosen = due.withDayOfMonth(12)
        dialogRoot.click(chosen.format(dateFormat))
        dialogRoot.click("Выбрать " + chosen.format(dateFormat))
        assertNotNull(dialogRoot.find(chosen.format(dateFormat)))
        dialogRoot.click("Добавить долг")
        await { root.find("Сергей") != null }
        root.click("Сергей")
        dialogRoot.click("Вернуть долг")
        val money=dialogRoot.all().filterIsInstance<EditText>().first()
        money.setText("15000")
        assertNotNull(dialogRoot.find("Сверх долга · 2 699.85 ₽"))
        money.setText("2000.15")
        dialogRoot.click("Записать возврат")
        await { root.find("10 300 ₽") != null }
        capture(root,"debts")
        root.click("Сергей")
        capture(dialogRoot,"debt")
        dialogRoot.click("Вернуть долг")
        assertNotNull(dialogRoot.find("10 300"))
        dialogRoot.all().filterIsInstance<EditText>().first().setText("10500")
        dialogRoot.click("Записать возврат")
        await { root.find("Сергей")==null && root.find("Елена")!=null }
        root.click("Погашены")
        assertNotNull(root.find("Сергей"))
        root.click("Сергей")
        assertNotNull(dialogRoot.find("Сверх долга · 200 ₽"))
        capture(dialogRoot,"debt-extra")
        dialogRoot.click("Закрыть")
        ui.idleFor(Duration.ofMillis(400))
        root.openHistoryCard()
        await { root.find("Возврат · Сергей")!=null }
        root.click("Возврат · Сергей")
        await { dialogRootOrNull()!=null }
        dialogRoot.click("Редактировать")
        await { dialogRootOrNull()!=null && dialogRoot.find("Изменить возврат")!=null }
        dialogRoot.click("Закрыть")
        controller.pause().stop().destroy()
    }

    @Test fun categorySheetCreatesExpenseWithPlanAndSubcategories() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host = controller.get()
            val root = host.findViewById<View>(android.R.id.content)
            await { root.find("Покупки") != null }
            root.click("Добавить категорию • Расходы")
            val fields = dialogRoot.all().filterIsInstance<EditText>().toList()
            dialogRoot.click("Создать категорию")
            assertEquals("Введите название", fields.first().error)
            fields.first().setText("Спорт")
            assertNull(fields.first().error)
            fields.first().clearFocus()
            dialogRoot.click("Выбрать значок")
            val search = dialogRoot.all().filterIsInstance<EditText>().single()
            search.setText("спорт")
            assertEquals("fin:gym", dialogRoot.all().filterIsInstance<FinanceGlass>().single().iconId)
            dialogRoot.click("Значок «Спорт»")
            ui.idleFor(Duration.ofMillis(420))
            dialogRoot.click("Калькулятор")
            "3000".forEach { dialogRoot.click("Клавиша $it") }
            dialogRoot.click("Готово")
            assertEquals("3 000", fields.last().value)
            dialogRoot.click("Редактировать подкатегории")
            assertNotNull(dialogRoot.find("Пока нет подкатегорий"))
            capture(dialogRoot, "subs-empty")
            for (name in listOf("Бассейн", "Зал")) {
                dialogRoot.click("Добавить подкатегорию")
                dialogRoot.all().filterIsInstance<EditText>().single().setText(name)
                dialogRoot.click("Добавить")
            }
            dialogRoot.click("Готово")
            assertNotNull(dialogRoot.find("Зал · Бассейн"))
            capture(dialogRoot, "category-expense")
            val shopping = dialogRoot.find("Покупки со списком товаров") as android.widget.Switch
            shopping.performClick()
            assertTrue(shopping.isChecked)
            dialogRoot.click("Создать категорию")
            await { root.find("Спорт") != null }
            Ledger(host).use { db ->
                val report = db.report(host.period)
                val saved = report.categories.single { it.name == "Спорт" }
                assertEquals("fin:gym", saved.icon)
                assertTrue(saved.shopping)
                assertEquals(listOf("Зал", "Бассейн"), saved.subcategories)
                assertEquals("3000", report.plans.getValue(saved.id).exact())
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test @Config(qualifiers="ru-rRU-w320dp-h640dp-port-xhdpi")
    fun categorySheetKeepsActionVisibleAndProtectsDraft() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host = controller.get()
            host.categoryEditor(Kind.EXPENSE)
            ui.idleFor(Duration.ofMillis(420))
            val editor = dialog
            val form = dialogRoot
            val name = form.all().filterIsInstance<EditText>().first()
            name.setText("Тренировки")
            capture(form, "category-compact", 320, 360)
            val scroll = form.all().filterIsInstance<ScrollView>().single()
            val action = checkNotNull(form.find("Создать категорию"))
            assertTrue(scroll.canScrollVertically(1))
            val pos = IntArray(2)
            action.getLocationInWindow(pos)
            assertTrue(pos[1] >= scroll.height && pos[1] + action.height <= form.height)
            dialog.cancel()
            dialogRoot.click("Отмена")
            assertSame(editor, dialog)
            assertEquals("Тренировки", name.value)
            dialogRoot.click("Закрыть")
            dialogRoot.click("Не сохранять")
            ui.idleFor(Duration.ofMillis(420))
            assertFalse(editor.isShowing)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun nestedIconPickerKeepsShade() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            host.categoryEditor(Kind.EXPENSE)
            ui.idleFor(Duration.ofMillis(420))
            val editor=dialog
            val parent=host.access.sheets.last()
            assertEquals(153,parent.shadeAlpha)
            val field=dialogRoot.all().filterIsInstance<EditText>().first()
            val y=field.top
            dialogRoot.click("Выбрать значок")
            val picker=host.access.sheets.last()
            repeat(10) {
                ui.idleFor(Duration.ofMillis(35))
                assertEquals(153,parent.shadeAlpha)
            }
            assertEquals(153,picker.shadeAlpha)
            dialogRoot.click("Значок «Интернет»")
            repeat(10) {
                ui.idleFor(Duration.ofMillis(35))
                assertEquals(153,parent.shadeAlpha)
            }
            assertEquals(0,picker.shadeAlpha)
            assertSame(editor,dialog)
            assertEquals(y,field.top)
            assertNotNull(dialogRoot.find("Значок «Интернет»"))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun postingIncomeAndExpensePreservesFinanceScroll() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host=controller.get()
            val root=host.findViewById<View>(android.R.id.content)
            await { root.find("Зарплата")!=null }
            fun scroll()=root.all().filterIsInstance<ScrollView>().first()
            for((name,action) in listOf("Зарплата" to "Добавить доход","Кафе" to "Добавить расход")) {
                val before=scroll()
                before.scrollTo(0,100.dp)
                assertTrue(before.scrollY>0)
                val y=before.scrollY
                root.click(name)
                dialogRoot.all().filterIsInstance<EditText>().first().setText("120")
                dialogRoot.click(action)
                await { scroll()!==before && scroll().isLaidOut }
                assertEquals(y,scroll().scrollY)
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun createIncomeAndConfirmCategoryDeletion() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val host = controller.get()
        val root = host.findViewById<View>(android.R.id.content)
        await { root.find("Покупки") != null }
        root.click("Добавить категорию • Доходы")
        val category = dialogRoot.all().filterIsInstance<EditText>().toList()
        assertNull(dialogRoot.find("Значок «Подарок»"))
        assertNull(dialogRoot.find("Покупки со списком товаров"))
        assertNotNull(dialogRoot.find("План доходов на месяц"))
        capture(dialogRoot, "new-category")
        category.first().setText("Бонус")
        category[1].setText("123.000400")
        dialogRoot.click("Выбрать значок")
        capture(dialogRoot, "icons")
        dialogRoot.click("Значок «Подарок»")
        ui.idleFor(Duration.ofMillis(420))
        assertNotNull(dialogRoot.find("Значок «Подарок»"))
        dialogRoot.click("Редактировать подкатегории")
        for (name in listOf("Конкурс","Работа")) {
            dialogRoot.click("Добавить подкатегорию")
            dialogRoot.all().filterIsInstance<EditText>().single().setText(name)
            dialogRoot.click("Добавить")
        }
        dialogRoot.click("Готово")
        dialogRoot.click("Создать категорию")
        await { root.find("Бонус") != null }
        assertNotNull(root.find("123.0004 ₽"))
        assertTrue((root.find("Бонус")!!.parent as View).performLongClick())
        root.click("Редактировать")
        assertNotNull(dialogRoot.find("Значок «Подарок»"))
        assertNull(dialogRoot.find("Значок «Автобус»"))
        capture(dialogRoot, "category")
        dialogRoot.click("Значок «Подарок»")
        dialogRoot.click("Значок «Портфель»")
        ui.idleFor(Duration.ofMillis(420))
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
        root.openSetting("Вход и безопасность")
        await { root.find("Письменное подтверждение") != null }
        val toggle = root.find("Письменное подтверждение") as android.widget.Switch
        assertTrue(toggle.isChecked)
        toggle.performClick()
        assertFalse(toggle.isChecked)
        await { !host.preferences.requireWord }
        root.closeSetting()
        root.click("Финансы")
        await { root.find("Покупки") != null }
        assertTrue((root.find("Покупки")!!.parent as View).performLongClick())
        root.click("Удалить")
        dialogRoot.click("Да, продолжить")
        dialogRoot.click("Удалить категорию и записи")
        await { root.find("Покупки") == null }
        controller.pause().stop().destroy()
    }

    @Test fun fundedPurchaseEnableOnExistingReceipt() {
        val app = RuntimeEnvironment.getApplication()
        val items = (1..12).map { Product("Товар $it", 1.toBigDecimal(), 10.toBigDecimal()) }
        Ledger(app).use { db ->
            val cat = db.categories().first { it.name == "Продукты" }
            db.saveEntry(Entry(0, cat, 120.toBigDecimal(), LocalDateTime.now(), "Магазин", products = items))
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = controller.get().findViewById<View>(android.R.id.content)
            await { root.find("Покупки") != null }
            root.openHistoryCard()
            await { root.find("Магазин") != null }
            root.click("Магазин")
            await { dialogRootOrNull() != null && dialogRoot.find("Редактировать") != null }
            dialogRoot.click("Редактировать")
            await { dialogRootOrNull() != null && dialogRoot.find("За чужой счёт") != null }
            val form = dialogRoot
            val toggle = form.find("За чужой счёт") as android.widget.CompoundButton
            assertFalse(toggle.isChecked)
            capture(form, "funded-existing", widthDp = 340, heightDp = 680)
            val bounds = android.graphics.Rect()
            assertTrue(toggle.getGlobalVisibleRect(bounds))
            assertEquals(toggle.height, bounds.height())
            toggle.performClick()
            assertTrue(toggle.isChecked)
            assertNotNull(form.find("Без остатка"))
            form.click("Сохранить")
            await { dialogRootOrNull() == null && root.find("За чужой счёт") != null }
            Ledger(app).use { db ->
                val saved = db.history().single()
                assertEquals("120", saved.received?.exact())
                assertEquals(items, db.products(saved.id))
                assertEquals("0", db.report(Period()).selected.expense.exact())
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun fundedPurchaseReversesWithoutLosingInput() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = controller.get().findViewById<View>(android.R.id.content)
            await { root.find("Покупки") != null }
            root.click("Покупки")
            val form = dialogRoot
            val toggle = form.find("За чужой счёт") as android.widget.CompoundButton
            val panel = form.all().filterIsInstance<ExpandableColumn>().single()
            assertEquals(View.GONE, panel.visibility)
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
            fun frames(count: Int) = repeat(count) { ui.idleFor(Duration.ofMillis(10)) }
            toggle.performClick()
            frames(35)
            assertEquals(1f, panel.alpha, 0f)
            val paid = panel.all().filterIsInstance<EditText>().single()
            paid.setText("146")
            toggle.performClick()
            frames(7)
            val halfway = panel.alpha
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                assertTrue(halfway > 0f && halfway < 1f)
            }
            toggle.performClick()
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) assertEquals(halfway, panel.alpha, 0.001f)
            frames(35)
            assertEquals(View.VISIBLE, panel.visibility)
            assertEquals(1f, panel.alpha, 0f)
            assertEquals("146", paid.value)
            assertTrue(paid.isEnabled)
            toggle.performClick()
            frames(35)
            assertEquals(View.GONE, panel.visibility)
            assertFalse(paid.isEnabled)
        } finally {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            controller.pause().stop().destroy()
        }
    }

    @Test fun fundedPurchaseAddAndEdit() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root=controller.get().findViewById<View>(android.R.id.content)
            await { root.find("Покупки")!=null }
            root.click("Покупки")
            val form=dialogRoot
            form.all().filterIsInstance<EditText>().first().setText("145,99")
            val switch=form.find("За чужой счёт") as android.widget.CompoundButton
            switch.performClick()
            assertTrue(switch.isChecked)
            val paid=form.all().filterIsInstance<EditText>().first { it.hint.toString().startsWith("По сумме чека") }
            paid.setText("100")
            form.click("Добавить расход")
            assertNotNull(paid.error)
            paid.setText("146")
            assertNull(paid.error)
            assertNotNull(form.find("Остаток от покупки · +0.01 ₽"))
            ui.idleFor(Duration.ofMillis(350))
            capture(form,"funded-purchase")
            form.click("Добавить расход")
            await { dialogRootOrNull()==null && root.find("0.01 ₽")!=null }
            root.openHistoryCard()
            await { root.find("За чужой счёт")!=null }
            capture(root,"funded-history")
            root.click("Остаток от покупки")
            await { dialogRootOrNull()!=null && dialogRoot.find("Открыть покупку")!=null }
            dialogRoot.click("Открыть покупку")
            await { dialogRootOrNull()!=null && dialogRoot.find("За чужой счёт · Не в статистике")!=null }
            dialogRoot.click("Редактировать")
            await { dialogRootOrNull()!=null && dialogRoot.find("За чужой счёт")!=null }
            val editSwitch=dialogRoot.find("За чужой счёт") as android.widget.CompoundButton
            assertEquals(1f, dialogRoot.all().filterIsInstance<ExpandableColumn>().single().alpha, 0f)
            capture(dialogRoot,"funded-edit")
            editSwitch.performClick()
            assertFalse(editSwitch.isChecked)
            dialogRoot.click("Сохранить")
            await { dialogRootOrNull()==null && root.find("Остаток от покупки")==null }
            Ledger(controller.get()).use { db ->
                assertNull(db.history().single().received)
                assertEquals("145.99",db.report(Period()).selected.expense.exact())
            }
        } finally { controller.pause().stop().destroy() }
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
        dialogRoot.click("Добавить товар")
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
        root.openSetting("Операции в CSV")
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
        root.openSetting("Операции в CSV")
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
        root.openSetting("Местоположение")
        await { root.find("Геометки расходов") != null }
        capture(root, "location-settings")
        root.switchOff("Геометки расходов")
        await { !host.preferences.expenseLocations }
        root.closeSetting()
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

    @Test fun settingsSwitchColorsFollowThumb() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host = controller.get()
            val root = host.findViewById<View>(android.R.id.content)
            await { root.find("Покупки") != null }
            root.openSetting("Вход и безопасность")
            await { root.find("Письменное подтверждение") != null }
            ui.idleFor(Duration.ofMillis(350))
            val toggle = root.find("Письменное подтверждение") as android.widget.Switch
            val bitmap = Bitmap.createBitmap(toggle.width, toggle.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            fun sample(): Pair<Int, Int> {
                toggle.draw(canvas)
                val thumb = toggle.thumbDrawable.bounds
                return thumb.left to bitmap.getPixel(thumb.centerX(), thumb.centerY())
            }
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
            val before = sample()
            toggle.performClick()
            val frames = List(22) {
                ui.idleFor(Duration.ofMillis(16))
                sample()
            }
            assertSame(toggle, root.find("Письменное подтверждение"))
            assertFalse(toggle.isChecked)
            assertTrue(before.first > frames.last().first)
            assertNotEquals(before.second, frames.last().second)
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                assertTrue(frames.toString(), frames.map { it.first }.distinct().size > 3)
                assertTrue(frames.toString(), frames.map { it.second }.distinct().size > 3)
            }
            toggle.performClick()
            ui.idleFor(Duration.ofMillis(96))
            val halfway = sample()
            toggle.performClick()
            val reversed = sample()
            assertTrue(kotlin.math.abs(halfway.first - reversed.first) <= 1)
            ui.idleFor(Duration.ofMillis(350))
            assertEquals(frames.last(), sample())
            assertFalse(host.preferences.requireWord)
            bitmap.recycle()
        } finally {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            controller.pause().stop().destroy()
        }
    }

    @Test fun historyFilterSlidesAndReversesWithoutDelayingSelection() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host = controller.get()
            val root = host.findViewById<View>(android.R.id.content)
            await { root.find("Покупки") != null }
            root.openHistoryCard()
            await { root.find("Все") != null }
            ui.idleFor(Duration.ofMillis(350))
            val bar = root.find("Все")!!.parent as SegmentRow
            val transfers = bar.getChildAt(3) as TextView
            val inactive = transfers.currentTextColor
            assertEquals(0f, bar.position, .001f)
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
            transfers.performClick()
            assertTrue(transfers.isSelected)
            assertEquals(Kind.TRANSFER, host.historyFilter.kind)
            val frames = List(5) {
                ui.idleFor(Duration.ofMillis(16))
                bar.position
            }
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                assertTrue(frames.toString(), frames.distinct().size >= 3)
                assertTrue(frames.last() > 0f && frames.last() < 3f)
                assertNotEquals(inactive, transfers.currentTextColor)
                assertNotEquals(FinanceStyle.accent, transfers.currentTextColor)
            }
            bar.getChildAt(0).performClick()
            assertNull(host.historyFilter.kind)
            if (android.animation.ValueAnimator.areAnimatorsEnabled())
                assertEquals(frames.last(), bar.position, .001f)
            val back = List(20) {
                ui.idleFor(Duration.ofMillis(16))
                bar.position
            }
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                assertTrue(back.toString(), back.distinct().size >= 3)
                assertTrue(back.toString(), back.zipWithNext().all { (a,b) -> a >= b })
            }
            assertEquals(0f, back.last(), .001f)
            assertEquals(inactive, transfers.currentTextColor)
            assertTrue(bar.getChildAt(0).isSelected)
        } finally {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            controller.pause().stop().destroy()
        }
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
        root.click("Открыть поиск")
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
        query.setText("пяте")
        root.click("Фильтр по категории")
        await { dialogRootOrNull()!=null && dialogRoot.find("Продукты · Расход") != null }
        dialogRoot.click("Продукты · Расход")
        await { root.find("Снять фильтр") != null && root.find("Чай с мятой") != null }
        assertEquals("пяте", (root.find("Поиск в истории") as EditText).value)
        root.click("Снять фильтр")
        await { root.find("Все") != null && root.find("Чай с мятой") != null }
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
        dialogRoot.click("Продукты")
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
        root.click("Открыть поиск")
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

    @Test fun coloredInitialStaysInCornerAfterStateChanges() {
        val ctx=RuntimeEnvironment.getApplication()
        val category=Category(0,Kind.EXPENSE,"Продукты","fin:cart",
            letterColors=mapOf("Лента".subKey() to 6))
        val icon=category.subIcon("Лента",true)
        assertEquals(6,icon.tone)
        assertNull(category.subIcon("Лента",false).letter)
        for(size in listOf(30,38,42,96)) {
            val colored=icon.drawable(ctx)
            val plain=icon.copy(tone=0).drawable(ctx)
            val base=category.subIcon("Лента",false).drawable(ctx)
            fun render(d:android.graphics.drawable.Drawable,side:Int):Bitmap {
                d.setBounds(0,0,side,side)
                d.state=intArrayOf(android.R.attr.state_enabled,android.R.attr.state_pressed)
                d.state=intArrayOf(android.R.attr.state_enabled)
                return Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888).also { d.draw(Canvas(it)) }
            }
            val art=render(base,size*90/100)
            val original=render(plain,size)
            val tinted=render(colored,size)
            var changed=0
            var visible=0
            for(y in 0 until size) for(x in 0 until size) {
                val pixel=tinted.getPixel(x,y)
                if(x<size*55/100 || y<size*55/100) {
                    assertEquals(art.getPixel(x,y),pixel)
                    if(pixel!=0) visible++
                }
                if(pixel!=original.getPixel(x,y)) changed++
            }
            assertTrue(visible>size)
            assertTrue(changed>0)
            art.recycle()
            original.recycle()
            tinted.recycle()
        }
    }

    @Test fun allSubcategoryLetters() {
        val ctx=RuntimeEnvironment.getApplication()
        val category=Category(0,Kind.EXPENSE,"Магазины","fin:cart")
        val letters="АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯABCDEFGHIJKLMNOPQRSTUVWXYZ"
        val ids=letters.map { requireNotNull(category.initial(it.toString(),true)) }
        assertEquals(59,ids.toSet().size)
        for(id in ids) {
            val bitmap=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888)
            requireNotNull(ctx.getDrawable(id)).apply { setBounds(0,0,96,96); draw(Canvas(bitmap)) }
            assertTrue((0..95).any { x -> (0..95).any { y -> bitmap.getPixel(x,y) != 0 } })
            bitmap.recycle()
        }
        val panel=ctx.column().apply { setBackgroundColor(backdrop); pad(16) }
        for((name,id,title) in listOf(Triple("Магазины","fin:cart","Продукты у дома"),
            Triple("Магазины","fin:cart","Пятёрочка"),Triple("Маркетплейсы","fin:bag","Мои заказы"),
            Triple("Кофе и рестораны","fin:burger","Rostics"),Triple("Магаз","fin:basket","Ёлка"))) {
            val cat=category.copy(name=name,icon=id)
            val row=panel.put(ctx.row().apply { background=FinanceStyle.panel(); pad(14) },top=8)
            row.put(ctx.subImage(cat.subIcon(title,true)),42.dp,42.dp)
            val info=row.put(ctx.column(),0,wrap,1f,left=14)
            info.put(ctx.label(title,17,ink,true))
            info.put(ctx.label(name,13,muted),top=2)
        }
        capture(panel,"initials",360,430)
    }

    @Test fun entryFareKeepsRouteAndSwappedDirection() {
        val ctx = RuntimeEnvironment.getApplication()
        Ledger(ctx).use { db ->
            db.saveCategory(db.categories().single { it.name == "Транспорт" }.copy(name = "Проезд"))
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host = controller.get()
            val root = host.findViewById<View>(android.R.id.content)
            await { root.find("Проезд") != null }
            root.click("Проезд")
            val form = dialogRoot
            assertNotNull(form.find("Номер маршрута"))
            assertNotNull(form.find("Направление"))
            form.click("Без подкатегории")
            dialogRoot.click("Автобусы")
            val inputs = form.all().filterIsInstance<EditText>().toList()
            inputs.first().setText("65")
            inputs.single { it.hint == "Например, 284Б" }.setText("284Б")
            form.click("Город")
            capture(dialogRoot, "city-picker")
            dialogRoot.click("Саратов")
            form.click("Куда")
            dialogRoot.click("Энгельс")
            form.click("Поменять города местами")
            capture(form, "entry-fare", 390, 860)
            form.click("Добавить расход")
            await { dialogRootOrNull() == null }
            val saved = Ledger(ctx).use { it.historyPage().entries.single() }
            assertEquals(Trip("284Б", "Энгельс", "Саратов"), saved.trip)
            host.entryEditor(saved.category, saved)
            val edit = dialogRoot
            assertEquals("284Б", edit.all().filterIsInstance<EditText>().single { it.hint == "Например, 284Б" }.value)
            assertNotNull(edit.find("Энгельс"))
            assertNotNull(edit.find("Саратов"))
            await { edit.find("Выбрать маршрут")?.isShown == true }
            edit.click("Поменять города местами")
            edit.click("Выбрать маршрут")
            capture(dialogRoot, "route-picker")
            assertNotNull(dialogRoot.find("Энгельс → Саратов"))
            dialogRoot.click("284Б")
            assertEquals("Энгельс", edit.all().filterIsInstance<TextView>().first {
                it.text == "Саратов" || it.text == "Энгельс"
            }.text.toString())
        } finally { controller.pause().stop().destroy() }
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
        assertNull(dialogRoot.find("Burger King"))
        dialogRoot.click("Добавить подкатегорию")
        dialogRoot.all().filterIsInstance<EditText>().single().setText("Rostics")
        dialogRoot.click("Добавить")
        await { dialogRoot.find("Rostics") != null && dialogRoot.find("Добавить расход") != null }
        assertEquals(2, (dialogRoot.all().filterIsInstance<FinanceGlass>().single().parent as ViewGroup).childCount)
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
        dialogRoot.click("Добавить подкатегорию")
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
            ui.idleFor(Duration.ofMillis(330))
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
