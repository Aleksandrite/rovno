package ru.rovno.finance

import android.database.sqlite.SQLiteDatabase
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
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
    val onAccount = deposits.filter { it.movementId!=null }.sumOf { it.value }
    val fullPercent = saved.multiply(100.toBigDecimal()).divide(target,0,RoundingMode.DOWN).toBigIntegerExact()
    val percent = fullPercent.min(Int.MAX_VALUE.toBigInteger()).toInt()
    val ratio = saved.divide(target,java.math.MathContext.DECIMAL64).toFloat()
    val excess = (saved - target).max(BigDecimal.ZERO)
}

internal fun Ledger.goals(): List<Goal> = readableDatabase.run {
    val payments = mutableMapOf<Long,MutableList<Deposit>>()
    rawQuery("SELECT goal_id,id,amount,created,movement_id FROM deposit ORDER BY id DESC",null).use {
        while(it.moveToNext()) payments.getOrPut(it.getLong(0)){mutableListOf()}.add(
            Deposit(it.getLong(1),it.getString(2).toBigDecimal(),LocalDateTime.parse(it.getString(3)),if(it.isNull(4)) null else it.getLong(4)))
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
    val goal=goals().single { it.id==id }
    if(goal.onAccount.signum()>0) withdraw(id,goal.onAccount.exact())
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

internal fun SQLiteDatabase.transferCategory(kind: Kind): Category {
    require(kind.isTransfer)
    val existing=rawQuery("SELECT id FROM category WHERE kind=? ORDER BY id LIMIT 1",arrayOf(kind.name)).use {
        if(it.moveToFirst()) it.getLong(0) else null
    }
    val id=existing ?: insertOrThrow("category",null,values("kind" to kind.name,"title" to "Переводы",
        "icon" to "fin:transfer","subs" to "","shopping" to false))
    return Category(id,kind,"Переводы","fin:transfer")
}

internal fun Ledger.checkSavings() {
    if(goals().any { it.onAccount.signum()<0 || it.saved<it.onAccount })
        throw UserError("Сначала отмените снятие из цели")
}

internal fun Ledger.withdraw(id: Long, amount: String) = writableDatabase.atomic {
    val g=goals().firstOrNull { it.id==id } ?: throw UserError("Цель не найдена")
    val requested=parseAmount(amount) ?: throw UserError("Введите сумму")
    if(requested>g.saved) throw UserError("В цели недостаточно денег")
    val now=LocalDateTime.now().withNano(0)
    val back=requested.min(g.onAccount)
    fun record(value:BigDecimal, movement:Long?=null) {
        val fields=values("goal_id" to id,"amount" to (-value).exact(),"created" to now.toString())
        if(movement!=null) fields.put("movement_id",movement)
        insertOrThrow("deposit",null,fields)
    }
    if(back.signum()>0) {
        val entry=Entry(0,transferCategory(Kind.RETURN),back,now,subcategory="Из цели «${g.title}»")
        record(back,saveEntry(entry))
    }
    if(requested>back) record(requested-back)
}

// A null card denotes a manual deposit. An empty label is a real transfer without a card.
internal fun Ledger.deposit(id:Long, amount:String, account:String?=null) = writableDatabase.atomic {
    val goal=goals().firstOrNull { it.id==id } ?: throw UserError("Цель не найдена")
    val value=parseAmount(amount) ?: throw UserError("Введите сумму пополнения")
    val now=LocalDateTime.now().withNano(0)
    val fields=values("goal_id" to id,"amount" to value.exact(),"created" to now.toString())
    if(account!=null) {
        val transfers=transferCategory(Kind.TRANSFER)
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
    checkSavings()
}

internal fun MainActivity.goalPage(items:List<Goal>) = header().apply {
    val head = getChildAt(0) as LinearLayout
    head.put(financeButton(R.drawable.ic_add, "Добавить цель") { goalEditor(null) }, 40.dp, 40.dp, left=8)
    if (items.isNotEmpty()) {
        val summary = put(BalancePanel(context, finance=true).apply { pad(18) }, top=16)
        summary.put(label("Накоплено на все цели", 14, muted))
        summary.put(figure(amountText(items.sumOf { it.saved }), 30).financeFont(760), top=4)
        val remaining = items.sumOf { (it.target - it.saved).max(BigDecimal.ZERO) }
        summary.put(figure("Осталось накопить " + amountText(remaining), 14, muted), top=5)
    }
    if(items.isEmpty()) {
        put(SavingsIcon(context,Design.PIG,0f),h=152.dp,top=32)
        put(label("На что хотите накопить?",20,ink,true,Gravity.CENTER),top=14)
    }
    if (items.size > 1) put(label("Закрепите цели, чтобы менять их порядок перетаскиванием.",13,muted),top=12)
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
        body.put(SavingsIcon(context, g.design, if (privacy.hidden) 0f else g.ratio), 112.dp, 94.dp)
        val detail=body.put(column(),0,wrap,1f,left=10)
        val complete = !privacy.hidden && g.saved >= g.target
        detail.put(figure(if (privacy.hidden) "Накоплено" else "${g.fullPercent}%",18,if (complete) green else blue).single())
        detail.put(figure(amountText(g.saved),24).financeFont(760),top=3)
        detail.put(figure("из "+amountText(g.target),14,muted),top=3)
        if (complete) {
            val status = if (g.excess.signum() > 0) "Сверх цели " + amountText(g.excess) else "Цель достигнута!"
            box.put(figure(status,16,green,Gravity.CENTER),top=10)
        }
        val actions=box.put(row(),top=14)
        actions.put(button("Снять") {
            val s=Sheet(this@goalPage,"Забрать из цели")
            s.text(g.title+" · "+amountText(g.saved))
            s.text("Сначала на баланс вернутся деньги со счёта (до "+amountText(g.onAccount)+"). Остаток уменьшит накопления без изменения баланса.")
            val input=moneyInput(s.body,"Сумма, ₽","",top=10).amount
            s.financeAction("Забрать") {
                val amount=input.text.toString()
                s.commit({ withdraw(g.id,amount) })
            }
            s.show()
        }.apply {
            isEnabled=g.saved.signum()>0
            if(!isEnabled) alpha=.45f
        },0,fill,1f)
        actions.put(button("Пополнить",true) { goalInput(g) },0,fill,1f,left=10)
    }
}

private fun MainActivity.goalEditor(goal:Goal?) {
    val s=Sheet(this,if(goal==null) "Новая цель" else "Изменить цель")
    val title=s.body.put(input("Название цели",goal?.title.orEmpty(),limit=60),top=12)
    val money=moneyInput(s.body,"Сколько нужно, ₽",goal?.target?.exact().orEmpty(),top=10).amount
    val note=s.body.put(input("Комментарий",goal?.comment.orEmpty(),lines=4),top=10)
    s.caption("Дизайн копилки")
    val picker=designPicker(this,goal?.design ?: Design.PIG)
    s.body.put(picker.apply { background = FinanceStyle.inputBox() },h=140.dp,top=8)
    s.financeAction(if(goal==null) "Создать цель" else "Сохранить") {
        val amount=money.text.toString()
        val name=title.text.toString()
        val design=Design.entries[picker.selectedIndex]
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
    val action=s.financeAction("Отложить") {
        val amount=money.text.toString()
        val account=if(fromAccount) card else null
        s.commit({ deposit(goal.id,amount,account) })
    }
    s.body.put(segment(listOf("Без списания","Со счёта"),0) {
        fromAccount=it==1
        accountDetails.visibility=if(fromAccount) View.VISIBLE else View.GONE
        action.text=if(fromAccount) "Перевести на цель" else "Отложить"
    },top=14)
    s.body.put(accountDetails,top=10)
    accountDetails.visibility=View.GONE
    val emptyCard = "Без карты"
    lateinit var selected:android.widget.TextView
    val picker=picker(card.ifEmpty { emptyCard },R.drawable.ic_card) {
        pickCard(card) { chosen ->
            card = chosen?.label.orEmpty()
            selected.text = card.ifEmpty { emptyCard }
        }
    }
    selected=picker.second
    accountDetails.put(picker.first)
    accountDetails.put(label("Доступный баланс уменьшится. Перевод на цель не входит в расходы.",14,muted),top=10)
    s.show()
}

private fun MainActivity.goalHistory(goal:Goal) {
    val s=Sheet(this,"Пополнения")
    val summary = s.body.put(BalancePanel(this, finance=true).apply { pad(16) }, top=8)
    summary.put(label(goal.title, 16, muted))
    summary.put(figure(amountText(goal.saved), 26), top=4)
    summary.put(figure("из " + amountText(goal.target), 14, muted), top=3)
    if(goal.deposits.isEmpty()) s.text("Пополнений пока нет")
    for(d in goal.deposits) {
        val out=d.value.signum()<0
        val undo=if(out) "Отменить снятие" else "Отменить пополнение"
        s.body.put(label(if(d.movementId==null) "Без изменения баланса" else if(out) "На счёт" else "Со счёта",13,blue),top=12)
        val line=s.body.put(row(),top=8)
        line.put(label(d.time.format(DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm")),14,muted),0,wrap,1f)
        line.put(figure(amountText(d.value),16,if(out) coral else green),0,wrap,1f)
        line.put(roundButton(R.drawable.ic_close,undo,{
            confirm("$undo?",amountText(d.value)+if(d.movementId!=null) " · Связанный перевод тоже будет удалён." else "",undo) {
                s.commit({ cancelDeposit(d.id) })
            }
        }),40.dp,40.dp)
    }
    s.action("Удалить цель",true) {
        confirm("Удалить цель?", "На баланс вернётся "+amountText(goal.onAccount)+". Переводы останутся в истории. Накопления без списания будут удалены.", "Удалить") {
            s.commit({ removeGoal(goal.id) })
        }
    }
    s.show()
}

private fun designPicker(host:MainActivity,initial:Design)=SwipePicker(
    host,initial.ordinal,"Дизайн копилки",Design.entries.map { it.title },
    Design.entries.map { style ->
        host.column().apply {
            gravity=Gravity.CENTER
            put(SavingsIcon(host,style,.6f),116.dp,94.dp)
            put(host.label(style.title,16,ink,true,Gravity.CENTER),top=6)
        }
    }
)
