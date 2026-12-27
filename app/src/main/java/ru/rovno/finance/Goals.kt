package ru.rovno.finance

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.*
import android.view.Gravity
import android.view.View
import android.view.MotionEvent
import android.widget.FrameLayout
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal fun SQLiteDatabase.createGoals() {
    execSQL("CREATE TABLE goal(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, target TEXT NOT NULL, design TEXT NOT NULL DEFAULT 'PIG', slot INTEGER NOT NULL DEFAULT -1, comment TEXT NOT NULL DEFAULT '')")
    execSQL("CREATE TABLE deposit(id INTEGER PRIMARY KEY AUTOINCREMENT, goal_id INTEGER NOT NULL REFERENCES goal(id) ON DELETE CASCADE, amount TEXT NOT NULL, created TEXT NOT NULL)")
    execSQL("CREATE INDEX deposits_by_goal ON deposit(goal_id)")
    linkDeposits()
}

internal fun SQLiteDatabase.linkDeposits() {
    execSQL("ALTER TABLE deposit ADD COLUMN movement_id INTEGER REFERENCES movement(id) ON DELETE CASCADE")
    execSQL("CREATE UNIQUE INDEX deposit_movement ON deposit(movement_id)")
}

internal data class Deposit(val id: Long, val value: BigDecimal, val time: LocalDateTime, val movementId:Long?)
internal enum class Design(val title:String) {
    PIG("Свинка"), CHEST("Сундук"), BAG("Мешок"), CIRCLE("Круг")
}

internal data class Goal(val id: Long, val title: String, val target: BigDecimal, val deposits: List<Deposit>, val design: Design, val slot:Int, val comment:String) {
    val saved = deposits.fold(BigDecimal.ZERO) { sum,d -> sum+d.value }
    val fullPercent = saved.multiply(100.toBigDecimal()).divide(target,0,RoundingMode.DOWN).toBigIntegerExact()
    val percent = fullPercent.min(Int.MAX_VALUE.toBigInteger()).toInt()
    val ratio = saved.divide(target,java.math.MathContext.DECIMAL64).toFloat()
    val coins = (fullPercent-100.toBigInteger()).max(java.math.BigInteger.ZERO)/5.toBigInteger()
}

internal fun Ledger.goals(): List<Goal> = readableDatabase.run {
    val payments = mutableMapOf<Long,MutableList<Deposit>>()
    rawQuery("SELECT goal_id,id,amount,created,movement_id FROM deposit ORDER BY id DESC",null).use {
        while(it.moveToNext()) payments.getOrPut(it.getLong(0)){mutableListOf()}.add(
            Deposit(it.getLong(1),requireNotNull(parseAmount(it.getString(2))),LocalDateTime.parse(it.getString(3)),if(it.isNull(4)) null else it.getLong(4)))
    }
    rawQuery("SELECT id,title,target,design,slot,comment FROM goal ORDER BY id DESC",null).use {
        buildList {
            while(it.moveToNext()) {
                val id=it.getLong(0)
                val g=Goal(id,it.getString(1),requireNotNull(parseAmount(it.getString(2))),payments[id].orEmpty(),Design.valueOf(it.getString(3)),it.getInt(4),it.getString(5))
                require(g.title.isNotBlank())
                add(g)
            }
        }.sortedBy { if(it.slot<0) Int.MAX_VALUE else it.slot }
    }
}

private fun SQLiteDatabase.writePins(ids:List<Long>) {
    execSQL("UPDATE goal SET slot=-1 WHERE slot>=0")
    ids.forEachIndexed { index,id ->
        execSQL("UPDATE goal SET slot=? WHERE id=?",arrayOf<Any>(index,id))
    }
}

internal fun Ledger.togglePin(id:Long) = writableDatabase.atomic {
    val list=goals()
    val goal=list.firstOrNull { it.id==id } ?: throw UserError("Цель не найдена")
    val pins=list.filter { it.slot>=0 && it.id!=id }.map { it.id }
    writePins(if(goal.slot<0) listOf(id)+pins else pins)
}

internal fun Ledger.reorderPins(ids:List<Long>) = writableDatabase.atomic {
    val pinned=goals().filter { it.slot>=0 }
    require(ids.size==pinned.size && ids.toSet()==pinned.map { it.id }.toSet())
    writePins(ids)
}

internal fun Ledger.removeGoal(id:Long) = writableDatabase.atomic {
    delete("goal","id=?",arrayOf(id.toString()))
    writePins(goals().filter { it.slot>=0 }.map { it.id })
}

internal fun Ledger.addGoal(name:String, amount:String, design:Design=Design.PIG) =
    saveGoal(null,name,amount,design)

internal fun Ledger.saveGoal(id:Long?, name:String, amount:String, design:Design, comment:String?=null) = writableDatabase.atomic {
    val target=parseAmount(amount) ?: throw UserError("Введите сумму цели")
    if(name.isBlank()) throw UserError("Введите название цели")
    val fields=values("title" to name.trim(),"target" to target.exact(),"design" to design.name)
    if(comment!=null) fields.put("comment",comment.trim())
    if(id==null) return@atomic insertOrThrow("goal",null,fields)
    if(goals().none { it.id==id }) throw UserError("Цель не найдена")
    update("goal",fields,"id=?",arrayOf(id.toString()))
    id
}

// A null card denotes a manual deposit. An empty label is a real transfer without a card.
internal fun Ledger.deposit(id:Long, amount:String, account:String?=null) = writableDatabase.atomic {
    val goal=goals().firstOrNull { it.id==id } ?: throw UserError("Цель не найдена")
    val value=parseAmount(amount) ?: throw UserError("Введите сумму пополнения")
    val now=LocalDateTime.now().withNano(0)
    val fields=values("goal_id" to id,"amount" to value.exact(),"created" to now.toString())
    if(account!=null) {
        val template=Category(0,Kind.EXPENSE,"Переводы","💸")
        val transfers=categories().firstOrNull {
            !it.archived && !it.debt && it.kind==Kind.EXPENSE && it.name.subKey() in listOf("перевод","переводы")
        } ?: template.copy(id=saveCategory(template))
        val entry=Entry(0,transfers,value,now,subcategory="На цель «${goal.title}»",card=account)
        fields.put("movement_id",saveEntry(entry))
    }
    insertOrThrow("deposit",null,fields)
}

internal fun Ledger.cancelDeposit(id:Long) = writableDatabase.atomic {
    val key=arrayOf(id.toString())
    val linked=rawQuery("SELECT movement_id FROM deposit WHERE id=?",key).use {
        if(!it.moveToFirst()) throw UserError("Пополнение уже удалено")
        if(it.isNull(0)) null else it.getLong(0)
    }
    if(linked!=null) deleteEntry(linked) else delete("deposit","id=?",key)
}

internal fun MainActivity.goalPage(items:List<Goal>) = header().apply {
    put(button("Добавить цель",true) { goalEditor(null) },top=16)
    put(label("Закрепите цели вверху. Чтобы поменять их местами, удерживайте и перетаскивайте карточки.",14,muted),top=10)
    if(items.isEmpty()) {
        put(SavingsIcon(context,Design.PIG,0),h=152.dp,top=32)
        put(label("На что хотите накопить?",20,ink,true,Gravity.CENTER),top=14)
    }
    val list=put(GoalOrder(this@goalPage))
    for(g in items) {
        val box=list.put(panel().apply { pad(16,16) },top=14)
        val head=box.put(row())
        head.put(label(g.title,19,ink,true),0,wrap,1f)
        val pin=head.put(icon(R.drawable.ic_goal_pin,muted,22,40),40.dp,40.dp,left=6)
        list.bind(g,box,pin)
        head.put(roundButton(R.drawable.ic_edit,"Изменить цель · "+g.title,{ goalEditor(g) }),40.dp,40.dp,left=6)
        head.put(roundButton(R.drawable.ic_history,"Пополнения · "+g.title,{ goalHistory(g) }),40.dp,40.dp,left=8)
        if(g.comment.isNotBlank()) box.put(label(g.comment,14,muted),top=6)
        val body=box.put(row(),top=8)
        val icon=SavingsIcon(context,g.design,if(privacy.hidden) 0 else g.percent,if(privacy.hidden) 0f else g.ratio)
        if(!privacy.hidden && g.design!=Design.CIRCLE && g.coins.signum()>0) {
            body.put(CoinFrame(context,icon,g.id,g.coins.min(40.toBigInteger()).toInt()),134.dp,108.dp)
        } else body.put(icon,108.dp,96.dp)
        val detail=body.put(column(),0,wrap,1f,left=14)
        detail.put(figure(if(privacy.hidden) "Накоплено" else "${g.fullPercent}%",23,if(g.percent>=100) green else blue).single())
        detail.put(figure(amountText(g.saved),19),top=4)
        detail.put(figure("из "+amountText(g.target),15,muted),top=3)
        if(g.saved>=g.target && !privacy.hidden) box.put(label("Цель достигнута!",17,green,true,Gravity.CENTER),top=12)
        box.put(button("Пополнить") { goalInput(g) },top=14)
    }
}

private fun MainActivity.goalEditor(goal:Goal?) {
    val s=Sheet(this,if(goal==null) "Новая цель" else "Изменить цель")
    val title=s.body.put(input("Название цели",goal?.title.orEmpty(),limit=60),top=12)
    val money=moneyInput(s.body,"Сколько нужно, ₽",goal?.target?.exact().orEmpty(),top=10).amount
    val note=s.body.put(input("Комментарий",goal?.comment.orEmpty(),lines=4),top=10)
    s.caption("Дизайн копилки")
    val picker=DesignPicker(this,goal?.design ?: Design.PIG)
    s.body.put(picker,h=140.dp,top=8)
    s.action(if(goal==null) "Создать цель" else "Сохранить") {
        val amount=money.text.toString()
        val name=title.text.toString()
        val design=picker.selectedStyle
        val comment=note.value
        s.commit({ saveGoal(goal?.id,name,amount,design,comment) }) { refresh(goal!=null) }
    }
    s.show()
}

private fun MainActivity.goalInput(goal:Goal) {
    val s=Sheet(this,goal.title)
    if(goal.saved>=goal.target) s.text("Сверх цели "+amountText(goal.saved-goal.target))
    else s.text("Осталось накопить "+amountText(goal.target-goal.saved))
    val money=moneyInput(s.body,"Сумма пополнения, ₽","",top=10).amount
    val accountDetails=column()
    var fromAccount=false
    var card=preferences.defaultCard?.label.orEmpty()
    val action=s.action("Отложить") {
        val amount=money.text.toString()
        val account=if(fromAccount) card else null
        s.commit({ deposit(goal.id,amount,account) })
    }
    s.body.removeView(action)
    s.body.put(segment(listOf("Без списания","Со счёта"),0) {
        fromAccount=it==1
        accountDetails.visibility=if(fromAccount) View.VISIBLE else View.GONE
        action.text=if(fromAccount) "Перевести на цель" else "Отложить"
    },top=14)
    s.body.put(accountDetails,top=10)
    accountDetails.visibility=View.GONE
    val choices=listOf("Без карты")+preferences.cards.map { it.label }
    lateinit var selected:android.widget.TextView
    val picker=picker(card.ifEmpty { choices.first() },R.drawable.ic_card) {
        choose("Карта операции",choices,choices.indexOf(card).coerceAtLeast(0)) { i ->
            card=if(i==0) "" else choices[i]
            selected.text=choices[i]
        }
    }
    selected=picker.second
    accountDetails.put(picker.first)
    accountDetails.put(label("Баланс уменьшится на сумму пополнения. Расход появится в «Переводах» с пометкой «На цель „${goal.title}“».",14,muted),top=10)
    s.body.put(action,top=16)
    s.show()
}

private fun MainActivity.goalHistory(goal:Goal) {
    val s=Sheet(this,"Пополнения")
    s.text(goal.title)
    if(goal.deposits.isEmpty()) s.text("Пополнений пока нет")
    for(d in goal.deposits) {
        if(d.movementId!=null) s.body.put(label("Со счёта · Переводы",13,blue),top=12)
        val line=s.body.put(row(),top=8)
        line.put(label(d.time.format(DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm")),14,muted),0,wrap,1f)
        line.put(figure(amountText(d.value),16,green),0,wrap,1f)
        line.put(roundButton(R.drawable.ic_close,"Отменить пополнение",{
            confirm("Отменить пополнение?",amountText(d.value)+if(d.movementId!=null) " · Связанный расход тоже будет удалён." else "","Отменить пополнение") {
                s.commit({ cancelDeposit(d.id) })
            }
        }),40.dp,40.dp)
    }
    s.action("Удалить цель",true) {
        confirm("Удалить цель?", "Пополнения будут удалены. Расходы в истории и баланс сохранятся.", "Удалить") {
            s.commit({ removeGoal(goal.id) })
        }
    }
    s.show()
}

private class SavingsIcon(context:Context,val design:Design,val percent:Int,val ratio:Float=percent/100f):View(context) {
    init { contentDescription=design.title }
    private val chest=Path().apply {
        addRoundRect(9f,15f,111f,85f,11f,11f,Path.Direction.CW)
    }
    private val bag=Path().apply {
        moveTo(45f,27f)
        lineTo(35f,8f)
        quadTo(46f,4f,56f,10f)
        quadTo(65f,15f,84f,6f)
        lineTo(74f,27f)
        cubicTo(112f,55f,114f,90f,76f,90f)
        lineTo(44f,90f)
        cubicTo(6f,90f,8f,55f,45f,27f)
        close()
    }
    private val outline=Path().apply {
        moveTo(18f,46f); cubicTo(18f,21f,43f,10f,71f,16f)
        quadTo(80f,7f,92f,6f); lineTo(89f,23f)
        quadTo(100f,29f,103f,40f); lineTo(113f,42f)
        quadTo(117f,54f,112f,62f); lineTo(100f,63f)
        quadTo(96f,71f,88f,75f); lineTo(87f,87f); lineTo(74f,87f); lineTo(71f,80f)
        quadTo(57f,83f,46f,80f); lineTo(43f,87f); lineTo(30f,87f); lineTo(29f,71f)
        quadTo(18f,63f,18f,46f); close()
    }
    private val tail=Path().apply {
        moveTo(18f,44f); cubicTo(4f,45f,4f,30f,11f,32f); cubicTo(19f,35f,8f,43f,3f,36f)
    }
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth=3f; strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND }
    override fun onDraw(c:Canvas) {
        val scale=minOf(width/120f,height/96f)
        c.translate((width-120*scale)/2,(height-96*scale)/2)
        c.scale(scale,scale)
        when(design) {
            Design.CIRCLE -> {
                p.style=Paint.Style.STROKE
                p.strokeWidth=11f
                p.color=tint(blue,52)
                c.drawCircle(60f,48f,39f,p)
                c.progressLaps(RectF(21f,9f,99f,87f),p,ratio,blue,green,0xff098350.toInt())
                return
            }
            Design.CHEST -> {
                fillShape(c,chest,15f,85f,0xff46302b.toInt(),0xffbe682e.toInt(),0xffffcb68.toInt())
                c.drawLine(9f,44f,111f,44f,p)
                for(x in listOf(24f,96f)) c.drawLine(x,15f,x,85f,p)
                p.style=Paint.Style.FILL
                c.drawRoundRect(49f,36f,71f,58f,5f,5f,p)
                p.color=0xff563326.toInt()
                c.drawCircle(60f,45f,3.5f,p)
                c.drawRect(58f,45f,62f,52f,p)
                return
            }
            Design.BAG -> {
                fillShape(c,bag,6f,90f,0xff153e39.toInt(),0xff21866e.toInt(),0xff69e5b8.toInt())
                p.strokeWidth=5f
                p.color=0xffffcf79.toInt()
                c.drawLine(43f,27f,76f,27f,p)
                p.color=Color.WHITE
                p.strokeWidth=4f
                c.drawLine(54f,46f,54f,73f,p)
                c.drawLine(54f,46f,64f,46f,p)
                c.drawArc(57f,46f,71f,60f,-90f,180f,false,p)
                c.drawLine(48f,60f,64f,60f,p)
                c.drawLine(48f,66f,64f,66f,p)
                return
            }
            Design.PIG -> fillShape(c,outline,6f,87f,0xff4a3046.toInt(),0xffe26793.toInt(),0xffff9fbc.toInt())
        }
        val pink=p.color
        c.drawPath(tail,p)
        p.color=Color.WHITE
        c.drawLine(44f,24f,64f,24f,p)
        c.drawLine(109f,49f,109f,54f,p)
        p.style=Paint.Style.FILL
        c.drawCircle(87f,40f,3.2f,p)
        p.color=pink
        c.drawOval(76f,47f,88f,54f,p)
    }

    private fun fillShape(c:Canvas,path:Path,top:Float,bottom:Float,base:Int,fill:Int,edge:Int) {
        p.style=Paint.Style.FILL
        p.color=base
        c.drawPath(path,p)
        c.save()
        c.clipPath(path)
        p.color=fill
        c.drawRect(0f,bottom-(bottom-top)*ratio.coerceIn(0f,1f),120f,96f,p)
        c.restore()
        p.style=Paint.Style.STROKE
        p.strokeWidth=3f
        p.color=edge
        c.drawPath(path,p)
    }
}

private class DesignPicker(host:MainActivity, initial:Design):FrameLayout(host) {
    var selectedStyle=initial
        private set
    private val track=FrameLayout(host)
    private val pages=Design.entries.map { style ->
        host.column().apply {
            gravity=Gravity.CENTER
            put(SavingsIcon(host,style,60),116.dp,94.dp)
            put(host.label(style.title,16,ink,true,Gravity.CENTER),top=6)
            track.addView(this,LayoutParams(fill,fill))
        }
    }
    private var start=0f
    private var shift=0f
    private var pressedX=0f
    private var tapped=true
    private var settling:android.animation.ValueAnimator?=null
    private val stride get() = (track.width*.425f).coerceAtLeast(1f)

    private fun position(distance:Float) {
        shift=distance
        pages.forEachIndexed { index,page ->
            val relative=index-selectedStyle.ordinal+distance/stride
            val offset=relative-4f*kotlin.math.floor((relative+2f)/4f)
            val away=kotlin.math.abs(offset).coerceAtMost(1f)
            page.translationX=offset*stride
            page.alpha=1f-.57f*away
            page.scaleX=1f-.22f*away
            page.scaleY=page.scaleX
            page.isSelected=index==selectedStyle.ordinal
            page.importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
    }

    private fun move(step:Int) {
        settling?.cancel()
        selectedStyle=Design.entries[(selectedStyle.ordinal+step+pages.size)%pages.size]
        track.contentDescription="Дизайн копилки · "+selectedStyle.title
        position(shift+step*stride)
        settling=android.animation.ValueAnimator.ofFloat(shift,0f).apply {
            duration=185
            addUpdateListener { position(it.animatedValue as Float) }
            start()
        }
        if(step!=0) announceForAccessibility(selectedStyle.title)
    }

    override fun onDetachedFromWindow() {
        settling?.cancel()
        super.onDetachedFromWindow()
    }

    init {
        background=shape(field,18)
        clipToOutline=true
        addView(track,LayoutParams(fill,fill))
        track.contentDescription="Дизайн копилки · "+selectedStyle.title
        track.isFocusable=true
        track.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> position(shift) }
        track.setAccessibilityDelegate(object:View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host:View,info:android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host,info)
                info.isScrollable=true
                info.addAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                info.addAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            }
            override fun performAccessibilityAction(host:View,action:Int,args:android.os.Bundle?):Boolean {
                when(action) {
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> move(1)
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> move(-1)
                    else -> return super.performAccessibilityAction(host,action,args)
                }
                return true
            }
        })
        track.setOnTouchListener { v,e ->
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    settling?.cancel()
                    pressedX=e.x
                    tapped=true
                    start=e.x-shift
                    v.parent.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    if(kotlin.math.abs(e.x-pressedX)>8.dp) tapped=false
                    position((e.x-start).coerceIn(-stride,stride))
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> {
                    v.parent.requestDisallowInterceptTouchEvent(false)
                    val threshold=minOf(42.dp.toFloat(),stride*.28f)
                    move(when {
                        e.actionMasked==MotionEvent.ACTION_CANCEL -> 0
                        tapped && kotlin.math.abs(e.x-pressedX)<=8.dp && e.x>v.width/2f+stride/2 -> 1
                        tapped && kotlin.math.abs(e.x-pressedX)<=8.dp && e.x<v.width/2f-stride/2 -> -1
                        shift < -threshold -> 1
                        shift > threshold -> -1
                        else -> 0
                    })
                }
            }
            true
        }
    }
}

internal data class LooseCoin(val x:Float,val y:Float,val radius:Float,val angle:Float,val tilt:Float)

// Generate a stable sequence, independent of the current number of deposits.
internal fun scatterCoins(id:Long,count:Int):List<LooseCoin> {
    val rng=java.util.Random(id * -7046029254386353131L)
    val coins=mutableListOf<LooseCoin>()
    repeat(count.coerceIn(0,40)) {
        if(it>=8) {
            // Four staggered rows build a pile from the base to the middle.
            val row=(it-8)/8
            val col=(it-8)%8
            val x=22f+col*12.7f+(row%2)*2.8f+rng.nextFloat()*2
            val y=94f-row*10f-rng.nextFloat()*3f
            coins.add(LooseCoin(x,y,8f+rng.nextFloat()*1.7f,rng.nextFloat()*96-48,.77f+rng.nextFloat()*.21f))
            return@repeat
        }
        val radius=5.7f+rng.nextFloat()*2.2f
        var best:LooseCoin?=null
        var bestGap=Float.NEGATIVE_INFINITY
        for(attempt in 0 until 96) {
            val x=if(attempt==95) 11f else radius+1+rng.nextFloat()*(132-2*radius)
            val y=radius+1+rng.nextFloat()*(106-2*radius)
            if(x in 22f..112f && y in 14f..90f) continue
            val gap=coins.minOfOrNull { coin ->
                kotlin.math.hypot(coin.x-x,coin.y-y)-coin.radius-radius
            } ?: 100f
            if(gap>bestGap) {
                bestGap=gap
                best=LooseCoin(x,y,radius,rng.nextFloat()*104-52,.53f+rng.nextFloat()*.46f)
            }
            if(gap>if(it<5) 18f else 3f) break
        }
        coins.add(requireNotNull(best))
    }
    return coins
}

private class CoinFrame(context:Context, icon:View, id:Long, count:Int):FrameLayout(context) {
    private val coins=scatterCoins(id,count)
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG)
    init { addView(icon,LayoutParams(96.dp,80.dp,Gravity.CENTER)) }
    override fun dispatchDraw(canvas:Canvas) {
        super.dispatchDraw(canvas)
        canvas.save()
        canvas.scale(width/134f,height/108f)
        for(coin in coins) {
            canvas.save()
            canvas.translate(coin.x,coin.y)
            canvas.rotate(coin.angle)
            canvas.scale(coin.radius/8f,coin.tilt*coin.radius/8f)
            brush.style=Paint.Style.FILL
            brush.color=0xffac5912.toInt()
            canvas.drawCircle(0f,1.3f,7.4f,brush)
            brush.color=0xffffd66b.toInt()
            canvas.drawCircle(0f,-.5f,7.4f,brush)
            brush.color=0xffefa628.toInt()
            canvas.drawCircle(0f,-.5f,5.6f,brush)
            brush.style=Paint.Style.STROKE
            brush.strokeWidth=1.25f
            brush.color=0xffffedaa.toInt()
            canvas.drawArc(-6.9f,-7.4f,6.9f,6.4f,185f,100f,false,brush)
            canvas.drawLine(-1.3f,-3.8f,-1.3f,3.2f,brush)
            canvas.drawLine(-1.3f,-3.8f,.8f,-3.8f,brush)
            canvas.drawArc(-1.1f,-3.8f,2.7f,0f,-90f,180f,false,brush)
            canvas.drawLine(-2.6f,0f,.8f,0f,brush)
            canvas.drawLine(-2.6f,1.8f,1.5f,1.8f,brush)
            canvas.restore()
        }
        canvas.restore()
    }
}
