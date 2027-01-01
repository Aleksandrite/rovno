package ru.rovno.finance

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
    val summary = put(BalancePanel(context, finance=true).apply { pad(18) }, top=14)
    val open = debts.filterNot { it.closed }
    val owed = open.filter { it.borrowed }.groupDebts()
    val lent = open.filterNot { it.borrowed }.groupDebts()
    val main = summary.put(row())
    val numbers = main.put(column(), 0, wrap, 1f)
    numbers.put(label("Я должен", 14, muted))
    numbers.put(figure(amountText(owed.sumOf { it.remaining }), 30, coral), top=3)
    main.put(FinanceGlass(context, "fin:debt"), 54.dp, 54.dp, left=12)
    summary.divider(14)
    val income = summary.put(row(), top=12)
    income.put(label("Мне должны", 15), 0, wrap, 1f)
    income.put(figure(amountText(lent.sumOf { it.remaining }), 18, green, Gravity.END), 0, wrap, 1.3f)
    val late = (owed + lent).count { it.lead.overdue(today) }
    if (late > 0) summary.put(label("Просрочено · $late", 13, FinanceStyle.peach), top=8)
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
        val groups = rows.groupDebts()
        var lastDirection: Boolean? = null
        for (group in groups.sortedByDescending { it.lead.borrowed }) {
            val debt=group.lead
            if (!debt.closed && lastDirection != debt.borrowed && filter == 0) {
                list.put(label(if (debt.borrowed) "Взял в долг" else "Дал в долг", 17, ink, true), top=18)
                lastDirection = debt.borrowed
            }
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
            val tone = if (debt.overdue(today)) FinanceStyle.peach else muted
            title.put(label(if (debt.closed) debt.direction else debt.whenDue(today),13,tone),top=4)
            val amount = row.put(column(),0,wrap,1f,left=6)
            amount.put(figure(amountText(if (debt.closed) group.principal else group.remaining),18,color,Gravity.END))
            if (group.paid.signum()>0 && !debt.closed)
                amount.put(figure("из ${amountText(group.principal)}",13,muted,Gravity.END),top=4)
            row.put(icon(R.drawable.ic_next,muted,16),16.dp,16.dp,left=6)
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
    val summary = sheet.body.put(BalancePanel(this, finance=true).apply { pad(16) }, top=8)
    summary.put(label(if (debt.closed) "Долг погашен" else debt.direction, 14, muted))
    summary.put(figure(debt.remaining.rubles(),30,if (debt.borrowed) coral else green),top=6)
    if (!debt.closed) {
        val track = summary.put(row().apply {
            weightSum = 1f
            background = shape(FinanceStyle.chip,4)
        }, fill, 6.dp, top=12)
        val fraction = debt.paid.divide(entry.amount, java.math.MathContext.DECIMAL64).toFloat()
        track.put(View(this).apply { background=shape(FinanceStyle.accent,4) },0,fill,fraction.coerceIn(0f,1f))
    }
    if(debt.overpaid.signum()>0) sheet.body.put(figure("Сверх долга · ${debt.overpaid.rubles()}",16),top=6)
    if (!debt.closed) {
        sheet.body.put(label(debt.whenDue(today),15,if (debt.overdue(today)) coral else blue,true),top=9)
        sheet.financeAction(debt.repayTitle) {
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
    val editing = original != null
    val sheet = Sheet(this, title, finance = editing || sectionStyle)
    val body = sheet.body
    val person = if (editing) {
        debtContact(body, requireNotNull(debt), repayment)
    } else if (!repayment) {
        sheet.caption(if (kind == Kind.INCOME) "У кого взял" else "Кому дал")
        body.put(input("Имя человека",limit=80),top=6)
    } else {
        sheet.text("${debt!!.person} · остаток ${debt.remaining.rubles()}")
        null
    }
    val amount = if (original != null) {
        debtEditAmount(body, requireNotNull(debt), original, repayment)
    } else {
        sheet.caption("Сумма, ₽")
        moneyInput(body, "Сумма", debt?.remaining?.exact().orEmpty(), size = 23).amount.apply {
            setSelectAllOnFocus(true)
        }
    }
    if (repayment && !editing) {
        val loan=requireNotNull(debt)
        val dueBefore=loan.first.amount-loan.paid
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
    val group = if (editing) entryGroup(body, 14) else null
    fun field(title: String, icon: Int, value: String, onClick: () -> Unit): TextView {
        if (group != null) return entryPicker(group, icon, title, value, onClick)
        sheet.caption(title)
        val picker = picker(value, icon, onClick)
        body.put(picker.first, top = 6)
        return picker.second
    }
    fun caption() = due?.format(if (editing) debtDay else dateFormat) ?: "Без срока"
    fun stamp() = (if (editing) at.format(debtDay) else at.toLocalDate().label()) + " · " + at.format(clockFormat)
    lateinit var timeLabel: TextView
    timeLabel = field(if (editing) "Дата и время" else "Дата и время операции",
        if (editing) R.drawable.ic_time else R.drawable.ic_date, stamp()) {
        operationTime(at) { chosen ->
            at = chosen
            timeLabel.text = stamp()
            if (autoDue) {
                due = chosen.toLocalDate().plusMonths(1)
                dueLabel.text = caption()
            }
        }
    }
    if (!repayment) {
        fun setDue(value: LocalDate?) {
            autoDue = false
            due = value
            dueLabel.text = caption()
        }
        fun pickDue() {
            dueDate(due ?: at.toLocalDate().plusMonths(1), if (editing && due != null) ({ setDue(null) }) else null) {
                setDue(it)
            }
        }
        if (group != null) {
            dueLabel = entryPicker(group, R.drawable.ic_date, "Срок возврата", caption(), ::pickDue)
        } else {
            sheet.caption("Срок возврата")
            val deadline = body.put(row(), top = 6)
            val duePicker = picker(caption(), R.drawable.ic_date, ::pickDue)
            dueLabel = duePicker.second
            deadline.put(duePicker.first, 0, wrap, 1f)
            deadline.put(roundButton(R.drawable.ic_close,"Без срока",{ setDue(null) },muted),40.dp,40.dp,left=10)
        }
    }
    lateinit var cardLabel: TextView
    cardLabel = field("Карта", R.drawable.ic_card, card.ifEmpty { "Без карты" }) {
        pickCard(card) {
            card = it?.label.orEmpty()
            cardLabel.text = card.ifEmpty { "Без карты" }
        }
    }
    val comment = if (original != null) entryComment(body, original.comment) else {
        sheet.caption("Комментарий")
        body.put(input("Необязательно", lines=3),top=6)
    }
    sheet.financeAction(if (original!=null) "Сохранить" else if (repayment) "Записать возврат" else "Добавить долг") {
        val value = parseAmount(amount.value)
        val name = person?.value ?: debt!!.person
        if (name.isBlank()) { person?.invalid("Укажите имя"); return@financeAction }
        if (value==null) { amount.invalid("Введите сумму больше нуля"); return@financeAction }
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

private fun MainActivity.dueDate(initial: LocalDate, clear: (() -> Unit)?, choose: (LocalDate) -> Unit) {
    val sheet = Sheet(this, "Срок возврата", finance=true)
    val weekdays = listOf("Пн","Вт","Ср","Чт","Пт","Сб","Вс")
    var selected = initial
    var month = YearMonth.from(initial)
    val head = sheet.body.put(row(), top=8)
    val title = figure("", 18, ink, Gravity.CENTER)
    val grid = column()
    val save = sheet.financeAction("") {
        sheet.close()
        choose(selected)
    }
    fun draw() {
        title.text = Period(month).title
        save.text = "Выбрать " + selected.format(dateFormat)
        grid.removeAllViews()
        val offset = month.atDay(1).dayOfWeek.value - 1
        val rows = (offset + month.lengthOfMonth() + 6) / 7
        repeat(rows) { week ->
            val days = grid.put(row())
            repeat(7) { weekday ->
                val day = week * 7 + weekday - offset + 1
                val date = if (day in 1..month.lengthOfMonth()) month.atDay(day) else null
                val active = date == selected
                days.put(label(date?.dayOfMonth?.toString().orEmpty(), 15,
                    if (active) FinanceStyle.bar else ink, active, Gravity.CENTER).apply {
                    if (date != null) {
                        contentDescription = date.format(dateFormat)
                        isSelected = active
                        if (active) background = shape(FinanceStyle.accent,14)
                        tap { selected = date; draw() }
                    }
                }, 0, 44.dp, 1f)
            }
        }
    }
    fun shift(by: Long) {
        val next = month.plusMonths(by)
        if (next.year !in 1000..9999) return
        month = next
        draw()
    }
    head.put(financeButton(R.drawable.ic_back, "Предыдущий месяц") { shift(-1) },40.dp,40.dp)
    head.put(title,0,wrap,1f)
    head.put(financeButton(R.drawable.ic_next, "Следующий месяц") { shift(1) },40.dp,40.dp)
    val labels = sheet.body.put(row(),top=14)
    weekdays.forEach { labels.put(label(it,13,muted,align=Gravity.CENTER),0,wrap,1f) }
    sheet.body.put(grid,top=6)
    if (clear != null) sheet.body.put(button("Без срока") { sheet.close(); clear() }, top = 8)
    draw()
    sheet.show()
}
