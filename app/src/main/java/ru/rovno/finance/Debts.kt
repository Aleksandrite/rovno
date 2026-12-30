package ru.rovno.finance

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

private fun Debt.whenDue(today: LocalDate): String = when {
    closed -> "Погашен"
    due == null -> "Без срока"
    due < today -> "Просрочен · ${due.format(dateFormat)}"
    due == today -> if (borrowed) "Вернуть сегодня" else "Жду возврат сегодня"
    due == today.plusDays(1) -> if (borrowed) "Вернуть завтра" else "Жду возврат завтра"
    else -> "До ${due.format(dateFormat)}"
}
private fun Debt.overdue(today: LocalDate) = !closed && due != null && due < today

internal fun MainActivity.debtPage(debts: List<Debt>) = header().apply {
    val head = getChildAt(0) as LinearLayout
    head.put(roundButton(R.drawable.ic_add, "Добавить долг", {
        val choice = Sheet(this@debtPage, "Новый долг")
        choice.option("Я взял в долг", R.drawable.ic_in) { debtEditor(Kind.INCOME) }
        choice.option("Я дал в долг", R.drawable.ic_out) { debtEditor(Kind.EXPENSE) }
        choice.show()
    }), 40.dp, 40.dp, left = 16)
    val today = LocalDate.now()
    if(debts.any { it.borrowed && !it.closed && it.due?.isAfter(today)==true } && !canRemind()) {
        put(button("Напоминать за день до возврата") { allowDebtAlerts(true) },top=12)
    }
    val summary = put(row(),top = 20)
    fun total(borrowed: Boolean) {
        val color = if (borrowed) coral else green
        val open = debts.filter { it.borrowed == borrowed && !it.closed }.groupDebts()
        val tile = summary.put(column().apply {
            background = shape(tint(color,22),19,tint(color,45))
            pad(14,16)
        },0,wrap,1f,left = if (borrowed) 0 else 10)
        val top = tile.put(row())
        top.put(icon(if (borrowed) R.drawable.ic_out else R.drawable.ic_in,color,18),18.dp,18.dp)
        top.put(label(if (borrowed) "Я должен" else "Мне должны",14,color,true),0,wrap,1f,left = 6)
        tile.put(figure(amountText(open.sumOf { it.remaining }),23,ink),top=10)
        val late = open.count { it.lead.overdue(today) }
        tile.put(label(if (late>0) "Просрочено · $late" else "Активных · ${open.size}",12,
            if (late>0) coral else muted),top=7)
    }
    total(true)
    total(false)
    val list = column()
    fun render(filter: Int) {
        debtFilter = filter
        list.removeAllViews()
        val rows = debts.filter {
            when (filter) {
                1 -> it.borrowed && !it.closed
                2 -> !it.borrowed && !it.closed
                3 -> it.closed
                else -> !it.closed
            }
        }
        if (rows.isEmpty()) {
            val empty = list.put(panel().apply { pad(18,26) },top=16)
            empty.put(icon(R.drawable.ic_debts,blue,30,62,field),62.dp,62.dp,align = Gravity.CENTER_HORIZONTAL)
            empty.put(label(if (filter==3) "Пока нет погашенных долгов" else "Нет активных долгов",
                18,ink,true,Gravity.CENTER),top=16)
            empty.put(label("Укажите сумму, имя человека и срок. Здесь будет виден остаток после каждого возврата.",
                14,muted,false,Gravity.CENTER),top=8)
            empty.put(button("Взял в долг",true) { debtEditor(Kind.INCOME) },top=20)
            empty.put(button("Дал в долг") { debtEditor(Kind.EXPENSE) },top=10)
        }
        for (group in rows.groupDebts()) {
            val debt=group.lead
            val color = if (debt.closed) muted else if (debt.borrowed) coral else green
            val tile = list.put(panel().apply {
                pad(15,15)
                tap { debtDetails(group) }
            },top=12)
            val row = tile.put(row())
            row.put(label(group.person.take(1).uppercase(russian),18,color,true,Gravity.CENTER)
                .apply { background=shape(tint(color,32),22) },42.dp,42.dp)
            val title = row.put(column(),0,wrap,1.15f,left=11)
            title.put(label(group.person,17,ink,true).single())
            title.put(label(if (debt.borrowed) "Взял в долг" else "Дал в долг",13,muted),top=4)
            val amount = row.put(column(),0,wrap,1f,left=6)
            amount.put(figure(amountText(if (debt.closed) group.principal else group.remaining),18,color,Gravity.END))
            if (group.paid.signum()>0 && !debt.closed)
                amount.put(figure("из ${amountText(group.principal)}",13,muted,Gravity.END),top=4)
            tile.divider(13)
            val foot=tile.put(row(),top=11)
            val tone = if (debt.overdue(today)) coral else blue
            foot.put(icon(if (debt.closed) R.drawable.ic_done else R.drawable.ic_date,tone,17),17.dp,17.dp)
            foot.put(label(debt.whenDue(today),13,tone,true),0,wrap,1f,left=7)
            foot.put(icon(R.drawable.ic_next,muted,16),16.dp,16.dp)
        }
    }
    put(segment(listOf("Все","Взял","Дал","Погашены"),debtFilter,::render),top=18)
    put(list,top=4)
    render(debtFilter)
}

internal fun MainActivity.debtDetails(group:DebtGroup) {
    if(group.records.size==1) return debtDetails(group.lead)
    val sheet=Sheet(this,group.person)
    sheet.text(group.lead.direction+" · "+group.lead.whenDue(LocalDate.now()))
    sheet.body.put(figure(amountText(if(group.lead.closed) group.principal else group.remaining),28),top=8)
    sheet.caption("Выберите запись для просмотра или изменения")
    for (record in group.records) {
        val entry=record.first
        val row=sheet.body.put(row().apply {
            pad(12,12)
            background=shape(field,16)
            tap { sheet.close(); debtDetails(record) }
        },top=8)
        val info=row.put(column(),0,wrap,1f)
        info.put(figure(amountText(if(record.closed) entry.amount else record.remaining),18))
        info.put(label(entry.time.toLocalDate().format(dateFormat)+" · "+entry.time.format(clockFormat),14,muted),top=4)
        if(entry.comment.isNotBlank()) info.put(label(entry.comment,14),top=4)
        row.put(icon(R.drawable.ic_next,muted,18),18.dp,18.dp)
    }
    sheet.show()
}

internal fun MainActivity.debtDetails(debt: Debt) {
    val sheet = Sheet(this,debt.person)
    val entry = debt.first
    val today = LocalDate.now()
    sheet.text(if (debt.closed) "Долг погашен" else debt.direction)
    sheet.body.put(figure(debt.remaining.rubles(),30,if (debt.borrowed) coral else green),top=6)
    if(debt.overpaid.signum()>0) sheet.body.put(figure("Сверх долга · ${debt.overpaid.rubles()}",16),top=6)
    if (!debt.closed) {
        sheet.body.put(label(debt.whenDue(today),15,if (debt.overdue(today)) coral else blue,true),top=9)
        sheet.action(debt.repayTitle) {
            sheet.close()
            debtEditor(debt.paymentKind, debt, repayment=true)
        }
    }
    sheet.caption(if (debt.borrowed) "Взял в долг" else "Дал в долг")
    fun transaction(row: Entry, payment: Boolean) {
        val line = sheet.body.put(row(),top=9)
        val text = line.put(column(),0,wrap,1f)
        text.put(figure(row.amount.rubles(),18))
        text.put(label(listOf(row.time.toLocalDate().format(dateFormat),row.time.format(clockFormat),row.card)
            .filter { it.isNotBlank() }.joinToString(" · "),13,muted),top=4)
        if (row.comment.isNotBlank()) text.put(label(row.comment,14,ink),top=6)
        line.put(roundButton(R.drawable.ic_edit,if (payment) "Изменить возврат" else "Изменить долг",{
            sheet.close()
            debtEditor(row.category.kind,debt,row,payment)
        }),40.dp,40.dp,left=5)
        if (payment || debt.payments.isEmpty()) line.put(roundButton(R.drawable.ic_delete,
            if (payment) "Удалить возврат" else "Удалить долг",{ confirmDeletion(row,sheet) },coral),
            40.dp,40.dp,left=7)
    }
    transaction(entry,false)
    if (debt.payments.isNotEmpty()) {
        sheet.caption("Возвращено · ${debt.paid.rubles()}")
        for (payment in debt.payments) {
            sheet.body.divider(12)
            transaction(payment,true)
        }
    }
    sheet.show()
}

internal fun MainActivity.debtEditor(kind: Kind, debt: Debt? = null, original: Entry? = null,
                                     repayment: Boolean = false, source: Category? = null) {
    val title = when {
        original != null && repayment -> "Изменить возврат"
        original != null -> "Изменить долг"
        repayment -> requireNotNull(debt).repayTitle
        kind == Kind.INCOME -> "Взял в долг"
        else -> "Дал в долг"
    }
    val sheet = Sheet(this,title)
    val body = sheet.body
    val person = if (!repayment) {
        sheet.caption(if (kind == Kind.INCOME) "У кого взял" else "Кому дал")
        body.put(input("Имя человека",debt?.person.orEmpty(),limit=80),top=6)
    } else null
    if (repayment) sheet.text("${debt!!.person} · остаток ${debt.remaining.rubles()}")
    val initial = original?.amount ?: if (repayment) debt!!.remaining else null
    sheet.caption("Сумма, ₽")
    val amount = moneyInput(body, "Сумма", initial?.exact().orEmpty(), size = 23).amount.apply {
        setSelectAllOnFocus(true)
    }
    if(repayment) {
        val loan=requireNotNull(debt)
        val dueBefore=loan.first.amount-loan.paid+(original?.amount ?: java.math.BigDecimal.ZERO)
        val hint=body.put(figure("",14,muted),top=6)
        fun updateExcess() {
            val excess=parseAmount(amount.value)?.minus(dueBefore)
            hint.visibility=if(excess!=null && excess.signum()>0) View.VISIBLE else View.GONE
            hint.text=if(excess==null) "" else "Сверх долга · ${amountText(excess)}"
        }
        amount.addTextChangedListener(object:android.text.TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {}
            override fun afterTextChanged(s:android.text.Editable?)=updateExcess()
        })
        updateExcess()
    }
    var card = original?.card ?: preferences.defaultCard?.label.orEmpty()
    var at = original?.time ?: LocalDateTime.now().withNano(0)
    var due: LocalDate? = if (debt != null) debt.due else at.toLocalDate().plusMonths(1)
    var autoDue = debt == null && !repayment
    lateinit var dueLabel: TextView
    fun caption() = due?.format(dateFormat) ?: "Без срока"
    sheet.caption("Дата и время операции")
    fun datePicker(day: LocalDate, change: (LocalDate) -> Unit) {
        DatePickerDialog(this,{ _,year,m,d -> change(LocalDate.of(year,m+1,d)) },
            day.year,day.monthValue-1,day.dayOfMonth).also { showPicker(it) }
    }
    val dates = body.put(row(),top=6)
    lateinit var dateLabel: TextView
    lateinit var timeLabel: TextView
    val date = picker(at.toLocalDate().label(),R.drawable.ic_date) {
        datePicker(at.toLocalDate()) {
            at = it.atTime(at.toLocalTime())
            dateLabel.text=it.label()
            if (autoDue) {
                due = it.plusMonths(1)
                dueLabel.text=caption()
            }
        }
    }
    dateLabel=date.second
    dates.put(date.first,0,wrap,1.3f)
    val time = picker(at.format(clockFormat),R.drawable.ic_time) {
        TimePickerDialog(this,{ _,hr,min ->
            at=at.withHour(hr).withMinute(min).withSecond(0)
            timeLabel.text=at.format(clockFormat)
        },at.hour,at.minute,true).also { showPicker(it) }
    }
    timeLabel=time.second
    dates.put(time.first,0,wrap,1f,left=8)
    if (!repayment) {
        sheet.caption("Срок возврата")
        val deadline = body.put(row(),top=6)
        val duePicker = picker(caption(),R.drawable.ic_date) {
            datePicker(due ?: at.toLocalDate().plusMonths(1)) {
                autoDue = false
                due = it
                dueLabel.text=caption()
            }
        }
        dueLabel=duePicker.second
        deadline.put(duePicker.first,0,wrap,1f)
        deadline.put(roundButton(R.drawable.ic_close,"Без срока",{ autoDue=false; due=null; dueLabel.text=caption() },muted),
            40.dp,40.dp,left=10)
    }
    sheet.caption("Карта")
    lateinit var cardLabel: TextView
    val select = picker(card.ifEmpty { "Без карты" },R.drawable.ic_card) {
        val options=(listOf("") + preferences.cards.map { it.label } + card).distinct()
        val titles=options.map { it.ifBlank { "Без карты" } }
        choose("Карта операции",titles,options.indexOf(card)) { i -> card=options[i]; cardLabel.text=titles[i] }
    }
    cardLabel=select.second
    body.put(select.first,top=6)
    sheet.caption("Комментарий")
    val comment=body.put(input("Необязательно",original?.comment.orEmpty(),lines=3),top=6)
    sheet.action(if (original!=null) "Сохранить" else if (repayment) "Записать возврат" else "Добавить долг") {
        val value = parseAmount(amount.value)
        val name = person?.value ?: debt!!.person
        if (name.isBlank()) { person?.invalid("Укажите имя"); return@action }
        if (value==null) { amount.invalid("Введите сумму больше нуля"); return@action }
        val category = original?.category ?: source ?: Category(0,kind,"Долг","fin:debt",debt=true)
        val row = Entry(original?.id ?: 0,category,value,at,comment=comment.value,card=card)
        sheet.commit({ saveDebtMovement(row,name,due,if (repayment) debt!!.first.id else null) }) {
            if(!repayment && kind==Kind.INCOME && due?.isAfter(LocalDate.now())==true) allowDebtAlerts()
            if (page == Page.DEBTS) debtFilter = 0
            if (page == Page.HOME && original==null) selectPeriod(Period(YearMonth.from(at),period.yearMode))
            else refresh(keepScroll = page == Page.HISTORY)
        }
    }
    sheet.show()
}
