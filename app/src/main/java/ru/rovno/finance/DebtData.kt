package ru.rovno.finance

import java.time.LocalDate

internal class UserError(message: String) : IllegalArgumentException(message)
internal fun String.isDebtName() = trim().lowercase(russian) in setOf("долг","долги")

internal data class Debt(val first: Entry, val person: String, val due: LocalDate?, val payments: List<Entry>) {
    val borrowed = first.category.kind == Kind.INCOME
    val paid = payments.sumOf { it.amount }
    val remaining = first.amount - paid
    val closed = remaining.signum() == 0
    val direction get() = if (borrowed) "Я должен" else "Мне должны"
    val paymentKind get() = if (borrowed) Kind.EXPENSE else Kind.INCOME
    val repayTitle get() = if (borrowed) "Вернуть долг" else "Получить возврат"
}

// Each cash movement is stored once. The links only describe which debt it belongs to.
internal fun Ledger.debts(id: Long? = null): List<Debt> {
    val filter = if (id == null) "" else "WHERE d.movement_id=? OR d.parent_id=?"
    val args = id?.let { arrayOf(it.toString(), it.toString()) }
    val openings = mutableListOf<Debt>()
    val returns = mutableMapOf<Long,MutableList<Entry>>()
    readableDatabase.rawQuery("""SELECT m.id,m.amount,m.occurred,m.sub,m.note,m.card_label,c.*,
        COALESCE(d.parent_id,d.movement_id) AS debt_id, d.person,d.due
        FROM debt_event d JOIN movement m ON m.id=d.movement_id
        JOIN category c ON c.id=m.category_id $filter ORDER BY m.occurred DESC,m.id DESC""",args).use { cur ->
        val person = cur.getColumnIndexOrThrow("person")
        val due = cur.getColumnIndexOrThrow("due")
        while (cur.moveToNext()) {
            val entry = with(this) { cur.entry() }
            val key = requireNotNull(entry.debtId)
            if (key == entry.id) openings.add(Debt(entry,cur.getString(person),
                cur.getString(due)?.let(LocalDate::parse), emptyList()))
            else returns.getOrPut(key) { mutableListOf() }.add(entry)
        }
    }
    return openings.map { it.copy(payments = returns[it.first.id].orEmpty()) }
        .sortedWith(compareBy<Debt> { it.closed }.thenBy { it.due ?: LocalDate.MAX })
}

internal fun Ledger.saveDebtMovement(entry: Entry, person: String, due: LocalDate?,
                                     parent: Long? = null): Long = writableDatabase.atomic {
    if (entry.amount.signum() <= 0) throw UserError("Введите положительную сумму")
    val kind = entry.category.kind
    val existing = (parent ?: entry.id.takeIf { it > 0 })?.let {
        debts(it).singleOrNull() ?: throw UserError("Долг больше не существует")
    }
    val name = if (parent == null) person.trim() else requireNotNull(existing).person
    if (name.isBlank()) throw UserError("Укажите имя")
    if (parent == null) {
        if (due != null && due < entry.time.toLocalDate())
            throw UserError("Срок возврата не может быть раньше даты долга")
        if (existing != null) {
            require(kind == existing.first.category.kind)
            if (entry.amount < existing.paid) throw UserError("Уже возвращено ${existing.paid.rubles()}")
            if (existing.payments.any { it.time < entry.time })
                throw UserError("Дата долга позже первого возврата")
        }
    } else {
        val debt = requireNotNull(existing)
        require(kind == debt.paymentKind)
        if (entry.time < debt.first.time) throw UserError("Возврат раньше даты долга")
        val previous = debt.payments.firstOrNull { it.id == entry.id }
        if (entry.id != 0L && previous == null) throw UserError("Возврат больше не существует")
        val limit = debt.remaining + (previous?.amount ?: java.math.BigDecimal.ZERO)
        if (entry.amount > limit) throw UserError("Доступно к возврату ${limit.rubles()}")
    }
    val category = if (entry.category.id > 0) entry.category else {
        categories().firstOrNull { !it.archived && it.kind == kind && it.debt }
            ?: entry.category.copy(id = saveCategory(entry.category.copy(debt = true)))
    }
    val tag = if (parent != null) "Возврат · $name" else if (kind == Kind.INCOME) "Взял · $name" else "Дал · $name"
    val key = saveEntry(entry.copy(category = category, subcategory = tag))
    if (parent == null) {
        val fields = values("movement_id" to key,"person" to name).apply { put("due",due?.toString()) }
        if (existing == null) insertOrThrow("debt_event",null,fields)
        else {
            update("debt_event",fields,"movement_id=?",arrayOf(key.toString()))
            update("movement",values("sub" to "Возврат · $name"),
                "id IN (SELECT movement_id FROM debt_event WHERE parent_id=?)",arrayOf(key.toString()))
        }
    } else if (entry.id == 0L)
        insertOrThrow("debt_event",null, values("movement_id" to key, "parent_id" to parent))
    key
}
